**Parked evaluation only. Keep the vehicle stationary throughout installation and use.** No panel has been qualified for driving. Preserve access to the factory launcher, reversing camera, warnings and vehicle instruments.

## Try the dashboard

1. Check for Android 10 or newer, a 64-bit ARM operating system, 2 GB or more RAM and OpenGL ES 3.0. Compatibility with individual aftermarket panels is unverified.
2. Download `velox-preview.apk` below. Compare the APK checksum and signing certificate with the values in this release. Use Android’s installer and open **VELOX · Parked Test** from Apps.
3. Start with a local profile. Try the six themes, voice orb and garage while parked. Select a regional plate style and enter a fictional example. Allow precise GPS for parking confirmation. Some features require supported panel hardware, a local speech pack, other installed apps, or your own AI provider configuration.
4. Uninstall the test app in Android Settings to remove its local data.

This prerelease has a separate app identity. It cannot become the Android Home app. Hosted account linking and stable automatic updates are disabled. The garage includes three original vehicle studies that still need trim and licensing review. Offline navigation regions are pending approval.

## Verify the file

| Field | Value |
|---|---|
| Version | 0.1.0-alpha.1 (1) |
| Package | `work.velox.launcher.preview` |
| APK SHA-256 | `c78e45d691e7c91f11f949174fb58dd963407376f5e649fbd67a77a4a1e98d4a` |
| Signing certificate SHA-256 | `24e23208e9f7c9b35d10dcd3df7e4283fde369877d7fcf96173bb94e99a6eea0` |

With both assets saved in the same folder, run `sha256sum -c velox-preview.apk.sha256`. Use Android Build Tools to run `apksigner verify --verbose --print-certs velox-preview.apk`.
