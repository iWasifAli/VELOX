<div align="center">

<img src="web/site/public/mark.svg" width="76" alt="VELOX">

# VELOX · Android Car Launcher

**An Android dashboard with eight one-touch controls, six themes and a 3D garage for Pakistan-market cars.**

[![License](https://img.shields.io/badge/license-Apache_2.0-4584ff?style=flat-square)](LICENSE)
[![Development](https://img.shields.io/badge/status-in_development-8569d6?style=flat-square)](docs/quality/release-criteria.md)
[![Target](https://img.shields.io/badge/target-Android_9%2B_ARM_and_x86-32987c?style=flat-square)](docs/quality/compatibility.md)
[![Specification](https://img.shields.io/badge/Spec_Kit-17_features-4584ff?style=flat-square)](docs/product/requirements.md)

[Visit VELOX](https://velox-sepia-pi.vercel.app/) · [Watch the demos](#video-demos) · [Run locally](#quick-start) · [Compare themes](#six-dashboard-themes-day-and-night) · [Explore the garage](#pakistan-vehicle-catalog) · [Read the specs](#product-specifications) · [Releases](https://github.com/iWasifAli/VELOX/releases)

[**Resume development from handoff.md**](handoff.md) · Latest changes, requirement status, tests, blockers and next step

<img src="docs/media/overview.jpg" alt="VELOX car dashboard website with a blue sports coupe on a mountain highway, paint choices and feature shortcuts" width="100%">

</div>

> [!IMPORTANT]
> **[Download the signed VELOX preview](https://velox-sepia-pi.vercel.app/download) · Parked evaluation only.** Use Android 10+ and check your panel’s supported ABIs. The panel download through alpha.5 is ARM64-only. The next build adds ARMv7 with NEON, x86 and x86_64. No head unit is qualified for driving. [Install and test on a panel or emulator](docs/quality/parked-evaluation.md). Keep the factory Home screen, camera, warnings and controls accessible.

## What VELOX does

VELOX runs as an app on the panel’s existing Android installation. The parked preview launches from Apps and leaves the factory Home app in place. The regular build supports optional Home selection on compatible panels. Eight controls stay within reach across themes and route guidance. Start Voice, return Home, open maps, turn the volume down or up, mute, play or pause, or skip to the next track.

**Explore in a browser.** The [website](https://velox-sepia-pi.vercel.app/) and [garage](https://velox-sepia-pi.vercel.app/garage) let you compare day and night dashboards, search for your car, change its finish and save a preview locally. The scanner can decode a QR image locally. The [download page](https://velox-sepia-pi.vercel.app/download) offers the signed parked preview. The [API](docs/operations/deploy.md#rust-api) is online. Accounts and connected approvals remain disabled in public clients pending end-to-end testing. A [static preview](https://iwasifali.github.io/VELOX/) is also available.

**Test the Android app.** Start with a local profile. Try [music from a local or USB folder](android/MEDIA.md), [voice controls](android/VOICE.md) and [drive scenes](android/SCENES.md) without a VELOX account. Hardware capabilities vary. Use an external map app while the catalog of approved offline regions is empty.

## Android cockpit

![VELOX Modern Night Android dashboard with a Civic X, speedometer and eight-button dock](docs/media/android-cockpit.png)

This 1024 × 600 capture shows the native app on a simulated Android 15 panel. The dial reads a simulated GPS speed. A dash means there is no reliable reading. This capture shows the labeled still-image fallback. On supported panels, a short camera move reveals your primary 3D car and its wheels roll with GPS speed. Tap **Modern** to preview six designs, **My garage** to choose a car, or **Settings** to reach the control grid. All three work without location access.

[See how setup, the welcome and daily driving fit together](docs/design/cockpit-flow.md). The flow study separates current behavior from proposed improvements.

## Video demos

[**Watch the 6:56 cockpit tour**](docs/media/velox-tour.mp4) · [Find a chapter](docs/media/cockpit-tour.md) · 31 MB

Follow a driver from first launch through the garage, daily controls, voice assistance, sharing and updates. Android 15 captures and browser sessions show the screens. The tour labels simulated driving and voice requests. Three.js sequences show how the wheels turn with speed.

These two silent recordings show the development website. Select a preview to open the 1280 × 800 MP4.

| [Cockpit themes and day mode](docs/media/cockpit.mp4) | [Vehicle search, orbit and paint](docs/media/garage.mp4) |
|---|---|
| [![Animated VELOX cockpit theme comparison](docs/media/cockpit-preview.webp)](docs/media/cockpit.mp4) | [![Animated vehicle garage showing a white Honda Civic X with interactive paint](docs/media/garage-preview.webp)](docs/media/garage.mp4) |

[**Watch the voice orb**](docs/media/voice.mp4) · 11 seconds · 1280 × 720 · silent

This clip uses simulated speech levels. On Android the orb turns cyan during a spoken command and violet while processing or presenting a response. See [Voice controls and privacy](android/VOICE.md) for microphone access, interruptions and reduced motion.

### Voice on the panel

- **Push to talk.** Grant microphone access in Settings. Tap the two-color orb in the **Voice** button, even if the wake phrase was missed. An enabled steering-wheel button also works. Install the [English pack](android/VOICE.md#install-optional-offline-english) on Android 10 and 11. Android 12 and newer can also use compatible on-device recognition. Android 9 remains the minimum install target.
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
| `/download` | Check release status, panel requirements and installation instructions |
| `/signup` and `/login` | Request and verify a one-time email code when Supabase is configured |
| `/account` | Review service allowances, revoke panels, export or delete account data and sign out |
| `/scan` | Start the camera, upload a QR image or paste a first-party invitation |
| `/passenger/` | With a valid invitation and driver approval, request songs from a shared collection |

The [website setup guide](web/site/README.md) covers Vercel hosting, camera access, email delivery and release verification. Account and QR approvals require the configured services. Serve the [passenger interface](web/passenger/README.md) alongside the website for connected music sessions. Keep service-role credentials and signing keys out of browser builds.

## Six dashboard themes, day and night

The Android dashboard and website share **Modern**, **Clean**, **Futuristic**, **Elegant**, **Simple** and **Sport**. Day and night palettes adapt each style for different cabin lighting.

<details>
<summary><strong>Compare all twelve previews</strong></summary>

<img src="docs/media/themes.png" width="100%" alt="Modern, Clean, Futuristic, Elegant, Simple and Sport cockpit previews in daylight and night lighting">

</details>

The gallery shows the website, with night on the left and day on the right. In Android’s **Settings → Appearance**, preview a style, adjust brightness or reduce motion, then choose **Apply** or **Cancel**. The dock keeps its assigned order. The dashboard clock and route arrival times follow Android’s 12- or 24-hour clock. The departure brief uses the panel’s regional temperature unit. Set distance units separately.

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

The [plate illustrations](assets/vehicles/README.md#decorative-plate-art) vary by region and series. The development build places the brand’s chrome logo on the grille and rear. A separate optional text label can show the make or model. Public builds omit marks without distribution approval.

The [browser preview](web/site/README.md#customize-a-parked-preview) stays in that browser. Choose your primary vehicle separately in the Android garage, where Filament renders the model.

The [artwork register](assets/vehicles/artwork.json) contains three original studies covering the pre-facelift Civic X, the 2007 Cultus and the 2011 Corolla XLi facelift. All three need visual and rights review. For other cars and unsupported trims, VELOX shows a labeled generic **sedan, hatchback, SUV, pickup, van, wagon or coupe**. The selection retains its make, model, year, variant and paint. Every dedicated model needs a separate review of its shape, generation, trim and distribution rights. Inspect the [Blender source](assets/vehicle-art/README.md), [model standards](docs/design/3d-guidelines.md) and [release criteria](docs/quality/release-criteria.md).

## From a phone to the panel

<table>
<tr><td><img src="docs/media/mobile.jpg" alt="Mobile overview"></td><td><img src="docs/media/download.jpg" alt="Panel compatibility and download guide"></td><td><img src="docs/media/signup.jpg" alt="Account registration"></td><td><img src="docs/media/scan.jpg" alt="QR scanner with camera, file and link choices"></td></tr>
<tr><td>Explore</td><td>Check availability</td><td>Register</td><td>Scan and review</td></tr>
</table>

1. Check the Android version, processor, RAM and [panel compatibility](docs/quality/compatibility.md). Install only while parked, from an approved release.
2. Use a local profile or verify an email address for connected features. [Panel linking](android/PANEL_LINK.md) requires a secure Android screen lock, recent device authentication and a hardware-backed key. Scan the code on your phone, check the panel name and approve it explicitly.
3. To [share music](android/PASSENGERS.md), start local playback and a trip. Review the tracks and issue a separate invitation for each guest. Approved guests can request tracks without access to the driver’s account or playback controls.
4. Open [Cloud backup](android/BACKUP.md) on a linked panel to choose what to save. Review sharing, saved sessions and local previews separately. Anyone using the same browser may see a saved garage selection. Use **Clear saved** on shared browsers.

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
| [11 · Profiles](specs/011-profiles-cloud-sync/spec.md) | [Driver PINs and Guest](android/DRIVERS.md), [account linking](android/PANEL_LINK.md) and [backup by category](android/BACKUP.md) with conflict review. |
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
