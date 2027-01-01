"""Offline tests for the native library and page-size gate."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

import native


LOAD = "  LOAD 0x003000 0x007000 0x007000 0x003 0x006 R E 0x4000"
REPORT = ("  Class: ELF64\n  Data: 2's complement, little endian\n  Type: DYN (Shared object file)\n"
          "  Machine: AArch64\n" + LOAD)
MACHINES = {"arm64-v8a": "AArch64", "armeabi-v7a": "ARM",
            "x86": "Intel 80386", "x86_64": "Advanced Micro Devices X86-64"}
LIBRARIES = ("libandroidx.graphics.path.so", "libdatastore_shared_counter.so", "libjnidispatch.so",
             "libvosk.so", "libfilament-jni.so", "libmaplibre.so", "libvalhalla-wrapper.so", "libgltfio-jni.so")


def report_for(abi):
    elf = "ELF32" if abi in ("armeabi-v7a", "x86") else "ELF64"
    flags = "  Flags: 0x5000200, Version5 EABI, soft-float ABI\n" if abi == "armeabi-v7a" else ""
    return REPORT.replace("AArch64", MACHINES[abi]).replace("ELF64", elf).replace(LOAD, flags + LOAD)


class NativeTests(unittest.TestCase):
    def test_armv7_rejects_hard_float_even_when_the_directory_and_machine_match(self):
        abi = "armeabi-v7a"
        arm = report_for(abi)
        for flags in ["0x5000400", "0x5000600", "missing"]:
            with self.subTest(flags=flags), self.assertRaisesRegex(ValueError, "ARM"):
                native.check_report(arm.replace("0x5000200", flags), abi)
        with self.assertRaisesRegex(ValueError, "ARM"):
            native.check_report(arm + "\n  Flags: 0x5000200", abi)
        native.check_report(arm.replace("0x5000200", "0x5000000"), abi)

    def test_all_segments_must_support_large_pages(self):
        native.check_report(REPORT.replace("AArch64", "Advanced Micro Devices X86-64"), "x86_64")
        with self.assertRaises(ValueError):
            native.check_report(REPORT, "x86_64")
        native.check_report(REPORT + "\n" + LOAD.replace("0x4000", "0x10000").replace("0x007000", "0x013000"))
        for bad in ("", REPORT.split("LOAD")[0], REPORT.replace("AArch64", "ARM"),
                    REPORT.replace("ELF64", "ELF32"), REPORT.replace("DYN", "EXEC"),
                    REPORT.replace("little", "big"),
                    REPORT + "\n" + LOAD.replace("0x4000", "0x1000"),
                    REPORT.replace("0x003000", "0x000000"), REPORT + "\n  [20] .debug_info PROGBITS"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                native.check_report(bad)

    def test_only_32_bit_targets_accept_4k_pages(self):
        for abi in MACHINES:
            report = report_for(abi).replace("0x4000", "0x1000")
            with self.subTest(abi=abi):
                if abi in ("armeabi-v7a", "x86"):
                    native.check_report(report, abi)
                    with self.assertRaises(ValueError):
                        native.check_report(report.replace("0x1000", "0x800"), abi)
                else:
                    with self.assertRaises(ValueError):
                        native.check_report(report, abi)

    def test_all_libraries_required_per_abi_and_checked_against_their_own_machine(self):
        with TemporaryDirectory() as root:
            apk = Path(root) / "example.apk"

            def build(abis=MACHINES, missing="", stored="", wrong=""):
                with ZipFile(apk, "w") as archive:
                    archive.writestr("classes.dex", b"")
                    for abi in abis:
                        for name in LIBRARIES:
                            path = f"lib/{abi}/{name}"
                            if path != missing:
                                archive.writestr(path, report_for("armeabi-v7a" if path == wrong else abi),
                                                 ZIP_STORED if stored in (path, "all") else ZIP_DEFLATED)

            def readelf(args, **kwargs):
                return args[-1].read_text()

            with patch.object(native.subprocess, "check_output", side_effect=readelf) as report:
                build()
                native.inspect(apk)
                self.assertEqual(32, report.call_count)
                with ZipFile(apk, "a") as archive:
                    archive.writestr("lib/x86/libextra.so", report_for("x86"), ZIP_DEFLATED)
                with self.assertRaisesRegex(ValueError, "libextra.so"):
                    native.inspect(apk)
                for abi in MACHINES:
                    for name in LIBRARIES:
                        path = f"lib/{abi}/{name}"
                        build(missing=path)
                        with self.assertRaisesRegex(ValueError, path):
                            native.inspect(apk)
                build(wrong="lib/x86/libvosk.so")
                with self.assertRaisesRegex(ValueError, "lib/x86/libvosk.so"):
                    native.inspect(apk)
                build(stored="lib/x86_64/libfilament-jni.so")
                with self.assertRaisesRegex(ValueError, "compressed"):
                    native.inspect(apk)
                for abi in ("arm64-v8a", "x86_64"):
                    build((abi,), stored="all")
                    native.inspect(apk, (abi,))
                    with self.assertRaises(ValueError):
                        native.inspect(apk)
                build(("arm64-v8a", "x86_64"), stored="all")
                with self.assertRaises(ValueError):
                    native.inspect(apk, ("x86_64",))
