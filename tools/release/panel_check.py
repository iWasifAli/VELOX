"""Check a local signed preview against one explicitly selected panel without installing anything."""
import argparse
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import BadZipFile
import zlib

import native
import preview


def query(serial, *args):
    # Keep identifiers and vendor error messages out of the report.
    response = subprocess.run(["adb", "-s", serial, "shell", *args], stdout=subprocess.PIPE,
                              stderr=subprocess.DEVNULL, text=True, timeout=15)
    if response.returncode == 1 and args[0] == "grep":
        return ""  # No readable Features row. Keep NEON unconfirmed.
    response.check_returncode()
    return response.stdout.strip()


def compare(packaged, read):
    sdk = read("getprop", "ro.build.version.sdk")
    abis = read("getprop", "ro.product.cpu.abilist").lower().split(",")
    known = {*native.UNIVERSAL, "armeabi", "mips", "mips64", "riscv64"}
    if not re.fullmatch(r"[1-9][0-9]{0,2}", sdk) or not all(abi in known for abi in abis):
        return {"result": "check-panel"}
    selected = next((abi for abi in abis if abi in packaged), None)
    result = "api-abi-match"
    if int(sdk) < 29:
        result = "unsupported-api"
    elif not selected:
        result = "unsupported-abi"
    elif selected == "armeabi-v7a":
        features = read("grep", "-i", "^Features", "/proc/cpuinfo")
        rows = [re.fullmatch(r"features\s*:(.*)", row.strip().lower())
                for row in features.splitlines() if row.strip()]
        if not rows or any(not row or "neon" not in row[1].split() for row in rows):
            result = "check-neon"
    return {"api": int(sdk), "abis": abis, "selectedAbi": selected, "result": result}


def report(apk, tag, serial):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,127}", serial):
        raise ValueError("Invalid target")
    if apk.is_symlink() or not apk.is_file() or not 0 < apk.stat().st_size <= 256 << 20:
        raise ValueError("Invalid preview file")
    with tempfile.TemporaryDirectory() as tmp:
        local = Path(tmp) / "velox-preview.apk"
        shutil.copyfile(apk, local)
        # The primary release slot became universal after alpha.5.
        packaged = preview.verify(local, tag, "arm64-v8a")
        details = compare(packaged, lambda *args: query(serial, *args))
        return dict(details, tag=tag, apkSha256=preview.digest(local), packagedAbis=packaged)


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--apk", type=Path, required=True, help="local copy of the primary parked preview")
    parser.add_argument("--tag", required=True, help="exact preview tag, for example v0.1.0-alpha.5")
    parser.add_argument("--serial", required=True, help="authorized adb target, required even for one device")
    args = parser.parse_args()
    try:
        result = report(args.apk, args.tag, args.serial)
    except (ValueError, OSError, EOFError, RuntimeError, BadZipFile, zlib.error, subprocess.SubprocessError):
        print("Check failed. Verify the signed preview, release tag, SDK tools and authorized ADB target.",
              file=sys.stderr)
        return 2
    print(json.dumps(result, sort_keys=True))
    return 0 if result["result"] == "api-abi-match" else 1


if __name__ == "__main__":
    sys.exit(main())
