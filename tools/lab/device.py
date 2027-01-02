"""Manage an isolated 2 GiB VELOX AOSP emulator using an installed Android SDK."""

import argparse
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def settings(text):
    # The emulator rewrites INI keys in sorted order and expands partition sizes.
    result = {}
    for line in text.splitlines():
        if not line.strip() or line.lstrip().startswith(("#", ";")):
            continue
        key, sep, value = line.partition("=")
        key = key.strip()
        require(sep and key and key not in result, "Invalid AVD configuration")
        result[key] = value.strip()
    if result.get("disk.dataPartition.size") == str(6 * 1024**3):
        result["disk.dataPartition.size"] = "6G"
    return result


def profile(home, name, api, create):
    marker = home / ".velox-lab"
    if create:
        home.mkdir(mode=0o700, parents=True, exist_ok=True)
        if not any(home.iterdir()):
            marker.touch(exist_ok=False)
    require(marker.is_file() and not marker.is_symlink(),
            "Use an empty dedicated VELOX_AVD_HOME and run create first")
    folder = home / f"{name}.avd"
    index = home / f"{name}.ini"
    config = folder / "config.ini"
    require(not any(p.is_symlink() for p in (folder, index, config)), "Refusing AVD symlinks")
    metadata = f"avd.ini.encoding=UTF-8\npath={folder}\ntarget=android-{api}\n"
    hardware = f"""AvdId={name}
abi.type=x86_64
tag.id=default
image.sysdir.1=system-images/android-{api}/default/x86_64/
PlayStore.enabled=false
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=2048
hw.lcd.width=1024
hw.lcd.height=600
hw.lcd.density=160
hw.gps=yes
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.keyboard=yes
hw.camera.front=none
hw.camera.back=none
disk.dataPartition.size=6G
skin.name=1024x600
skin.path=1024x600
showDeviceFrame=no
"""
    if create and not folder.exists() and not index.exists():
        folder.mkdir(mode=0o700)
        config.write_text(hardware)
        with index.open("x") as file:
            file.write(metadata)
    require(index.is_file() and settings(index.read_text()) == settings(metadata) and
            config.is_file() and settings(config.read_text()) == settings(hardware),
            "Missing or modified lab profile. Run create with an empty VELOX_AVD_HOME")
    return folder


def check_host(sdk, api, check_acceleration):
    for tool in ("platform-tools/adb", "emulator/emulator"):
        require((sdk / tool).is_file() and os.access(sdk / tool, os.X_OK), f"Missing SDK tool {tool}")
    image = sdk / f"system-images/android-{api}/default/x86_64"
    properties = image / "source.properties"
    require((image / "system.img").is_file() and properties.is_file(),
            f"Install 'system-images;android-{api};default;x86_64' with sdkmanager")
    metadata = settings(properties.read_text())
    require(metadata.get("SystemImage.Abi") == "x86_64" and metadata.get("SystemImage.TagId") == "default"
            and metadata.get("AndroidVersion.ApiLevel") == str(api), "Unexpected Android system image")
    if not check_acceleration:
        return
    if sys.platform.startswith("linux"):
        require(os.access("/dev/kvm", os.R_OK | os.W_OK),
                "KVM unavailable. Use --software for slow diagnostic boots only")
    result = subprocess.run([sdk / "emulator/emulator", "-accel-check"], timeout=15, capture_output=True)
    require(result.returncode == 0, "Emulator acceleration unavailable. Check emulator -accel-check")


def guest_report(name, api, serial, acceleration, memory_kib, gles):
    # MemTotal excludes kernel reservations from the configured 2048 MiB.
    require(type(memory_kib) is int and 1792 * 1024 <= memory_kib <= 2048 * 1024, "Unexpected guest memory")
    require(type(gles) is int and gles >= 0x30000, "Guest needs OpenGL ES 3.0 or later")
    return dict(evidence="emulator", avd=name, api=api, serial=serial,
                abi="x86_64", cores=2, memory_kib=memory_kib, size="1024x600",
                density=160, gps=True, play_store=False, gles=gles, acceleration=acceleration)


