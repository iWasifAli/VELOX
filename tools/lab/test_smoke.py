"""Run the preview smoke check with fake local assets, validation and ADB."""

import hashlib
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile

import device
import smoke


class SmokeTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        home = self.root / "home"
        self.enterContext(patch.dict(os.environ, ANDROID_HOME=str(self.root),
                                     VELOX_AVD_HOME=str(home), clear=True))
        avd = "velox-29-default-x86_64"
        folder = device.profile(home, avd, 29, True)
        self.state = dict(serial="emulator-5578", token="b" * 32, acceleration="software")
        (folder / "velox-session.json").write_text(json.dumps(self.state))
        self.files = [*smoke.preview.APKS.values(), "preview.json", "preview.json.sig"]
        for name in self.files:
            (self.root / name).write_text(name)
        self.verify = self.enterContext(patch.object(smoke.preview, "verify"))
        self.notice = self.enterContext(patch.object(smoke.preview, "check_notice"))
        self.enterContext(patch.object(subprocess, "run", side_effect=self.adb))
        self.commands = []
        self.installed = None
        self.installed_abis = ("x86_64",)
        self.replaced_bytes = None
        self.baseline_bytes = None
        self.remote = f"/data/app/{smoke.PACKAGE}-lab==/base.apk"
        self.target = 5
        self.replies = {
            "emu avd name": avd + "\nOK",
            "emu avd id": self.state["token"] + "\nOK",
            "shell getprop ro.kernel.qemu": "1",
            "shell getprop sys.boot_completed": "1",
            "shell getprop ro.build.version.sdk": "29",
            "shell getprop ro.product.cpu.abi": "x86_64",
            "shell getprop ro.opengles.version": "196609",
            "shell cat /sys/devices/system/cpu/present": "0-1",
            "shell cat /proc/meminfo": "MemTotal:  1990000 kB",
            "shell wm size": "Physical size: 1024x600",
            "shell wm density": "Physical density: 160",
            "shell pm has-feature android.hardware.location.gps": "true",
            "shell pm list packages -u com.android.vending": "",
            "shell pm list users": "Users:\n  UserInfo{0:Owner:13} running",
            "shell logcat -d -b events -s am_anr am_crash": "--------- beginning of events",
            "shell pm list packages -3 -u --user 0": "",
            "shell pm path --user 0 " + smoke.PACKAGE: "package:" + self.remote,
            "shell am start --user 0 -n " + smoke.COMPONENT: "Starting: Intent",
            "shell dumpsys window": "mCurrentFocus=Window{aaa u0 " + smoke.COMPONENT + "}",
            "shell dumpsys gfxinfo " + smoke.PACKAGE: "Total frames rendered: 12",
            "shell pidof " + smoke.PACKAGE: "2345",
        }

    def adb(self, args, **kwargs):
        self.assertEqual(args[:3], [self.root / "platform-tools/adb", "-s", "emulator-5578"])
        self.assertTrue(0 < kwargs["timeout"] <= 3600)
        command = " ".join(map(str, args[3:]))
        self.commands.append(command)
        installed = self.root / "base.apk"
        if command == "shell stat -c %s " + self.remote:
            if self.installed == self.target:
                installed.write_bytes(self.replaced_bytes or self.installed_bytes)
            elif self.baseline_bytes is not None:
                installed.write_bytes(self.baseline_bytes)
            else:
                with ZipFile(installed, "w") as archive:
                    for abi in self.installed_abis:
                        archive.writestr(f"lib/{abi}/example.so", "fake")
                self.baseline_bytes = installed.read_bytes()
            value = str(installed.stat().st_size)
        elif args[3] == "pull":
            self.assertEqual(args[4], self.remote)
            self.assertEqual(Path(args[5]).parent, self.notice.call_args.args[1])
            Path(args[5]).write_bytes(installed.read_bytes())
            value = "1 file pulled"
        elif args[3] == "install":
            self.assertEqual(self.commands[-2], "emu avd id")
            self.assertGreaterEqual(kwargs["timeout"], 300)
            self.assertEqual(args[4:-1], ["-r" if self.installed else "-R", "--user", "0"])
            apk = Path(args[-1])
            self.assertEqual(apk.parent, self.notice.call_args.args[1])
            self.assertNotEqual(apk.parent, self.root)
            self.assertEqual(apk.read_text(), apk.name)
            self.installed_bytes = apk.read_bytes()
            self.installed = self.target
            value = "Performing Streamed Install\nSuccess"
        elif command == "shell dumpsys package " + smoke.PACKAGE and command not in self.replies:
            value = (f"  versionCode={self.installed} minSdk=29 targetSdk=35\n"
                     f"  versionName=0.1.0-alpha.{self.installed}\n  User 0: installed=true")
        else:
            value = self.replies[command]
            if isinstance(value, list):
                value = value.pop(0)
        return subprocess.CompletedProcess(args, 0, value + "\n")

    def check(self, *flags, **kwargs):
        self.baseline_bytes = None
        return smoke.run(["--tag", f"v0.1.0-alpha.{self.target}", "--folder", str(self.root),
                          "--port", "5578", *flags], **kwargs)

    def test_clean_install_checks_both_apks_and_notice_then_launches_companion(self):
        result = self.check()
        self.assertEqual(result["apk"], "velox-preview-x86_64.apk")
        self.assertEqual(result["apk_sha256"], hashlib.sha256(self.installed_bytes).hexdigest())
        self.assertIsNone(result["previous_apk_sha256"])
        self.assertEqual(sum(c.startswith("pull ") for c in self.commands), 1)
        self.assertEqual(result["version_code"], 5)
        self.assertEqual(result["foreground"], smoke.COMPONENT)
        self.assertEqual(result["frames"], 12)
        self.assertNotIn(self.state["token"], json.dumps(result))
        self.assertEqual(self.notice.call_args.args[0], "v0.1.0-alpha.5")
        self.assertEqual(self.notice.call_args.kwargs, {})
        self.assertEqual([(p.name, tag, abi) for (p, tag, abi), _ in self.verify.call_args_list],
                         [(name, "v0.1.0-alpha.5", abi) for abi, name in smoke.preview.APKS.items()])
        for name in self.files:
            self.assertEqual((self.root / name).read_text(), name)

    def test_upgrade_requires_existing_lower_version_and_explicit_opt_in(self):
        with self.assertRaises(RuntimeError):
            self.check("--upgrade")
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.installed = 5
        for self.target, flags in [(6, []), (5, ["--upgrade"]), (4, ["--upgrade"])]:
            with self.assertRaises(RuntimeError):
                self.check(*flags)
        self.assertFalse(any(c.startswith("install") for c in self.commands))

    def test_companion_upgrades_stay_on_the_companion_across_alpha_5(self):
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.installed = 4
        for self.target in (5, 6, 7):
            result = self.check("--upgrade")
            self.assertEqual(result["apk"], "velox-preview-x86_64.apk")
            self.assertEqual(result["previous_code"], self.target - 1)
            self.assertFalse(result["data_retention_checked"])
            self.assertEqual(self.verify.call_args.args[1:], (f"v0.1.0-alpha.{self.target - 1}", "x86_64"))

    def test_universal_install_and_upgrade_on_an_x86_64_guest_use_the_primary_apk(self):
        self.target = 6
        self.assertEqual(self.check()["apk"], "velox-preview.apk")
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.installed_abis = ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        self.remote = "/data/app/~~prefix==/" + smoke.PACKAGE + "-next==/base.apk"
        self.replies["shell pm path --user 0 " + smoke.PACKAGE] = "package:" + self.remote
        self.target = 7
        self.assertEqual(self.check("--upgrade")["apk"], "velox-preview.apk")
        self.assertEqual(self.verify.call_args.args[1:], ("v0.1.0-alpha.6", "arm64-v8a"))

    def test_retention_must_be_requested_for_a_verified_upgrade(self):
        with self.assertRaisesRegex(RuntimeError, "requires --upgrade"):
            self.check("--check-retention")
        self.assertFalse(self.commands)
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.installed = 4
        with patch("retention.Cockpit") as cockpit:
            seen = []
            cockpit.return_value.prepare.side_effect = lambda: seen.append(self.installed)
            cockpit.return_value.restore.side_effect = lambda: seen.append(self.installed)
            result = self.check("--upgrade", "--check-retention")
            self.assertEqual(seen, [4, 5])
            self.assertTrue(result["data_retention_checked"])
            self.assertEqual(result["previous_apk_sha256"], hashlib.sha256(self.baseline_bytes).hexdigest())
            self.assertNotIn("LabPilot", json.dumps(result))

    def test_wrong_baseline_bytes_block_setup_and_replacement_even_with_the_expected_version(self):
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.installed = 4
        with patch("retention.Cockpit") as cockpit:
            with self.assertRaisesRegex(RuntimeError, "Baseline"):
                self.check("--upgrade", "--check-retention", baseline_sha256="0" * 64)
            cockpit.assert_not_called()
            cockpit.return_value.prepare.side_effect = lambda: setattr(self, "baseline_bytes", b"swapped")
            with self.assertRaisesRegex(RuntimeError, "Baseline"):
                self.check("--upgrade", "--check-retention")
        self.assertEqual(self.installed, 4)
        self.assertFalse(any(c.startswith("install") for c in self.commands))

    def test_same_version_with_different_installed_bytes_never_launches_or_restores(self):
        self.replaced_bytes = b"wrong apk"
        with self.assertRaisesRegex(RuntimeError, "Installed preview APK"):
            self.check()
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.target = 6
        with patch("retention.Cockpit") as cockpit:
            with self.assertRaisesRegex(RuntimeError, "Installed preview APK"):
                self.check("--upgrade", "--check-retention")
            cockpit.return_value.restore.assert_not_called()
        self.assertFalse(any(c.startswith("shell am start") for c in self.commands))

    def test_installed_package_path_cannot_escape_or_change_during_post_install_verification(self):
        key = "shell pm path --user 0 " + smoke.PACKAGE
        with patch.dict(self.replies, {key: "package:/data/app/other-abc/base.apk"}), self.assertRaises(RuntimeError):
            self.check()
        self.assertFalse(any(c.startswith("pull") for c in self.commands))
        self.installed = None
        def changed_path(args, **kwargs):
            result = self.adb(args, **kwargs)
            if args[3] == "pull":
                self.replies[key] = self.replies[key].replace("lab==", "different==")
            return result
        with patch.object(subprocess, "run", side_effect=changed_path), self.assertRaisesRegex(RuntimeError, "changed"):
            self.check()
        self.assertFalse(any(c.startswith("shell am start") for c in self.commands))

    def test_failed_setup_prevents_replacement_and_lost_preferences_fail_the_run(self):
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.installed = 4
        with patch("retention.Cockpit") as cockpit:
            cockpit.return_value.prepare.side_effect = RuntimeError("setup failed")
            with self.assertRaisesRegex(RuntimeError, "setup failed"):
                self.check("--upgrade", "--check-retention")
            self.assertEqual(self.installed, 4)
            cockpit.return_value.restore.assert_not_called()
            cockpit.return_value.prepare.side_effect = None
            cockpit.return_value.restore.side_effect = RuntimeError("lost driver")
            with self.assertRaisesRegex(RuntimeError, "lost driver"):
                self.check("--upgrade", "--check-retention")
            self.assertEqual(self.installed, 5)

    def test_untrusted_installed_apk_blocks_upgrade(self):
        self.replies["shell pm list packages -3 -u --user 0"] = "package:" + smoke.PACKAGE
        self.target, self.installed = 7, 6
        key = "shell pm path --user 0 " + smoke.PACKAGE
        for path in ["/data/app/other-abc/base.apk", self.remote + "\npackage:/split.apk", "../base.apk"]:
            with patch.dict(self.replies, {key: "package:" + path}), self.assertRaises(RuntimeError):
                self.check("--upgrade")
        self.assertFalse(any(c.startswith("pull") for c in self.commands))
        for self.installed, self.installed_abis in [
                (6, ("x86_64", "arm64-v8a")), (5, ("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))]:
            with self.assertRaises(RuntimeError):
                self.check("--upgrade")
        self.installed_abis = ("x86_64",)
        self.verify.side_effect = [None, None, ValueError("wrong installed signer")]
        with self.assertRaisesRegex(ValueError, "wrong installed signer"):
            self.check("--upgrade")
        self.assertFalse(any(c.startswith("install") for c in self.commands))

    def test_rejects_legacy_or_bad_assets_before_adb(self):
        self.target = 1
        with self.assertRaises(RuntimeError):
            self.check()
        self.target = 5
        self.verify.side_effect = [None, ValueError("wrong signer")]
        with self.assertRaisesRegex(ValueError, "wrong signer"):
            self.check()
        self.verify.side_effect = None
        self.notice.side_effect = ValueError("bad notice")
        with self.assertRaisesRegex(ValueError, "bad notice"):
            self.check()
        (self.root / "preview.json").rename(self.root / "original")
        (self.root / "preview.json").symlink_to(self.root / "original")
        with self.assertRaises(RuntimeError):
            self.check()
        self.assertEqual(self.commands, [])

    def test_foreign_session_wrong_profile_and_extra_apps_block_install(self):
        for key, value in [("emu avd id", "other\nOK"), ("shell getprop ro.build.version.sdk", "35"),
                           ("shell pm list users", "UserInfo{0:Owner:13}\nUserInfo{10:Other:13}"),
                           ("shell pm list packages -3 -u --user 0", "package:other")]:
            with self.subTest(key=key), patch.dict(self.replies, {key: value}), self.assertRaises(RuntimeError):
                self.check()
        self.assertIsNone(self.installed)

    def test_wrong_or_incomplete_installed_version_blocks_launch(self):
        for code in (4, 5):
            self.installed = None
            self.replies["shell dumpsys package " + smoke.PACKAGE] = (
                f"versionCode={code}\nversionName=0.1.0-alpha.4\nUser 0: installed=true")
            with self.assertRaisesRegex(RuntimeError, "version"):
                self.check()
        self.assertFalse(any(c.startswith("shell am start") for c in self.commands))

    def test_running_foreground_is_required(self):
        with patch.dict(self.replies, {"shell pidof " + smoke.PACKAGE: ""}), self.assertRaises(RuntimeError):
            self.check()
        self.assertFalse(smoke.focused("mCurrentFocus=Window{aaa u0 " + smoke.COMPONENT + "Other}"))
        self.assertFalse(smoke.focused("mCurrentFocus=Window{aaa u10 " + smoke.COMPONENT + "}"))

    def test_crashes_and_anrs_block_the_run_without_disclosing_event_data(self):
        events = "shell logcat -d -b events -s am_anr am_crash"
        for tag in ("am_crash", "am_anr"):
            with patch.dict(self.replies, {events: f"I {tag}  : [private details]"}):
                with self.assertRaisesRegex(RuntimeError, "unresponsive") as failure:
                    self.check()
                self.assertNotIn("private details", str(failure.exception))
                self.assertIsNone(self.installed)
        self.check()
        self.assertEqual(self.commands.count(events), 4)

    def test_unresponsive_android_or_app_blocks_even_a_focused_preview_activity(self):
        for package in ("com.android.systemui", smoke.PACKAGE):
            windows = (f"mCurrentFocus=Window{{8229ee2 u0 Application Not Responding: {package}}}\n"
                       f"mFocusedApp=ActivityRecord{{456148f u0 {smoke.COMPONENT} t8}}")
            with self.subTest(package=package), self.assertRaisesRegex(RuntimeError, "unresponsive"):
                smoke.focused(windows)

    def test_blank_or_backgrounded_launch_cannot_pass(self):
        window = self.replies["shell dumpsys window"]
        for stats, after in (("Total frames rendered: 0", window), ("no stats", window),
                             ("Total frames rendered: 12", "mCurrentFocus=null")):
            values = iter([window, stats, after])
            with self.subTest(stats=stats), patch.object(smoke.time, "sleep"), \
                    patch.object(smoke.time, "monotonic", side_effect=[0, 1, 302]), \
                    self.assertRaisesRegex(RuntimeError, "render"):
                smoke.await_render(lambda *cmd, **options: next(values))

    def test_keyboard_focus_requires_the_actual_keyboard_window_and_exact_focused_app(self):
        keyboard = "mCurrentFocus=Window{123 u0 InputMethod}\nmInputMethodWindow=Window{123 u0 InputMethod}\n"
        record = "ActivityRecord{xyz u0 " + smoke.COMPONENT + " t1}"
        for app in [record, "AppWindowToken{abc token=Token{def " + record + "}}"]:
            windows = keyboard + "mFocusedApp=" + app
            self.assertTrue(smoke.focused(windows))
            self.assertFalse(smoke.focused(windows.replace("123", "999", 1)))
            self.assertFalse(smoke.focused(windows.replace("MainActivity", "MainActivityOther")))

    cold_start = (f"Starting: Intent {{ cmp={smoke.COMPONENT} }}\nStatus: ok\nLaunchState: COLD\n"
                  f"Activity: {smoke.COMPONENT}\nTotalTime: 801\nWaitTime: 899\nComplete")
    drawn = f"Fully drawn {smoke.COMPONENT}: +"

    def test_cold_home_requires_a_new_profile_and_refuses_upgrades(self):
        with patch.object(device, "run") as run:
            for flags in [(), ("--api", "35"), ("--api", "35", "--upgrade")]:
                with self.subTest(flags=flags), self.assertRaises(RuntimeError):
                    self.check("--measure-cold-home", *flags)
            run.assert_not_called()
        self.assertFalse(self.commands)

    def test_cold_home_stops_owned_guest_on_error_and_refuses_software(self):
        home = self.root / "new"
        home.mkdir()
        os.environ["VELOX_AVD_HOME"] = str(home)
        with patch.object(device, "run") as run, patch.object(device, "attach", return_value=(None, "", self.state)):
            with self.assertRaisesRegex(RuntimeError, "acceleration"):
                self.check("--api", "35", "--measure-cold-home")
            self.assertEqual([c.args[0][0] for c in run.call_args_list], ["create", "start", "stop"])
        self.assertFalse(self.commands)

    dock = ["Voice command", "Home", "Maps", "Raise media volume", "Lower media volume",
            "Mute media", "Play media", "Next track"]

    def test_cold_home_measures_verified_install_and_checks_controls_on_owned_api35(self):
        home = self.root / "new"
        home.mkdir()
        os.environ["VELOX_AVD_HOME"] = str(home)
        avd = "velox-35-default-x86_64"

        def boot(args):
            if args[0] == "start":
                folder = device.profile(home, avd, 35, True)
                session = dict(self.state, acceleration="hardware")
                (folder / "velox-session.json").write_text(json.dumps(session))

        buttons = "".join(f'<node package="{smoke.PACKAGE}" content-desc="{name}" clickable="true" '
                          f'enabled="true" bounds="[{i*100},500][{i*100+80},580]"/>' for i, name in enumerate(self.dock))
        def screen(*labels):
            nodes = "".join(f'<node package="{smoke.PACKAGE}" text="{label}" enabled="true" '
                            'bounds="[50,10][110,70]"/>' for label in labels)
            return "<hierarchy>" + nodes + (buttons if "Apps" in labels else "") + "</hierarchy>"
        drive = screen("Apps", "Settings")
        event = self.drawn + "2s18ms"
        self.replies.update({
            "emu avd name": avd + "\nOK",
            "shell getprop ro.build.version.sdk": "35",
            "shell am start -W --user 0 -n " + smoke.COMPONENT: self.cold_start,
            "shell logcat -d -b main -b system -v raw -s ActivityTaskManager:I": ["", event, event],
            "shell -tt uiautomator dump /dev/tty": [drive, drive, screen("Done", "Drivers"), drive],
            "shell input tap 80 40": "",
        })
        with patch.object(device, "run", side_effect=boot) as run:
            report = self.check("--api", "35", "--measure-cold-home")
        self.assertEqual([c.args[0][0] for c in run.call_args_list], ["create", "start", "stop"])
        self.assertEqual(report["first_frame_ms"], 801)
        self.assertEqual(report["home_ms"], 2018)
        self.assertFalse(report["meets_2s_target"])
        self.assertTrue(report["within_4s_limit"])
        self.assertEqual(self.commands.count("shell input tap 80 40"), 2)
        self.assertNotIn("Fully drawn", json.dumps(report))

    def test_cold_launch_rejects_old_or_ambiguous_evidence(self):
        old = Mock(return_value=self.drawn + "980ms")
        with self.assertRaisesRegex(RuntimeError, "old"):
            smoke.cold_launch(old)
        self.assertEqual(old.call_count, 1)
        for bad in ["", self.cold_start.replace("COLD", "HOT"), self.cold_start.replace("ok", "timeout"),
                    self.cold_start.replace("MainActivity", "Other", 1), self.cold_start.replace("801", "0"),
                    self.cold_start + "\nTotalTime: 77"]:
            with self.subTest(start=bad), self.assertRaises(RuntimeError):
                smoke.cold_launch(Mock(side_effect=["", bad]))

    def test_cold_home_rejects_missing_wrong_ambiguous_and_impossible_times(self):
        good = self.drawn + "1s55ms"
        for events in ["", good + "\n" + good, good.replace("MainActivity", "Other"),
                       self.drawn + "2.0s", self.drawn + "1234ms", self.drawn + "800ms"]:
            with self.subTest(events=events), patch.object(smoke.time, "monotonic", side_effect=[0, 12]), \
                    self.assertRaises(RuntimeError):
                smoke.confirm_home(Mock(return_value=events), 801)

    def test_cold_home_reports_thresholds_and_requires_interaction(self):
        with patch("retention.Cockpit") as ui:
            nodes = [{"content-desc": name, "enabled": "true", "clickable": "true", "bounds": "[10,10][90,90]"}
                     for name in self.dock]
            ui.return_value.read.return_value = nodes
            for duration, target, limit in [("899ms", True, True), ("2s0ms", True, True),
                                            ("4s0ms", False, True), ("4s1ms", False, False)]:
                result = smoke.confirm_home(Mock(return_value=self.drawn + duration), 801)
                self.assertEqual((target, limit), (result["meets_2s_target"], result["within_4s_limit"]))
            good = self.drawn + "901ms"
            with self.assertRaisesRegex(RuntimeError, "changed"):
                smoke.confirm_home(Mock(side_effect=[good, good + "\n" + good]), 801)
            ui.return_value.tap.side_effect = RuntimeError("Settings unavailable")
            with self.assertRaisesRegex(RuntimeError, "Settings unavailable"):
                smoke.confirm_home(Mock(return_value=good), 801)
            nodes[0]["clickable"] = "false"
            with self.assertRaisesRegex(RuntimeError, "dock"):
                smoke.confirm_home(Mock(return_value=good), 801)
