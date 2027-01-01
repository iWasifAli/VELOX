"""No connected Android device or private signer is needed for these cases."""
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

    def test_invalid_or_unsigned_primary_stops_before_any_device_query(self):
        with tempfile.TemporaryDirectory() as tmp, patch("panel_check.query") as adb:
            apk = Path(tmp) / "local.apk"
            apk.write_bytes(b"corrupt")
            with patch("preview.verify", side_effect=ValueError("unexpected signer")):
                with self.assertRaises(ValueError):
                    panel_check.report(apk, "v0.1.0-alpha.5", "chosen")
            adb.assert_not_called()

    def test_failed_property_read_is_a_tool_error_but_a_missing_feature_line_is_inconclusive(self):
        with patch("panel_check.subprocess.run") as command:
            command.return_value = subprocess.CompletedProcess([], 1, "")
            with self.assertRaises(subprocess.CalledProcessError):
                panel_check.query("chosen", "getprop", "ro.build.version.sdk")
            self.assertEqual("", panel_check.query("chosen", "grep", "-i", "^Features", "/proc/cpuinfo"))
            command.return_value = subprocess.CompletedProcess([], 0, "")
            self.assertEqual("", panel_check.query("chosen", "getprop", "ro.build.version.sdk"))

    def test_corrupt_compressed_payload_has_a_generic_failure_without_a_traceback(self):
        args = ["panel_check", "--apk", "example.apk", "--tag", "v0.1.0-alpha.5", "--serial", "chosen"]
        with patch("sys.argv", args), patch("panel_check.report", side_effect=zlib.error("private detail")), \
                patch("sys.stderr") as output:
            self.assertEqual(2, panel_check.main())
            self.assertNotIn("private detail", str(output.write.call_args_list))
            self.assertNotIn("chosen", str(output.write.call_args_list))
