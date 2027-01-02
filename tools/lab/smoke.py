"""Install and launch a locally verified signed preview on an isolated VELOX lab emulator."""

import argparse
from contextlib import contextmanager
from datetime import datetime, timedelta
import hashlib
import json
import os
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


def reject_short_transfer(apk, tag):
    # Only the selected APK differs from the already authenticated bundle.
    # Never send the shortened copy to Android or touch the install candidate.
    with TemporaryDirectory(dir=apk.parent) as tmp:
        folder = Path(tmp)
        for name in (*preview.APKS.values(), "preview.json", "preview.json.sig"):
            shutil.copyfile(apk.parent / name, folder / name)
        with (folder / apk.name).open("r+b") as short:
            short.truncate(apk.stat().st_size - 1)
        try:
            preview.check_notice(tag, folder)
        except preview.NoticeMismatch:
            return
        raise RuntimeError("Verifier accepted a truncated preview")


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


def await_render(query, opening_window_id=None):
    def in_front():
        windows = query("shell", "dumpsys", "window", timeout=90)
        if not focused(windows):
            return False
        if opening_window_id:
            require((preview_window(windows), focused_activity(windows)) == opening_window_id,
                    "Opening window changed while reading frames")
        return True

    # A focused window can still show the blank launch surface.
    deadline = time.monotonic() + 300
    while time.monotonic() < deadline:
        if in_front():
            stats = query("shell", "dumpsys", "gfxinfo", PACKAGE, timeout=90)
            frames = re.search(r"^\s*Total frames rendered:\s*([1-9]\d*)\s*$", stats, re.M)
            if frames and in_front():
                pid = query("shell", "pidof", PACKAGE)
                require(re.fullmatch("[1-9][0-9]*", pid), "Preview process not running")
                return int(frames[1]), pid
        time.sleep(2)
    raise RuntimeError("Preview did not render in the foreground")


def check_guest_health(query):
    # Boot-time failures can leave a system dialog covering the first launch.
    # Keep the filtered event messages private to this process.
    events = query("shell", "logcat", "-d", "-b", "events", "-s", "am_anr", "am_crash")
    event = re.search(r"\b(am_anr|am_crash)\b", events)
    if not event:
        return
    # Both AOSP records put the process name after two numeric fields.
    # A message mentioning the app elsewhere must never identify the process.
    owner = "unknown process"
    record = re.match(r"(?:[ \t]*\([ \t]*\d+\))?[ \t]*:[ \t]*\[\d+,\d+,([\w.-]+)(?::[\w.-]+)?,",
                      events[event.end():], re.ASCII)
    if record and record[1] != "unknown":
        owner = "VELOX preview" if record[1] == PACKAGE else "other process"
    cause = "a crash" if event[1] == "am_crash" else "an unresponsive process"
    raise RuntimeError(f"Android reported {cause} ({owner}). Recheck on a clean guest")


def drawn_events(query):
    logs = query("shell", "logcat", "-d", "-b", "main", "-b", "system", "-v", "raw", "-s", "ActivityTaskManager:I")
    return [line for line in logs.splitlines() if "Fully drawn " + PACKAGE in line]


def cold_launch(query):
    require(not drawn_events(query), "Unexpected old fully drawn evidence")
    return start_cold(query)


def start_cold(query):
    launch = query("shell", "am", "start", "-W", "--user", "0", "-n", COMPONENT, timeout=120)
    component = re.escape(COMPONENT)
    result = re.fullmatch(r"Starting: Intent \{ cmp=" + component + r" \}\nStatus: ok\nLaunchState: COLD\nActivity: "
                          + component + r"\nTotalTime: ([1-9][0-9]*)\nWaitTime: [0-9]+\nComplete", launch)
    require(result, "Expected a single cold preview launch with a first-frame time")
    return int(result[1])


def confirm_home(query, first_frame):
    deadline = time.monotonic() + 10
    while not (events := drawn_events(query)):
        require(time.monotonic() < deadline, "Missing fully drawn marker")
        time.sleep(.25)
    match = re.fullmatch("Fully drawn " + re.escape(COMPONENT) + r": \+(?:([1-9][0-9]?)s)?([0-9]{1,3})ms", events[0])
    require(len(events) == 1 and match, "Ambiguous or unsupported fully drawn marker")
    home = int(match[1] or 0) * 1000 + int(match[2])
    require(home >= first_frame, "Fully drawn time precedes the first frame")

    cockpit = retention.Cockpit(query, PACKAGE, preview_window)
    retention.dock_centers(cockpit.read("Settings", "Apps"))
    cockpit.tap("Settings", "Apps")
    cockpit.tap("Done", "Drivers")
    cockpit.read("Settings", "Apps")
    require(drawn_events(query) == events, "Fully drawn evidence changed during interaction")
    return dict(first_frame_ms=first_frame, home_ms=home, meets_2s_target=home <= 2000,
                within_4s_limit=home <= 4000, home_interaction_checked=True)


