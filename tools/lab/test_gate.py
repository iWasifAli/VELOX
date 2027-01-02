import hashlib
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import gate


class PreviewGateTests(unittest.TestCase):
    empty = "List of devices attached\n"

    def setUp(self):
        self.calls = []
        self.roots = []
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.signed, self.baseline = str(root / "signed"), str(root / "baseline")
        self.primary, self.companion = "velox-preview.apk", "velox-preview-x86_64.apk"
        for folder in (self.signed, self.baseline):
            Path(folder).mkdir()
            for name in (self.primary, self.companion):
                Path(folder, name).write_text(folder + name)

        def command(args):
            self.calls.append(args)
            api = int(args[args.index("--api") + 1])
            self.guest = dict(serial="emulator-" + args[args.index("--port") + 1], api=api,
                              avd=f"velox-{api}-default-x86_64", evidence="emulator", acceleration="hardware",
                              abi="x86_64", cores=2, memory_kib=1_950_000, size="1024x600", density=160,
                              gps=True, play_store=False, gles=196608)
            return self.guest

        self.enterContext(patch.dict(os.environ, ANDROID_HOME="/sdk", VELOX_AVD_HOME="/existing"))
        self.enterContext(patch.object(gate.tempfile, "mkdtemp", side_effect=["/clean", "/upgrade"]))
        self.enterContext(patch.object(gate.device, "run", side_effect=command))
        self.smoke = self.enterContext(patch.object(gate.smoke, "run", side_effect=self.report))
        self.adb = self.enterContext(patch.object(gate.subprocess, "check_output", return_value=self.empty))
        self.output = self.enterContext(patch("builtins.print"))

    def report(self, args, *, baseline_sha256=None):
        self.roots.append(os.environ["VELOX_AVD_HOME"])
        folder, tag = args[1], args[3]
        upgrade = "--upgrade" in args
        code = int(tag.split(".")[-1])
        previous = self.previous if upgrade else None
        apk = self.primary if (previous or code) > 5 else self.companion
        digest = hashlib.sha256((folder + apk).encode()).hexdigest()
        prior = hashlib.sha256((self.baseline + apk).encode()).hexdigest() if upgrade else None
        self.assertEqual(baseline_sha256, prior)
        return dict(self.guest, foreground=gate.smoke.COMPONENT, frames=4, tag=tag, version_code=code,
                    apk=apk, apk_sha256=digest, previous_code=previous, previous_apk_sha256=prior,
                    driver_side_checked="--check-retention" in args,
                    profile_restart_checked="--check-retention" in args,
                    transfer_rejection_checked="--check-retention" in args,
                    data_retention_checked="--check-retention" in args)

    def check(self, previous=5):
        self.previous = previous
        gate.check(self.signed, f"v0.1.0-alpha.{previous + 1}", self.baseline, f"v0.1.0-alpha.{previous}")

    def test_refreshes_acceleration_before_each_boot_and_stops_on_failure(self):
        with patch.object(gate, "runner_kvm", side_effect=[None, None, None, RuntimeError("KVM")]) as access:
            with self.assertRaisesRegex(RuntimeError, "KVM"):
                self.check()
        self.assertEqual(access.call_count, 4)
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"] * 3 + ["create"])

    def test_both_profiles_must_pass_clean_and_upgrade_with_the_same_signed_candidate(self):
        self.adb.side_effect = [self.empty + suffix for suffix in
                                ("emulator-5580\toffline", "emulator-5554\tdevice", "", "", "")]
        with patch.object(gate.time, "sleep"):
            self.check()
        self.assertEqual(self.roots, ["/clean"] * 2 + ["/upgrade"] * 4)
        self.assertEqual(5, self.adb.call_count)
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"] * 4)
        candidate = ["--folder", self.signed, "--tag", "v0.1.0-alpha.6"]
        baseline = ["--folder", self.baseline, "--tag", "v0.1.0-alpha.5"]
        profiles = [["--api", "29", "--port", "5580"], ["--api", "35", "--port", "5582"]]
        expected = [candidate + options for options in profiles]
        for options in profiles:
            expected.extend([baseline + options, candidate + ["--upgrade", "--check-retention"] + options])
        self.assertEqual([call.args[0] for call in self.smoke.call_args_list], expected)

    def test_legacy_and_universal_upgrade_paths(self):
        with patch.object(gate.tempfile, "mkdtemp", return_value="/fake"):
            self.check(previous=4)
            self.check(previous=6)
        self.assertEqual(self.output.call_count, 12)

    def test_matching_but_invalid_profile_reports_must_not_authorize_a_release(self):
        original = gate.device.run.side_effect
        for field, value in [("memory_kib", 4100000), ("gles", 1), ("gps", 1), ("cores", 4),
                             ("size", "480x320"), ("avd", "other"), ("serial", "emulator-5554"),
                             ("density", None), ("play_store", True), ("unexpected", "field")]:
            def wrong_guest(args):
                guest = original(args)
                if value is None:
                    guest.pop(field)
                else:
                    guest[field] = value
                return guest

            with self.subTest(field=field):
                gate.device.run.side_effect = wrong_guest
                gate.tempfile.mkdtemp.side_effect = ["/clean", "/upgrade"]
                self.smoke.reset_mock()
                self.output.reset_mock()
                with self.assertRaisesRegex(RuntimeError, "guest|memory|OpenGL"):
                    self.check()
                self.assertEqual("stop", self.calls[-1][0])
                self.smoke.assert_not_called()
                self.output.assert_not_called()

    def test_empty_or_mismatched_evidence_blocks_every_stage_and_stops_the_guest(self):
        corrupt = [None, {}, {"api": 35}, {"serial": "emulator-5582"}, {"acceleration": "software"},
                   {"avd": "other"}, {"tag": "stale"}, {"version_code": 4}, {"apk": self.primary},
                   {"apk_sha256": "0" * 64}, {"previous_code": None}, {"previous_apk_sha256": None},
                   {"data_retention_checked": False}, {"data_retention_checked": 1},
                   {"driver_side_checked": False}, {"driver_side_checked": 1},
                   {"profile_restart_checked": False}, {"profile_restart_checked": 1},
                   {"transfer_rejection_checked": False}, {"transfer_rejection_checked": 1},
                   {"foreground": "other"}, {"frames": 0}, {"frames": True}, {"private": "unexpected"}]
        for stage, changes in [(1, None), (3, {})] + [(4, bad) for bad in corrupt]:
            def result(*args, **kwargs):
                actual = self.report(*args, **kwargs)
                if self.smoke.call_count != stage:
                    return actual
                return {**actual, **changes} if changes else changes

            self.smoke.reset_mock()
            self.smoke.side_effect = result
            self.output.reset_mock()
            with self.subTest(stage=stage, changes=changes), \
                    patch.object(gate.tempfile, "mkdtemp", return_value="/fake"):
                with self.assertRaisesRegex(RuntimeError, "evidence"):
                    self.check()
                self.assertEqual(self.smoke.call_count, stage)
                self.assertEqual(self.output.call_count, stage - 1)
                self.assertEqual(self.calls[-1][0], "stop")

    def test_upgrade_failure_stops_owned_guest_and_blocks_publication(self):
        def fail_upgrade(args, **kwargs):
            if "--upgrade" in args:
                raise RuntimeError("upgrade refused")
            return self.report(args, **kwargs)

        self.smoke.side_effect = fail_upgrade
        with self.assertRaisesRegex(RuntimeError, "upgrade refused"):
            self.check()
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"] * 3)
        self.assertEqual(self.adb.call_count, 3)

    def test_smoke_failure_stops_owned_guest_and_blocks_the_next_profile(self):
        self.smoke.side_effect = RuntimeError("install refused")
        with self.assertRaisesRegex(RuntimeError, "install refused"):
            self.check()
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"])
        self.adb.assert_called_once()

    def test_stuck_guest_blocks_publication(self):
        with patch.object(gate.time, "monotonic", side_effect=[0, 61]):
            with self.assertRaisesRegex(RuntimeError, "still attached"):
                self.check()
        self.smoke.assert_called_once()

    def test_missing_device_list_is_not_proof_of_detachment(self):
        for listing in ["", "daemon unavailable", "emulator-5554\tdevice"]:
            self.adb.return_value = listing
            with self.subTest(listing=listing), self.assertRaisesRegex(RuntimeError, "device list"):
                gate.wait_for_exit("emulator-5582")


