"""Exercise the ten-launch protocol without starting a device."""

from contextlib import nullcontext
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import cold_home
import device
import gate
import smoke


class ColdHomeTests(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.output = root / "series"
        self.preview = root / "signed"
        self.preview.mkdir()
        for name in smoke.preview.APKS.values():
            (self.preview / name).write_text(name)
        self.tag = "v0.1.0-alpha.6"
        self.stage = gate.expected(self.preview, self.tag)
        self.args = ["--folder", str(self.preview), "--tag", self.tag,
                     "--output", str(self.output), "--port", "5582"]
        self.enterContext(patch.dict(os.environ, ANDROID_HOME="/sdk", VELOX_AVD_HOME="/existing"))
        self.events = []
        self.rows = [self.sample(i, ms) for i, ms in enumerate(
            [2000, 2001, 4000, 4001, 900, 900, 1270, 2000, 2000, 1999], 1)]

        def measure(args):
            home = Path(os.environ["VELOX_AVD_HOME"])
            self.assertTrue(home.is_dir() and not any(home.iterdir()))
            self.assertEqual(home.parent, self.output)
            self.assertEqual(args, ["--folder", str(self.preview), "--tag", self.tag, "--api", "35",
                                    "--port", "5582", "--measure-cold-home"])
            self.events.append(home)
            row = self.rows.pop(0)
            if isinstance(row, BaseException):
                raise row
            return nullcontext(row)

        self.measure = self.enterContext(patch.object(smoke, "trial", side_effect=measure))
        self.exit = self.enterContext(patch.object(gate, "wait_for_exit", side_effect=self.events.append))

    def sample(self, i, ms):
        profile = device.guest_report("velox-35-default-x86_64", 35, "emulator-5582",
                                      "hardware", 1_950_000, 196608)
        return dict(profile, **self.stage, frames=4, launch_id=f"{i:064x}",
                    first_frame_ms=800, home_ms=ms, home_interaction_checked=True,
                    meets_2s_target=ms <= 2000, within_4s_limit=ms <= 4000)

    def records(self):
        return [json.loads(line) for line in (self.output / "samples.jsonl").read_text().splitlines()]

    def test_ten_fresh_launches_keep_ties_and_every_target_and_ceiling_miss(self):
        expected = self.rows.copy()
        result = cold_home.run(self.args)
        self.assertEqual(10, len(set(self.events[::2])))
        self.assertEqual(["emulator-5582"] * 10, self.events[1::2])
        self.assertEqual("/existing", os.environ["VELOX_AVD_HOME"])
        self.assertEqual(result["samples"], 10)
        self.assertEqual(result["timing"], "fully_drawn")
        self.assertEqual(result["launch"], "explicit_activity")
        self.assertIs(result["input_latency_measured"], False)
        self.assertEqual(result["over_2s"], [2, 3, 4])
        self.assertEqual(result["over_4s"], [4])
        self.assertEqual(result["worst_home_ms"], 4001)
        self.assertEqual(result["worst_first_frame_ms"], 800)
        self.assertEqual(self.stage["apk_sha256"], result["apk_sha256"])
        self.assertEqual(result, json.loads((self.output / "summary.json").read_text()))
        self.assertEqual(expected, [row["sample"] for row in self.records()])

    def test_duplicate_launch_fails_even_when_times_differ(self):
        self.rows[4]["launch_id"] = self.rows[0]["launch_id"]
        with self.assertRaisesRegex(RuntimeError, "launch"):
            cold_home.run(self.args)
        self.assertEqual(self.measure.call_count, 5)
        self.assertEqual(self.records()[-1]["attempt"], 5)
        self.assertFalse((self.output / "summary.json").exists())

    def test_rejects_mixed_previews_wrong_profiles_and_fabricated_times(self):
        for change in [dict(apk_sha256="0" * 64), dict(tag="v0.1.0-alpha.7"), dict(api=29),
                       dict(acceleration="software"), dict(memory_kib=1_960_000), dict(gles=196609),
                       dict(launch_id=None), dict(previous_code=4), dict(frames=0),
                       dict(first_frame_ms=True), dict(first_frame_ms=0), dict(first_frame_ms=2100),
                       dict(home_ms=900.0), dict(home_ms=None), dict(meets_2s_target=False),
                       dict(within_4s_limit=False), dict(home_interaction_checked=1), dict(unexpected="data")]:
            with self.subTest(change=change), self.assertRaises(RuntimeError):
                cold_home.validate(dict(self.sample(2, 2000), **change), self.stage, 5582, [self.sample(1, 900)])

    def test_missing_launch_cannot_be_counted(self):
        self.rows[-1] = None
        with self.assertRaises(RuntimeError):
            cold_home.run(self.args)
        self.assertEqual(len(self.records()), 10)
        self.assertNotIn("sample", self.records()[-1])
        self.assertFalse((self.output / "summary.json").exists())

    def test_timeout_keeps_prior_outlier_and_failed_attempt_without_dumping_adb(self):
        self.rows[4] = subprocess.TimeoutExpired("private command", 90)
        with self.assertRaises(subprocess.TimeoutExpired):
            cold_home.run(self.args)
        self.assertEqual("/existing", os.environ["VELOX_AVD_HOME"])
        rows = self.records()
        self.assertEqual(len(rows), 5)
        self.assertEqual(rows[3]["sample"]["home_ms"], 4001)
        self.assertEqual(rows[4]["failed"], "measurement")
        self.assertNotIn("private", str(rows))
        self.assertFalse((self.output / "summary.json").exists())

    def test_stuck_emulator_blocks_reuse_and_preserves_the_measurement(self):
        self.exit.side_effect = RuntimeError("still attached")
        with self.assertRaisesRegex(RuntimeError, "attached"):
            cold_home.run(self.args)
        self.assertEqual(self.measure.call_count, 1)
        self.assertEqual(self.records()[0]["failed"], "shutdown")
        self.assertEqual(self.records()[0]["sample"]["home_ms"], 2000)
        self.assertFalse((self.output / "summary.json").exists())

    def test_existing_evidence_cannot_be_overwritten(self):
        self.output.mkdir()
        existing = self.output / "samples.jsonl"
        existing.write_text("earlier")
        with self.assertRaises(FileExistsError):
            cold_home.run(self.args)
        self.assertEqual(existing.read_text(), "earlier")
        self.measure.assert_not_called()
