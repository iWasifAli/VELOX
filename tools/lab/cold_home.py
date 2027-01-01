"""Measure ten cold launches of the same signed preview on fresh accelerated API 35 guests."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from zipfile import BadZipFile

import device
from device import require
import gate
import smoke


def validate(row, stage, port, previous):
    require(isinstance(row, dict), "Missing cold launch")
    launch = row.get("launch_id")
    require(isinstance(launch, str) and re.fullmatch("[0-9a-f]{64}", launch)
            and all(old["launch_id"] != launch for old in previous), "Missing or duplicate launch ID")
    frame, home = row.get("first_frame_ms"), row.get("home_ms")
    require(type(frame) is int and type(home) is int and 0 < frame <= home, "Invalid cold Home times")
    # Pin the first guest's measured memory and graphics version as well as
    # checking the exact lab configuration and verified APK for every sample.
    reference = previous[0] if previous else row
    guest = device.guest_report(device.locations(35)[2], 35, f"emulator-{port}", "hardware",
                                reference.get("memory_kib"), reference.get("gles"))
    gate.verify_result(row, guest, dict(stage, launch_id=launch, first_frame_ms=frame, home_ms=home,
                                        meets_2s_target=home <= 2000, within_4s_limit=home <= 4000,
                                        home_interaction_checked=True))


def run(argv):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--folder", type=Path, required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--port", type=int, default=5580, choices=range(5554, 5585, 2))
    parser.add_argument("--output", type=Path, required=True, help="new directory for reports and private AVDs")
    args = parser.parse_args(argv)
    stage = gate.expected(args.folder, args.tag)
    args.output.mkdir(mode=0o700)
    samples = []
    original = os.environ.get("VELOX_AVD_HOME")
    try:
        with (args.output / "samples.jsonl").open("x") as log:
            for attempt in range(1, 11):
                record = dict(attempt=attempt, failed="measurement")
                try:
                    home = args.output / f"guest-{attempt:02d}"
                    home.mkdir(mode=0o700)
                    os.environ["VELOX_AVD_HOME"] = str(home.resolve())
                    with smoke.trial(["--folder", str(args.folder), "--tag", args.tag, "--api", "35",
                                      "--port", str(args.port), "--measure-cold-home"]) as row:
                        record["failed"] = "validation"
                        validate(row, stage, args.port, samples)
                        record.update(sample=row, failed="shutdown")
                    gate.wait_for_exit(row["serial"])
                    del record["failed"]
                    samples.append(row)
                finally:
                    # Preserve earlier misses and the failed attempt. Never save raw ADB output.
                    print(json.dumps(record, sort_keys=True), file=log, flush=True)
    finally:
        if original is None:
            os.environ.pop("VELOX_AVD_HOME", None)
        else:
            os.environ["VELOX_AVD_HOME"] = original

    summary = dict(evidence="emulator", api=35, acceleration="hardware", tag=args.tag,
                   launch="explicit_activity", timing="fully_drawn", input_latency_measured=False,
                   apk_sha256=stage["apk_sha256"], samples=len(samples),
                   worst_first_frame_ms=max(row["first_frame_ms"] for row in samples),
                   worst_home_ms=max(row["home_ms"] for row in samples),
                   over_2s=[i for i, row in enumerate(samples, 1) if not row["meets_2s_target"]],
                   over_4s=[i for i, row in enumerate(samples, 1) if not row["within_4s_limit"]])
    with (args.output / "summary.json").open("x") as output:
        print(json.dumps(summary, indent=2, sort_keys=True), file=output)
    return summary


if __name__ == "__main__":
    try:
        print(json.dumps(run(sys.argv[1:]), sort_keys=True))
    except (OSError, RuntimeError, ValueError, KeyError, TypeError, BadZipFile, subprocess.SubprocessError) as error:
        sys.exit(f"Cold Home series failed: {error}")
