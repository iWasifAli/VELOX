# VELOX screen guides

[Back to the README](../../README.md#video-demos) · [Original cockpit tour](cockpit-tour.md)

These silent walkthroughs use screens captured at each step. Chapter names and timings below match the MP4 files. Pause to inspect small text. Edits are paced for reading. The videos do not measure loading or response times.

## Opening the cockpit

[Watch the Civic X startup](civic-plate.mp4) · 8 seconds

| Time | Chapter | What happens |
|---|---|---|
| 0:00 | Opening at normal speed | The chrome Honda mark fades before the first headlight peak. The dial sweeps to full scale, the wheels turn once and the headlights pulse twice. |
| 0:02.5 | One-third speed replay | Follow the smoke from the front tire. The grille badge stays above the sample Punjab registration. A dash on the dial means there’s no reliable GPS speed. |

The clip uses fixed-time frames of the native Android 10 dashboard in Robolectric with the animated Civic X reference image. The 1280 × 720 capture and timing strip form a 1280 × 800 H.264 video at 30 fps. It demonstrates the 1.68-second animation separately from startup eligibility, audio, 3D rendering and hardware performance. The [earlier cockpit recording](cockpit-opening.mp4) shows the default VELOX welcome and the previous reveal timing. Public builds omit the unapproved emblem studies.

## Civic X in 3D

[Watch the Civic X study](civic-ignition.mp4) · 12 seconds

| Time | Chapter | What happens |
|---|---|---|
| 0:00 | Original timing | The camera settles. All four wheels turn once, the front lights pulse twice and smoke lifts away from the tire. |
| 0:03 | One-fifth speed replay | Watch the wheel hubs stay centered, the light follow the front housings and the grille badge remain visible after the effects fade. |

This 920 × 544 study combines 52 poses computed by the Android app with the website’s Three.js studio lighting. It uses the split Android Civic X mesh, the development Honda badge, a sample Punjab plate on the Android bumper mounts and the Android light and smoke overlay rendered at fixed times. The backdrop is a studio view. The clip checks placement and timing. Android’s Filament renderer and panel performance still need device testing.

## Check a saved APK

[Watch the download check](check-apk.mp4) · 32 seconds

The local [download page](../../web/site/src/Download.tsx) runs in Chromium with alpha.5 metadata. The first example uses an Android 10 panel reporting only ARMv7. The second represents a different panel that supports ARM64. Enter the values reported by your own device. Changing a form entry cannot add processor support.

| Time | Chapter | What happens |
|---|---|---|
| 0:00 | Before you install | Start with the parked preview. Check the Android version and processor listed on the download page. |
| 0:04 | Check the panel | Open the compatibility check. Use Android’s system values from the head unit. |
| 0:08 | Android 10 | Android 10 reports API level 29. The manufacturer’s firmware label is a separate number. |
| 0:12 | ARMv7 only | This example panel cannot use the ARM64-only alpha.5 APK. The download link disappears. |
| 0:16 | An ARM64 panel | A different panel reports arm64-v8a. The screen checks the API and processor. Hardware testing comes next. |
| 0:20 | Check the file | Already have the APK? Select your saved file to compare it with the preview on this page. |
| 0:24 | Incomplete file | This copy was cut short. Keep the installed app and get a fresh download. |
| 0:28 | Matching bytes | The original alpha.5 file matches the expected size and SHA-256. Installation still requires a compatible panel. |

The truncated input is the first 1 MiB of the published alpha.5 ARM64 preview. The original is 87,488,024 bytes. Both checks ran locally. See [parked evaluation](../quality/parked-evaluation.md) to verify a signed download and record a real Package Manager result.

## Customize the cockpit online

[Watch the driver settings editor](driver-settings.mp4) · 33 seconds

Chromium runs the development [account page](../../web/site/README.md) with a synthetic driver and local service responses. This example illustrates two separate saves to a cloud account. The next example uses a different profile to demonstrate restore protection.

| Time | Chapter | What happens |
|---|---|---|
| 0:00 | Your saved look | Open Cockpit settings in the linked account. This driver starts with Elegant at night. |
| 0:03 | Choose a theme | Switch to Futuristic. The miniature dial shows the proposed design. |
| 0:06 | Set the light | Choose Day and full brightness. The change stays in the editor until you save. |
| 0:09 | Compare both looks | Review the original and the proposed settings. Save the new look to the cloud. |
| 0:12 | Driving controls | Open the dock editor. This profile starts in miles with the driver on the right. |
| 0:15 | Change the units | Choose kilometers. The other driver settings stay in place. |
| 0:18 | Switch sides | Select Left. The dock mirrors each row to keep controls within reach. |
| 0:21 | Select Voice | Choose the voice shortcut to move it closer to the driver. |
| 0:24 | Move it first | Move Voice earlier. It now leads the first row, ahead of Home. |
| 0:27 | Check the order | Compare all eight positions before saving the new layout. |
| 0:30 | Two saved changes | The account shows the new look and control order. Review and restore each category on the linked panel. |

## Restore a newer theme on Android

[Watch the panel restore](panel-restore.mp4) · 33 seconds

A 1280 × 720 Android 10 [Compose simulation](../../android/app/src/testDebug/java/work/velox/launcher/sync/ConnectedSettingsTest.kt) uses a test account, simulated cloud responses and the still vehicle reference. Another device changes Sport to Elegant before the driver confirms. The edit sequence skips a separate local-write interruption covered in the test. The final confirmation applies the exact reviewed version without another upload.

| Time | Chapter | What happens |
|---|---|---|
| 0:00 | Start in Modern | Open Settings on the unlocked dashboard. |
| 0:03 | Find Cloud backup | Choose Cloud backup in the settings grid. |
| 0:06 | Choose a category | Select Appearance to manage the theme separately. |
| 0:09 | Grant access | Allow appearance backup for this panel. |
| 0:12 | Review your copies | Automatic upload is a separate choice. |
| 0:15 | Review revision 6 | The panel offers Sport in Night mode. |
| 0:18 | Check before applying | Another device saves a new theme before confirmation. |
| 0:21 | A newer copy arrived | The panel keeps the existing look and asks for a fresh review. |
| 0:24 | Review revision 7 | The newest copy is Elegant. Review it again before restoring. |
| 0:27 | Restore confirmed | The new theme is saved locally without a duplicate upload. |
| 0:30 | Back to the cockpit | Elegant is active. The eight controls stay in place. |

## Evidence boundaries

The captions and screen sequences come from local tests. The [2 GB lab](../../tools/lab/README.md) separately checks signed emulator upgrades on Android 10 and 15. The README’s Elegant Day screenshot was taken on the Android 10 emulator after upgrading from alpha.4 to alpha.5. Live accounts, physical head units, vehicle signals and reverse camera behavior require separate checks.

The download, web settings and restore guides are 1600 × 900 H.264 video at 24 fps with embedded chapter markers. Screen content belongs to the development build. Vehicle artwork remains subject to [review](../../assets/vehicles/artwork.json). See `third-party/README.md` for font and trademark notices.