class DiagnosticTests(unittest.TestCase):
    def test_annotation_identifies_the_lab_call_without_guest_or_command_data(self):
        try:
            gate.device.require(False, "private-path\n::warning::do not print")
        except RuntimeError as error:
            line = gate.annotation(error)
        self.assertIn("device.py:", line)
        self.assertNotIn("private", line)
        self.assertNotIn("warning", line)
        self.assertEqual(len(line.splitlines()), 1)

    def test_guest_health_classification_is_limited_to_reviewed_values(self):
        for owner in ("VELOX preview", "other process", "unknown process", "untrusted"):
            error = RuntimeError(f"Android reported a crash ({owner}). Recheck on a clean guest")
            self.assertEqual(owner in gate.annotation(error), owner != "untrusted")

    def test_command_failure_hides_arguments_and_subprocess_output(self):
        error = gate.subprocess.CalledProcessError(1, ["adb", "private"], stderr="do not print")
        self.assertEqual(gate.annotation(error), "::error::Signed emulator test failed (CalledProcessError)")

    def test_real_stage_and_api_can_be_found_without_returning_the_exception_message(self):
        with patch.object(gate.device, "run", side_effect=RuntimeError("private")), \
                patch.object(gate.tempfile, "mkdtemp", return_value="/fake"), patch.dict(os.environ):
            try:
                gate.profiles([("private", {})])
            except RuntimeError as error:
                line = gate.annotation(error)
        self.assertIn("API 29 clean", line)
        self.assertIn("gate.py:", line)
        self.assertNotIn("private", line)


