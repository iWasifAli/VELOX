"""Check the packaged shared objects before the artifact enters the signing job."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile


def check_report(report, abi="arm64-v8a"):
    machine = {"arm64-v8a": "AArch64", "x86_64": "Advanced Micro Devices X86-64"}[abi]
    if not re.search(rf"^\s*Machine:\s+{machine}\s*$", report, re.MULTILINE):
        raise ValueError(f"Expected a {abi} shared library")
    if ".debug_info" in report or ".zdebug_info" in report:
        raise ValueError("Debug information remains in the APK. Check the Android NDK installation.")
    loads = [line.split() for line in report.splitlines() if line.strip().startswith("LOAD ")]
    if not loads:
        raise ValueError("Missing ELF load segments")
    for fields in loads:
        offset, address, alignment = (int(fields[i], 16) for i in (1, 2, -1))
        if alignment < 16384 or alignment & (alignment - 1) or (address - offset) % alignment:
            raise ValueError("Incompatible ELF segment for 16 KiB memory pages")


def inspect(apk, abi="arm64-v8a"):
    prefix = f"lib/{abi}/"
    required = {prefix + name for name in ("libfilament-jni.so", "libgltfio-jni.so",
                                            "libmaplibre.so", "libvalhalla-wrapper.so")}
    required.update(prefix + name for name in ("libandroidx.graphics.path.so", "libdatastore_shared_counter.so",
                                                    "libjnidispatch.so", "libvosk.so"))
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory() as temp:
        files = [entry for entry in archive.infolist() if entry.filename.startswith(prefix)
                 and entry.filename.endswith(".so")]
        if len({f.filename for f in files}) != len(files) or sum(f.file_size for f in files) > 512 << 20:
            raise ValueError("Duplicate or oversized native libraries")
        missing = required.difference(entry.filename for entry in files)
        if missing:
            raise ValueError("Missing native dependencies: " + ", ".join(sorted(missing)))
        library = Path(temp) / "check.so"
        for entry in files:
            with archive.open(entry) as source, library.open("wb") as dest:
                shutil.copyfileobj(source, dest)
            report = subprocess.check_output(["readelf", "-WhlS", library], text=True,
                                             env={**os.environ, "LC_ALL": "C"})
            try:
                check_report(report, abi)
            except ValueError as error:
                raise ValueError(f"{entry.filename}: {error}") from error


if __name__ == "__main__":
    inspect(Path(sys.argv[1]))
    print("Checked packaged ARM64 libraries, debug information and ELF page alignment.")
