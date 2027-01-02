"""No connected Android device or private signer is needed for these cases."""
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zlib

import native
import panel_check


class PanelCheckTests(unittest.TestCase):
    def check_panel(self, abis, api="29", device="armeabi-v7a", features="Features : neon vfp"):
        answers = {
            ("getprop", "ro.build.version.sdk"): api,
            ("getprop", "ro.product.cpu.abilist"): device,
            ("grep", "-i", "^Features", "/proc/cpuinfo"): features,
        }
        return panel_check.compare(abis, lambda *args: answers[args])

    def test_ts7_needs_a_matching_abi_before_neon_matters(self):
        self.assertEqual("unsupported-abi", self.check_panel(("arm64-v8a",))["result"])
        self.assertEqual("api-abi-match", self.check_panel(native.UNIVERSAL)["result"])
        for features in ("", "permission denied", "Features : vfp neon2", "Features: neon\nFeatures: vfp",
                         "Features: neon vfp\nFeatures unknown", "Features: neon\nFeatures:"):
            self.assertEqual("check-neon", self.check_panel(native.UNIVERSAL, features=features)["result"])

    def test_uses_the_first_matching_abi_and_respects_the_android_floor(self):
        for abi in ("arm64-v8a", "x86", "x86_64"):
            report = self.check_panel(native.UNIVERSAL, device=f"{abi},armeabi-v7a", features="")
            self.assertEqual("api-abi-match", report["result"])
            self.assertEqual(abi, report["selectedAbi"])
        self.assertEqual("unsupported-api", self.check_panel(native.UNIVERSAL, api="28")["result"])
        self.assertEqual("unsupported-abi", self.check_panel(native.UNIVERSAL, device="armeabi")["result"])

    def test_bad_firmware_responses_never_become_an_approval_or_expose_identifiers(self):
        for api, abi in (("V12.1", "arm64-v8a"), ("29", "unknown-device"), ("29", "arm64-v8a,private"),
                         ("29", ""), ("", "x86_64")):
            report = self.check_panel(native.UNIVERSAL, api=api, device=abi)
            self.assertEqual("check-panel", report["result"])
            self.assertNotIn("private", str(report))

    def test_requires_an_explicit_target_and_queries_only_public_capabilities(self):
        with patch("panel_check.subprocess.run") as command:
            command.return_value = subprocess.CompletedProcess([], 0, "29\n")
            self.assertEqual("29", panel_check.query("chosen", "getprop", "ro.build.version.sdk"))
            self.assertEqual(["adb", "-s", "chosen", "shell", "getprop", "ro.build.version.sdk"],
                             command.call_args.args[0])
            self.assertIs(command.call_args.kwargs["stderr"], subprocess.DEVNULL)
            self.assertEqual(15, command.call_args.kwargs["timeout"])
            panel_check.query("chosen", "sha256sum", "/sdcard/Download/velox-preview.apk")
            self.assertEqual(90, command.call_args.kwargs["timeout"])

    def test_invalid_or_unsigned_primary_stops_before_any_device_query(self):
        with tempfile.TemporaryDirectory() as tmp, patch("panel_check.query") as adb:
            apk = Path(tmp) / "local.apk"
            apk.write_bytes(b"corrupt")
            with patch("preview.verify", side_effect=ValueError("unexpected signer")):
                with self.assertRaises(ValueError):
                    panel_check.report(apk, "v0.1.0-alpha.5", "chosen", check_download=True)
            adb.assert_not_called()

    def test_failed_property_read_is_a_tool_error_but_a_missing_feature_line_is_inconclusive(self):
        with patch("panel_check.subprocess.run") as command:
            command.return_value = subprocess.CompletedProcess([], 1, "")
            with self.assertRaises(subprocess.CalledProcessError):
                panel_check.query("chosen", "getprop", "ro.build.version.sdk")
            self.assertEqual("", panel_check.query("chosen", "grep", "-i", "^Features", "/proc/cpuinfo"))
            command.return_value = subprocess.CompletedProcess([], 0, "")
            self.assertEqual("", panel_check.query("chosen", "getprop", "ro.build.version.sdk"))

    def test_download_comparison_is_opt_in_and_only_reads_one_fixed_file(self):
        with tempfile.TemporaryDirectory() as tmp, patch("preview.verify", return_value=native.UNIVERSAL), \
                patch("panel_check.query") as adb:
            local = Path(tmp) / "preview.apk"
            local.write_bytes(b"verified copy")
            digest = panel_check.preview.digest(local)
            path = "/sdcard/Download/velox-preview.apk"
            panel = ["29", "armeabi-v7a", "Features: neon vfp"]
            adb.side_effect = panel
            basic = panel_check.report(local, "v0.1.0-alpha.6", "chosen")
            self.assertEqual("api-abi-match", basic["result"])
            self.assertNotIn("download", basic)
            adb.reset_mock()
            stamp = "81a4:13:101:1234567890"
            adb.side_effect = [*panel, stamp, digest + "  " + path, stamp]
            actual = panel_check.report(local, "v0.1.0-alpha.6", "chosen", check_download=True)
            self.assertEqual({**basic, "download": "match"}, actual)
            self.assertEqual([c.args for c in adb.call_args_list[3:]], [
                ("chosen", "stat", "-c", "%f:%s:%i:%Y", path),
                ("chosen", "sha256sum", path),
                ("chosen", "stat", "-c", "%f:%s:%i:%Y", path)
            ])

    def test_truncated_unreadable_or_non_regular_download_never_reaches_hashing(self):
        for stamp, result in (("81a4:0:1:2", "wrong-size"), ("81a4:99:1:2", "wrong-size"),
                              ("81a4:101:1:2", "wrong-size"), ("a1ff:100:1:2", "unconfirmed"),
                              ("41ff:100:1:2", "unconfirmed"), ("private details", "unconfirmed")):
            with patch("panel_check.query", return_value=stamp) as read:
                self.assertEqual(result, panel_check.compare_download(100, "a" * 64, read))
                self.assertEqual(1, read.call_count)
        with patch("panel_check.query", side_effect=subprocess.CalledProcessError(1, "private")) as read:
            self.assertEqual("unconfirmed", panel_check.compare_download(100, "a" * 64, read))
            self.assertEqual(1, read.call_count)
        stamp = "81a4:100:1:2"
        with patch("panel_check.query", side_effect=[stamp, subprocess.TimeoutExpired("private", 90)]) as read:
            self.assertEqual("unconfirmed", panel_check.compare_download(100, "a" * 64, read))
            self.assertEqual(2, read.call_count)

    def test_digest_and_file_identity_must_both_match_and_failures_stay_private(self):
        stamp = "81a4:100:1:2"
        path = "/sdcard/Download/velox-preview.apk"
        good = "a" * 64 + "  " + path
        for line, after, result in (("b" * 64 + "  " + path, stamp, "checksum-mismatch"),
                                    (good, "81a4:100:2:2", "changed"),
                                    (good, "81a4:100:1:3", "changed"),
                                    (good + " more", stamp, "unconfirmed"),
                                    (good + "\n" + good, stamp, "unconfirmed")):
            with patch("panel_check.query", side_effect=[stamp, line, after]) as read:
                self.assertEqual(result, panel_check.compare_download(100, "a" * 64, read))

    def test_denied_second_stat_cannot_confirm_a_matching_hash_or_publish_panel_details(self):
        with tempfile.TemporaryDirectory() as tmp, patch("preview.verify", return_value=native.UNIVERSAL):
            apk = Path(tmp) / "local.apk"
            apk.write_bytes(b"test")
            digest = panel_check.preview.digest(apk)
            args = ["panel_check", "--apk", str(apk), "--tag", "v0.1.0-alpha.6", "--serial", "chosen",
                    "--check-download"]
            responses = ["29", "armeabi-v7a", "Features: neon", "000081a4:4:123:456",
                         digest + "  /sdcard/Download/velox-preview.apk"]
            reads = [subprocess.CompletedProcess([], 0, row + "\r\n") for row in responses]
            reads.append(subprocess.CompletedProcess([], 1, "vendor detail"))
            with patch("sys.argv", args), patch("panel_check.subprocess.run", side_effect=reads) as command, \
                    patch("builtins.print") as output:
                self.assertEqual(1, panel_check.main())
                self.assertEqual(len(reads), command.call_count)
                self.assertEqual(json.loads(output.call_args.args[0]), {
                    "tag": "v0.1.0-alpha.6", "api": 29, "abis": ["armeabi-v7a"], "selectedAbi": "armeabi-v7a",
                    "result": "api-abi-match", "download": "unconfirmed", "apkSha256": digest,
                    "packagedAbis": list(native.UNIVERSAL)
                })

    def test_download_check_does_not_override_api_abi_or_exit_success_on_a_bad_copy(self):
        args = ["panel_check", "--apk", "example.apk", "--tag", "v0.1.0-alpha.5", "--serial", "chosen",
                "--check-download"]
        for panel, download, code in [("api-abi-match", "match", 0), ("unsupported-abi", "match", 1),
                                     ("api-abi-match", "wrong-size", 1), ("api-abi-match", "unconfirmed", 1)]:
            with patch("sys.argv", args), patch("panel_check.report", return_value={
                    "result": panel, "download": download}) as report, patch("sys.stdout") as output:
                self.assertEqual(code, panel_check.main())
                self.assertTrue(report.call_args.kwargs["check_download"])
                self.assertNotIn("chosen", str(output.write.call_args_list))

    def test_corrupt_compressed_payload_has_a_generic_failure_without_a_traceback(self):
        args = ["panel_check", "--apk", "example.apk", "--tag", "v0.1.0-alpha.5", "--serial", "chosen"]
        with patch("sys.argv", args), patch("panel_check.report", side_effect=zlib.error("private detail")), \
                patch("sys.stderr") as output:
            self.assertEqual(2, panel_check.main())
            self.assertNotIn("private detail", str(output.write.call_args_list))
            self.assertNotIn("chosen", str(output.write.call_args_list))