class RunnerAccessTests(unittest.TestCase):
    def setUp(self):
        self.enterContext(patch.dict(os.environ, VELOX_KVM_RUNNER="github-hosted", GITHUB_ACTIONS="true"))
        self.allowed = self.enterContext(patch("gate.os.access", return_value=False))
        self.character = self.enterContext(patch("gate.Path.is_char_device", return_value=True))
        self.command = self.enterContext(patch("gate.subprocess.run"))

    def test_restore_only_the_runner_acl_when_a_later_boot_loses_access(self):
        self.allowed.side_effect = [True, False, True, True]
        gate.runner_kvm()
        self.command.assert_not_called()
        gate.runner_kvm()
        self.command.assert_called_once_with(
            ["sudo", "-n", "setfacl", "-m", f"u:{os.getuid()}:rw", "/dev/kvm"], check=True, timeout=15)
        gate.runner_kvm()
        self.command.assert_called_once()

    def test_local_and_self_hosted_runs_never_change_permissions(self):
        for flag, github in (("", "true"), ("self-hosted", "true"), ("github-hosted", "")):
            with patch.dict(os.environ, VELOX_KVM_RUNNER=flag, GITHUB_ACTIONS=github):
                gate.runner_kvm()
        self.command.assert_not_called()
        self.allowed.assert_not_called()

    def test_missing_device_or_lost_access_after_acl_blocks_boot(self):
        self.character.return_value = False
        with self.assertRaises(RuntimeError):
            gate.runner_kvm()
        self.command.assert_not_called()
        self.character.return_value = True
        with self.assertRaises(RuntimeError):
            gate.runner_kvm()
        self.command.assert_called_once()
