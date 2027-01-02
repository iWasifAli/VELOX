# VELOX 2 GB Android lab

Use a disposable Android 10 or 15 AOSP guest to exercise installation, upgrades and the cockpit on a small landscape screen. Each profile has 2048 MiB RAM, two x86_64 cores, a 1024×600 display at 160 dpi, GPS, software graphics with GLES 3 or newer and no Play Store. This approximates an aftermarket Android launcher. Keep Automotive OS, physical panels and JVM simulations in separate reports.

## Prepare the host

Use a Linux x86_64 host, Python 3.12, JDK 17, OpenSSL, GNU binutils and Android SDK tools. Use a recent Android Emulator with `-id` and `adb emu avd id` support. The lab was developed with 37.3.10. From the repository root, set `ANDROID_HOME` to your SDK and use the following packages.

```sh
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/build-tools/35.0.0:$PATH"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
  platform-tools emulator 'build-tools;35.0.0' \
  'system-images;android-29;default;x86_64' 'system-images;android-35;default;x86_64'
python3 -B -m unittest discover -s tools/lab
```

The unit tests use fake SDK files and ADB responses. To launch a real emulator, keep the same shell and choose an empty directory outside the checkout. Use a fresh directory for each clean install. The lab never wipes existing disks.

```sh
export VELOX_AVD_HOME="$(mktemp -d)"
python3 tools/lab/device.py doctor --api 29
python3 tools/lab/device.py create --api 29
python3 tools/lab/device.py start --api 29
python3 tools/lab/device.py info --api 29
```

For API 35, change the API in each command. To run alongside the API 29 guest, pass `--port 5582` to start, info, smoke and stop. The default port is 5580. For interactive testing, pass `--window` to start. Without KVM, pass `--software` to doctor and start. In this diagnostic mode the guest clock advances by 2 ns per instruction on API 29 and 1 ns per instruction on API 35. The slower Android 15 clock gives system services more instructions to meet their boot deadlines. Event checks still reject any recorded hang or crash. Its results cannot measure startup, animations or audio latency. The boot timeout defaults to 240 seconds with acceleration and 2400 seconds in software mode. Set `--timeout` up to 3600 seconds on start.

A diagnostic software guest may report boot completion before its package manager responds consistently. During profile verification, a timeout on either read-only package manager query triggers one more identity check and at most one repeat of that query. A failed identity check, unexpected answer or repeated timeout stops the run. This does not extend the boot deadline, retry an installation or change accelerated measurements.

The tool checks the profile, serial, emulator name, QEMU status and launch ID. Keep the session file and log private. On a failed or interrupted run, check the guest's `emulator.log` locally. If session ownership cannot be verified, use the host's emulator manager to inspect the exact AVD. Leave unrelated devices and stale profiles alone. Recreate in a fresh directory when necessary.

## Check a signed parked preview

Use reviewed local folders containing `velox-preview.apk`, `velox-preview-x86_64.apk`, `preview.json` and `preview.json.sig` from the same release. Use only synthetic driver data. The [release tools](../release/README.md) verify both APKs, the signer, package, native libraries, version, notice contents and notice signature before installation. The legacy alpha.1 release has no signed notice.

For example, with separate folders for alpha.4 and alpha.5, run the following on the same guest.

```sh
python3 tools/lab/smoke.py --folder "$ALPHA4" --tag v0.1.0-alpha.4
python3 tools/lab/smoke.py --folder "$ALPHA5" --tag v0.1.0-alpha.5 --upgrade
python3 tools/lab/device.py stop --api 29
```

The smoke test requires a single-user emulator, refuses unrelated third-party apps and checks the installed version, foreground activity, running process and a positive Android rendered-frame count. The upgrade case requires an older signed preview and uses Android's replacement install. A rendered frame alone cannot establish that all controls are visible. Review the live cockpit separately. Record the JSON result alongside the tested revision and date. Preserve AVD state between checks. After stopping, wait for the emulator to exit before restarting that profile.

After Android reports installation success, the lab reads only the single public `base.apk` for the preview on user 0. It checks the path before and after the copy, checks the file size, then compares SHA-256 with the exact verified package before launch. An upgrade also checks the installed baseline before and after setting up the synthetic driver. No private application data is copied.

The release gate validates each stage against its requested tag, version code, package digest, expected predecessor and retention check. It matches every guest field to the booted hardware-accelerated profile and rejects missing fields, extra fields, mismatched types or zero frames. An upgrade from the x86_64 preview stays on the companion APK even when a clean install uses the four-ABI package. A software-emulated result cannot satisfy this gate.