def attached(devices, serial):
    lines = devices.splitlines()
    require(lines and lines[0].strip() == "List of devices attached", "Missing ADB device list")
    return any(line.split()[:1] == [serial] for line in lines[1:])


class Guest:
    def __init__(self, sdk, port, folder, acceleration):
        require(port in range(5554, 5585, 2), "Invalid emulator port")
        require(not os.environ.get("ADB_SERVER_SOCKET") and not os.environ.get("ANDROID_ADB_SERVER_ADDRESS"),
                "Use the default local ADB server")
        self.adb = sdk / "platform-tools/adb"
        self.serial = f"emulator-{port}"
        self.session = folder / "velox-session.json"
        self.timeout = 45 if acceleration == "software" else 15
        self.deadline = None

    def query(self, *args, timeout=None):
        timeout = self.timeout if timeout is None else timeout
        require(0 < timeout <= 3600, "Invalid ADB timeout")
        if self.deadline is not None:
            timeout = min(timeout, self.deadline - time.monotonic())
            require(timeout > 0, "Emulator boot timed out")
        command = [self.adb, "-s", self.serial, *args]
        return subprocess.run(command, capture_output=True, check=True,
                              text=True, timeout=timeout).stdout.strip()

    def identify(self, name, token):
        require(self.query("emu", "avd", "name").splitlines() == [name, "OK"]
                and (self.query("shell", "getprop", "ro.kernel.qemu")
                     or self.query("shell", "getprop", "ro.boot.qemu")) == "1"
                and self.query("emu", "avd", "id").splitlines() == [token, "OK"],
                f"Refusing unowned emulator {self.serial}")

    def info(self, name, api, token, acceleration):
        self.identify(name, token)

        def check(expected, *args):
            try:
                value = self.query("shell", *args)
            except subprocess.TimeoutExpired:
                # On software guests the package service can stall just after boot.
                # Only repeat these read-only probes, under the same boot deadline.
                if acceleration != "software" or args[0] != "pm":
                    raise
                self.identify(name, token)
                value = self.query("shell", *args)
            require(value == expected, f"Unexpected guest {' '.join(args)}")

        check("1", "getprop", "sys.boot_completed")
        check(str(api), "getprop", "ro.build.version.sdk")
        check("x86_64", "getprop", "ro.product.cpu.abi")
        check("0-1", "cat", "/sys/devices/system/cpu/present")
        check("Physical size: 1024x600", "wm", "size")
        check("Physical density: 160", "wm", "density")
        check("true", "pm", "has-feature", "android.hardware.location.gps")
        check("", "pm", "list", "packages", "-u", "com.android.vending")
        gles = int(self.query("shell", "getprop", "ro.opengles.version"))
        memory = re.search(r"^MemTotal:\s+(\d+) kB$", self.query("shell", "cat", "/proc/meminfo"), re.M)
        return guest_report(name, api, self.serial, acceleration, int(memory[1]) if memory else None, gles)

    def start(self, sdk, args, name, acceleration):
        require(not self.session.exists(), "Lab session already exists. Use info or stop before starting again")
        folder = self.session.parent
        devices = subprocess.run([self.adb, "devices"], capture_output=True, check=True,
                                 text=True, timeout=15).stdout
        require(not attached(devices, self.serial), f"{self.serial} is occupied")
        token = secrets.token_hex(16)
        command = [sdk / "emulator/emulator", "-avd", name, "-port", str(args.port),
                   "-memory", "2048", "-cores", "2", "-no-snapshot", "-no-audio",
                   "-no-boot-anim", "-no-metrics", "-gpu", "swangle",
                   "-accel", "off" if args.software else "on", "-id", token]
        if not args.window:
            command.append("-no-window")
        if args.api == 35:
            command.append("-lowram")
        env = dict(os.environ, ANDROID_AVD_HOME=str(folder.parent),
                   ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk))
        if args.software:
            env["ANDROID_I_WANT_MY_TCG"] = "yes"
            # API 35 system services can miss boot deadlines at 2 ns per instruction.
            # Give them 1 ns per instruction. Boot timeouts still use the host clock.
            shift = 0 if args.api == 35 else 1
            command.extend(["-qemu", "-icount", f"shift={shift},sleep=off"])
        with self.session.open("x") as file:
            json.dump(dict(serial=self.serial, token=token, acceleration=acceleration), file)
        process = None
        try:
            log = folder / "emulator.log"
            require(not log.is_symlink(), "Refusing log symlink")
            with log.open("w") as output:
                process = subprocess.Popen(command, env=env,
                                           stdin=subprocess.DEVNULL, stdout=output, stderr=subprocess.STDOUT,
                                           start_new_session=True)
            self.deadline = time.monotonic() + (args.timeout or (2400 if args.software else 240))
            while True:
                require(process.poll() is None, f"Emulator exited. Check {log}")
                try:
                    booted = self.query("shell", "getprop", "sys.boot_completed") == "1"
                except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
                    booted = False
                if booted:
                    return self.info(name, args.api, token, acceleration)
                time.sleep(min(2, max(0, self.deadline - time.monotonic())))
        except BaseException:
            if process and process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)
            self.session.unlink()
            raise


