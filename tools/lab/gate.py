"""Check clean installs and in-place upgrades on separate disposable 2 GiB guests."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time

import device
import smoke


def wait_for_exit(serial):
    adb = Path(os.environ["ANDROID_HOME"]) / "platform-tools/adb"
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        devices = subprocess.check_output([adb, "devices"], text=True, timeout=10)
        if not any(line.split()[:1] == [serial] for line in devices.splitlines()):
            return
        time.sleep(1)
    raise RuntimeError(f"Lab emulator {serial} is still attached")


def check(folder, tag, baseline, previous):
    candidate = ["--folder", folder, "--tag", tag]
    profiles([candidate])
    profiles([["--folder", baseline, "--tag", previous], candidate + ["--upgrade", "--check-retention"]])


def profiles(steps):
    # Keep the profile if shutdown fails. Never remove a live guest's disk.
    os.environ["VELOX_AVD_HOME"] = tempfile.mkdtemp(prefix="velox-avd-")
    for api, port in (("29", "5580"), ("35", "5582")):
        options = ["--api", api, "--port", port]
        device.run(["create", *options])
        guest = device.run(["start", "--timeout", "600", *options])
        try:
            for step in steps:
                result = smoke.run([*step, *options])
                print(json.dumps(result, sort_keys=True), flush=True)
        finally:
            device.run(["stop", *options])
            wait_for_exit(guest["serial"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--folder", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--baseline", required=True)
    parser.add_argument("--previous", required=True)
    args = parser.parse_args()
    check(args.folder, args.tag, args.baseline, args.previous)