def preview_window(windows):
    # No keyboard exception here. A coordinate tap requires the actual preview window.
    current = re.findall(r"^\s*mCurrentFocus=(.*)$", windows, re.M)
    require(len(current) == 1 and
            re.fullmatch(r"Window\{[0-9a-f]+ u0 " + re.escape(COMPONENT) + r"\}", current[0]),
            "Expected a unique foreground preview window")
    return current[0]


def focused_activity(windows):
    apps = re.findall(r"^\s*mFocusedApp=(.*)$", windows, re.M)
    require(len(apps) == 1, "Expected a unique focused activity")
    app = re.fullmatch(r"ActivityRecord\{([0-9a-f]+) u0 " + re.escape(COMPONENT) + r" t[0-9]+\}", apps[0])
    require(app, "Missing focused preview activity")
    return app[1]


def opening_window(query, activity=None):
    windows = query("shell", "dumpsys", "window", timeout=10)
    current = preview_window(windows)
    record = focused_activity(windows)
    require(activity is None or record == activity, "Unexpected focused preview window")
    return current


def opening_state(query, pid):
    # Android 15 appends the requested dump to the activity record. Never emit raw dumps.
    lines = query("shell", "dumpsys", "activity", COMPONENT, "velox-opening", timeout=10).splitlines()
    require(len(lines) >= 2 and sum(line.lstrip().startswith("ACTIVITY ") for line in lines) == 1
            and sum("VELOX_OPENING_V1" in line for line in lines) == 1, "Missing or ambiguous opening evidence")
    header = re.fullmatch(r"\s*ACTIVITY " + re.escape(COMPONENT) + r" ([0-9a-f]+) pid=([1-9][0-9]*) "
                          r"userId=0 uid=[0-9]+ displayId=0\(type=INTERNAL\)", lines[-2])
    require(header and header[2] == pid, "Opening belongs to a different activity or process")
    marker = re.fullmatch(r"\s*VELOX_OPENING_V1 (.+)", lines[-1])
    require(marker, "Invalid opening evidence")
    return header[1], marker[1]


def opening_control(cockpit, label, companion):
    nodes = cockpit.read(label, companion)
    labels = [node for node in nodes if node.get("text") == label]
    require(len(labels) == 1, "Missing or ambiguous opening control: " + label)
    # Compose can expose the text on a child of the actionable row.
    parents = {child: node for node in nodes for child in node}
    node = labels[0]
    x, y = retention.center(node)
    while node is not None and node.get("enabled") == "true":
        if node.get("clickable") == "true":
            left, top, right, bottom = retention.bounds(node)
            require(left <= int(x) < right and top <= int(y) < bottom, "Label outside the opening control")
            return x, y
        node = parents.get(node)
    raise RuntimeError("Unavailable opening control: " + label)


def check_opening_touch(query, previous):
    # UI Automator waits for idle. Calibrate using the fresh install, then launch
    # the same preview in a new process without clearing any app or system data.
    cockpit = retention.Cockpit(query, PACKAGE, focused)
    target = opening_control(cockpit, "Settings", "Apps")
    require(query("shell", "pidof", PACKAGE) == previous, "Preview process changed during calibration")
    opening_window(query)
    query("shell", "am", "force-stop", "--user", "0", PACKAGE)
    start_cold(query)
    pid = query("shell", "pidof", PACKAGE)
    require(re.fullmatch("[1-9][0-9]*", pid) and pid != previous, "Expected a new preview process")
    deadline = time.monotonic() + 5
    activity, state = opening_state(query, pid)
    while state == "waiting" and time.monotonic() < deadline:
        time.sleep(.05)
        record, state = opening_state(query, pid)
        require(record == activity, "Opening activity changed before input")
    require(state == "active", "No active opening sweep")
    window = opening_window(query, activity)
    query("shell", "input", "tap", *target)
    done = opening_control(cockpit, "Done", "Drivers")
    record, state = opening_state(query, pid)
    # The activity checks both the event timestamp and dispatch time, before
    # accepting the cancellation. A pre-tap snapshot alone cannot prove this.
    touch = re.fullmatch(r"interrupted ([1-9][0-9]{0,3})", state)
    # OpeningLight.kt ends the sweep at 98% of 1,680 ms, before the scene finishes.
    require(record == activity and touch and int(touch[1]) <= 1646, "Opening was not interrupted by the first touch")
    require(opening_window(query, activity) == window, "Settings window changed")
    query("shell", "input", "tap", *done)
    require(opening_control(cockpit, "Settings", "Apps") == target, "Home controls changed on return")

    require(opening_window(query, activity) == window, "Preview window changed on return")
    frames, rendered = await_render(query, (window, activity))
    require(rendered == pid, "Preview process changed after opening touch")
    require(opening_state(query, pid) == (activity, state), "Opening replayed or the preview changed on return")
    return frames, int(touch[1]), (pid, window, activity, state)


