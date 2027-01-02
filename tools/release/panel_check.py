"""Check a local signed preview against one explicitly selected panel without installing anything."""
import argparse
import json
from functools import partial
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile
from zipfile import BadZipFile
import zlib

import native
import preview


def query(serial, *args):
    # Keep identifiers and vendor error messages out of the report.
    timeout = 90 if args[0] == "sha256sum" else 15
    response = subprocess.run(["adb", "-s", serial, "shell", *args], stdout=subprocess.PIPE,
                              stderr=subprocess.DEVNULL, text=True, timeout=timeout)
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


def compare_download(size, digest, read):
    # Fixed arguments only. Never enumerate downloads or return panel file metadata.
    path = "/sdcard/Download/velox-preview.apk"
    info = ("stat", "-c", "%f:%s:%i:%Y", path)
    try:
        before = read(*info)
        fields = re.fullmatch(r"0{0,4}([0-9a-fA-F]{4}):([0-9]{1,19}):[0-9]{1,20}:[0-9]{1,12}", before)
        if not fields or not stat.S_ISREG(int(fields[1], 16)):
            return "unconfirmed"
        if int(fields[2]) != size:
            return "wrong-size"
        checksum = read("sha256sum", path)
        if read(*info) != before:
            return "changed"
    except (OSError, subprocess.SubprocessError, UnicodeError):
        return "unconfirmed"
    match = re.fullmatch(r"([0-9a-f]{64})[ \t]+" + re.escape(path), checksum)
    if not match:
        return "unconfirmed"
    return "match" if match[1] == digest else "checksum-mismatch"


def report(apk, tag, serial, *, check_download=False):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,127}", serial):
        raise ValueError("Invalid target")
    if apk.is_symlink() or not apk.is_file() or not 0 < apk.stat().st_size <= 256 << 20:
        raise ValueError("Invalid preview file")
    with tempfile.TemporaryDirectory() as tmp:
        local = Path(tmp) / "velox-preview.apk"
        shutil.copyfile(apk, local)
        # The primary release slot became universal after alpha.5.
        packaged = preview.verify(local, tag, "arm64-v8a")
        read = partial(query, serial)
        details = compare(packaged, read)
        digest = preview.digest(local)
        if check_download:
            details["download"] = compare_download(local.stat().st_size, digest, read)
        return dict(details, tag=tag, apkSha256=digest, packagedAbis=packaged)


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--apk", type=Path, required=True, help="local copy of the primary parked preview")
    parser.add_argument("--tag", required=True, help="exact preview tag, for example v0.1.0-alpha.5")
    parser.add_argument("--serial", required=True, help="authorized adb target, required even for one device")
    parser.add_argument("--check-download", action="store_true",
                        help="also compare the panel's /sdcard/Download/velox-preview.apk by size and SHA-256")
    args = parser.parse_args()
    try:
        result = report(args.apk, args.tag, args.serial, check_download=args.check_download)
    except (ValueError, OSError, EOFError, RuntimeError, BadZipFile, zlib.error, subprocess.SubprocessError):
        print("Check failed. Verify the signed preview, release tag, SDK tools and authorized ADB target.",
              file=sys.stderr)
        return 2
    print(json.dumps(result, sort_keys=True))
    matched = not args.check_download or result.get("download") == "match"
    return 0 if result["result"] == "api-abi-match" and matched else 1


if __name__ == "__main__":
    sys.exit(main())
