"""Check clean installs and in-place upgrades on separate disposable 2 GiB guests."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time
import traceback

import device
import smoke


def wait_for_exit(serial):
    adb = device.sdk_path() / "platform-tools/adb"
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        devices = subprocess.check_output([adb, "devices"], text=True, timeout=10)
        if not device.attached(devices, serial):
            return
        time.sleep(1)
    raise RuntimeError(f"Lab emulator {serial} is still attached")


def expected(folder, tag, prior=None):
    code = smoke.preview.preview_version(tag)[1]
    previous = prior["version_code"] if prior else None
    device.require(code > (previous or 1), "Expected a newer preview with a signed notice")
    # A companion installation stays on its own update path even after alpha.5.
    apk = prior["apk"] if prior else smoke.preview.APKS["arm64-v8a" if code > 5 else "x86_64"]
    return dict(tag=tag, version_code=code, apk=apk, apk_sha256=smoke.preview.digest(smoke.asset(folder, apk)),
                previous_code=previous, previous_apk_sha256=prior["apk_sha256"] if prior else None,
                foreground=smoke.COMPONENT, transfer_rejection_checked=prior is not None,
                data_retention_checked=prior is not None,
                driver_side_checked=prior is not None, profile_restart_checked=prior is not None)


def check(folder, tag, baseline, previous):
    clean = expected(folder, tag)
    start = expected(baseline, previous)
    upgrade = expected(folder, tag, start)
    profiles([(folder, clean)])
    profiles([(baseline, start), (folder, upgrade)])


def matches(result, expected):
    return (isinstance(result, dict) and result.keys() == expected.keys()
            and all(type(result[k]) is type(v) and result[k] == v for k, v in expected.items()))


def verify_result(result, guest, stage):
    frames = result.get("frames") if isinstance(result, dict) else None
    device.require(type(frames) is int and frames > 0 and matches(result, dict(guest, **stage, frames=frames)),
                   "Missing or mismatched lab evidence")


def runner_kvm():
    # Hosted runners can lose their initial ACL as the previous emulator shuts down.
    if os.environ.get("VELOX_KVM_RUNNER") != "github-hosted" or os.environ.get("GITHUB_ACTIONS") != "true":
        return
    node = "/dev/kvm"
    mode = os.R_OK | os.W_OK
    device.require(Path(node).is_char_device(), "Runner has no KVM device")
    if not os.access(node, mode):
        subprocess.run(["sudo", "-n", "setfacl", "-m", f"u:{os.getuid()}:rw", node], check=True, timeout=15)
        device.require(os.access(node, mode), "Runner cannot access KVM")


def profiles(steps):
    # Keep the profile if shutdown fails. Never remove a live guest's disk.
    os.environ["VELOX_AVD_HOME"] = tempfile.mkdtemp(prefix="velox-avd-")
    for api, port in (("29", "5580"), ("35", "5582")):
        options = ["--api", api, "--port", port]
        device.run(["create", *options])
        runner_kvm()
        guest = device.run(["start", "--timeout", "600", *options])
        try:
            device.require(isinstance(guest, dict), "Missing release guest")
            profile = device.guest_report(device.locations(int(api))[2], int(api), "emulator-" + port,
                                          "hardware", guest.get("memory_kib"), guest.get("gles"))
            device.require(matches(guest, profile), "Unexpected release guest")
            for folder, stage in steps:
                args = ["--folder", folder, "--tag", stage["tag"]]
                if stage["data_retention_checked"]:
                    args.extend(["--upgrade", "--check-retention"])
                result = smoke.run([*args, *options], baseline_sha256=stage["previous_apk_sha256"])
                verify_result(result, profile, stage)
                print(json.dumps(result, sort_keys=True), flush=True)
        finally:
            device.run(["stop", *options])
            wait_for_exit("emulator-" + port)


def annotation(error):
    # Only report reviewed labels and line numbers. Keep raw guest and command data private.
    modules = {__name__: "gate.py", device.__name__: "device.py", smoke.__name__: "smoke.py",
               smoke.retention.__name__: "retention.py"}
    context = []
    for frame, line in traceback.walk_tb(error.__traceback__):
        module = frame.f_globals.get("__name__")
        if frame.f_code is profiles.__code__:
            api = frame.f_locals.get("api")
            if api in ("29", "35"):
                kind = "clean" if len(frame.f_locals["steps"]) == 1 else "upgrade"
                context.append(f"API {api} {kind}")
        if module in modules:
            context.append(f"{modules[module]}:{line}")
    if type(error) is RuntimeError:
        for cause in ("a crash", "an unresponsive process"):
            for owner in ("VELOX preview", "other process", "unknown process"):
                if error.args == (f"Android reported {cause} ({owner}). Recheck on a clean guest",):
                    context.append(f"{cause} ({owner})")
    name = next((kind.__name__ for kind in (subprocess.CalledProcessError, subprocess.TimeoutExpired,
                RuntimeError, ValueError, OSError) if isinstance(error, kind)), "Exception")
    return " ".join([f"::error::Signed emulator test failed ({name})", *context])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--folder", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--baseline", required=True)
    parser.add_argument("--previous", required=True)
    args = parser.parse_args()
    try:
        check(args.folder, args.tag, args.baseline, args.previous)
    except Exception as error:
        if os.environ.get("GITHUB_ACTIONS") != "true":
            raise
        print(annotation(error), flush=True)
        raise SystemExit(1) from None