def start_preview(query):
    started = query("shell", "am", "start", "--user", "0", "-n", COMPONENT, timeout=120)
    require("Starting:" in started and "Error:" not in started, "Could not start the preview")


def warm_return(query, opening):
    # Switch away without selecting a new Home, changing a system setting or
    # simulating ignition. Do not send any input to the Android Settings window.
    pid = query("shell", "pidof", PACKAGE)
    require(re.fullmatch("[1-9][0-9]*", pid), "Expected a single preview process")
    prior = opening_state(query, pid) if opening else None
    first = query("shell", "dumpsys", "window", timeout=90)
    window = preview_window(first)
    if prior:
        require((pid, window, *prior) == opening, "Opening interruption changed before departure")
        require(focused_activity(first) == prior[0], "Unexpected focused activity before departure")

    def original(windows):
        return preview_window(windows) == window and (not prior or focused_activity(windows) == prior[0])

    cockpit = retention.Cockpit(query, PACKAGE, original)
    cockpit.read("Settings", "Apps")
    started = query("shell", "am", "start", "-W", "--user", "0", "-a", "android.settings.SETTINGS",
                    "-p", "com.android.settings", timeout=180)
    require(re.findall("^Status: (.*)$", started, re.M) == ["ok"], "Could not open Android Settings")
    # Activity Manager can return success before Window Manager has switched focus.
    for attempt in range(6):
        if attempt:
            time.sleep(1)
        windows = query("shell", "dumpsys", "window", timeout=90)
        current = re.findall(r"^\s*mCurrentFocus=(.*)$", windows, re.M)
        require(len(current) <= 1, "Ambiguous focus while opening Android Settings")
        if current and re.fullmatch(r"Window\{[0-9a-f]+ u0 com\.android\.settings/[.a-zA-Z0-9_$]+\}", current[0]):
            break
    else:
        raise RuntimeError("Android Settings did not take focus")
    require(query("shell", "pidof", PACKAGE) == pid, "Preview process changed in the background")
    start_preview(query)
    frames, resumed = await_render(query, (window, prior[0]) if prior else None)
    require(resumed == pid, "Preview process changed on return")
    require(original(query("shell", "dumpsys", "window", timeout=90)), "Preview window changed on return")
    cockpit.tap("Settings", "Apps")
    cockpit.tap("Done", "Drivers")
    cockpit.read("Settings", "Apps")
    require(query("shell", "pidof", PACKAGE) == pid and
            original(query("shell", "dumpsys", "window", timeout=90)),
            "Preview changed during interaction")
    if prior:
        require(opening_state(query, pid) == prior, "Opening replayed or activity changed on return")
    return frames


def check_profile_restart(query, original):
    # Only the disposable two-driver fixture can reach this check. Bind each
    # explicit selection to one preview window and one process, even during taps.
    def select(pid):
        require(query("shell", "pidof", PACKAGE) == pid, "Preview changed before driver selection")
        window = preview_window(query("shell", "dumpsys", "window", timeout=90))

        def same_session(windows):
            return preview_window(windows) == window and query("shell", "pidof", PACKAGE) == pid

        retention.Cockpit(query, PACKAGE, same_session).restore()
        check_guest_health(query)
        require(same_session(query("shell", "dumpsys", "window", timeout=90)),
                "Preview changed during driver selection")

    select(original)
    query("shell", "am", "force-stop", "--user", "0", PACKAGE)
    start_preview(query)
    _, restarted = await_render(query)
    require(restarted != original, "Expected a new preview process")
    check_guest_health(query)
    select(restarted)
    return restarted