Previews through code 5 use the x86_64 companion in this lab. Newer clean installs use the universal primary. Upgrades verify the installed base APK from the guest and stay on its original channel. The tool reads the installed package without copying driver data.

## Measure one cold Home launch

Use a reviewed signed preview with the Home timing marker, the default English layout and a free emulator port. After SDK setup, run this command instead of starting a guest. Use a new empty directory for every sample.

```sh
VELOX_AVD_HOME="$(mktemp -d)" python3 -B tools/lab/smoke.py --api 35 --measure-cold-home \
  --folder "$PREVIEW" --tag "$TAG"
```

This optional run creates a hardware-accelerated Android 15 lab guest, verifies a clean install and requests shutdown even on a failed check. It leaves the disk in the temporary directory. Existing profiles and upgrades are refused. The release gate is unchanged.

`first_frame_ms` comes from Android’s cold `am start -W` TotalTime. `home_ms` measures from the same launch through the focused, resumed, unlocked Drive screen’s fully drawn marker. Keep both times separately. Old, ambiguous or missing evidence fails the run. The test checks all eight dock actions for accessible click targets at distinct positions and opens Settings and returns Home. A label must be enabled and clickable or match the exact bounds of its enabled, clickable parent in the preview. This confirms interaction after launch. Input latency needs separate measurement.

Keep all ten samples, including slow runs. The result flags `meets_2s_target` and `within_4s_limit` apply to Home at 2,000 and 4,000 ms inclusive. An overrun still returns timing data. Compare builds under fixed conditions and follow the [physical panel procedure](../../docs/quality/performance.md) before making performance claims.

## Repeat ten cold launches

Use the same signed inputs and accelerated host as for a single launch. Run the following from the project root. Leave enough space for ten separate guest disks, each configured with a 6 GiB data partition. Pick a free even port between 5554 and 5584. The output directory must be new.

```sh
LAB="$(mktemp -d)"
python3 -B tools/lab/cold_home.py --folder "$PREVIEW" --tag "$TAG" \
  --output "$LAB/launches" --port 5580
```

Each attempt verifies both signed packages and the notice, installs on a fresh API 35 profile, compares the installed bytes, launches the activity explicitly, checks the dock and visits Settings. The lab waits for ADB to report that the emulator has detached before reusing its port. The first guest sets the measured memory and graphics version for the series. Each sample must match that profile and the original APK digest. The one-way `launch_id` identifies a guest session. Equal timings are acceptable. Reusing a session is an error.

- `samples.jsonl` contains one record per attempt in order. A failure stops the series. Keep the partial report and investigate the failed stage before starting a new series. If shutdown failed, a completed measurement is retained. Verify the guest has actually exited before removing any files.
- `summary.json` appears after ten successful checks. It lists the worst first frame and fully drawn times, plus the 1-based attempt numbers above 2,000 ms and above 4,000 ms. A launch above 4,000 ms appears in both lists. Slow launches stay in the report. A successful command means the series completed, even if timing targets were missed.

Only share the two JSON reports. Keep the entire guest directories private. They can contain installed APKs, logs and session data. The series measures the explicit activity launch through Android's fully drawn marker. The later tap checks interaction separately. Default Home, warm resume, input latency and factory takeover still need independent checks. This optional series leaves the publication criteria unchanged.

## Interrupt the opening with the first tap

Use a verified signed parked preview containing the `velox-opening` activity diagnostic. The published alpha.5 predates it. Set `PREVIEW` to the directory with both APKs and the signed notice, and `TAG` to their version tag. Use a new directory and hardware acceleration as above. Leave animations on and the layout in English.

```sh
VELOX_AVD_HOME="$(mktemp -d)" python3 -B tools/lab/smoke.py --api 35 --check-opening-touch \
  --folder "$PREVIEW" --tag "$TAG"
```

The first launch locates the enabled Settings control while UI Automator waits for idle. The lab force-stops only the freshly installed preview on its disposable guest, starts it cold in a new process and waits for a drawn meter sweep. It checks the focused window before tapping Settings once. The preview must handle that first touch during the sweep, cancel the opening, show Settings and return via Done without replaying the opening. A missed animation, changed activity, ambiguous control or late touch fails the check. Shutdown is requested even on failure.

The original process must survive calibration. The lab checks the new process, activity and focused window through the final frame count and any optional warm return. The sweep ends 98% of the way through the 1,680 ms animation, so the last eligible whole millisecond is 1,646.

