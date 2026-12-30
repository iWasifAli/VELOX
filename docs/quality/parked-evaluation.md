# VELOX parked evaluation

[Download the signed test APK](https://velox-sepia-pi.vercel.app/download) · [View the prerelease and checksums](https://github.com/iWasifAli/VELOX/releases)

**Keep the car parked throughout the evaluation.** Leave the factory launcher, warnings and camera available. Exit VELOX before driving. No head unit has passed driving qualification. Skip the installation if the panel requires a firmware change or disabling a safety control.

## Install and open

The signing key changed after alpha.1. Save needed local data before removing a legacy version. Android clears the preview's data on removal. New builds check for [preview updates](../../android/UPDATES.md) automatically by default.

1. Check Android Settings for Android 10 or newer, a 64-bit ARM operating system, at least 2 GB of RAM and OpenGL ES 3.0. Some head units have 64-bit processors with a 32-bit Android installation. Those cannot install this build.
2. Save `velox-preview.apk` from the download page. Compare the file size, SHA-256 and signing certificate with the values on the [release](https://github.com/iWasifAli/VELOX/releases). For desktop verification, save the checksum file alongside it and use the commands below with [Android Build Tools](https://developer.android.com/tools/apksigner).
3. Open the APK from Files. Allow installation from that source only if you trust it. Remove the permission afterward. Do not override an integrity or signature warning.
4. Open **VELOX · Parked Test** from Apps. The package is `work.velox.launcher.preview`. Your existing Home app stays selected. The test uses its own local data and gets no production updates.

```sh
sha256sum -c velox-preview.apk.sha256
apksigner verify --verbose --print-certs velox-preview.apk
```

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
2. Run `adb devices` and `adb shell getprop ro.product.cpu.abi`. Use the public `velox-preview.apk` for `arm64-v8a`. Use the separately supplied `velox-preview-x86_64.apk` for `x86_64`. If multiple devices are attached, insert `-s SERIAL` after `adb` in each command.
3. Drag the matching APK into the running emulator or install it from the download directory. For an x86_64 image use the commands below. Substitute the ARM64 filename on ARM devices.

```sh
adb install -r velox-preview-x86_64.apk
adb shell am start -W -n work.velox.launcher.preview/work.velox.launcher.MainActivity
```

The separate test package launches from Apps where the system image permits regular activities. Some Automotive launchers filter the app list. If the image blocks third-party activities, use an unlocked, parked Automotive test image that supports them. In alpha.2 a simulated or missing fix never blocks the controls. Mock data may be excluded from the speed readout. No physical panel qualification or reliable in-car microphone test can be inferred from the emulator.