def dashboard_clock(dump):
    nodes = retention.controls(dump, PACKAGE)
    retention.dock_centers(nodes)
    apps = retention.target(nodes, "Apps")
    settings = retention.target(nodes, "Settings")
    clocks = [n for n in nodes if re.fullmatch(r"[0-9]{1,2}:[0-9]{2}(?:[ \u00a0\u202f][AP]M)?",
                                               n.get("text", ""))]
    require(len(clocks) == 1 and clocks[0].get("enabled") == "true", "Expected one dashboard clock")
    clock = clocks[0]
    home = next(n for n in nodes if n.get("content-desc") == "Home")
    _, top, _, bottom = retention.bounds(apps)
    require(top <= int(retention.center(clock)[1]) < bottom and
            all(n.get("visible-to-user", "true") == "true" for n in (clock, apps, settings, home)),
            "Expected a visible clock in the Home header")
    return " ".join(clock.get("text").split())


def check_clock(query, pid):
    window = preview_window(query("shell", "dumpsys", "window", timeout=10))

    def same_home():
        require(query("shell", "pidof", PACKAGE) == pid and
                preview_window(query("shell", "dumpsys", "window", timeout=10)) == window,
                "Preview process or window changed during clock check")

    def guest_time():
        raw = query("shell", "date", "+%Y-%m-%dT%H:%M:%S", timeout=5)
        try:
            stamp = datetime.strptime(raw, "%Y-%m-%dT%H:%M:%S")
        except ValueError:
            raise RuntimeError("Invalid guest time") from None
        require(stamp.isoformat() == raw, "Invalid guest time")
        return stamp

    # Aim at :15 twice, allowing at least five seconds for startup messages to clear.
    reference = guest_time()
    start = time.monotonic()
    delay = (10 - reference.second) % 60 + 5
    twelve_hour = None
    for offset in (delay, delay + 60):
        time.sleep(max(0, start + offset - time.monotonic()))
        same_home()
        begin = time.monotonic()
        before = guest_time()
        dump = query("shell", "-tt", "uiautomator", "dump", "/dev/tty", timeout=10)
        after = guest_time()
        end = time.monotonic()
        same_home()
        check_guest_health(query)
        minute = (reference + timedelta(seconds=offset)).replace(second=0)
        require(10 <= before.second <= 25 and end - begin <= 10 and
                0 <= (after - before).total_seconds() <= 10 and
                before.replace(second=0) == after.replace(second=0) == minute and
                all(abs((stamp - reference).total_seconds() - (host - start)) < 2
                    for stamp, host in ((before, begin), (after, end))),
                "Guest time jumped or the clock sample was ambiguous")

        text = dashboard_clock(dump)
        if twelve_hour is None:
            twelve_hour = " " in text
        twelve = f"{minute.hour % 12 or 12}:{minute.minute:02d} {'AM' if minute.hour < 12 else 'PM'}"
        require(text == (twelve if twelve_hour else minute.strftime("%H:%M")),
                "Dashboard clock differs from guest time")