On success `opening_interruption_checked` is true. `opening_touch_ms` is the touch event's age relative to the start of the animation. It excludes earlier startup work and cannot measure input latency. The sweep starts after the initial driver selection settles. This check cannot establish whether a tap during the Guest transition would work. The lab omits coordinates, raw dumps and process identifiers from the report. Run this separately from upgrades and `--measure-cold-home`. It leaves the release gate unchanged. Check physical response times and factory camera priority on the panel.

## Return from Android Settings

Start an empty disposable API 29 or 35 guest as described in [host setup](#prepare-the-host). Use a verified signed preview and the default English layout. Run this instead of the ordinary clean install, substituting the API and port of that guest.

```sh
python3 -B tools/lab/smoke.py --api 29 --port 5580 --check-warm-return \
  --folder "$PREVIEW" --tag "$TAG"
```

The check verifies installation and the initial cockpit, opens Android Settings without changing anything, then explicitly brings VELOX to the foreground. It requires Android Settings to have taken focus, the preview process to have survived and the original window to return. It taps Settings in VELOX, closes it with Done and verifies the cockpit again. A successful report has `warm_return_checked` set to true. Stop the guest you started when finished. This diagnostic can run on software emulation. It does not measure latency, select a default Home or simulate ignition.

To check for a replay of the opening on an accelerated API 35 host, add `--check-warm-return` to the [first-tap command](#interrupt-the-opening-with-the-first-tap) instead. That command manages its own fresh guest. The same interrupted sweep must still be recorded on the same activity after a round trip. Only this combination reports `warm_opening_replay_checked` as true. The standalone check works without the new diagnostic. Run cold timing and upgrades separately.

## Compare the dashboard clock with Android

Start a clean hardware-accelerated API 29 or 35 guest with the default English layout. Use this command in place of the ordinary clean install. Allow about two extra minutes and leave the cockpit in front.

```sh
python3 -B tools/lab/smoke.py --api 29 --port 5580 --check-clock \
  --folder "$PREVIEW" --tag "$TAG"
```

Add `--check-clock` to [warm return](#return-from-android-settings) to sample after returning from Android Settings, or to the [upgrade with retention](#check-a-drivers-settings-across-an-upgrade) to sample after the driver is selected again in the restarted process. Run cold timing and opening-touch checks separately. The clock check refuses software CPU emulation before installation because the guest clock can advance at a different rate.

The lab reads Android's local date and time around one UI hierarchy dump in each of two consecutive minutes. It aims for 15 seconds past the minute. Each sample must start between 10 and 25 seconds past, finish in the same minute within 10 seconds, and stay within two seconds of the host's elapsed time. Both checks require the same preview process and focused window, the English dock and one matching 12- or 24-hour clock in the header. The lab leaves clock settings untouched.

Success adds `dashboard_clock_checked: true` and `clock_samples: 2` to the report. The report omits times and screen contents. These two observations cannot establish continuous accuracy, exact rollover latency, handling of manual time changes or behavior on a physical panel. This optional check does not change the release gate.

## Check a driver's settings across an upgrade

Use a clean disposable guest with the default English language, display size and keyboard. Install the earlier signed baseline with the first command above. Leave the cockpit open and run the following **in place of the plain upgrade command**.

```sh
python3 -B tools/lab/smoke.py --folder "$ALPHA5" --tag v0.1.0-alpha.5 --upgrade --check-retention
```

The test creates an extra local driver named `LabPilot` without a PIN through Settings → Drivers. It applies **Elegant** and **Day**, opens Settings and uses at most three upward swipes inside the list to find **Driver on left**. It taps once and requires **Driver on right** and a mirrored dock.

Before the first replacement attempt the host makes a disposable copy of the verified bundle. It shortens only the selected APK by one byte. The same [notice verifier](../release/preview.py) must report an asset mismatch. An unexpected success, read error or signature tool failure stops the run. The lab discards the short copy without sending it to Android. It checks the driver, Elegant Day and the mirrored dock again, revalidates the intact notice and requires the original installed version and SHA-256 before sending the intact APK to the guest. Allow room for a second temporary copy of both APKs on the host.

After the verified replacement the lab expects a neutral Guest cockpit with the default dock and both driver choices. It selects the synthetic driver and checks the saved theme and lighting again. All eight controls must share a row and follow the default order for Guest and the reverse order for LabPilot. Each tap and swipe requires a single foreground preview window. Only typing the synthetic name and closing the keyboard allow keyboard focus. A missing label, ambiguous tap, keyboard still covering the form or unexpected Android window fails the test. If it stops partway through, inspect that guest and start a new test with a fresh profile. Never use personal information in this lab.

Once the driver’s settings have been verified, the lab force-stops only the installed VELOX preview for user 0. It relaunches the app without reinstalling or clearing data. A different process must show the default Guest cockpit and require explicit selection again. The same process and foreground window must survive each selection. The test rejects the synthetic name or theme in sampled Guest controls before the driver picker, then rechecks the APK version and digest. UI Automator can miss a brief image between samples, including an Android task snapshot. Inspect screen lock, Recents, power loss and physical wake separately.

UI Automator reads accessible controls through the guest terminal. The test leaves no UI dump file on the guest and keeps screen contents out of JSON. A successful recovery records `transfer_rejection_checked: true`. The report also requires `data_retention_checked: true`, `driver_side_checked: true` and `profile_restart_checked: true` for the saved profile, theme, lighting and driver side. Older reports establish only the checks present in their JSON. This test gives no assurance about PIN recovery, cloud backup, trips, maps or other private records. The ordinary `--upgrade` path skips UI interaction and returns `false` for all four checks. This is a host verification exercise. Test interrupted network transfers and the Android updater separately.

## Release evidence

The smoke test checks the guest event buffer for Android crashes and unresponsive processes before installation and after launch. Any recorded event fails the check. The first matching event distinguishes a crash from an unresponsive process. The message labels the affected process as VELOX preview, other or unknown. A mention of the app in the reason alone cannot identify the affected process. Never include raw event text, process names or IDs in a report. The lab also rejects a focused Android hang dialog. On an interactive guest you can inspect the issue and select **Wait** to diagnose recovery. Record any manual intervention separately. Repeat the check on a fresh accelerated guest before release.

[Preview CI](../../.github/workflows/preview.yml) checks KVM, SDK availability and the latest public prerelease before signing. The [release verifier](../release/preview.py) checks all six public files and keeps a separate baseline directory. The previous release must have a signed notice and a lower version code. A legacy or missing baseline blocks publication.

After signing, the ephemeral Linux runner starts API 29 then 35 for clean installs of the candidate. It repeats both boots on fresh disks for the upgrade path. On each upgrade guest it installs and launches the baseline, creates the synthetic driver and changes the display preferences and driver side. It requires rejection of a shortened APK and verifies the unchanged baseline before replacing it on the same disk using `--upgrade --check-retention`. Both guests must start in Guest mode and restore the selected driver’s preferences after an explicit switch. Each launch must pass the foreground, process, frame and guest health checks. A failed check or stuck shutdown blocks automatic tag reservation and publication. The runner prints JSON results. It does not upload AVD disks, emulator logs or unpublished signed packages. Guests have network access. Signing variables are restricted to the signing step. The stable workflow has no equivalent automated boot check yet.

The [signed emulator rehearsal](../../.github/workflows/preview-lab.yml) on branch `ci/preview-lab` runs the same checks on published alpha.4 and alpha.5. It uses only read access and the two signed x86_64 companions. It cannot qualify a newer APK. On GitHub Actions a failed gate annotates the run with the API and journey when available, the exception category and the relevant lab source lines. For Android crashes and hangs it also identifies whether the event named the preview, another process or an unknown process. Use the exact revision when following source lines. No raw emulator output or command arguments belong in the annotation.

On GitHub-hosted Linux runners, the preview and rehearsal jobs pass the runner type only to the emulator check. Before every boot the lab requires a KVM character device. If the runner has lost access since the previous boot it reapplies the initial read/write ACL for that UID only. A missing device, denied permission or failed acceleration check stops the job. Local and self-hosted users must arrange KVM access separately. The lab never switches to software mode automatically.

To run the full preview gate locally on a KVM host, use two verified release folders. This example uses the published x86_64 companions. Each run leaves its guest disks in fresh temporary directories.

```sh
python3 -B tools/lab/gate.py --folder "$ALPHA5" --tag v0.1.0-alpha.5 \
  --baseline "$ALPHA4" --previous v0.1.0-alpha.4
```

For each candidate, exercise both clean installation and upgrade on API 29 and 35. Separately test the in-app installer, denial and recovery, other retained data, setup, voice permission, local audio, navigation, calls and interrupted journeys using the [journeys](../../docs/product/user-journeys.md) and [release criteria](../../docs/quality/release-criteria.md). An ADB replacement leaves Android’s consent prompts and the in-app installer untested. Keep manual checks marked unrun until exercised.

Repeat on a [parked target panel](../../docs/quality/compatibility.md#panel-report). A guest cannot verify ARM instructions, TS7 firmware, CAN, ignition, audio routing, hands-free calls or reverse camera priority. Never use lab commands to provision a customer's car.
