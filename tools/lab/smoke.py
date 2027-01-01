"""Install and launch a locally verified signed preview on an existing VELOX lab emulator."""

import argparse
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import time
from zipfile import BadZipFile, ZipFile

import device
from device import require
import retention

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "release"))
import native
import preview


PACKAGE = preview.preview_apk.PREVIEW_PACKAGE
COMPONENT = PACKAGE + "/work.velox.launcher.MainActivity"


def asset(source, name, limit=256 << 20):
    path = Path(source) / name
    require(path.is_file() and not path.is_symlink() and 0 < path.stat().st_size <= limit,
            f"Missing or invalid preview asset {name}")
    return path


def verified_copy(source, folder, tag):
    # Install the same private copy that passed verification, even if the input changes.
    assets = {**dict.fromkeys(preview.APKS.values(), 256 << 20), "preview.json": 16384,
              "preview.json.sig": 1024}
    for name, limit in assets.items():
        shutil.copyfile(asset(source, name, limit), folder / name)
    for abi, filename in preview.APKS.items():
        preview.verify(folder / filename, tag, abi)
    preview.check_notice(tag, folder)


def installed_version(query):
    dump = query("shell", "dumpsys", "package", PACKAGE)
    names = re.findall(r"^\s*versionName=(\S+)", dump, re.M)
    codes = re.findall(r"^\s*versionCode=(\d+)\b", dump, re.M)
    require(len(names) == len(codes) == 1 and re.search(r"^\s*User 0:.*\binstalled=true\b", dump, re.M),
            "Could not verify installed preview for user 0")
    tag = "v" + names[0]
    code = preview.preview_version(tag)[1]
    require(code > 1 and str(code) == codes[0], "Unexpected installed preview version")
    return tag, code


def read_installed(query, folder, inspect):
    # Only the public base APK is needed. Never pull a directory or any app data.
    source = query("shell", "pm", "path", "--user", "0", PACKAGE)
    path = re.fullmatch(r"package:(/data/app/(?:~~[\w=-]+/)?" + re.escape(PACKAGE) + r"-[\w=-]+/base\.apk)",
                        source, re.ASCII)
    require(path, "Expected a single installed preview APK")
    size = int(query("shell", "stat", "-c", "%s", path[1]))
    require(0 < size <= 256 << 20, "Invalid installed APK size")
    installed = folder / "installed.apk"
    installed.unlink(missing_ok=True)
    query("pull", path[1], str(installed), timeout=900)
    require(installed.is_file() and not installed.is_symlink() and installed.stat().st_size == size,
            "Incomplete installed APK copy")
    result = inspect(installed)
    require(query("shell", "pm", "path", "--user", "0", PACKAGE) == source, "Installed preview changed")
    return result


def installed_slot(installed, tag, code):
    with ZipFile(installed) as archive:
        abis = {name.split("/")[1] for name in archive.namelist() if name.startswith("lib/")}
    # Match UpdateApk.kt. Both builds run as x86_64 here but use different update files.
    require(abis == {"x86_64"} or (code > 5 and abis == set(native.UNIVERSAL)),
            "Installed preview does not match a supported emulator build")
    slot = "x86_64" if abis == {"x86_64"} else "arm64-v8a"
    preview.verify(installed, tag, slot)
    return slot, preview.digest(installed)


def focused(windows):
    current = re.search(r"^\s*mCurrentFocus=(Window\{\S+ u0 ([^}\n]+)\})", windows, re.M)
    if not current:
        return False
    require(not current[2].startswith("Application Not Responding:"),
            "Android reported an unresponsive process. Inspect the lab guest and repeat cleanly")
    if current[2] == COMPONENT:
        return True
    # A focused keyboard counts only when the preview is still the focused activity.
    keyboard = re.search(r"^\s*mInputMethodWindow=(Window\{[^}\n]+\})", windows, re.M)
    return bool(keyboard and current[1] == keyboard[1] and re.search(
        r"^\s*mFocusedApp=.*ActivityRecord\{\S+ u0 " + re.escape(COMPONENT) + r"\s", windows, re.M))


def await_render(query):
    # A focused window can still show the blank launch surface.
    deadline = time.monotonic() + 300
    while time.monotonic() < deadline:
        if focused(query("shell", "dumpsys", "window", timeout=90)):
            stats = query("shell", "dumpsys", "gfxinfo", PACKAGE, timeout=90)
            frames = re.search(r"^\s*Total frames rendered:\s*([1-9]\d*)\s*$", stats, re.M)
            if frames and focused(query("shell", "dumpsys", "window", timeout=90)):
                require(re.fullmatch("[1-9][0-9]*", query("shell", "pidof", PACKAGE)),
                        "Preview process not running")
                return int(frames[1])
        time.sleep(2)
    raise RuntimeError("Preview did not render in the foreground")


