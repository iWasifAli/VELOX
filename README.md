<div align="center">

<img src="web/site/public/mark.svg" width="64" alt="">

# VELOX · Android Car Launcher

**A customizable cockpit for aftermarket Android head units.**

Six dashboard themes · Eight one-touch controls · A 3D garage for cars on Pakistani roads

[![License](https://img.shields.io/badge/license-Apache_2.0-4584ff?style=flat-square)](LICENSE)
[![Parked preview](https://img.shields.io/badge/preview-parked_evaluation-7953cf?style=flat-square)](docs/quality/parked-evaluation.md)
[![Android](https://img.shields.io/badge/preview-Android_10%2B-16806b?style=flat-square)](docs/quality/compatibility.md)
[![Spec Kit](https://img.shields.io/badge/Spec_Kit-17_features-4584ff?style=flat-square)](docs/product/requirements.md)

[**Download preview**](https://velox-sepia-pi.vercel.app/download) · [**Watch demos**](#video-demos) · [Themes](#six-dashboard-themes-day-and-night) · [Garage](#pakistan-vehicle-catalog) · [Quick start](#quick-start) · [Spec Kit](#product-specifications) · [Handoff](handoff.md)

<a href="docs/media/civic-plate.mp4"><img src="docs/media/android-cockpit.png" width="100%" alt="VELOX Modern Night on a simulated Android 10 screen with a Civic X, both headlights lit, the Honda badge on the grille and a sample Punjab plate. Open the startup video."></a>

[**▶ Watch the cockpit open**](docs/media/civic-plate.mp4) · [**See the Civic in 3D**](docs/media/civic-ignition.mp4) · [**Take the full tour**](docs/media/velox-tour.mp4) · [**Visit VELOX**](https://velox-sepia-pi.vercel.app/)

</div>

> [!IMPORTANT]
> **The [signed preview](https://velox-sepia-pi.vercel.app/download) is for parked evaluation.** Keep the factory Home screen, camera, warnings and controls accessible. No head unit has passed qualification for driving. Check [panel compatibility](docs/quality/compatibility.md) and follow the [installation guide](docs/quality/parked-evaluation.md).

## Android cockpit

Open VELOX from Apps on the panel’s existing Android system. Start with a local profile, choose your car in **My garage** and tap the current theme to change the instruments. Your eight dock controls stay in place. A dash on the dial means there’s no reliable speed reading.

| Modern · Night | Elegant · Day |
|:---|:---|
| [![Native Android settings with a new appearance available in Cloud backup](docs/media/settings-grid.png)](docs/media/panel-restore.mp4) | [![Android 15 emulator after upgrade and restart with the Elegant dial on the right and Voice at the right end of the dock](docs/media/upgrade-day.png)](docs/quality/compatibility.md#signed-upgrade-checks) |
| **Settings** · A linked panel can flag a newer cloud copy without changing the dashboard. | **After an upgrade and restart** · Android 15 opened in Guest. Selecting the driver restored Elegant Day and all eight mirrored controls. |

The main image shows the native Android 10 dashboard on a simulated 1280 × 720 panel. The Civic X uses its animated reference image and development artwork. Public builds omit the bundled Honda emblem. In this development build, a saved driver can add a personal transparent PNG in **My garage**. Compatible panels can render the selected car in 3D. The [cockpit walkthrough](docs/design/cockpit-flow.md) covers setup and the daily controls.

## Video demos

The dial sweeps to full scale as the chrome emblem catches the light. The emblem fades before the first headlight flash reaches full brightness, leaving most of the wheel turn in view. Smoke lifts from the front tire as the headlights flash twice. The badge stays on the grille. A tap ends the opening and performs the selected action.

| [▶ Civic X startup · 0:08](docs/media/civic-plate.mp4) | [▶ Civic X in 3D · 0:12](docs/media/civic-ignition.mp4) |
|:---|:---|
| [![Android cockpit with the Civic’s first headlight flash, Honda grille badge and Punjab plate](docs/media/civic-plate.webp)](docs/media/civic-plate.mp4) | [![Civic X model with the Honda badge on its grille and both headlights illuminated](docs/media/civic-ignition.webp)](docs/media/civic-ignition.mp4) |
| **Android 10 simulation** · Watch the 1.68-second sweep at full speed, then inspect the animated reference image at one-third speed. | **Three.js study** · Inspect the Android mesh, wheel movement and lighting overlay at one-fifth speed. The Honda emblem is development artwork. |

Both demos show local work. The [recording notes](docs/media/guides.md#opening-the-cockpit) explain which renderer produced each view.

The [earlier cockpit demo](docs/media/cockpit-opening.mp4) shows the default VELOX welcome. The new driver demo uses a sample Punjab plate and a local Honda emblem study. Public APKs omit unapproved artwork. The videos use fixed animation times and cannot measure panel startup speed.

**Home and Exit** · On [Home-capable builds](android/README.md#home-and-exit), choose **Settings → Use VELOX as Home** and approve the Android prompt once. Tap **Exit** beside the clock to open the factory dashboard for this session. **Apps → Change Android Home** restores your preferred default. The parked preview remains an ordinary app.

The short guides use captured screens, chapter markers and on-screen instructions. Select a preview to open the MP4. [Read all steps and recording details](docs/media/guides.md).

| [01 · Check an APK](docs/media/check-apk.mp4) | [02 · Edit the cockpit](docs/media/driver-settings.mp4) | [03 · Restore on Android](docs/media/panel-restore.mp4) |
|:---|:---|:---|
| [![Download page refusing an ARMv7 mismatch](docs/media/check-apk.webp)](docs/media/check-apk.mp4) | [![Changing the theme and lighting in the browser](docs/media/driver-settings.webp)](docs/media/driver-settings.mp4) | [![Elegant Night on the restored Android dashboard](docs/media/panel-restore.webp)](docs/media/panel-restore.mp4) |
| **0:32** · Compare two processors and catch a partial download. | **0:33** · Change lighting, units, driver side and the dock order. | **0:33** · See an outdated restore stop, then apply the newer theme. |

### Where these features run

- **Parked preview** · The alpha.5 panel APK is ARM64-only. The separate x86_64 companion is for emulators. The local follow-up build also packages ARMv7 with NEON and both x86 targets. Check the exact [release](https://github.com/iWasifAli/VELOX/releases) before installing.
- **Connected development builds** · [Cockpit settings](web/site/README.md) and [Cloud backup](android/BACKUP.md) require a linked driver and configured services. Allow each category separately. Opted-in manual changes can queue offline and upload on reconnect. The driver can separately [receive future changes](android/BACKUP.md#receive-future-settings) to appearance or controls while Settings is open. Conflicts and deletions require review. The parked preview has no account service.
- **Local driving features** · Try [USB and local music](android/MEDIA.md), [voice commands](android/VOICE.md) and [drive scenes](android/SCENES.md) without an account. Use an external maps app while the approved offline catalog is empty. Check factory functions on your own hardware.

<details>
<summary><strong>More videos · Full tour, day and night, 3D garage and voice</strong></summary>

[**Full tour · 6:56**](docs/media/velox-tour.mp4) · [Jump to a chapter](docs/media/cockpit-tour.md) · 31 MB

The original tour follows one driver from setup through the garage, daily controls, voice, sharing and updates. It combines earlier Android 15 captures, browser sessions and labeled simulations. The short guides above show newer screens.

| [Themes and lighting](docs/media/cockpit.mp4) | [Garage search, orbit and paint](docs/media/garage.mp4) |
|---|---|
| [![Website theme comparison](docs/media/cockpit-preview.webp)](docs/media/cockpit.mp4) | [![Interactive paint preview on a Civic X](docs/media/garage-preview.webp)](docs/media/garage.mp4) |

[**Two-color voice orb · 0:11**](docs/media/voice.mp4) uses simulated speech levels. Cyan follows the driver. Violet marks processing and the response.

</details>

**Resuming development?** Start with [handoff.md](handoff.md) for the current checkpoint, test evidence, requirement status, blockers and exact next step.

### Voice on the panel

- **Push to talk.** Grant microphone access in Settings. Tap the two-color orb in the **Voice** button, even if the wake phrase was missed. An enabled steering-wheel button also works. Install the [English pack](android/VOICE.md#install-optional-offline-english) on Android 10 and 11. Android 12 and newer can also use compatible on-device recognition. The regular app supports Android 9. The parked preview requires Android 10 or newer.
- **Local wake phrase.** On Android 10 and newer, park, unlock and [set a phrase](android/VOICE.md#listen-for-a-local-wake-phrase) such as “Hey Cultus”. The English pack, working call detection and a personal profile are required. Start a visible session and wait for **Listening** after the phrase. Sessions last one command or up to five minutes. Named AI requests after wake require a separate opt-in for that session.
- **[Personal welcome](android/VOICE.md#set-a-personal-greeting).** Preview your spoken name with a time-based greeting, a soft ascending chime and one of eight calm seat belt reminders. Available with a local English voice on Android 10 and newer.
- **[Music and navigation requests](android/VOICE.md#ask-for-a-track-or-a-destination).** Try “Play music Blue River on Spotify” or “Take me home”. Check the recognized request before sending a title to Spotify, YouTube or YouTube Music, or a destination to Google Maps. App support varies.
- **Optional AI suggestions.** With either local recognizer, [choose, test and enable one provider](android/VOICE.md#choose-one-provider) with explicit consent. Use its spoken prefix, such as “Ask OpenAI”. Gemini, Claude, Ollama and OpenAI-compatible endpoints are also supported. The panel sends the recognized words for one supported request directly to the selected provider. Audio stays local. Provider charges and retention rules may apply. Confirm the proposed volume, mute, local playback, dashboard or map-app action on screen within 15 seconds or it expires. Providers cannot place calls, edit routes or control the vehicle.

## Quick start

Use Node.js 24 and npm. No API keys or Android SDK are needed to explore the website.

```sh
git clone https://github.com/iWasifAli/VELOX.git
cd VELOX/web/site
npm ci
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
```

Open [the local website](http://127.0.0.1:5173). Select **Preview themes** to try Modern, Clean, Futuristic, Elegant, Simple and Sport. Use the sun or moon button to compare the same layout in different lighting. Select **Garage** to search the catalog.

| Route | What to try |
|---|---|
| `/` | Change the car color, inspect features and compare dashboard themes |
| `/garage` | Search by make, year, variant or nickname. Customize and save a local preview |
| `/download` | Check Android API and processor compatibility, verify a saved APK and review installation steps |
| `/signup` and `/login` | Request and verify a one-time email code when Supabase is configured |
| `/account` | Edit cockpit settings, review cloud conflicts and usage, revoke panels, export or delete account data and sign out |
| `/scan` | Start the camera, upload a QR image or paste a first-party invitation |
| `/passenger/` | With a valid invitation and driver approval, request songs from a shared collection |

The [website setup guide](web/site/README.md) covers Vercel hosting, camera access, email delivery and release verification. Account and QR approvals require the configured services. Serve the [passenger interface](web/passenger/README.md) alongside the website for connected music sessions. Keep service-role credentials and signing keys out of browser builds.

## Six dashboard themes, day and night

The Android dashboard and website share **Modern**, **Clean**, **Futuristic**, **Elegant**, **Simple** and **Sport**. Day and night palettes adapt each style for different cabin lighting.

<details>
<summary><strong>Compare all twelve previews</strong></summary>

<img src="docs/media/themes.png" width="100%" alt="Modern, Clean, Futuristic, Elegant, Simple and Sport cockpit previews in daylight and night lighting">

</details>

The gallery shows the website, with night on the left and day on the right. In Android’s **Settings → Appearance**, preview a style, adjust brightness and choose **Apply** or **Cancel**. **Startup animation** is on by default. Turn it off to skip the logo, dial sweep and car effects while keeping your greeting. **Reduce motion** takes priority on that panel. Drivers who share Appearance can also change the startup choice in the web dashboard. The dock keeps its assigned order. The dashboard clock and route arrival times follow Android’s 12- or 24-hour clock. The departure brief uses the panel’s regional temperature unit. Set distance units separately.

<details>
<summary><strong>See the startup controls on Android and the web</strong></summary>

![Android cockpit design showing independent switches for Startup animation and Reduce motion beside a live instrument preview](docs/media/startup-android.png)

| Edit the shared appearance | Review before saving |
|:---|:---|
| ![Web dashboard with Elegant at night and the startup animation on](docs/media/startup-setting.png) | ![Cloud review turning off the animation while keeping the same theme, lighting and brightness](docs/media/startup-review.png) |

The Android screenshot uses a simulated 1024 × 600 panel. The browser screenshots use a test account. The [backup guide](android/BACKUP.md) explains how to choose which panels receive updates.

</details>

## Pakistan vehicle catalog

The [bundled catalog](assets/vehicles/README.md) has **35 makes, 213 make/model pairs, 402 series entries and 1,341 variant choices**. Search includes locally assembled cars, imports, chassis codes, nicknames and selected Urdu aliases. A trim repeated across generations counts once per entry. Editorial year ranges extend through 2025.

<img src="docs/media/garage.jpg" alt="VELOX Three.js garage showing a white 2016 Honda Civic X 1.8 Oriel beside local vehicle search and paint controls" width="100%">

| Try this search | What to look for |
|---|---|
| `Civic X 2016 1.8 Oriel` | Select the tenth-generation Honda Civic 1.8 Oriel i-VTEC CVT in white |
| `Corolla 2011 XLi` | Choose the Pakistan E140 facelift and XLi 1.3 VVT-i to see the [dedicated study](assets/vehicle-art/corolla-2011.md) |
| `Cultus 2007` or `کلٹس 2007` | Compare the carburetor and EFI series. The silver quick pick leaves the engine and trim unspecified |
| `Indus Corolla` | Find the Toyota Corolla E100 by its familiar local name |
| `Alto 2020` | Compare local and imported Suzuki models before choosing a variant |

### Three.js studio

Choose **3D view** in the browser garage. Drag to orbit, pinch or scroll to zoom, or use the arrow keys, plus, minus and Home. **Reset view** returns to the front quarter. Try Gloss, Satin or Matte paint, change the wheel finish on compatible models and add a removable text badge. Without WebGL the lightweight poster retains its original colors.

**Number plates** work on every dedicated and generic vehicle. Choose Islamabad, Punjab, Sindh, Khyber Pakhtunkhwa, Balochistan, Gilgit-Baltistan, Azad Jammu and Kashmir or Plain. Try the white Punjab or yellow Sindh option for a different series. Use up to 12 characters including spaces or hyphens. Android saves the plate locally with each car. The website uses it only for the current preview.

![Nine VELOX regional plate illustrations using the same fictional example](docs/media/plate-styles.png)

The [plate illustrations](assets/vehicles/README.md#decorative-plate-art) vary by region and series. On Android, Home shows the plate on the car while 3D loads. The garage keeps a larger preview for checking the number. The development build places the brand’s chrome logo on the grille and rear. A separate optional text label can show the make or model. Public builds omit marks without distribution approval.

**Bring your own emblem on Android.** Open a saved car in **My garage** and tap **Choose local PNG**. Return to the garage, select **Review emblem**, then **Preview on car**. Use **Save changes** to keep it on that car. The image stays with your driver profile on the panel. See [image limits and removal](android/README.md#personal-emblems).

| Check the transparent edges | Check the fit on the grille |
|:---|:---|
| [![Emblem review on dark and light backgrounds](docs/media/emblem-review.png)](docs/media/emblem-review.png) | [![Civic X garage with the saved sample VELOX emblem on the front grille](docs/media/emblem-saved.png)](docs/media/emblem-saved.png) |

These Android 15 simulations use the VELOX symbol as a sample personal PNG. Removing it restores the available make logo or leaves the car unmarked.

The [browser preview](web/site/README.md#customize-a-parked-preview) stays in that browser. Choose your primary vehicle separately in the Android garage, where Filament renders the model.

The [artwork register](assets/vehicles/artwork.json) contains three original studies covering the pre-facelift Civic X, the 2007 Cultus and the 2011 Corolla XLi facelift. All three need visual and rights review. For other cars and unsupported trims, VELOX shows a labeled generic **sedan, hatchback, SUV, pickup, van, wagon or coupe**. The selection retains its make, model, year, variant and paint. Every dedicated model needs a separate review of its shape, generation, trim and distribution rights. Inspect the [Blender source](assets/vehicle-art/README.md), [model standards](docs/design/3d-guidelines.md) and [release criteria](docs/quality/release-criteria.md).

## From a phone to the panel

<table>
<tr><td><img src="docs/media/mobile.jpg" alt="Mobile overview"></td><td><img src="docs/media/download.png" alt="Download requirements for the parked alpha.5 evaluation"></td><td><img src="docs/media/signup.jpg" alt="Account registration"></td><td><img src="docs/media/scan.jpg" alt="QR scanner with camera, file and link choices"></td></tr>
<tr><td>Explore</td><td>Check availability</td><td>Register</td><td>Scan and review</td></tr>
</table>

1. Check the Android version, processor, RAM and [panel compatibility](docs/quality/compatibility.md). Install only while parked, from an approved release.
2. Use a local profile or verify an email address for connected features. [Panel linking](android/PANEL_LINK.md) requires a secure Android screen lock, recent device authentication and a hardware-backed key. Scan the code on your phone, check the panel name and approve it explicitly.
3. To [share music](android/PASSENGERS.md), start local playback and a trip. Review the tracks and issue a separate invitation for each guest. Approved guests can request tracks without access to the driver’s account or playback controls.
4. Open [Cloud backup](android/BACKUP.md) on a linked panel to choose what to save. To apply settings from the web, select **Review cloud copies → Restore on this panel → Confirm**. Review sharing, saved sessions and local previews separately. Anyone using the same browser may see a saved garage selection. Use **Clear saved** on shared browsers.

<details>
<summary><strong>See the 1024 × 600 landscape panel layout</strong></summary>

![Responsive VELOX website on a short landscape head-unit display](docs/media/panel.jpg)

This screenshot checks the browser layout. Wake, heat, rendering, camera takeover and factory integrations still require physical panel tests.

</details>

## Product specifications

The [Spec Kit](docs/product/requirements.md) defines 17 features and [12 user journeys](docs/product/user-journeys.md). Each feature links to its requirements. The table summarizes the development build and its prerequisites.

| Feature | What the development build supports |
|---|---|
| [01 · Dashboard](specs/001-launcher-dashboard/spec.md) | [Optional setup](android/README.md), optional Android Home, eight dock actions, app shortcuts and supplemental GPS speed. |
| [02 · Personalization](specs/002-themes-personalization/spec.md) | Six styles, day and night lighting, brightness, reduced motion, driver side, units and dock order. |
| [03 · Garage](specs/003-vehicle-garage/spec.md) | Choose a primary car and customize paint, wheels, plates and labels. Three dedicated studies await review. Other selections use seven generic body styles. |
| [04 · Navigation](specs/004-navigation/spec.md) | Launch a compatible map app. [Offline search, spoken guidance and fuel-stop review](android/MAPS.md) require an approved region. The app ships without approved regions or [live traffic and weather feeds](backend/CONDITIONS.md). |
| [05 · Media](specs/005-media-player/spec.md) | [Local and USB library](android/MEDIA.md), Media3 playback, playlists, favorites, queue and Android media keys for compatible players. |
| [06 · Audio](specs/006-audio-controls/spec.md) | Volume and mute on compatible panels. Pin one [equalizer preset](android/SOUND.md#pin-a-preset-on-home) to Home for an active VELOX music session. Factory radio tuning stays with the panel. |
| [07 · Bluetooth and calls](specs/007-bluetooth-calling/spec.md) | [Paired device status and private favorites](android/CALLING.md). Review the number before handing it to Android. The dialer places the call. Factory Bluetooth behavior needs device tests. |
| [08 · Assistant](specs/008-ai-assistant/spec.md) | [Local voice controls](#voice-on-the-panel), optional English wake sessions and provider suggestions with explicit confirmation. |
| [09 · Drive scenes](specs/009-drive-scenes/spec.md) | [Preview, apply, undo and pin a scene](android/SCENES.md). Time and regional rain suggestions are opt-in. Rain suggestions require a fresh weather check that you authorize. |
| [10 · Trip intelligence](specs/010-trip-intelligence/spec.md) | [Local journal](android/TRIPS.md), recovery, parking, favorite routes, saved destinations, optional per-trip GPS tracks and a share card without coordinates. |
| [11 · Profiles](specs/011-profiles-cloud-sync/spec.md) | [Driver PINs and Guest](android/DRIVERS.md), [account linking](android/PANEL_LINK.md) and [backup by category](android/BACKUP.md) with opt-in offline uploads and conflict review. |
| [12 · Passengers](specs/012-passenger-experience/spec.md) | [Panel invitations](android/PASSENGERS.md), guest approval and local queue requests through the configured service. |
| [13 · Administration](specs/013-admin-console/spec.md) | Separate [staff console](web/admin/README.md) with multi-factor authentication, service policies, per-account overrides and audit history. Production access starts disabled. |
| [14 · Safety and privacy](specs/014-safety-privacy/spec.md) | Optional GPS telemetry, lock and focus checks, account export, panel revocation and account closure. |
| [15 · Compatibility](specs/015-device-compatibility/spec.md) | Panel checks, permission status and factory handoffs. [Hardware qualification](docs/quality/compatibility.md) is pending. |
| [16 · Updates](specs/016-application-updates/spec.md) | [Automatic checks and downloads](android/UPDATES.md), manual checks and a verified installer handoff on configured releases. Android governs installation. |
| [17 · Website](specs/017-public-website/spec.md) | [Responsive website](web/site/README.md), garage, release checks, email verification, QR scanning and account controls. Connected features need a configured deployment. |

### Architecture

| Area | Stack and entry point |
|---|---|
| [Android panel](android/README.md) | Kotlin, Jetpack Compose, Room, DataStore, Media3, WorkManager, Filament, Vosk, MapLibre and Valhalla. The primary build targets Android 9+ on 32-bit and 64-bit ARM and x86 |
| [Public website](web/site/README.md) | React, TypeScript, Vite, Three.js and local glTF assets |
| [Passenger](web/passenger/README.md) and [staff](web/admin/README.md) | Separate browser clients with distinct permissions and deployment boundaries |
| [API](backend/README.md) | Rust, Axum, SQLx, PostgreSQL and Supabase Auth. See the [HTTP contract](contracts/openapi/velox.yaml) |
| [Art](assets/vehicle-art/README.md) | Blender, Cycles and glTF 2.0 with offline WebP previews |
| [Delivery](tools/release/README.md) | GitHub Actions, Android signing tools and a separately signed update notice |

Read the [system overview](docs/architecture/overview.md), [Android design](docs/architecture/android.md), [data model](docs/architecture/data.md), [navigation plan](docs/architecture/navigation.md) and [voice architecture](docs/architecture/voice.md) for implementation boundaries and dependencies.

### Rich visuals on 2 GB head units

**Physical performance on a 2 GB head unit is unverified.** The [qualification targets](docs/quality/performance.md) keep the 3D car interactive at 15–30 fps using 50–75% linear rendering resolution. Text, speed, directions and the driving dock should remain at native resolution. Severe memory pressure or renderer failure can trigger a still image. Other targets include responsive Home controls within two seconds of a cold launch, touch feedback within 100 ms and moving guidance at 30 fps or better.

## Build and verify

Use the [2 GB emulator lab](tools/lab/README.md) for a reproducible aftermarket head-unit profile, signed APK installation and upgrade checks on Android 10 and 15. Run the host tests below before starting any device.

The [signed upgrade reports](docs/quality/emulator-upgrades.json) cover the alpha.4 and alpha.5 x86_64 companions on two 2 GB software emulators. Both opened in Guest after upgrading and again after a process restart. The [test scope](docs/quality/compatibility.md#signed-upgrade-checks) explains which checks still require hardware.

Start from the repository root. Follow the [Android guide](android/README.md) for JDK 17, SDK 35, Build Tools 35.0.0, Platform Tools and NDK 27.0.12077973. Set `ANDROID_HOME` to your SDK. The reader tests use Pandoc and Python’s lxml package.

```sh
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"
(cd android && ./gradlew --max-workers=2 :app:testReleaseUnitTest :app:lintRelease :app:assembleDebug)
python3 tools/check_specs.py
python3 tools/check_art.py --list
python3 -m unittest discover -s tools
python3 -m unittest discover -s tools/release
python3 -B -m unittest discover -s tools/lab
```

Use Node 24 and Chromium for the browser suites. Set `CHROMIUM_PATH` to a local binary or install Playwright Chromium. The admin demo uses loopback and fictional records. Browser fixtures exercise service responses locally.

```sh
for client in web/site web/passenger web/admin
do
  (cd "$client" && npm ci && npm test && npm run build && npm run test:e2e) || exit 1
done
(cd web/site && npm run build:pages && npm run test:pages)
(cd backend && cargo fmt --check && cargo clippy --locked --all-targets --all-features -- -D warnings && cargo test --locked)
```

For database integration tests, follow the [backend guide](backend/README.md) and use an isolated PostgreSQL instance. Run [the connected browser test](tools/test-connected) to exercise pairing, guest admission, requests and revocation through the local Rust API. The test substitutes an identity service and panel client. [Regional compiler tests](tools/navigation/README.md) use synthetic roads. Verify the full hosted and physical journeys against the [release criteria](docs/quality/release-criteria.md) and [40 non-functional requirements](docs/quality/non-functional-requirements.md).

[GitHub Actions](docs/operations/deploy.md) checks and deploys the website and Rust API to Vercel. Each successful push to main also publishes a signed Android test prerelease. A second site build verifies the published files and refreshes the download page. Stable publication requires a separate approved tag.

## Updates and recovery

**Moving from alpha.1.** The preview signing key changed. Android cannot upgrade the original APK in place. Save any data you need first. Uninstalling erases local profiles and settings. While parked, remove the old preview and [install the current signed preview](https://velox-sepia-pi.vercel.app/download). Never override a signature warning.

**From alpha.2 onward.** The public preview (`work.velox.launcher.preview`) checks its [own signed feed](android/UPDATES.md) at launch, on reconnection and roughly every 12 hours. Android may delay checks. Automatic downloads are on by default. While parked, approve the restart in **Settings → App updates** and confirm Android’s installation prompts. Previews cannot update to stable.

The following steps apply to future stable releases.

1. **First install.** Install an approved stable APK once while parked. The [configured website](web/site/README.md#publish-a-stable-apk) checks the signed notice, APK digest and release metadata. The static preview cannot serve the stable update feed.
2. **Receive updates.** A stable version tag such as `v1.2.3` starts the [release workflow](.github/workflows/release.yml). After successful publication, compatible panels discover the new version on their next check. Configured builds check at startup, on reconnection and roughly every 12 hours, subject to Android scheduling. Downloads default to any connection. Use **Settings → App updates** to select unmetered downloads, turn off automatic checks and downloads, or check manually.
3. **Install while parked.** The [panel updater](android/UPDATES.md) verifies the signature, package, version, signer, device compatibility and download digest. Approve the restart in Settings and grant any permission or approval Android requests. A failed download leaves the running app in place. Corrections ship with a higher version code.

The [release guide](tools/release/README.md) includes a local signing rehearsal with disposable keys. Production requires protected signing identities, public verification pins, release permissions, reviewed artwork and qualified hardware. Never commit signing keys or publish unapproved builds.

## Safety and privacy

- Test with the vehicle stationary. Verify the factory launcher, reversing camera, calls and warnings before selecting a replacement Home app. Keep an independent way to restore Home.
- Treat GPS speed as supplemental. Location is optional for the cockpit. Stop before interacting with complex tools. Use the vehicle’s instruments and controls.
- Keep QR invitations, session tokens, addresses and private keys out of logs and issue reports. Review [privacy boundaries](docs/security/privacy-and-security.md) and [service operations](docs/operations/service-operations.md) before enabling connected features.

## Contributing and license

Read [the project handoff](handoff.md) first and update it in the same commit as each implementation. Record the changed files, test results, remaining work and next action.

Follow [AGENTS.md](AGENTS.md) for Graphify, Ponytail, tests, detailed Conventional Commits and two independent review passes before pushing. Link changes to the relevant feature and journey. For hardware reports, include a redacted device model, firmware, Android version, RAM, resolution, steps and observed behavior.

VELOX-owned software uses the [Apache License 2.0](LICENSE). Dependencies, logos, vehicle references and other external resources retain their own terms. See [third-party notices](third-party/README.md). Vehicle names identify compatible catalog entries. No manufacturer endorsement is implied.