def sdk_path():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    require(sdk, "Set ANDROID_HOME to the installed Android SDK")
    return Path(sdk).expanduser().resolve()


def locations(api):
    require(api in (29, 35), "Use API 29 or 35")
    home = Path(os.environ.get("VELOX_AVD_HOME", "~/.velox/avd")).expanduser().resolve()
    return sdk_path(), home, f"velox-{api}-default-x86_64"


def attach(api, port):
    """Check the isolated profile and live emulator identity before any lab action."""
    sdk, home, name = locations(api)
    folder = profile(home, name, api, False)
    session = folder / "velox-session.json"
    require(session.is_file() and not session.is_symlink(), "Missing lab session")
    state = json.loads(session.read_text())
    guest = Guest(sdk, port, folder, state["acceleration"])
    require(state["serial"] == guest.serial and re.fullmatch("[0-9a-f]{32}", state["token"])
            and state["acceleration"] in ("hardware", "software"),
            "Session does not match the selected emulator")
    guest.identify(name, state["token"])
    return guest, name, state


def run(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("doctor", "create", "start", "info", "stop"))
    parser.add_argument("--api", type=int, choices=(29, 35), default=29)
    parser.add_argument("--port", type=int, default=5580, help="even console port 5554 through 5584")
    parser.add_argument("--timeout", type=int, help="host boot seconds, default 240 or 2400 with --software")
    parser.add_argument("--software", action="store_true", help="diagnostic boot without CPU acceleration")
    parser.add_argument("--window", action="store_true", help="show emulator window")
    args = parser.parse_args(argv)
    if args.port not in range(5554, 5585, 2) or (args.timeout is not None and not 1 <= args.timeout <= 3600):
        parser.error("Use an even port 5554 through 5584 and a timeout from 1 to 3600 seconds")
    if args.action in ("info", "stop"):
        guest, name, state = attach(args.api, args.port)
        if args.action == "info":
            return guest.info(name, args.api, state["token"], state["acceleration"])
        guest.query("emu", "kill")
        guest.session.unlink()
        return dict(avd=name, serial=guest.serial, stop_requested=True)
    sdk, home, name = locations(args.api)
    acceleration = "software" if args.software else "hardware"
    check_host(sdk, args.api, not args.software and args.action != "create")
    if args.action == "doctor":
        return dict(api=args.api, avd=name, acceleration=acceleration)
    folder = profile(home, name, args.api, args.action == "create")
    if args.action == "create":
        return dict(api=args.api, avd=name)
    guest = Guest(sdk, args.port, folder, acceleration)
    return guest.start(sdk, args, name, acceleration)


if __name__ == "__main__":
    try:
        print(json.dumps(run(sys.argv[1:]), sort_keys=True))
    except (OSError, RuntimeError, ValueError, KeyError, TypeError, subprocess.SubprocessError) as error:
        sys.exit(f"Lab error: {error}")
