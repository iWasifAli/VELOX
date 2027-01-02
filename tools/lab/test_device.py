"""Run the lab CLI against a simulated local SDK and guest. No devices required."""

import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import device


class DeviceTests(unittest.TestCase):
    def setUp(self):
        root = TemporaryDirectory()
        self.addCleanup(root.cleanup)
        sdk = Path(root.name)
        self.home = sdk / "lab"
        self.enterContext(patch.dict(os.environ, ANDROID_HOME=str(sdk),
                                     VELOX_AVD_HOME=str(self.home), clear=True))
        for tool in ("emulator/emulator", "platform-tools/adb"):
            binary = sdk / tool
            binary.parent.mkdir()
            binary.touch(mode=0o700)
        for api in (29, 35):
            image = sdk / f"system-images/android-{api}/default/x86_64/system.img"
            image.parent.mkdir(parents=True)
            image.touch()
            image.with_name("source.properties").write_text(
                f"AndroidVersion.ApiLevel={api}\nSystemImage.Abi=x86_64\nSystemImage.TagId=default\n")
        self.name = "velox-29-default-x86_64"
        self.guest = {
            "emu avd name": self.name + "\nOK",
            "shell getprop sys.boot_completed": "1",
            "shell getprop ro.kernel.qemu": "1",
            "shell getprop ro.build.version.sdk": "29",
            "shell getprop ro.product.cpu.abi": "x86_64",
            "shell getprop ro.opengles.version": "196609",
            "shell cat /sys/devices/system/cpu/present": "0-1",
            "shell cat /proc/meminfo": "MemTotal:  1990000 kB\nMemFree:  3217 kB",
            "shell wm size": "Physical size: 1024x600",
            "shell wm density": "Physical density: 160",
            "shell pm has-feature android.hardware.location.gps": "true",
            "shell pm list packages -u com.android.vending": "",
            "emu kill": "OK",
        }
        self.commands = []
        self.timeouts = []
        self.stalls = []
        self.enterContext(patch.object(subprocess, "run", side_effect=self.command))
        self.launch = self.enterContext(patch.object(subprocess, "Popen"))
        self.launch.return_value.poll.return_value = None

    def command(self, args, **kwargs):
        self.assertGreater(kwargs["timeout"], 0)
        self.assertLessEqual(kwargs["timeout"], 45)
        if args[1:] == ["-accel-check"]:
            return subprocess.CompletedProcess(args, 0)
        if args[1:] == ["devices"]:
            return subprocess.CompletedProcess(args, 0, "List of devices attached\nother\tdevice\n")
        self.assertEqual(args[1:3], ["-s", "emulator-5580"])
        self.timeouts.append(kwargs["timeout"])
        command = " ".join(args[3:])
        self.commands.append(command)
        if self.stalls and self.stalls[0] == command:
            self.stalls.pop(0)
            raise subprocess.TimeoutExpired(args, kwargs["timeout"])
        if command == "emu avd id" and command not in self.guest:
            launch = self.launch.call_args.args[0]
            value = launch[launch.index("-id") + 1] + "\nOK"
        else:
            value = self.guest[command]
        return subprocess.CompletedProcess(args, 0, value + "\n")

    def test_create_reuses_only_an_intact_isolated_profile(self):
        self.home.mkdir()
        other = self.home / "other.ini"
        other.write_text("untouched")
        with self.assertRaises(RuntimeError):
            device.run(["create"])
        self.assertEqual(other.read_text(), "untouched")
        other.unlink()
        for api in ("29", "35"):
            with self.subTest(api=api):
                result = device.run(["create", "--api", api])
                self.assertEqual(result, device.run(["create", "--api", api]))
                config = self.home / f"velox-{api}-default-x86_64.avd/config.ini"
                for field in ("hw.ramSize=2048", "hw.cpu.ncore=2", "hw.lcd.width=1024",
                              "hw.lcd.height=600", "hw.lcd.density=160", "hw.gps=yes",
                              "PlayStore.enabled=false", f"android-{api}/default/x86_64/"):
                    self.assertIn(field, config.read_text())
                rewritten = config.read_text().replace("=", " = ").replace("6G", "6442450944")
                config.write_text("\n".join(sorted(rewritten.splitlines())))
                self.assertEqual(result, device.run(["create", "--api", api]))
                config.write_text("unrelated")
                with self.assertRaises(RuntimeError):
                    device.run(["create", "--api", api])
                self.assertEqual(config.read_text(), "unrelated")

    def test_renamed_or_redirected_profile_is_never_launched(self):
        device.run(["create"])
        profile = self.home / f"{self.name}.avd"
        redirected = self.home.parent / "other"
        profile.rename(redirected)
        profile.symlink_to(redirected, target_is_directory=True)
        with self.assertRaisesRegex(RuntimeError, "symlink"):
            device.run(["start", "--software"])
        self.launch.assert_not_called()

    def test_explicit_software_only_without_kvm(self):
        with patch.object(device.sys, "platform", "linux"), patch.object(
                os, "access", side_effect=lambda path, mode: str(path) != "/dev/kvm"):
            with self.assertRaisesRegex(RuntimeError, "KVM"):
                device.run(["doctor"])
            self.assertEqual(device.run(["doctor", "--software"])["acceleration"], "software")

    def test_misplaced_play_store_image_is_rejected_before_creating_files(self):
        image = self.home.parent / "system-images/android-29/default/x86_64/source.properties"
        image.write_text(image.read_text().replace("default", "google_apis_playstore"))
        with self.assertRaisesRegex(RuntimeError, "system image"):
            device.run(["create"])
        self.assertFalse(self.home.exists())

    def test_scoped_start_info_stop(self):
        device.run(["create"])
        result = device.run(["start", "--software"])
        args, options = self.launch.call_args
        self.assertIn("-no-snapshot", args[0])
        self.assertIn("-no-window", args[0])
        self.assertEqual(args[0][args[0].index("-accel") + 1], "off")
        self.assertEqual(args[0][-3:], ["-qemu", "-icount", "shift=1,sleep=off"])
        self.assertEqual(options["env"]["ANDROID_I_WANT_MY_TCG"], "yes")
        self.assertEqual(options["env"]["ANDROID_AVD_HOME"], str(self.home))
        self.assertEqual(result["memory_kib"], 1990000)
        self.assertEqual(result["serial"], "emulator-5580")
        self.assertEqual(result, device.run(["info"]))
        guest, name, state = device.attach(29, 5580)
        self.assertEqual(name, self.name)
        self.assertEqual(state["serial"], guest.serial)
        with patch.object(subprocess, "run", return_value=subprocess.CompletedProcess([], 0, "Success")) as run:
            self.assertEqual(guest.query("install", "sample.apk", timeout=180), "Success")
            self.assertEqual(run.call_args.kwargs["timeout"], 180)
        device.run(["stop"])
        self.assertEqual(self.commands.count("emu kill"), 1)
        with self.assertRaises(RuntimeError):
            device.run(["stop"])

    def test_api_35_keeps_two_gib_and_uses_acceleration_by_default(self):
        self.guest["emu avd name"] = "velox-35-default-x86_64\nOK"
        self.guest["shell getprop ro.build.version.sdk"] = "35"
        self.guest["shell getprop ro.kernel.qemu"] = ""
        self.guest["shell getprop ro.boot.qemu"] = "1"
        device.run(["create", "--api", "35"])
        with patch.object(os, "access", return_value=True):
            result = device.run(["start", "--api", "35", "--window"])
        args = self.launch.call_args.args[0]
        self.assertEqual(result["acceleration"], "hardware")
        self.assertIn("-lowram", args)
        self.assertNotIn("-no-window", args)
        self.assertNotIn("-icount", args)
        self.assertEqual(args[args.index("-accel") + 1], "on")

    def test_api_35_software_boot_gives_android_more_instructions_per_deadline(self):
        self.guest["emu avd name"] = "velox-35-default-x86_64\nOK"
        self.guest["shell getprop ro.build.version.sdk"] = "35"
        device.run(["create", "--api", "35"])
        result = device.run(["start", "--api", "35", "--software"])
        args = self.launch.call_args.args[0]
        self.assertEqual(result["acceleration"], "software")
        self.assertEqual(args[-3:], ["-qemu", "-icount", "shift=0,sleep=off"])
        self.assertIn("-lowram", args)

    def test_occupied_serial_prevents_launch_even_when_offline(self):
        device.run(["create"])
        response = subprocess.CompletedProcess([], 0, "List of devices attached\nemulator-5580\toffline\n")
        with patch.object(subprocess, "run", return_value=response), self.assertRaisesRegex(RuntimeError, "occupied"):
            device.run(["start", "--software"])
        self.launch.assert_not_called()

    def test_unknown_device_list_cannot_clear_a_port_for_launch(self):
        device.run(["create"])
        with patch.object(subprocess, "run", return_value=subprocess.CompletedProcess([], 0, "")), \
                self.assertRaisesRegex(RuntimeError, "device list"):
            device.run(["start", "--software", "--timeout", "1"])
        self.launch.assert_not_called()

    def test_foreign_emulator_or_reused_port_is_never_stopped(self):
        device.run(["create"])
        device.run(["start", "--software"])
        with self.assertRaisesRegex(RuntimeError, "session"):
            device.run(["start", "--software"])
        self.launch.assert_called_once()
        with self.assertRaisesRegex(RuntimeError, "Session"):
            device.run(["stop", "--port", "5554"])
        with patch.dict(os.environ, ADB_SERVER_SOCKET="tcp:example.invalid:5037"), self.assertRaises(RuntimeError):
            device.run(["stop"])
        for key, value in (("emu avd name", "other\nOK"), ("emu avd id", "other\nOK")):
            with self.subTest(key=key), patch.dict(self.guest, {key: value}):
                for action in ("stop", "info"):
                    with self.assertRaises(RuntimeError):
                        device.run([action])
        self.assertNotIn("emu kill", self.commands)

    def test_wrong_guest_or_overrides_fail_closed(self):
        device.run(["create"])
        device.run(["start", "--software"])
        for key, value in (("shell getprop ro.kernel.qemu", "0"),
                           ("shell getprop ro.build.version.sdk", "35"),
                           ("shell getprop ro.product.cpu.abi", "arm64-v8a"),
                           ("shell getprop ro.opengles.version", "131072"),
                           ("shell cat /sys/devices/system/cpu/present", "0-3"),
                           ("shell cat /proc/meminfo", "MemTotal: 4096000 kB"),
                           ("shell wm size", "Physical size: 1024x600\nOverride size: 800x480"),
                           ("shell wm density", "Physical density: 320"),
                           ("shell pm has-feature android.hardware.location.gps", "false"),
                           ("shell pm list packages -u com.android.vending", "package:com.android.vending")):
            with self.subTest(key=key), patch.dict(self.guest, {key: value}):
                with self.assertRaises(RuntimeError):
                    device.run(["info"])

    def test_software_package_probe_rechecks_ownership_and_retries_once(self):
        device.run(["create"])
        query = "shell pm list packages -u com.android.vending"
        self.stalls = [query]
        self.assertFalse(device.run(["start", "--software"])["play_store"])
        first = self.commands.index(query)
        self.assertEqual(self.commands[first:first + 5], [
            query, "emu avd name", "shell getprop ro.kernel.qemu", "emu avd id", query,
        ])
        self.stalls = [query, "emu avd id"]
        with self.assertRaises(subprocess.TimeoutExpired):
            device.run(["info"])
        self.assertEqual(self.commands.count(query), 3)
        self.stalls = [query, query]
        with self.assertRaises(subprocess.TimeoutExpired):
            device.run(["info"])
        self.assertEqual(self.commands.count(query), 5)
        self.stalls = [query]
        self.guest[query] = "package:com.android.vending"
        with self.assertRaisesRegex(RuntimeError, "Unexpected guest"):
            device.run(["info"])

    def test_other_profile_timeouts_still_stop_on_the_first_failure(self):
        device.run(["create"])
        for flags, command in (([], "shell pm list packages -u com.android.vending"),
                               (["--software"], "shell wm size")):
            with self.subTest(command=command), patch.object(os, "access", return_value=True):
                self.stalls = [command]
                with self.assertRaises(subprocess.TimeoutExpired):
                    device.run(["start", *flags])
                self.assertEqual(self.commands.count(command), 1)
                self.commands.clear()

    def test_software_deadline_caps_adb_and_terminates_only_spawned_process(self):
        device.run(["create"])
        self.guest["shell getprop sys.boot_completed"] = ""
        for seconds, flags in ((2400, []), (1, ["--timeout", "1"])):
            host_time = [0, seconds - .25, seconds, seconds]
            with self.subTest(seconds=seconds), patch.object(device.time, "monotonic", side_effect=host_time):
                with self.assertRaisesRegex(RuntimeError, "timed out"):
                    device.run(["start", "--software", *flags])
                self.assertEqual(self.timeouts[-1], .25)
        self.assertEqual(self.launch.return_value.terminate.call_count, 2)
        self.assertNotIn("emu kill", self.commands)
