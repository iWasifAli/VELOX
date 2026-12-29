<div align="center">

<img src="web/site/public/mark.svg" width="76" alt="VELOX">

# VELOX · Android Car Launcher

**A customizable dashboard for aftermarket Android head units, with a Three.js vehicle garage and one-touch driving controls.**

[![License](https://img.shields.io/badge/license-Apache_2.0-4584ff?style=flat-square)](LICENSE)
[![Development](https://img.shields.io/badge/status-in_development-8569d6?style=flat-square)](docs/quality/release-criteria.md)
[![Target](https://img.shields.io/badge/target-Android_9%2B_ARM64-32987c?style=flat-square)](docs/quality/compatibility.md)
[![Specification](https://img.shields.io/badge/Spec_Kit-17_features-4584ff?style=flat-square)](docs/product/requirements.md)

[Try the live preview](https://iwasifali.github.io/VELOX/) · [Watch the demos](#video-demos) · [Run locally](#quick-start) · [Explore the garage](#pakistan-vehicle-catalog) · [Read the specs](#product-specifications) · [Releases](https://github.com/iWasifAli/VELOX/releases)

<img src="docs/media/overview.jpg" alt="VELOX car dashboard website with a blue sports coupe on a mountain highway, paint choices and feature shortcuts" width="100%">

</div>

> [!IMPORTANT]
> **Pre-release.** The website previews the cockpit design. Android development and panel qualification are in progress. There is no approved APK yet. Avoid using development builds in a moving vehicle.

## What VELOX does

VELOX is an open-source Android car launcher for drivers who want directions, music, calls and sound controls within reach. The design keeps shortcuts in familiar places when you change themes or start a route. VELOX runs on top of the head unit’s existing Android installation. The factory launcher, cameras and vehicle warnings remain essential.

**Try today** — explore six cockpit concepts, compare day and night, browse Pakistan-market cars, orbit a 3D model, change paint, save a browser preview and decode a QR image locally. The [public preview](https://iwasifali.github.io/VELOX/) and [garage](https://iwasifali.github.io/VELOX/garage/) work without an account. This static preview disables authentication, connected approvals and downloads.

**Target experience** — install the signed APK once, choose VELOX as Home on a supported panel, customize the dashboard and receive eligible updates from Settings. Offline navigation, voice commands, Bluetooth integration and vehicle visualization are defined in the [feature specifications](docs/product/requirements.md). Hardware support requires [qualification](docs/quality/compatibility.md).

## Video demos

These silent screen recordings show the development website. Select a preview to open the 1280 × 800 MP4.

| [Cockpit themes and day mode](docs/media/cockpit.mp4) | [Vehicle search, orbit and paint](docs/media/garage.mp4) |
|---|---|
| [![Animated VELOX cockpit theme comparison](docs/media/cockpit-preview.webp)](docs/media/cockpit.mp4) | [![Animated vehicle garage showing a white Honda Civic X with interactive paint](docs/media/garage-preview.webp)](docs/media/garage.mp4) |

[**Watch the voice orb**](docs/media/voice.mp4) · 11 seconds · 1280 × 720 · silent

The Android renderer uses cyan while you speak and violet while the assistant thinks or replies. This animation uses simulated speech levels. [Voice controls and privacy](android/VOICE.md) explains how the effect responds to microphone access, driving and reduced motion.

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
| `/account` | Check the signed-in account, review pairing instructions and sign out |
| `/scan` | Start the camera, upload a QR image or paste a first-party invitation |
| `/passenger/` | With a valid invitation and driver approval, request songs from a shared collection |

The [website setup guide](web/site/README.md) covers build configuration, hosting, camera access, email delivery and release metadata. Serve the [passenger interface](web/passenger/README.md) alongside the website for connected music sessions. Keep service-role credentials and signing keys out of browser builds.

## Pakistan vehicle catalog

The [bundled catalog](assets/vehicles/README.md) has **35 makes, 213 make/model pairs, 402 series entries and 1,341 variant choices**. Search includes locally assembled cars, imports, chassis codes, nicknames and selected Urdu aliases. A trim repeated across generations counts once per entry. Editorial year ranges extend through 2025.

<img src="docs/media/garage.jpg" alt="VELOX Three.js garage showing a white 2016 Honda Civic X 1.8 Oriel beside local vehicle search and paint controls" width="100%">

| Try this search | What to look for |
|---|---|
| `Civic X 2016 1.8 Oriel` | Select the tenth-generation Honda Civic 1.8 Oriel i-VTEC CVT in white |
| `Cultus 2007` or `کلٹس 2007` | Compare the carburetor and EFI series. The silver quick pick leaves the engine and trim unspecified |
| `Indus Corolla` | Find the Toyota Corolla E100 by its familiar local name |
| `Alto 2020` | Compare local and imported Suzuki models before choosing a variant |

### Three.js studio

Open **3D view** to load the selected GLB. Drag to orbit, pinch or scroll to zoom, and use **Reset view** to return to the front quarter. Keyboard controls include the arrows, plus, minus and Home. The studio uses clear-coat paint, reflected lighting and ground shadows. The first view uses a matching lightweight WebP. Paint changes affect the interactive surface separately from the glass, wheels and lights.

The [artwork register](assets/vehicles/artwork.json) contains two original studies, the local pre-facelift Civic X and the 2007 Cultus. Both still need visual review. For other cars and unsupported trims, VELOX shows a labeled generic **sedan, hatchback, SUV, pickup, van, wagon or coupe**. The selection retains its make, model, year, variant and paint. Every dedicated model needs a separate review of its shape, generation, trim and distribution rights. Inspect the [Blender source](assets/vehicle-art/README.md), [model standards](docs/design/3d-guidelines.md) and [release criteria](docs/quality/release-criteria.md).

## From a phone to a parked panel

<table>
<tr><td><img src="docs/media/mobile.jpg" alt="Mobile overview"></td><td><img src="docs/media/download.jpg" alt="Panel compatibility and download guide"></td><td><img src="docs/media/signup.jpg" alt="Account registration"></td><td><img src="docs/media/scan.jpg" alt="QR scanner with camera, file and link choices"></td></tr>
<tr><td>Explore</td><td>Check availability</td><td>Register</td><td>Scan and review</td></tr>
</table>

1. Check the Android version, processor, RAM and [panel compatibility](docs/quality/compatibility.md). Install only while parked, from an approved release.
2. Use a local profile or verify an email address for optional connected features. QR pairing needs the driver's explicit approval for the named panel.
3. Passenger invitations have a separate purpose. A passenger can request a track after approval without receiving access to the driver's account.
4. Review sharing, saved sessions and local previews separately. Anyone using the same browser may see a saved garage selection. Use **Clear saved** on shared browsers.

<details>
<summary><strong>See the 1024 × 600 landscape panel layout</strong></summary>

![Responsive VELOX website on a short landscape head-unit display](docs/media/panel.jpg)

This is a browser viewport check. Physical tests cover wake, heat, rendering, camera takeover and factory integrations separately.

</details>

## Product specifications

The [Spec Kit](docs/product/requirements.md) defines 17 features and [12 user journeys](docs/product/user-journeys.md). The table distinguishes the intended experience from the current development build.

| Feature | Intended experience | Current implementation |
|---|---|---|
| [01 · Dashboard](specs/001-launcher-dashboard/spec.md) | Reach common actions in one touch without scrolling | Optional Home activity, fixed dock, app shortcuts and GPS speed |
| [02 · Personalization](specs/002-themes-personalization/spec.md) | Match the cabin and driver side | Six styles, day and night, units and dock order |
| [03 · Garage](specs/003-vehicle-garage/spec.md) | Choose a vehicle and customize its appearance | Local catalog, two studies, seven generic previews, paint and a primary car on Android |
| [04 · Navigation](specs/004-navigation/spec.md) | Search and route offline with spoken turns | Launches a compatible map app. Built-in routing is pending |
| [05 · Media](specs/005-media-player/spec.md) | Manage local, USB and connected playback | [Local and USB library](android/MEDIA.md), Media3 playback, playlists, favorites, queue and Android media keys |
| [06 · Audio](specs/006-audio-controls/spec.md) | Adjust sound without losing the road view | Music volume and mute on compatible devices |
| [07 · Bluetooth and calls](specs/007-bluetooth-calling/spec.md) | Choose phones, music and hands-free calls | Paired names, Android profile status and system handoff. Factory roles need device tests |
| [08 · Assistant](specs/008-ai-assistant/spec.md) | Speak bounded commands with optional connected help | Tap-to-talk local commands on supported Android 12+ recognizers. OpenAI integration pending |
| [09 · Drive scenes](specs/009-drive-scenes/spec.md) | Apply grouped settings for a trip | Specified |
| [10 · Trip intelligence](specs/010-trip-intelligence/spec.md) | Review trips with consent and retention controls | Specified |
| [11 · Profiles](specs/011-profiles-cloud-sync/spec.md) | Isolate drivers and restore selected settings | Email and panel pairing contracts and API. Panel profiles and sync pending |
| [12 · Passengers](specs/012-passenger-experience/spec.md) | Invite a guest to request music without giving them account access | Scanner, browser and service. Panel admission and playback integration pending |
| [13 · Administration](specs/013-admin-console/spec.md) | Review service limits and managed rollouts before applying them | Staff MFA, scoped policies, passenger quotas and audit history. Live access disabled |
| [14 · Safety and privacy](specs/014-safety-privacy/spec.md) | Preserve driving controls and minimize retained data | Motion checks, parked confirmation, focus loss handling and permission prompts |
| [15 · Compatibility](specs/015-device-compatibility/spec.md) | Adapt to aftermarket hardware and preserve factory controls | Parked panel checks, permission status and factory handoffs. No certified devices yet |
| [16 · Updates](specs/016-application-updates/spec.md) | Receive eligible releases after the first APK install | Signed feed, scheduled checks, verified staging and parked installer handoff under test |
| [17 · Website](specs/017-public-website/spec.md) | Explore the dashboard, download, sign in or scan from a phone or panel | Public static preview and configurable hosted clients |

### Architecture

| Area | Stack and entry point |
|---|---|
| [Android panel](android/README.md) | Kotlin, Jetpack Compose, DataStore, Media3, WorkManager and Filament. Android 9+ on 64-bit ARM is the current build target |
| [Public website](web/site/README.md) | React, TypeScript, Vite, Three.js and local glTF assets |
| [Passenger](web/passenger/README.md) and [staff](web/admin/README.md) | Separate browser clients with distinct permissions and deployment boundaries |
| [API](backend/README.md) | Rust, Axum, SQLx, PostgreSQL and Supabase Auth. See the [HTTP contract](contracts/openapi/velox.yaml) |
| [Art](assets/vehicle-art/README.md) | Blender, Cycles and glTF 2.0 with offline WebP previews |
| [Delivery](tools/release/README.md) | GitHub Actions, Android signing tools and a separately signed update notice |

Read the [system overview](docs/architecture/overview.md), [Android design](docs/architecture/android.md), [data model](docs/architecture/data.md), [navigation plan](docs/architecture/navigation.md) and [voice architecture](docs/architecture/voice.md) for implementation boundaries and dependencies.

### Rich visuals on 2 GB head units

The [performance targets](docs/quality/performance.md) call for an interactive 3D layer at 15–30 fps on a 2 GB panel, with 50–75% linear rendering resolution. Text, speed, directions and the driving dock keep their native resolution. A still image provides recovery during severe memory pressure or renderer failure. The targets include a responsive Home within two seconds of a cold launch, touch feedback within 100 ms and moving guidance at 30 fps or better. These are qualification goals. A simulated browser memory limit cannot establish Android performance.

## Build and verify

Start from the repository root. The [Android guide](android/README.md) covers JDK 17, SDK 35, Build Tools 35.0.0 and the Gradle wrapper. A debug build is for a stationary test rig.

```sh
(cd android && ./gradlew --max-workers=2 :app:testReleaseUnitTest :app:lintRelease :app:assembleDebug)
python3 tools/check_specs.py
python3 tools/check_art.py --list
python3 -m unittest discover -s tools -p 'test_check_art.py'
python3 -m unittest discover -s tools/release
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

For database integration tests, follow the [backend guide](backend/README.md) and use an isolated PostgreSQL instance. Verify the full hosted and physical journeys against the [release criteria](docs/quality/release-criteria.md) and [40 non-functional requirements](docs/quality/non-functional-requirements.md).

## Updates and recovery

A new stable version tag such as `v1.2.3` triggers the [release workflow](.github/workflows/release.yml). The published APK and signed update notice become available to every compatible installation on that channel. Offline panels check again after reconnecting. The [panel updater](android/UPDATES.md) verifies version, package identity, signer and download digest before offering installation while parked. Android retains control of package approvals. A failed download leaves the running app in place. Corrective releases use a higher version code.

Production requires real signing identities, configured public pins, protected release permissions, reviewed artwork and [device qualification](docs/quality/compatibility.md). The [release guide](tools/release/README.md) explains configuration, local rehearsal and recovery. Never commit signing keys or publish unapproved builds.

## Safety and privacy

- Test with the vehicle stationary. Verify the factory launcher, reversing camera, calls and warnings before selecting a replacement Home app. Keep an independent way to restore Home.
- Treat GPS speed as supplemental. Missing movement evidence does not establish safe parking. Use the vehicle’s instruments and controls.
- Keep QR invitations, session tokens, addresses and private keys out of logs and issue reports. Review [privacy boundaries](docs/security/privacy-and-security.md) and [service operations](docs/operations/service-operations.md) before enabling connected features.

## Contributing and license

Follow [AGENTS.md](AGENTS.md) for Graphify, Ponytail, tests, detailed Conventional Commits and two independent review passes before pushing. Link changes to the relevant feature and journey. For hardware reports, include a redacted device model, firmware, Android version, RAM, resolution, steps and observed behavior.

VELOX-owned software uses the [Apache License 2.0](LICENSE). Dependencies, logos, vehicle references and other external resources retain their own terms. See [third-party notices](third-party/README.md). Vehicle names identify compatible catalog entries. No manufacturer endorsement is implied.