def exercise(args, folder, code, baseline_sha256):
    guest, name, state = device.attach(args.api, args.port)
    require(not args.check_clock or state["acceleration"] == "hardware", "Dashboard clock requires acceleration")
    require(not (args.measure_cold_home or args.check_opening_touch) or state["acceleration"] == "hardware",
            "Cold Home checks require acceleration")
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
            cockpit = retention.Cockpit(query, PACKAGE, preview_window, typing_focus=focused)
            cockpit.prepare()
            reject_short_transfer(folder / preview.APKS[slot], args.tag)
            cockpit.verify()
            preview.check_notice(args.tag, folder)
            check_guest_health(query)
            require(installed_version(query) == (tag, previous)
                    and read_installed(query, folder, preview.digest) == previous_hash, "Baseline changed before retry")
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
    if args.measure_cold_home:
        initial = cold_launch(query)
    else:
        start_preview(query)
    frames, pid = await_render(query)
    check_guest_health(query)
    if args.measure_cold_home:
        report.update(confirm_home(query, initial))
        # Distinguish repeated results from genuinely equal timings without
        # exporting the private launch token used for ADB ownership checks.
        report["launch_id"] = hashlib.sha256(("velox-cold-home:" + state["token"]).encode()).hexdigest()
        check_guest_health(query)
    opening = None
    if args.check_opening_touch:
        frames, age, opening = check_opening_touch(query, pid)
        report.update(opening_touch_ms=age, opening_interruption_checked=True)
        check_guest_health(query)
    if args.check_warm_return:
        frames = warm_return(query, opening)
        check_guest_health(query)
        report.update(warm_return_checked=True, warm_opening_replay_checked=args.check_opening_touch)
    if args.check_retention:
        pid = check_profile_restart(query, pid)
        require(installed_version(query) == (args.tag, code)
                and read_installed(query, folder, preview.digest) == installed_hash,
                "Preview changed during profile checks")
    if args.check_clock:
        check_clock(query, pid)
        report.update(dashboard_clock_checked=True, clock_samples=2)
    return dict(report, apk=apk.name, apk_sha256=installed_hash, tag=args.tag, version_code=code,
                previous_code=previous, previous_apk_sha256=previous_hash, foreground=COMPONENT,
                frames=frames, transfer_rejection_checked=args.check_retention, data_retention_checked=args.check_retention,
                driver_side_checked=args.check_retention, profile_restart_checked=args.check_retention)


def run(argv, *, baseline_sha256=None):
    with trial(argv, baseline_sha256=baseline_sha256) as result:
        return result


@contextmanager
def trial(argv, *, baseline_sha256=None):
    """Expose a completed measurement before attempting to shut down a fresh guest."""
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--api", type=int, choices=(29, 35), default=29)
    parser.add_argument("--port", type=int, default=5580)
    parser.add_argument("--folder", type=Path, required=True, help="both APKs, preview.json and preview.json.sig")
    parser.add_argument("--tag", required=True, help="signed preview tag, v0.1.0-alpha.2 or later")
    parser.add_argument("--upgrade", action="store_true", help="replace an older lab preview in place")
    parser.add_argument("--check-retention", action="store_true",
                        help="verify a rejected transfer, driver preferences, upgrade and process restart")
    parser.add_argument("--check-warm-return", action="store_true",
                        help="open Android Settings and verify the original cockpit resumes and accepts input")
    parser.add_argument("--check-clock", action="store_true",
                        help="compare the dashboard clock with guest time in two consecutive minutes")
    cold = parser.add_mutually_exclusive_group()
    cold.add_argument("--measure-cold-home", action="store_true",
                      help="start a fresh accelerated API 35 profile and time a clean Home launch")
    cold.add_argument("--check-opening-touch", action="store_true",
                      help="verify a Settings tap during the first sweep on a fresh accelerated API 35 guest")
    args = parser.parse_args(argv)
    require(not args.check_warm_return or not (args.upgrade or args.measure_cold_home),
            "Warm return requires a clean install separate from cold timing")
    fresh = args.measure_cold_home or args.check_opening_touch
    require(not args.check_clock or not fresh, "Check the clock separately from cold launch and opening touch")
    if fresh:
        require(args.api == 35 and not args.upgrade, "Cold Home requires --api 35 and a clean install")
        home = Path(os.environ.get("VELOX_AVD_HOME", "")).expanduser()
        require(os.environ.get("VELOX_AVD_HOME") and home.is_dir() and not home.is_symlink()
                and not any(home.iterdir()), "Set VELOX_AVD_HOME to a new empty directory")
    require(not args.check_retention or args.upgrade, "--check-retention requires --upgrade")
    require(baseline_sha256 is None or args.upgrade, "Expected baseline requires --upgrade")
    _, code = preview.preview_version(args.tag)
    require(code > 1, "Legacy alpha.1 has no signed preview notice")
    with TemporaryDirectory() as tmp:
        folder = Path(tmp)
        verified_copy(args.folder, folder, args.tag)
        if not fresh:
            yield exercise(args, folder, code, baseline_sha256)
            return
        options = ["--api", "35", "--port", str(args.port)]
        device.run(["create", *options])
        device.run(["start", "--timeout", "600", *options])
        try:
            yield exercise(args, folder, code, None)
        finally:
            device.run(["stop", *options])


if __name__ == "__main__":
    try:
        print(json.dumps(run(sys.argv[1:]), sort_keys=True))
    except (OSError, RuntimeError, ValueError, KeyError, TypeError, BadZipFile, subprocess.SubprocessError) as error:
        sys.exit(f"Lab smoke error: {error}")
