"""Offline tests for the native library and page-size gate."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import native


LOAD = "  LOAD 0x003000 0x007000 0x007000 0x003 0x006 R E 0x4000"
REPORT = "  Machine: AArch64\n" + LOAD


class NativeTests(unittest.TestCase):
    def test_all_segments_must_support_large_pages(self):
        native.check_report(REPORT.replace("AArch64", "Advanced Micro Devices X86-64"), "x86_64")
        with self.assertRaises(ValueError):
            native.check_report(REPORT, "x86_64")
        native.check_report(REPORT + "\n" + LOAD.replace("0x4000", "0x10000").replace("0x007000", "0x013000"))
        for bad in ("", "Machine: AArch64", REPORT.replace("AArch64", "ARM"),
                    REPORT + "\n" + LOAD.replace("0x4000", "0x1000"),
                    REPORT.replace("0x003000", "0x000000"), REPORT + "\n  [20] .debug_info PROGBITS"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                native.check_report(bad)

    def test_check_all_packaged_libraries_and_require_router_and_model_loader(self):
        with TemporaryDirectory() as root:
            apk = Path(root) / "example.apk"
            with ZipFile(apk, "w") as archive:
                archive.writestr("classes.dex", b"")
                for name in ("libandroidx.graphics.path.so", "libdatastore_shared_counter.so",
                             "libjnidispatch.so", "libvosk.so"):
                    archive.writestr("lib/arm64-v8a/" + name, b"data")
                archive.writestr("lib/arm64-v8a/libfilament-jni.so", b"scene")
                archive.writestr("lib/arm64-v8a/libmaplibre.so", b"map")
            with patch.object(native.subprocess, "check_output", return_value=REPORT) as report:
                with self.assertRaisesRegex(ValueError, "Missing"):
                    native.inspect(apk)
                with ZipFile(apk, "a") as archive:
                    archive.writestr("lib/arm64-v8a/libvalhalla-wrapper.so", b"router")
                with self.assertRaisesRegex(ValueError, "libgltfio-jni"):
                    native.inspect(apk)
                with ZipFile(apk, "a") as archive:
                    archive.writestr("lib/arm64-v8a/libgltfio-jni.so", b"model")
                report.reset_mock()
                native.inspect(apk)
                self.assertEqual(8, report.call_count)
