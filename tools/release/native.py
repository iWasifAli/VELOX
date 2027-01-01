"""Check the packaged shared objects before the artifact enters the signing job."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile


TARGETS = {
    "arm64-v8a": ("AArch64", 64),
    "armeabi-v7a": ("ARM", 32),
    "x86": ("Intel 80386", 32),
    "x86_64": ("Advanced Micro Devices X86-64", 64),
}
UNIVERSAL = tuple(TARGETS)
REQUIRED = ("libfilament-jni.so", "libgltfio-jni.so", "libmaplibre.so", "libvalhalla-wrapper.so",
            "libandroidx.graphics.path.so", "libdatastore_shared_counter.so", "libjnidispatch.so", "libvosk.so")


def check_abis(badging, abis=UNIVERSAL):
    lines = re.findall(r"^native-code:(.*)$", badging, re.MULTILINE)
    if len(lines) != 1 or sorted(lines[0].split()) != sorted(f"'{abi}'" for abi in abis):
        raise ValueError("Expected APK ABIs: " + ", ".join(abis))


def check_extraction(tree):
    # Android extracts compressed JNI libraries by default when the attribute is absent.
    apps = re.findall(r"^\s*E: application\s", tree, re.MULTILINE)
    values = re.findall(r"^\s*A: \S+:extractNativeLibs(.*)$", tree, re.MULTILINE)
    if len(apps) != 1 or (values and values != ["(0x010104ea)=(type 0x12)0xffffffff"]):
        raise ValueError("Universal APK requires android:extractNativeLibs enabled")


def check_report(report, abi="arm64-v8a"):
    machine, bits = TARGETS[abi]
    page_size = 16384 if bits == 64 else 4096
    if not (re.search(rf"^\s*Machine:\s+{machine}\s*$", report, re.M)
            and re.search(rf"^\s*Class:\s+ELF{bits}\s*$", report, re.M)
            and re.search(r"^\s*Data:\s+2's complement, little endian\s*$", report, re.M)
            and re.search(r"^\s*Type:\s+DYN\b", report, re.M)):
        raise ValueError(f"Expected a {abi} shared library")
    if abi == "armeabi-v7a":
        # Android uses the base AAPCS calling convention, including on CPUs with VFP.
        flags = re.findall(r"^\s*Flags:\s*(0x[0-9a-fA-F]{1,8})(?:,.*)?$", report, re.M)
        if len(flags) != 1 or int(flags[0], 16) & 0x400:  # EF_ARM_ABI_FLOAT_HARD
            raise ValueError("Missing or incompatible ARM floating-point ABI flags")
    if ".debug_info" in report or ".zdebug_info" in report:
        raise ValueError("Debug information remains in the APK. Check the Android NDK installation.")
    loads = [line.split() for line in report.splitlines() if line.strip().startswith("LOAD ")]
    if not loads:
        raise ValueError("Missing ELF load segments")
    for fields in loads:
        offset, address, alignment = (int(fields[i], 16) for i in (1, 2, -1))
        if alignment < page_size or alignment & (alignment - 1) or (address - offset) % alignment:
            raise ValueError(f"Incompatible ELF segment for {page_size // 1024} KiB memory pages")


def inspect(apk, abis=UNIVERSAL):
    required = {f"lib/{abi}/{name}": abi for abi in abis for name in REQUIRED}
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory() as temp:
        files = [entry for entry in archive.infolist() if entry.filename.startswith("lib/")]
        names = {entry.filename for entry in files}
        if len(names) != len(files) or sum(f.file_size for f in files) > 512 << 20:
            raise ValueError("Duplicate or oversized native libraries")
        differences = names ^ required.keys()
        if differences:
            raise ValueError("Missing or unexpected native dependencies: " + ", ".join(sorted(differences)))
        library = Path(temp) / "check.so"
        for entry in files:
            if abis == UNIVERSAL and entry.compress_type != ZIP_DEFLATED:
                raise ValueError(f"Universal APK requires compressed JNI libraries: {entry.filename}")
            with archive.open(entry) as source, library.open("wb") as dest:
                shutil.copyfileobj(source, dest)
            report = subprocess.check_output(["readelf", "-WhlS", library], text=True,
                                             env={**os.environ, "LC_ALL": "C"})
            try:
                check_report(report, required[entry.filename])
            except ValueError as error:
                raise ValueError(f"{entry.filename}: {error}") from error


if __name__ == "__main__":
    inspect(Path(sys.argv[1]))
    print("Checked native compression, debug information and ELF page alignment for all four ABIs.")
