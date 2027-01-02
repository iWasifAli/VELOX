# VELOX Android launcher

The default build runs as a regular Android application and advertises an optional Home activity. The [parked evaluation package](#parked-evaluation-package) has its own identity and keeps the existing Home app. No firmware changes, privileged access or overlay permissions are required. The app ID is `work.velox.launcher`.

## Build locally

Use JDK 17, Android SDK Platform 35, Build Tools 35.0.0, Platform Tools and NDK 27.0.12077973. Install the NDK with `sdkmanager "ndk;27.0.12077973"` so the release build can strip native debug information. Set `JAVA_HOME` and `ANDROID_HOME` or configure the SDK with Android Studio. The first build needs access to Gradle, Google Maven and Maven Central.

Run these commands in `android/` from a checkout with the Gradle wrapper. The build targets API 35, supports API 28 and later, and bundles native libraries for `arm64-v8a`, `armeabi-v7a` with NEON, `x86` and `x86_64`. Android extracts the selected libraries on installation. Allow space for the download and extracted files.

```sh
./gradlew --max-workers=2 :app:testReleaseUnitTest
./gradlew --max-workers=2 :app:lintRelease :app:assembleDebug
./gradlew --max-workers=2 -PversionName=1.2.3 -PversionCode=1002003 :app:assembleRelease
```

The sample release version exercises the [versioned distribution contract](../tools/release/README.md). A normal development build defaults to version 0.0.1, code 1. The release output is one unsigned file at `app/build/outputs/apk/release/app-release-unsigned.apk`. Stable signing and publication belong to the protected pipeline. Never install an unsigned or unreviewed release in a vehicle.

For a stationary test fixture, use a debug build and a device authorized for Android debugging. Verify regular launch first. Confirm access to the factory launcher, Android settings, camera and controls before choosing VELOX as Home. Keep an independent way to restore the previous Home app. Some head units lock this preference.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n work.velox.launcher/.MainActivity
```

## Parked evaluation package

**Keep the vehicle stationary throughout testing.** Use the separate **VELOX · Parked Test** app on Android 10 or newer with a matching Android ABI, 2 GB or more of RAM and OpenGL ES 3.0. These are minimum targets. No aftermarket panel is qualified for driving.

The [installation guide](../docs/quality/parked-evaluation.md) distinguishes ARM64-only previews through alpha.5 from four-ABI primary builds starting at code 6. For an x86_64-only companion, add `-PpreviewAbi=x86_64`. Keep the same artifact type when testing updates.

The evaluation package uses `work.velox.launcher.preview` and a separate signing certificate. It launches from Apps and leaves Home selection unchanged. Stable updates and account linking are disabled. The [preview manifest](app/src/parked/AndroidManifest.xml) allows user-confirmed installation and removes unattended update permission. Local settings and profiles stay separate. Uninstalling the preview removes its app data.

From `android/` with production settings unset, build an unsigned test package using the following command.

```sh
./gradlew --dependency-verification strict -PparkedPreview=true \
  -PversionName=0.1.0-alpha.6 -PversionCode=6 \
  :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

The old preview signing key is unavailable. Save needed data before removing alpha.1 and installing the new preview. Later signed previews use [automatic preview checks](UPDATES.md). Use [the parked release instructions](../tools/release/README.md#parked-evaluation) before distribution. The explicit component for a signed test installation is `work.velox.launcher.preview/work.velox.launcher.MainActivity`.

## Home and Exit

A regular build can replace the dashboard that Android opens after boot or when you press Home. First check that the factory camera, alerts and steering controls still work. In **Settings → Use VELOX as Home**, approve the system request or select VELOX in the Android Home picker. A panel that locks the launcher can still run VELOX from Apps. The parked preview cannot become the default.

- **Exit** beside the clock closes the cockpit and opens the single visible factory Home. With several factory launchers, choose one or cancel. Exit does not change the default, so the Home button can bring VELOX back.
- If the manufacturer hides or blocks the launcher, use **Android Home settings** or **Close VELOX**. Closing alone may reopen VELOX if Android still uses it as Home. To switch permanently, use **Apps → Change Android Home** and select the original launcher.
- The dock can be used during the 1.68-second sweep. The first touch skips the animation and performs its action. Reduced motion, detected travel, a call or active guidance suppress the effect. Speed stays unavailable until Android supplies a valid reading.
- You can tap Settings while the local driver list loads. If the only driver has no PIN and the list arrives mid-tap, Guest keeps the press for up to 500 ms. A completed tap opens Settings for that driver. A cancelled or expired press is discarded. VELOX never sends the gesture to a different driver.
- Measure from Android's handoff, excluding the time the head unit spends booting its OS. The dock target is 2 seconds cold and 500 ms on resume. Record launches over 4 seconds separately. See the [timing procedure](../docs/quality/performance.md). The animation length cannot establish launch time.

## First drive through the interface

- **Home** starts without an account, internet or GPS. Eight controls provide voice, dashboard, external map launch, music volume down and up, mute, play or pause and next. Choose a local or USB track in the [music library](MEDIA.md) or use the active panel player. In panel mode, Android sends media keys and a dispatch message cannot confirm playback. A fixed-volume device may require its own controls.
- **Driving controls** stay anchored below the cockpit and guidance. The dock reserves room for all eight actions before optional rows, adapts its columns to the safe width and keeps accessible action names when visible labels cannot fit. Keyboard focus has an outline. Use the control layout in Settings to **Restore order** or confirm **Restore dock defaults** to clear favorite apps as well. Driver side and other preferences stay unchanged.
- **GPS** is optional. Enable precise location for supplemental speed, measured distance, current position, route guidance and parking spot capture. An em dash means unknown speed. GPS permission alone never starts recording. Save a parking spot or destination explicitly. Recording precise positions requires separate consent for each personal trip. The dock remains available on the GPS prompt. When Android reports busy audio, the cockpit dismisses this prompt and blocks new permission requests.
- **Apps and Settings** open directly. No gear input, GPS permission, delay or parking confirmation is required. On first use, a personal driver can dismiss **Set up this panel** and return through **Welcome and setup**. The launcher lists installed activities and alternate Home apps. Up to three favorites appear first in Apps. When Home has room for shortcuts, tap a favorite, verify the selected app and choose **Open**. **Unavailable · Replace shortcut** keeps the other favorites in place. Android Home selection and Bluetooth open system settings. The dashboard exposes System Home at every width when one unambiguous system launcher is available, even without a GPS fix. A panel without such a launcher needs another way back to its factory interface.
- **Appearance** previews six local instrument styles with System, Day or Night lighting. New profiles start in Modern with Night lighting. Existing lighting choices carry forward. On wide panels with room, tap the theme name on Home to open Appearance. Choose window brightness, **Startup animation** and **Reduce motion** for this driver. Startup animation defaults to on. Turn it off to skip the emblem, sweep, spinning wheels, tire smoke and lights without changing the spoken greeting. Reduce motion always suppresses the scene. **Apply** saves the preview, **Cancel** discards it, and **Reset** previews the defaults while retaining both motion choices. Settings also controls units, driver side and dock order. Preference changes apply to the latest layout in the active driver’s DataStore, including consecutive taps while a previous change is saving. The app disables Android cloud backup.
- **[Cloud backup](BACKUP.md)** lets a linked driver preview and transfer selected settings, scenes, trip summaries, saved places and exact tracks. Each category needs separate consent.
- **Voice** uses the Android on-device recognizer when available on Android 12 or later. For Android 9 and newer panels without that recognizer, [install optional offline English](VOICE.md#install-optional-offline-english) for local controls and named AI requests. Grant microphone permission in Settings. Tap the dock orb to start or bypass a missed wake phrase. Tap Stop to cancel. See [named app requests](VOICE.md#ask-for-a-track-or-a-destination) and the [optional local startup greeting](VOICE.md#set-a-personal-greeting). Try “next song”, “turn it down”, “mute”, “pause” or “play”. To restore sound use “sound on” with offline English or “unmute” with Android recognition. Recognition ends on interruption or timeout. An unlocked personal driver with the English pack and working call detection can [enable one local wake session](VOICE.md#listen-for-a-local-wake-phrase) with a custom phrase such as “Hey Cultus” on Android 10 and newer. Cloud fallback is never automatic. [Optional voice providers](VOICE.md) include OpenAI, Gemini, Claude, Ollama and a compatible server. Test and enable one destination with explicit consent. Say its matching prefix before a supported request and confirm the proposed action on screen.

- **Drivers** manages [local drivers, optional PINs and Guest](DRIVERS.md).
- **Phone and Bluetooth** offers [paired device checks, private phone favorites, the Android dialer and an optional in-call shortcut](CALLING.md). Android or the factory app controls phone selection and calls.
- **Trips and parking** offers [manual trips, local summaries, optional GPS recording, saved destinations and a parking spot](TRIPS.md). A timer and measured distance accompany GPS speed.
- **[Offline maps](MAPS.md)** manages verified regions without an account. Plan an offline route provides local search, stops, route previews and spoken directions when a region is installed. The approved catalog is currently empty.
- **Map app** sets a preferred external navigator from installed launchers with a maps or geographic intent handler. The Maps control and local voice command use this choice. If the app disappears, select another in Settings. Android default restores system selection. VELOX sends no route or coordinates to launch the app.
- **Sound presets** controls a [session-scoped equalizer](SOUND.md) on supported local playback outputs.
- **Link driver account** opens [phone QR or email-code sign-in](PANEL_LINK.md) on configured, securely locked panels. The ordinary development build leaves linking disabled.
- **App updates** is available in Settings on builds with updater support. The [updater](UPDATES.md) requires configured public verification pins and a signed release. The ordinary development build leaves online updates disabled.

## Panel check

Open **Settings → Panel check**. Review the local firmware build, Android level, display, RAM, graphics and available handoffs. Recheck after changing permissions or connecting a phone. Results are a local snapshot. They cannot qualify a panel or certify its safety equipment.

For paired accessories, select **Settings → Phone and Bluetooth** in an unlocked driver profile. Android 12 and later require optional Nearby devices access. The Android call shortcut requires a separate phone-state permission and personal opt-in. Check the [phone guide](CALLING.md) for Bluetooth reporting limits and call handoffs.

## Offline garage

Open **Settings → My garage**. Search by make, model, generation, year, body, trim or nickname. Urdu aliases such as `کلٹس` work offline. Filter by make or year to narrow results. Choose one of the matching generations, review its year and leave the trim unspecified if needed. Search does not silently choose a trim.

- **White Honda Civic X 2016** preselects the 1.8 Oriel i-VTEC CVT.
- **White Toyota Corolla XLi 2011** selects the Pakistan E140 facelift and 1.3 VVT-i trim.
- **Silver Suzuki Cultus 2007** leaves the engine and trim open. Carburetor and EFI versions overlap that year.

Quick picks create drafts. **Add to garage** persists a car on this panel. The first saved car becomes primary. Select another saved car to edit its appearance, make it primary or remove it. Removing the primary restores the marked Civic demo until another car is selected. Each driver has a separate garage. Guest changes are temporary. Vehicle import and cloud synchronization remain separate work.

Choose **View in 3D** to preview one of six paint colors. Pick **Gloss**, **Satin** or **Matte** paint and **Bright**, **Graphite** or **Bronze** wheel faces. **Original** restores each material’s authored finish. Drag to orbit, pinch to zoom, switch lighting or reset the view. Use **Revert appearance** to keep year and trim edits while returning to the last saved look. **Discard changes** abandons the entire draft.

**Text badge** adds a make or model label to the preview. **No label** removes it. The vehicle identity and artwork description stay visible. WebP images show the original reference colors. The text badge and selected paint swatch remain visible separately. Existing garages keep their selected paint and default to the original finishes with no text label.

### Personal emblems

1. Choose a saved driver and open a saved car. Save or discard any edits first. Select **Choose local PNG**. Use a still image with a transparent background, up to 512 KiB and 1,024 pixels on each side. Guest cannot import artwork.
2. Android’s file picker can take you back to Home. Return to **My garage** and select **Review emblem**. Inspect the image, then choose **Preview on car**. Check its placement on the grille and both ends in **View in 3D**. Leave the draft without saving to keep the old look.
3. Tap **Save changes**. The primary car also uses its emblem on Home and during eligible startup animations. **Remove personal emblem** followed by **Save changes** restores the available make badge or leaves the car unmarked. The number plate and text badge have separate controls.

VELOX fits the artwork to 192 × 128 pixels, preserving proportions and stripping metadata. The resulting PNG must fit within 96 KiB. Each driver’s garage allows 512 KiB of encoded artwork. If an image fails, try a simpler transparent PNG. The app stores the normalized image in the driver’s local garage without retaining the document link or uploading the artwork. Locking the panel or switching drivers cancels a pending selection. If a picker never returns, reopen the saved car and choose **Discard pending selection**. The reader stops waiting after 10 seconds. If a file provider ignores cancellation, wait for it to finish or restart VELOX before retrying. Only one provider can read at a time.

### Vehicle previews

**Plate design** offers Islamabad, Punjab, Sindh, Khyber Pakhtunkhwa, Balochistan, Gilgit-Baltistan, Azad Jammu and Kashmir and Plain. Enter up to 12 letters A–Z and digits, with single spaces or hyphens between groups. The decorative plate appears on both bumpers in 3D and as an inset on stills. Punjab and Sindh each have a second series. See the [artwork notes](../assets/vehicles/README.md#decorative-plate-art) for the limits of these illustrations. Save changes to keep it with this car on this panel. **Clear plate** and save again to remove it. Everyone in the cabin may see your primary car’s number on Home. Use fictional numbers in screenshots.

A matching Civic X, Corolla or Cultus study requires the generation, market, year and trim specified in [artwork.json](../assets/vehicles/artwork.json). Other choices use a plainly labeled generic body preview. These are decorative models without live vehicle telemetry or manufacturer endorsement. On a wide dashboard without a primary car, a temporary Civic X marked **Demo** appears beside the dial. Save your first car or choose **Make primary** for a different one. The example never enters the garage. The Simple and Clean themes omit the background grid. On panels with enough room, the row above the dock offers shortcuts to the garage, music and sound.

A saved personal emblem takes priority over the make logo. The selected artwork appears on both ends of the 3D car and on the front grille of its reference image. The optional text label stays separate. Without a matching image, the car stays unbadged. The development pack includes [35 chrome emblem studies](../assets/vehicles/README.md). Debug includes them for local inspection. For a private parked evaluation only, add `-PpreviewEmblems=true` alongside `-PparkedPreview=true` outside CI. Stable and public prerelease builds exclude this study pack. Check both APKs after any Gradle change. Inspect `assets/garage/emblems/` with `unzip -Z1` and compare with the distribution approvals.

On an eligible cold start, one wheel revolution, two headlight pulses and a wisp of smoke follow the same 1.68-second clock as the dial. The central emblem clears before the first headlight peak. Home waits up to 67 ms for the welcome artwork, reserving another 67 ms for the first frame within the existing 1.5-second startup limit. A slow image falls back to the VELOX mark for this welcome. The grille badge loads separately. During driver selection Home can show the reference while deferring the 3D engine until the active layout is ready. A late 3D frame joins the action in progress. A tap, travel or interruption ends the opening immediately. No effect adds speed or distance. Check the [screen guide](../docs/media/guides.md#opening-the-cockpit) for a slow replay.

Return Home to see the selected paint and wheel finishes on the same bundled 3D model. The camera settles over 800 ms. Each tyre rolls around its own hub according to GPS speed and the mesh radius. The animation stops at zero, at speeds up to 0.2 m/s that can reflect GPS noise, or when the fix expires. Only the decoration uses this threshold. This preview has no gestures. Guidance takes priority. A call, listening, a locked panel or loss of focus ends the preview. **Reduce motion**, disabled Android animations, Battery Saver, low memory and reported moderate or higher thermal pressure keep the reference image available. Android 9 has no public thermal status reading. The reference image always uses its original paint.

The ten bundled GLBs share wheel-face materials with lights or trim. [The studio](app/src/main/java/work/velox/launcher/garage/Materials.kt) separates the reviewed index ranges in memory once on its renderer thread. Every geometry byte stays unchanged. Only a matching asset name and SHA-256 digest enable those ranges. Recheck wheel boundaries, authored material parameters and asset pins on every model revision. The [garage tests](app/src/test/java/work/velox/launcher/garage/GarageFinishTest.kt) verify all four wheels, unchanged geometry, label removal, old saves, temporary sessions and interrupted edits. Verify changes in both lighting modes and reset behavior on an actual panel.

Gradle's `bundleGarage` task syncs the catalog and artwork manifest from [assets/vehicles](../assets/vehicles/) and models from [web/site/public/models](../web/site/public/models/). Keep these checkout paths available during builds. Android requires no site build or network access to use the garage.

The Android renderer uses the paired Filament and gltfio 1.70.0 bindings. The proposed 1.77.3 AARs require compile SDK 37, so the current SDK 35 build uses the compatible Java bindings directly. A render worker handles one requested model, coalesces changes and stops drawing when idle. On low-RAM devices and panels reporting up to 2300 MiB, the target is capped at 640 pixels on the long edge and at most 20 redraws per second. Other devices cap the long edge at 1280 pixels. Active low-memory pressure, unsupported OpenGL ES or rendering failures retain access to the reference image. Home uses the same size limits and targets at most 15 or 24 frames per second respectively while the camera settles or the wheels roll. These are scheduling limits. Verify actual frame rates, thermal cutover, camera priority and first-frame response on a physical panel.

## Safety and qualification

Starting with 0.1.0-alpha.2, cockpit access is independent of speed and location. Losing GPS can interrupt location data, but it leaves an open editor usable. The original 0.1.0-alpha.1 test APK still has its older GPS check. Android Automotive or a panel manufacturer may restrict activities independently. Respect those restrictions. Stop safely before any task that demands attention. Keep the test release on a stationary rig until the panel is qualified.

Run the [acceptance journeys](../docs/product/user-journeys.md) on a stationary rig. Test permission denial, stale fixes, movement, calls, focus loss, reverse takeover, external app return and process restart. Compare portrait and landscape layouts and both driver sides, including a 2 GB panel. Record hardware, firmware and results following the [qualification protocol](../docs/quality/performance.md).

## Remaining work

Dedicated vehicle artwork beyond the Civic X, 2011 Corolla XLi and Cultus is deferred. All three studies still need visual and rights approval. Licensed badges, additional wheel geometry, approved map coverage, live provider checks, factory audio and phone handoffs, and hosted services need separate validation. Track the [release gates](../docs/quality/release-criteria.md) against a single signed candidate.

## Local verification

The [main Android job](../.github/workflows/main.yml) runs the full debug and release test suites before website deployment. From `android/`, reproduce those checks with strict Gradle dependency verification. For a focused rerun, the second command exercises the Compose dashboard and package-session recovery on simulated APIs 29 through 35. Robolectric resolves its Android runtimes on first use. Keep them cached for offline reruns.

```sh
./gradlew --no-daemon --dependency-verification strict \
  :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
./gradlew --dependency-verification strict --max-workers=2 :app:testDebugUnitTest \
  --tests '*DashboardJourneyTest' --tests '*StartupHandoffTest' --tests '*InstallerRecoveryTest'
```

Each dashboard test body has a 60-second limit per API. If a run stalls, keep the failing SDK, assertion and stack trace from the debug report before rerunning. A repeat pass alone cannot rule out an intermittent failure.

The ordinary unsigned development APK has no update pins. To rehearse package inspection, signing, alignment and signed manifest verification, use the disposable keys generated by the [release smoke test](../tools/release/README.md). Run it from a clean shell with JDK 17, Python 3.11 or newer, Android SDK tools, OpenSSL and GNU binutils available. It builds an isolated copy and never publishes an update.

```sh
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"
python3 ../tools/release/smoke.py
```

Review `app/build/reports/tests/testReleaseUnitTest/index.html`, `app/build/reports/tests/testDebugUnitTest/index.html` and `app/build/reports/lint-results-release.html`. Keep the signed test package separate from production keys and distribution. Simulated package sessions cannot certify an OEM installer, and the local activity tests cannot certify the panel's physical controls, display or factory takeover.
