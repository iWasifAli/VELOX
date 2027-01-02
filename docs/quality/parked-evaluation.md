# VELOX parked evaluation

[Download the signed test APK](https://velox-sepia-pi.vercel.app/download) · [View the prerelease and checksums](https://github.com/iWasifAli/VELOX/releases)

**Keep the car parked throughout the evaluation.** Leave the factory launcher, warnings and camera available. Exit VELOX before driving. No head unit has passed driving qualification. Skip the installation if the panel requires a firmware change or disabling a safety control.

## Install and open

The signing key changed after alpha.1. Save needed local data before removing a legacy version. Android clears the preview's data on removal. New builds check for [preview updates](../../android/UPDATES.md) automatically by default.

1. Confirm Android 10 or newer (API 29+), at least 2 GB of RAM and OpenGL ES 3.0. Use the panel's Android ABI list in the optional compatibility check. Previews through alpha.5 require `arm64-v8a`. The primary build from code 6 also packages `armeabi-v7a` with NEON, `x86` and `x86_64`. Verify NEON separately on 32-bit ARM. A matching ABI alone cannot establish support.
2. Save `velox-preview.apk` from the download page. Choose **Check downloaded APK** when available and select the saved file. It compares size and SHA-256 locally with the version on the page. A match confirms file contents only. Verify the signing certificate on the [release](https://github.com/iWasifAli/VELOX/releases) separately. If the bytes differ, stop and download the correct version again. For desktop verification, save the checksum file alongside it and use the commands below with [Android Build Tools](https://developer.android.com/tools/apksigner).
3. Open the APK from Files. Allow installation from that source only if you trust it. Remove the permission afterward. Do not override an integrity or signature warning.
4. Open **VELOX · Parked Test** from Apps. The package is `work.velox.launcher.preview`. Your existing Home app stays selected. The test uses its own local data and gets no production updates.

```sh
sha256sum -c velox-preview.apk.sha256
apksigner verify --verbose --print-certs velox-preview.apk
```

## If Android reports a package parsing problem

A vendor firmware label or processor name cannot establish the Android API or app ABI. Check both with a device info app or the commands below on an authorized computer connected to the panel. If several targets are attached, specify the correct serial using `adb -s SERIAL`.

```sh
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abilist
adb shell grep -w neon /proc/cpuinfo
```

On a TS7 reporting ARMv7, an ABI list containing only 32-bit ARM rules out the alpha.5 panel file. Verify the downloaded byte count and hash before retrying. A partial download, an HTML error page or an older OS can also produce this dialog. Use the original APK in local storage and leave enough space for Android to extract its libraries. Keep the current installation and avoid firmware changes. If installation still fails on a compatible, verified file, record the exact Package Manager failure from a controlled parked installation and redact identifiers.

### Compare a signed preview with an authorized panel

From the repository root, use Python 3.12, JDK 17, Android SDK Platform Tools, Build Tools 35.0.0 and GNU binutils on your computer. With the vehicle stationary, use a computer already authorized for ADB. Set `PANEL_SERIAL` locally to the one intended device. Use the exact version on the download page and the local copy of the primary APK. For the alpha.5 example, run

```sh
python3 tools/release/panel_check.py --serial "$PANEL_SERIAL" --tag v0.1.0-alpha.5 --apk ./velox-preview.apk
```

The [check](../../tools/release/panel_check.py) verifies the preview identity, signing certificate, alignment and packaged libraries before it queries the target. By default it reads the API level, supported ABIs and, when needed, CPU features. It never installs, uninstalls, changes settings or includes the serial or raw CPU information in its JSON report. Compare `apkSha256` with the download page.

| Result | What to do |
|---|---|
| `unsupported-api` or `unsupported-abi` | Keep the current setup. The signed preview cannot run on the reported configuration. |
| `check-panel` or `check-neon` | Verify the Android API, architecture or ARMv7 NEON support independently. |
| `api-abi-match` | Continue the parked checks above. This result covers API and processor support only. Storage, firmware policy, installed signer and safe operation still need separate evidence. |

### Check the copy saved on the panel

If the installer reports a parsing problem, the computer and the panel may have different copies. To compare the saved file with the verified computer copy, add **`--check-download`** to the same command. Wait for the download to finish first.

```sh
python3 tools/release/panel_check.py --serial "$PANEL_SERIAL" --tag v0.1.0-alpha.5 --apk ./velox-preview.apk --check-download
```

This optional step reads only `/sdcard/Download/velox-preview.apk` as seen by the Android shell, usually for user 0. It compares file size and SHA-256 on the panel without copying the APK back or listing other downloads. It omits the panel file’s digest and filesystem details from the report. For another user, removable storage, a work profile or a browser-renamed copy, use **Check downloaded APK** on the website and select the exact file you intend to open.

| `download` | What to do |
|---|---|
| `match` | The bytes matched at check time. Read the separate API and ABI result. An intact alpha.5 APK still cannot run on an ARMv7-only installation. |
| `wrong-size` or `checksum-mismatch` | Do not install that file. Confirm the version, download it again and repeat the check. |
| `changed` | File details changed during the read. Wait for the transfer to finish and recheck. |
| `unconfirmed` | The file or a required Android command was unavailable or returned an unexpected response. Use the website file check. Keep existing Android permissions intact. |

Exit code 0 requires `api-abi-match` and, when requested, a matching download. A mismatch or uncertain result returns 1. A failed local verification, capability query or tool setup returns 2. Neither check installs the APK or predicts Android’s installer decision.

## Try the cockpit

- Start without an account. Check that all eight controls fit and that Android Home returns to the factory launcher. Stop if factory controls, audio warnings or the camera become unavailable.
- Starting with alpha.2, open Settings, Apps and My garage with location denied. No parking prompt or delay should appear. Tap **Enable GPS** if you want supplemental speed. An em dash indicates unknown speed. Alpha.1 still required a stationary fix.
- Open **Settings → Panel check** and record which features your unit supports. Choose a local driver. Try a theme in **Appearance** and a car in **My garage**. Use a fictional plate number. Return to Apps and reopen VELOX to check saved settings.
- Try the voice orb with “volume down”. Android 10 and 11 require the [optional English speech pack](../../android/VOICE.md#install-optional-offline-english). Local wake listening also needs the pack. Keep the assistant off when you do not want the microphone active. Test a greeting with **Preview** in **Welcome greeting**.
- When testing an installed media or map app, review the exact recognized title or destination before sending it. Stop navigation and close the test app before leaving the parking spot. Connected VELOX accounts and stable updates are disabled.

## Remove or report

Remove the package under **Android Settings → Apps → VELOX · Parked Test → Uninstall**. Uninstalling clears its local data. Delete downloaded copies from Files separately.

A useful report includes the APK version, panel model, Android version, memory, display size, action, expected behavior and what happened. Exclude credentials, plates, names, trips, QR codes and exact locations. For formal qualification use the [panel report](compatibility.md#panel-report) and [release criteria](release-criteria.md).

## Android Studio Automotive emulator

Use an Android Automotive OS virtual device on API 29 or newer with at least 2 GB of RAM and OpenGL ES 3.0. This tests a regular Android activity running in a parked vehicle. The phone projection simulator for Android Auto uses a different application model.

1. In Android Studio, open **Device Manager**, start the Automotive device and wait for it to finish booting. Use the Android SDK Platform Tools directory or add it to your terminal path.
2. Run `adb devices` and `adb shell getprop ro.product.cpu.abi`. Use the matching primary APK or the separate `velox-preview-x86_64.apk` for an x86_64-only test. If multiple devices are attached, insert `-s SERIAL` after `adb` in each command.
3. Drag the matching APK into the running emulator or install it from the download directory. For an x86_64 image use the commands below. Substitute the primary filename for a compatible panel build.

```sh
adb install -r velox-preview-x86_64.apk
adb shell am start -W -n work.velox.launcher.preview/work.velox.launcher.MainActivity
```

The separate test package launches from Apps where the system image permits regular activities. Some Automotive launchers filter the app list. If the image blocks third-party activities, use an unlocked, parked Automotive test image that supports them. In alpha.2 a simulated or missing fix never blocks the controls. Mock data may be excluded from the speed readout. No physical panel qualification or reliable in-car microphone test can be inferred from the emulator.