def check_guest_health(query):
    # Boot-time failures can leave a system dialog covering the first launch.
    # Keep the filtered event messages private to this process.
    events = query("shell", "logcat", "-d", "-b", "events", "-s", "am_anr", "am_crash")
    require(not re.search(r"\b(?:am_anr|am_crash)\b", events),
            "Android recorded a crash or unresponsive process. Recheck on a clean guest")


def exercise(args, folder, code, baseline_sha256):
    guest, name, state = device.attach(args.api, args.port)
    report = guest.info(name, args.api, state["token"], state["acceleration"])

    def query(*command, timeout=None):
        guest.identify(name, state["token"])
        return guest.query(*command, timeout=timeout)

    users = query("shell", "pm", "list", "users")
    require(re.findall(r"UserInfo\{(\d+):", users) == ["0"], "Use a single-user lab emulator")
    check_guest_health(query)
    packages = query("shell", "pm", "list", "packages", "-3", "-u", "--user", "0")
    previous = None
    previous_hash = None
    if args.upgrade:
        require(packages == "package:" + PACKAGE, "An upgrade needs only the installed lab preview")
        tag, previous = installed_version(query)
        require(previous < code, "Upgrade requires a newer signed preview")
        slot, previous_hash = read_installed(query, folder, lambda apk: installed_slot(apk, tag, previous))
        require(baseline_sha256 is None or previous_hash == baseline_sha256,
                "Baseline differs from the verified clean install")
        if args.check_retention:
            cockpit = retention.Cockpit(query, PACKAGE, focused)
            cockpit.prepare()
            check_guest_health(query)
            require(installed_version(query) == (tag, previous)
                    and read_installed(query, folder, preview.digest) == previous_hash, "Baseline changed during setup")
    else:
        require(not packages, "Use an empty lab profile or --upgrade for an existing preview")
        slot = "arm64-v8a" if code > 5 else "x86_64"

    apk = folder / preview.APKS[slot]
    expected_hash = preview.digest(apk)
    result = query("install", "-r" if args.upgrade else "-R", "--user", "0", str(apk),
                   timeout=1800 if state["acceleration"] == "software" else 900)
    require(result.splitlines()[-1:] == ["Success"], "Android did not confirm installation")
    require(installed_version(query) == (args.tag, code), "Installed preview version differs from the verified APK")
    installed_hash = read_installed(query, folder, preview.digest)
    require(installed_hash == expected_hash, "Installed preview APK differs from the verified file")
    started = query("shell", "am", "start", "--user", "0", "-n", COMPONENT, timeout=120)
    require("Starting:" in started and "Error:" not in started, "Could not start the preview")
    frames = await_render(query)
    check_guest_health(query)
    if args.check_retention:
        cockpit.restore()
        check_guest_health(query)
    return dict(report, apk=apk.name, apk_sha256=installed_hash, tag=args.tag, version_code=code,
                previous_code=previous, previous_apk_sha256=previous_hash, foreground=COMPONENT,
                frames=frames, data_retention_checked=args.check_retention)


def run(argv, *, baseline_sha256=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--api", type=int, choices=(29, 35), default=29)
    parser.add_argument("--port", type=int, default=5580)
    parser.add_argument("--folder", type=Path, required=True, help="both APKs, preview.json and preview.json.sig")
    parser.add_argument("--tag", required=True, help="signed preview tag, v0.1.0-alpha.2 or later")
    parser.add_argument("--upgrade", action="store_true", help="replace an older lab preview in place")
    parser.add_argument("--check-retention", action="store_true",
                        help="create a synthetic driver in a fresh lab preview and verify its appearance after upgrade")
    args = parser.parse_args(argv)
    require(not args.check_retention or args.upgrade, "--check-retention requires --upgrade")
    require(baseline_sha256 is None or args.upgrade, "Expected baseline requires --upgrade")
    _, code = preview.preview_version(args.tag)
    require(code > 1, "Legacy alpha.1 has no signed preview notice")
    with TemporaryDirectory() as tmp:
        folder = Path(tmp)
        verified_copy(args.folder, folder, args.tag)
        return exercise(args, folder, code, baseline_sha256)


if __name__ == "__main__":
    try:
        print(json.dumps(run(sys.argv[1:]), sort_keys=True))
    except (OSError, RuntimeError, ValueError, KeyError, TypeError, BadZipFile, subprocess.SubprocessError) as error:
        sys.exit(f"Lab smoke error: {error}")
