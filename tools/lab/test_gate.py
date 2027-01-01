import os
import unittest
from unittest.mock import patch

import gate


class PreviewGateTests(unittest.TestCase):
    def setUp(self):
        self.calls = []

        def command(args):
            self.calls.append(args)
            return {"serial": "emulator-" + args[args.index("--port") + 1]}

        self.enterContext(patch.dict(os.environ, ANDROID_HOME="/sdk", VELOX_AVD_HOME="/existing"))
        self.roots = []
        self.enterContext(patch.object(gate.tempfile, "mkdtemp", side_effect=["/clean", "/upgrade"]))
        self.enterContext(patch.object(gate.device, "run", side_effect=command))
        self.smoke = self.enterContext(patch.object(gate.smoke, "run", return_value={}))
        self.adb = self.enterContext(patch.object(gate.subprocess, "check_output", return_value=""))
        self.enterContext(patch("builtins.print"))

    def check(self):
        gate.check("signed", "v0.1.0-alpha.6", "baseline", "v0.1.0-alpha.5")

    def test_both_profiles_must_pass_clean_and_upgrade_with_the_same_signed_candidate(self):
        self.adb.side_effect = ["emulator-5580\toffline", "emulator-5554\tdevice", "", "", ""]
        self.smoke.side_effect = lambda _: self.roots.append(os.environ["VELOX_AVD_HOME"])
        with patch.object(gate.time, "sleep"):
            self.check()
        self.assertEqual(self.roots, ["/clean"] * 2 + ["/upgrade"] * 4)
        self.assertEqual(5, self.adb.call_count)
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"] * 4)
        candidate = ["--folder", "signed", "--tag", "v0.1.0-alpha.6"]
        baseline = ["--folder", "baseline", "--tag", "v0.1.0-alpha.5"]
        profiles = [["--api", "29", "--port", "5580"], ["--api", "35", "--port", "5582"]]
        expected = [candidate + options for options in profiles]
        for options in profiles:
            expected.extend([baseline + options, candidate + ["--upgrade", "--check-retention"] + options])
        self.assertEqual([call.args[0] for call in self.smoke.call_args_list], expected)

    def test_upgrade_failure_stops_owned_guest_and_blocks_publication(self):
        self.smoke.side_effect = [{}, {}, {}, RuntimeError("upgrade refused")]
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
