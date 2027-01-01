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
        self.enterContext(patch.object(gate.tempfile, "mkdtemp", return_value="/isolated"))
        self.enterContext(patch.object(gate.device, "run", side_effect=command))
        self.smoke = self.enterContext(patch.object(gate.smoke, "run", return_value={}))
        self.adb = self.enterContext(patch.object(gate.subprocess, "check_output", return_value=""))
        self.enterContext(patch("builtins.print"))

    def test_both_profiles_must_pass_with_the_same_signed_candidate(self):
        self.adb.side_effect = ["emulator-5580\toffline", "emulator-5554\tdevice", ""]
        with patch.object(gate.time, "sleep"):
            gate.check("signed", "v0.1.0-alpha.6")
        self.assertEqual("/isolated", os.environ["VELOX_AVD_HOME"])
        self.assertEqual(3, self.adb.call_count)
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"] * 2)
        self.assertEqual([call.args[0] for call in self.smoke.call_args_list], [
            ["--folder", "signed", "--tag", "v0.1.0-alpha.6", "--api", api, "--port", port]
            for api, port in (("29", "5580"), ("35", "5582"))
        ])

    def test_smoke_failure_stops_owned_guest_and_blocks_the_next_profile(self):
        self.smoke.side_effect = RuntimeError("install refused")
        with self.assertRaisesRegex(RuntimeError, "install refused"):
            gate.check("signed", "v0.1.0-alpha.6")
        self.assertEqual([args[0] for args in self.calls], ["create", "start", "stop"])
        self.adb.assert_called_once()

    def test_stuck_guest_blocks_publication(self):
        with patch.object(gate.time, "monotonic", side_effect=[0, 61]):
            with self.assertRaisesRegex(RuntimeError, "still attached"):
                gate.check("signed", "v0.1.0-alpha.6")
        self.smoke.assert_called_once()
