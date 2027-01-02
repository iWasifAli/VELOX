# Compatibility and coverage

## Evidence today

| Candidate | Known | Unverified | Status |
|---|---|---|---|
| TS7 aftermarket panel | Photos show ARMv7, 1280×720 and reported 4 GB RAM. Owner reports Android 10+. The installer displayed a parsing error. | Actual API level and supported ABIs, NEON, free space, downloaded hash, exact install result, firmware behavior and factory handoffs | Awaiting physical qualification |
| Launch regions | International scope, English interface | Country coverage, data rights, search quality, traffic, lane availability, region sizes | No verified coverage claims yet |

## Signed upgrade checks

On 1–2 January 2027 UTC, the [2 GB lab](../../tools/lab/README.md#check-a-drivers-settings-across-an-upgrade) ran the signed alpha.4 and alpha.5 x86_64 companions on two fresh AOSP software emulators. The [four reports](emulator-upgrades.json) record APK hashes, installed versions and guest profiles. The lab verified the installed bytes and foreground activity, checked Android for crashes and unresponsive windows, and shut down both guests.

| Guest | Clean alpha.4 install | In-place upgrade to alpha.5 | New process after force-stop |
|---|---|---|---|
| Android 10 · API 29 · 1024×600 | Passed | Guest first, driver settings restored after selection | Guest first, selection required again |
| Android 15 · API 35 · 1024×600 | Passed | Guest first, driver settings restored after selection | Guest first, selection required again |

The test driver had no PIN. The lab checked the default Guest layout and all eight dock positions, then selected the driver and verified Elegant Day with the controls mirrored for a right-hand driver. The Android 10 capture showed a three-minute difference between the system and dashboard clocks.

### Short download and intact retry

The [transfer reports](emulator-transfer-checks.json) keep each attempt separate from the earlier upgrade checks. The host shortened a private copy of the selected APK by one byte and required the signed notice verifier to reject it. The lab rechecked the original alpha.4 installation, active driver, Elegant Day and mirrored dock before sending only the intact alpha.5 APK to Android. Both versions were the signed x86_64 companion.

| Fresh 2 GB software guest | Baseline | Short copy rejected and driver preserved | Intact upgrade and process restart |
|---|---|---|---|
| Android 10 | Passed | Passed | Guest first, driver restored after both selections |
| Android 15, first attempt | Failed after launching alpha.4 | Unrun | Unrun |
| Android 15, second attempt | Passed | Passed | Guest first, driver restored after both selections |

The first Android 15 guest logged a crash or unresponsive process. The diagnostic available at the time did not identify the process. On a new guest the runner waited 90 seconds after boot before starting verification. The repeat passed. This does not explain the first failure or establish a required delay. The extra wait was outside the app and the automated release workflow.

The [lab instructions](../../tools/lab/README.md#check-a-drivers-settings-across-an-upgrade) describe the procedure. ADB performs the replacement. Android's installation prompt, actual network interruption, the newer unsigned app, accelerated startup and physical ARMv7 panels still need separate checks.

### Clock observations on Android 10

A separate clean installation of the same signed alpha.5 x86_64 companion on 2 January used a 2 GB software guest and kept the default cockpit open. Checks before and after each capture found the original process and focused window. The lab verified the installed bytes and checked for Android crashes and hangs.

| Guest time around the UI read | Dashboard and system bar in the screenshot | Interpretation |
|---|---|---|
| 01:35:47–01:43:20 | 1:43 AM | Inconclusive. Guest time jumped by 453 seconds during the read. |
| 01:44:45–01:44:48 | 1:44 AM | Both matched this minute. |
| 01:45:49–01:45:52 | 1:45 AM | Both matched the next minute. |

The clean install did not repeat the mismatch seen after the upgrade and driver switch. It also predates the local clock changes. Run the [two-minute check](../../tools/lab/README.md#compare-the-dashboard-clock-with-android) on accelerated Android 10 and 15 guests after a warm return and separately after an upgrade with driver reselection. Verify time changes and ignition on the panel.

These runs exercise Android installation via ADB and sampled app screens. They cannot establish first-frame privacy, task snapshots, wall-clock accuracy, physical wake, real storage pressure, the in-app installer flow or the 2–4 second startup target. The local universal build and new lock and updater changes remain unsigned. Use the [parked evaluation procedure](parked-evaluation.md) before any physical qualification.

## Android 10 feature baseline

All product features must have a supported route on Android 10 (API 29) and newer, subject to the documented hardware, service and permission prerequisites. Preserve Android 9 install compatibility. An unavailable capability must have an honest fallback. Never use a privileged workaround to emulate a newer OS.

- On API 29 and 30 use the [verified local recognizer](../../android/VOICE.md) for wake, commands and AI activation. On API 31 and later prefer Android on-device speech for push-to-talk where available. Never silently select cloud recognition.
- Below API 33 a paused player's actual output cannot be verified reliably. Offer a manual Play cue after a confirmed call. Use legacy Bluetooth permission through API 30 and request Nearby devices from API 31.
- Keep Android installer approval on systems that require it. Use the authenticated Keystore path appropriate to the OS. Never weaken storage protection when secure hardware is missing.
- Exercise API 29 through 35, including API 32. Qualify later Android releases on their own firmware. Simulator results cannot establish hardware, timing, OEM integration or microphone accuracy. Use the [head-unit lab](../../tools/lab/README.md) for reproducible AOSP installation and startup tests.

## Candidate configurations

| Tier | Android | Memory | CPU | Graphics target |
|---|---|---|---|---|
| Minimum | 9 or newer | 2 GB | ARM64, ARMv7 with NEON, x86 or x86_64 | Compatible OpenGL ES 3.0 |
| Recommended | 11 or newer | 4 GB | ARM64 | OpenGL ES 3.1 or newer |
| High-end | 13 or newer | 6–8 GB and above | ARM64 | Vulkan-capable |

The [parked installation guide](parked-evaluation.md) lists version-specific ABI requirements. Confirm OS ABI support as well as CPU architecture. Check actual ABI packaging, native library alignment including 16 KB page-size configurations where applicable, firmware permission behavior and storage available for installation and regional updates. Separate the minimum OS used for compatibility tests from the current target SDK needed for updates. Network access is optional for the downloaded core on all tiers.

Each supported configuration retains rich 3D and all six themes. Apply the [separate budgets](performance.md) for guidance and vehicle rendering. Cover landscape, portrait, ultrawide, both driver sides, day and night, full and reduced motion, and larger font settings. Validate English labels, km/h and mph, 12/24-hour clocks and Celsius/Fahrenheit. Keep interface text externalized for additional languages.

## Panel report

Create one dated report per actual firmware and hardware combination. Record model and build, Android version, memory, graphics capabilities, tested orientation, physical dimensions, system insets, display density, driver side, launch mode and exact VELOX build. Do not collect a VIN or private phone identifiers.

| Check | Exercise | Qualification |
|---|---|---|
| Launcher | Home selection, normal app launch, fallback to factory, startup and wake | Reliable Home or app mode |
| Navigation | Valid and lost positioning, downloaded routing and rerouting | Reliable core coverage under documented conditions |
| Local audio | Device file playback, USB removal, manual pause during interruption | Working local player and accurate source state |
| Touch | All default actions on each supported shape | One tap, zero scrolling and measured feedback |
| Factory priority | Start, reverse, warnings, wheel controls and app failure | No delayed or obscured safety function |
| Access | Missing gear, denied GPS, stale data, changing speed and Android restrictions | Usable editors and controls, accurate or unavailable measurements and respected platform restrictions |
| Application updates | Stable feed on startup, reconnect, scheduled and manual checks, source approval, Android installer and interrupted restart | Safe installation or clearly identified system restriction |
| Optional equipment | Phone roles, radio, tuning, projection, lights, doors, voice and physical buttons | Report each separately |

For each optional function distinguish **direct**, **read-only**, **factory handoff**, **permission required**, **temporarily unavailable**, **unsupported** and **unverified**. Verify the actual effect after a request. Provide a recheck after permissions or equipment change. A shortcut opening a radio app only verifies the handoff.

On a stationary rig, simulate changing and conflicting signals before and after wake. Opening Apps, Settings and each editor must work without a parking prompt or GPS delay. Verify that a lock, revoked permission, call or foreground loss still protects the relevant data. Record any Android Automotive restrictions by image and firmware. A safety handoff failure rules out support.

## Web compatibility

Check public routes, direct URL reloads and browser back navigation on phones, tablets, desktop and actual panel browsers. Include at least 320 × 568, 390 × 844, 768 × 1024, 800 × 480, 1024 × 600, 1280 × 720, 1440 × 900 and 1920 × 720 CSS pixels. Test rotation, on-screen keyboard, touch, keyboard focus and zoom. Confirm no page-level horizontal overflow, clipped error states or unreachable action. Repeat at 200% text zoom. Retain the [accessibility checks](../design/accessibility.md) for contrast, labeling, motion and focus.

Exercise camera permission granted, denied, revoked, no camera and unsupported camera access in a non-secure context. Test photo decoding and paste with a valid code, invalid file, expired invitation and a different origin. Verify passwordless login and invitation handling using separate test identities. Recommend stopping safely for setup. The panel must verify identity and permission for protected operations independently of the browser.

## Region report

List map edition, update date, downloadable area, storage needs, attribution, supported address and place search, route types, spoken guidance, offline rerouting, lane data and live coverage separately. Run the offline trip in [J02](../product/user-journeys.md) and a cross-boundary trip. Explain any missing region before departure. Preserve the last usable region through an interrupted update. An unverified region cannot be advertised as fully supported.

Use OpenStreetMap-derived regional packages built from a consistent edition. Verify attribution, redistribution rights and cost before each publication. Validate free authorized traffic feeds region by region. Remove expired live details while retaining offline estimates. Do not require a paid navigation API, an installed Google app or an account for public map downloads. Test any external Google Maps handoff separately.

Compare new panel and region releases against [the acceptance gates](release-criteria.md). Never imply uniform device support from a year, brand, OS number or screen diagonal alone.
