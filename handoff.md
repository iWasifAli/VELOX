# VELOX developer handoff

**Development checkpoint · 2026-12-30 · Pre-release.** VELOX is an offline-first Android car launcher with optional Home mode, a public website, passenger and admin clients, and a Rust service. The signed [0.1.0-alpha.1 parked prerelease](https://github.com/iWasifAli/VELOX/releases/tag/v0.1.0-alpha.1) is public. The [website manifest](web/site/src/parked-preview.json) pins the verified ARM64 file. The cockpit redesign and updated interaction policy below target alpha.2, code 2. Alpha.1 still waits for a stationary fix. Use `git log -1 --oneline -- handoff.md` to identify the commit containing the current checkpoint. Check `git status -sb` and subsequent commits before changing anything.

**Release boundary.** The owner approved a public GitHub prerelease only for parked evaluation with a separate application ID. The public [download page](https://velox-sepia-pi.vercel.app/download) serves this test channel. Do not promote it to stable or merge the binary staging branch into main. No panel is qualified for daily use. [GitHub Pages](https://iwasifali.github.io/VELOX/) remains a separate static preview. GitHub production is main-only. Both signing environments require owner review. Keep private signing material outside Git.

[Next implementation](#next-implementation) · [Latest changes](#latest-changes) · [Tests](#verification) · [Blockers](#blockers) · [Functional requirements](#functional-requirements) · [Non-functional requirements](#non-functional-requirements) · [Update procedure](#update-procedure)

| Requirement group | Complete | In progress | Pending | Total |
|---|---:|---:|---:|---:|
| Functional | 40 | 98 | 6 | 144 |
| Non-functional | 1 | 27 | 12 | 40 |

These counts track whole requirements. Partial work stays in progress. See the [status definitions](#functional-requirements) before using the totals.

## Next implementation

**Next import the original preview identity on the development machine.** Use the [private import procedure](tools/release/README.md#import-and-recover-existing-identities) with android-preview. This checkout has no keystore and the environment was empty. Check [preview runs](https://github.com/iWasifAli/VELOX/actions/workflows/preview.yml) and `git ls-remote origin refs/tags/v0.1.0-alpha.2` again. If the tag is absent and the release is approved, have the admin tag reviewed main using the [release procedure](tools/release/README.md#parked-evaluation). Never move an existing tag, reuse the binary staging branch or create a tag for testing. Verify both signed files, both checksums and the triggered website deployment. Review the generated manifest for the separate Pages site. Keep APKs out of main.

**Independent of publication, add a failing private storage test for [014 FR-010](specs/014-safety-privacy/spec.md) and [NFR-023](docs/quality/non-functional-requirements.md).** The release and [anonymous Pages download](https://github.com/iWasifAli/VELOX/actions/runs/52629267230) are verified. No one has run the APK on a physical panel or Automotive virtual device in this workspace. Follow the [parked evaluation guide](docs/quality/parked-evaluation.md) when a device is available.

1. Read [privacy and retention](docs/security/privacy-and-security.md), [ADR-11](docs/architecture/decisions.md), [J08](docs/product/user-journeys.md), `PrivateStorage.kt`, `profile/DriverStore.kt`, `diagnostics/Diagnostics.kt` and `DiagnosticsTest.kt`. Short paths are relative to the source roots below.
2. Create `android/app/src/testDebug/java/work/velox/launcher/diagnostics/DiagnosticStorageTest.kt` for API 29 and 35. Test an oversized file, a missing or partial base with a recoverable backup, cancellation, write failure, driver isolation, deletion and Guest. Run `(cd android && ./gradlew --dependency-verification strict :app:testDebugUnitTest --tests '*DiagnosticStorageTest')`.
3. Add serialized, bounded per-driver storage under `noBackupFilesDir`. Preflight the actual recoverable copy with `durableCopy()` and limit each read to 8 KiB. Prune expired records even when the driver never opens Settings. Wire only the two event categories. Keep data outside sync, logs and backups.
4. In `PanelTools.kt` and `Cockpit.kt`, display counts for explicit review only for an unlocked personal driver. Opening a document picker can interrupt the foreground session. Reconfirm after return, recheck before writing and cancel on lock, calls, driver change or interruption. Test cancellation, denial and cleanup of incomplete exports before marking the requirement complete.

## Authoritative project context

- Start with [the Spec Kit index](docs/product/requirements.md), [constitution](.specify/memory/constitution.md), [product decisions](docs/product/decisions.md), [architecture overview](docs/architecture/overview.md) and [architecture decisions](docs/architecture/decisions.md). The numbered specifications linked below are the source of acceptance criteria. Checklists in `specs/*/checklists/` record document review.
- The plan spans 17 features, 53 stories, 198 acceptance scenarios, 67 measurable outcomes, [12 end-to-end journeys](docs/product/user-journeys.md) and [14 release gates](docs/quality/release-criteria.md). No journey or gate has complete sign-off against one signed release candidate. Keep simulations, live-service evidence and physical-panel results separate.
- **Android** uses Kotlin and Compose with the app ID `work.velox.launcher`. Start at [MainActivity](android/app/src/main/java/work/velox/launcher/MainActivity.kt), [Cockpit](android/app/src/main/java/work/velox/launcher/Cockpit.kt) and [Dashboard](android/app/src/main/java/work/velox/launcher/Dashboard.kt). Short Android paths below are relative to `android/app/src/main/java/work/velox/launcher/`. Test paths use `test` or `testDebug` in place of `main`. Search test classes by name in those trees. Other paths are repository-relative.
- **Web** uses React, TypeScript, Vite and Three.js. [Public site](web/site/README.md), [passenger](web/passenger/README.md) and [admin](web/admin/README.md) have separate permissions and build directories. GitHub Pages offers the signed parked APK. Connected login, approval and stable downloads stay disabled there. See [production setup](docs/operations/deploy.md) for Vercel.
- **Services** use [Rust, Axum and SQLx](backend/README.md), [PostgreSQL migrations](backend/migrations) and Supabase Auth. Keep [API contracts](contracts/openapi/velox.yaml), the clients and migrations consistent. Include `backend/migrations/0006_identity_guards.sql` when provisioning a fresh test database.
- **Driver safety** takes priority. Never replace firmware or assume privileged access. Keep all eight dock controls within reach. Preserve factory Home, camera, warnings and physical controls. Per the owner’s revised [access policy](specs/014-safety-privacy/spec.md), GPS informs speed, trips and navigation. Gear, speed, permission denial and missing signals never gate other interactions. Preserve profile authorization, Android restrictions, foreground state, call priority and explicit action approval. Recommend stopping before complex tasks.
- **Offline and privacy** are defaults. Local controls and playback work without an account. Keep AI credentials on the panel. Wake listening is optional and local. An invitation or recognized phone cannot authorize access. Confirm calls and deliberate route changes against the exact target.
- **Graphics** must remain interactive on the 2 GB tier under normal load. Scale vehicle resolution and frame rate before sacrificing controls or guidance. Limit dedicated work to the white 2016 Civic X 1.8 Oriel, silver 2007 Cultus with unspecified trim and 2011 Corolla XLi facelift. Label other vehicles with the matching generic body. Defer other exact models and automated sourcing.

## Latest changes

| Area | Change and evidence | Follow-up |
|---|---|---|
| Preview publication · 016 FR-008/009, 017 FR-003 | Every main push builds both unsigned preview ABIs at the next sequence. Only protected tags reach signing. The publisher verifies four public files before dispatching main. Website CI independently verifies both signed APKs and pins both sizes and digests for production. Only the original alpha.1 has two files. No status change. | Actionlint, 23 release tests, 33 site tests and website build passed. Download verification regenerated the exact public alpha.1 pin. Simulations covered incomplete sets, emulator replacement with a matching checksum, series rollover and changes during deployment. Next confirm main's unsigned build and website promotion. Actual new publication still needs original credentials and owner review. |
| Rust hosting · 011, 012, NFR-026 | [API CI](https://github.com/iWasifAli/VELOX/actions/runs/52647449043) promoted maintenance. Dedicated Supabase project, six migrations, isolated grants, verified TLS pooler, email Auth settings and three-minute cleanup configured. No status change. | 38 PostgreSQL tests and connected Chromium flow passed with simulated identity and panel. Clippy and detached Vercel database preflight passed. [Connected CI](https://github.com/iWasifAli/VELOX/actions/runs/52648713287) passed. Live [readiness](https://velox-api-alpha.vercel.app/ready) returned 200, anonymous devices returned 401 and invitations returned 503. Keep hosted invitations and public client configuration off until [gateway redaction, cookies, email and deletion jobs](docs/operations/deploy.md#rust-api) are qualified. |
| Release integration · 016, 017, NFR-039 | Integrated protected signing and download verification from `41cf374`. The download page distinguishes the GPS requirement in the older alpha.1 from the new behavior. Production keeps the verified public manifest until a reviewed replacement is available. | Passed 13 tooling tests, 20 release tests, Actionlint and the 925-link reader check. Both locally signed alpha.2 files from `a0b4597` passed `tools/release/preview.py` verification. Local ARM64 SHA-256 `d2a3695d914af9f62063b6be59f0c907b117d77e06875cc0134f32d22a9d55ff`, x86_64 `f647bebbf2e9148a69242c73144f8dd176dad3e183ca93bb0d339b7964a5f1e0`. The CI build can have different bytes. Never publish the local hashes as CI evidence. |
| Native cockpit · 001, 002, 003, NFR-034 | `DriveStage.kt`, `Instruments.kt`, `Dashboard.kt`, `PanelDesign.kt` and `PanelTools.kt` bring the website mark, packaged alpine image, graduated speed scale, glass dock, settings and installed app grids into Compose. Modern Night starts new profiles. A personal car replaces the default art on wide displays. Locked screens suppress it. | See the [native render](docs/media/android-cockpit.png) from `CockpitDesignTest.kt` in `android/app/build/reports/cockpit`. Verify panel contrast, Android restrictions and Filament under load on hardware. |
| Access implementation · 014 FR-002, FR-003, FR-005, FR-009, FR-011, NFR-011, NFR-018 | `Cockpit.kt`, `Driving.kt`, `profile/DriverHost.kt` and feature checks use current foreground, driver, call and permission state. No VELOX motion or gear gate. Setup is optional. Saving favorite stops no longer depends on a GPS route comparison. Check restart consent before handing off a verified update. | Test a real panel with GPS denied, loss of focus, a call and factory camera takeover. The automatic startup sound still yields to detected motion. Manual greeting preview has no speed condition. Opening the GPS prompt discards unsaved itinerary edits with a warning. |
| Access policy · 014, 016, NFR-011, NFR-018 | Updated 16 feature documents, [product decisions](docs/product/decisions.md), journeys and release criteria. Passenger, sign-in and update instructions now describe actual identity and restart approvals. Alpha.1 remains a separate parked prerelease. | Spec checks passed, 66 reader documents and 918 internal links verified. Both clients built. Passenger passed six unit and six Chromium checks. Site passed 31 unit and three release-focused browser checks. Android implementation and hardware testing are separate. |
| Download · 016 FR-008, 017 FR-003 | The [validator](web/site/src/parkedPreview.ts) accepts the generated reviewed manifest for supported versions and pins the preview signer. [Vercel](web/site/api/stable.ts) rechecks the public prerelease and both ARM64 file digests when no approved stable is present. Open tabs require the verified preview to match the bundle. No status change. | 33 site and six passenger unit tests, both builds, 45 site, six guest and two static Chromium tests passed. The anonymous GitHub API can rate-limit checks. Live anonymous download passed. Simulated withdrawal and verification errors suppressed the offer. For static Pages submit the verified candidate JSON through review. |
| Android channels · 016 FR-003/008/009, NFR-039 | [Preview workflow](.github/workflows/preview.yml), Gradle ABI switch and [release tools](tools/release/README.md) isolate owner-approved test tags, validate both ABIs and emit verified metadata. Production retains the art gate and separate signed feed. No requirement status changes. | Actionlint, specs, development art, 13 tooling and 20 release tests including public prerelease state and asset checks passed. Rechecked the public ARM64 APK and regenerated identical metadata. Production art rejected three studies as expected. [Hosted rehearsal](https://github.com/iWasifAli/VELOX/actions/runs/52634886469) passed strict preview tests, lint, ARM64 and x86_64 inspection and disposable stable signing with verified APK, pins and feed. No artifacts or publication. Next [import the original identities](tools/release/README.md#import-and-recover-existing-identities) from owner storage. No emulator or hardware claim. |
| Offline reader · 003 FR-001 | `tools/build_reader.py` includes vehicle study pages under Reference. `assets/vehicle-art/corolla-2011.md` records the actual 3 mm plate clearance. The main workflow builds the full reader alongside spec tests. | Reproduced the unresolved catalog link, added a failing fixture in `tools/test_reader.py`, then verified 66 documents and 915 internal links. The source archive and HTML reader contain no signing keys. |
| Privacy · 014 FR-010, NFR-023 | `diagnostics/Diagnostics.kt` keeps at most 128 timestamped crash or performance events younger than 14 days on each read. Only a one-use reviewed aggregate can be exported. The policy has no UI, event producers, disk adapter or automatic transmission. | `DiagnosticsTest.kt` passed eight isolated Kotlin/JUnit tests including exact expiry, privacy sentinels, cancellation during a read and failed writes. Run the integrated suites after wiring the storage and review screen. |
| Download · 016 FR-008, 017 FR-003 | [Release run](https://github.com/iWasifAli/VELOX/actions/runs/52628574314) verified the tag, signer and file hashes, then published both assets. `web/site/src/parkedPreview.ts` checks [the manifest](web/site/src/parked-preview.json). A verified stable offer takes precedence. Failed verification withholds both. | 31 site tests and both static browser journeys passed with the final metadata. Downloaded both public assets anonymously and matched the originals byte for byte. Verified the local page at 390, 1024 and 1280 pixels with a local redirect to the signed APK. [Pages deployment](https://github.com/iWasifAli/VELOX/actions/runs/52629158529) and [anonymous mobile browser download](https://github.com/iWasifAli/VELOX/actions/runs/52629267230) passed for the final manifest. |
| Parked APK · 001, 016, NFR-039 | Reviewed source [7a055e2](https://github.com/iWasifAli/VELOX/commit/7a055e2b429f3c1b15ac3986b39ea9459ffcf0b4) uses `-PparkedPreview=true`, `work.velox.launcher.preview`, SDK 29+, code 1, a separate signing certificate and no Home role, installer permissions, account linking or stable updates. See [the runbook](tools/release/README.md#parked-evaluation). | 344/344 release tests, lint 0 errors and 52 warnings. Checked the compiled manifest, empty pins and service origins, native and ZIP alignment, model parity and v3 signature. No hardware or emulator run. |
| Emulator · 015 | [Automotive instructions](docs/quality/parked-evaluation.md#android-studio-automotive-emulator) cover the public ARM64 APK and a separately delivered x86_64 APK. The latter substitutes the eight x86_64 libraries from the same Gradle build before alignment and preview signing. | Verified all eight ELF headers, 16 KiB alignment, signed identity and equality of all non-native app files excluding signature metadata. The alpha.1 x86_64 SHA-256 is `f3dbd7f3aad52d5674c16ea046ea3de7575155a3b4efc5cbf25c4aad433587ca`. Alpha.1 required stationary evidence. Alpha.2 removes that prerequisite. |
| Deployment · 017 FR-001/003/009, NFR-039 | [Main checks](.github/workflows/main.yml) validate PRs and deploy main via project-scoped OIDC and [staged promotion](tools/deploy-site). Fixed the SPA rewrite. Vercel Git is disconnected and automatic Git builds are disabled in configuration. README links point to production. The old staging workflow is disabled. [Runbook](docs/operations/deploy.md). No status changes. | [Actions promotion](https://github.com/iWasifAli/VELOX/actions/runs/52635814741) passed both checks and promoted 41cf374 after the flat CLI response fix. Live Chromium passed 54 visits including refreshes across all nine routes at 390×844, 1024×600 and 1280×720. Checked headers, camera policy and WebGL. Anonymous browser and direct APK bytes matched. Verified v3 signer, package and ZIP/ELF alignment. Tested failed and stale builds locally. Detached Vercel build accepted the Git setting. After merge verify the new production SHA and repeat public checks. No live rollback or hardware evidence. |
| Garage · 003 FR-001, FR-002, FR-009, FR-011 | [2011 Corolla XLi study](assets/vehicle-art/corolla-2011.md), `artwork.json`, `garage/Catalog.kt` and `web/site/src/catalog.ts` scope the local 2011 facelift. `garage/NumberPlate.kt` and `web/site/src/studioPlates.ts` share regional style and mount tables in `assets/vehicles/`. Android saves the plate with the local car. The site clears it on selection changes. | 29 website unit tests passed. Verified front and rear browser plate positions on Civic, Cultus and generic sedan. Check Filament on a real GPU. The Corolla GLB passed Khronos validation with 0 errors and 0 warnings. Trim and rights still need review. |
| Voice and startup · 001 FR-003, 008 FR-001, FR-007 | `Dashboard.kt`, `OfflineSpeech.kt` and `Cockpit.kt` keep an idle orb and let a tap skip passive wake. `greeting/` and `profile/DriverHost.kt` use a personal opt-in, offline English voice and 2.45 s original chime. Cold launcher start and waking after 60 s of screen sleep are proxies for ignition. | Verify live speech, full interruption paths and screen behavior on a panel. Before GPS is ready the welcome can play. Known motion stops it. |
| App requests · 004 FR-008, 005 FR-005 | `voice/QuickVoice.kt` and `QuickHandoff.kt` parse local music and navigation requests for explicit review. Recheck the handler, operation and driver after any saved Home lookup. No AI or browser fallback. | Check the named installed apps. Confirm the destination visually because the speech engine can mishear place names. |
| Android 10+ · 008 FR-001, 015 FR-008, 006 FR-004 | `voice/WakePhrase.kt`, `WakeInterruptions.kt`, `OfflineSpeech.kt` and `Cockpit.kt` support driver-specific activation, call interruption and explicitly enabled named AI commands via the verified English pack. Wake no longer requires opening Trips first. On Android 10–12L, `media/CallPlayback.kt` offers Play after a verified call when the paused output cannot be proven. | Test a real microphone, phone, trusted speech model, AI account and playback output. See [voice setup](android/VOICE.md) and the [compatibility matrix](docs/quality/compatibility.md). |
| Website · 017 FR-002 | Updated `web/site/src/Home.tsx` and `web/site/src/Download.tsx` to explain actual map, media, artwork and update behavior. Added a browser check for external mapping and parked installation. | Retest copy against the first approved regional catalog. |
| Checkpoint · `2ea05a9` | Added this file, [README](README.md) discovery, [agent rules](AGENTS.md), staged review enforcement in `tools/review.py` and requirement checks in `tools/check_specs.py`. | Keep this file current in each implementation commit. |
| Voice · `fb7796f`, `9c91bfc` | [Voice guide](android/VOICE.md) and [silent simulated demo](docs/media/voice.mp4). `voice/VoicePulse.kt`, `voice/LiquidMetal.kt` and `voice/VoiceOrb.kt` show cyan during speech and violet during processing and replies. The final fix removes the square halo at full input. | Test cabin noise, real recognition callbacks and sustained rendering. Only spoken fuel reviews currently have speech-engine word timing. Text proposals use a pulse. |
| Cockpit · `86157d7`, `28ffb98` | `PanelFormats.kt` adds regional clock and temperature settings. `scenes/SceneControls.kt` adds one-touch driver and output-specific equalizer recall. See `PanelFormatsTest` and `QuickSoundTest`. | Verify audio interruptions, output changes and layout on a panel. |
| Documentation · `57c0b29`, `2d12ac7` | Updated the [Android build guide](android/README.md), [theme gallery](docs/media/themes.png), feature links and demo references. | Refresh media when visuals change. |
| Audit · `082026c..7b6c1b0` | 17 reviewed commits address 64 reported findings across accounts, privacy, passenger sessions, playback, sync, maps, updates, website, staff tools and review automation. Run `git log --reverse --format=full 082026c..7b6c1b0` for changes and checks by slice. | Some fixes have source review only. Recheck live identity, deployment policies, installer recovery and physical interruptions. |

## Verification

Use [the build instructions](README.md#build-and-verify) from the repository root. Android requires JDK 17, SDK 35, Build Tools 35.0.0 and NDK 27.0.12077973. Browser suites use Node 24 and Chromium. Install locked dependencies in each web client with `npm ci`. Use a current stable Rust toolchain, isolated PostgreSQL 15+ and Python 3.11+ with Pandoc and lxml for the reader.

The following are local development results. They span multiple snapshots. None establishes readiness of a signed production candidate.

| Check | Last observed result and reproduction |
|---|---|
| Companion integration | 25 focused JVM tests passed for driver preferences, greetings, quick commands and offline recognition. Six isolated greeting guard simulations passed on API 29 and 35. An isolated dock check passed 21 simulations on APIs 29–35 with a stub for idle dispatch. In a synthetic four-voice experiment, the narrow grammar recognized “open map and set navigation to home” in all four recordings. The app requires independent evidence of Home from the broad decoder and a separate confirmation. This experiment does not measure end-to-end accuracy. |
| Alpha.2 cockpit | The preview passed 356 release tests across 49 suites. Captured Modern Night, Sport Day, Settings and the 800 × 360 dock using native graphics on simulated API 35. Lint reported zero errors and 52 warnings. Verified v3 signatures, certificate continuity, 16 KiB alignment and parity across ARM64 and x86_64. The voice test now checks the header and the stage. The first full debug runs exposed unreliable enumeration of the GPS listener. The new test feed captures the actual foreground subscription before sending a moving fix. The full debug rerun passed both moving-to-stale tests and all voice journeys. |
| Android 10 baseline | 35 targeted JVM checks passed for wake, provider requests, preferences, offline commands and call recovery. Dashboard and installer simulations passed 42 checks across API 29–35. Two legacy voice and four interruption simulations passed on 29–30. A separate synthetic speech check recognized “Hey Cultus” and “Hey XYZ” with three of four generated voices each. Cabin accuracy remains unverified. |
| Android release variant | The [parked build](android/README.md#parked-evaluation-package) with `a0b4597` app sources passed 356 tests in 49 suites. Lint reported zero errors and 52 warnings. Verified the signed ARM64 package and 16 KiB alignment. To rehearse the default unsigned build use this command. Run `(cd android && ./gradlew --dependency-verification strict --max-workers=2 -PversionName=1.2.3 -PversionCode=1002003 :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease)`. |
| Android debug | The `a0b4597` app and test sources passed 427 tests in 58 suites with zero skips, including 14 dashboard, 2 moving GPS, 2 native rendering and 28 installer recovery simulations. Run `(cd android && ./gradlew --dependency-verification strict --max-workers=2 :app:testDebugUnitTest)`. |
| Voice rendering | Six `VoiceOrbTest` checks passed. A separate sweep of 480 frames found transparent borders and opaque centers at 112 and 192 pixels. The 11-second H.264 clip decoded all 264 frames. Simulated levels provide no timing measurement on hardware. |
| Web | The integrated public site passed 33 unit and 2 Pages checks plus 4 release-focused browser checks on the alpha.1 manifest. Rebuild and repeat on any new manifest. A separate synthetic run covered all 45 browser cases across retries with longer local waits. Admin passed 11 unit and 12 browser checks. Passenger passed 6 unit and 6 browser checks. Run `npm test`, `npm run build`, `npm run test:e2e` in each client, plus `npm run build:pages` and `npm run test:pages` in `web/site`. |
| API and connected flow | With a disposable loopback `DATABASE_URL`, `(cd backend && cargo test --locked --features postgres-tests)` passed 35 tests. The separately invoked `tools/test-connected` passed pairing, guest queue receipt and revocation with two Chromium contexts, a local API and PostgreSQL. Identity and panel were fixtures. Never run against production data. |
| Packaging | An earlier `python3 tools/release/smoke.py` run verified an APK, updater pins and signed notice with disposable keys. That run predates the orb. A failed update must preserve the current app. Recover via a higher version. See [release tooling](tools/release/README.md). |
| Specs and assets | `python3 tools/check_specs.py` verifies the requirements and local links. `python3 tools/check_art.py` found 12,532 catalog selections, nine covered by studies and 12,523 with generic previews. All seven body styles have bundled fallbacks. |
| Handoff validation | `python3 -m unittest discover -s tools` passed 12 tests including catalog study navigation, invalid rows, duplicate and missing IDs, uncommitted edits, code removal and a deleted checkpoint. `python3 -m unittest discover -s tools/release` passed 14 tests. `sh tools/test_setup_review.sh` passed. |

## Blockers

1. **Hardware.** The owner's 2025 aftermarket panel is unidentified. Minimum target is Android 9+, ARM64 userspace, 2 GB RAM and OpenGL ES 3.0. No firmware is qualified. Record Android build, RAM, GPU, display and factory recovery path before a stationary install. Follow [compatibility](docs/quality/compatibility.md) and [performance](docs/quality/performance.md) for ignition, reverse camera, call, GPS loss, thermal and endurance tests.
2. **Navigation and art.** [Offline maps](android/MAPS.md) and [conditions](backend/CONDITIONS.md) have no approved production coverage. Use the external maps handoff. Keep live feeds disabled until coverage, rights and refresh jobs are verified. All three [vehicle studies](assets/vehicles/artwork.json) need visual and licensing approval. `python3 tools/check_art.py --release` must remain blocked while unapproved studies are bundled.
3. **Hosted integration.** Live email, staff MFA, separate phone networks, provider accounts, capacity, retention, deletion and restoration need controlled evidence. Do not copy credentials into this file. Verify [service budgets and recovery](docs/operations/service-operations.md) before operating hosted endpoints.
4. **Signed upgrades.** The [release workflow](.github/workflows/release.yml) is triggered by stable version tags. Do not create one for testing. Separate preview and stable signing identities and an independent update key were generated in private workspace storage. An encrypted backup was checked by decrypting and comparing its contents. Owner-controlled long-term storage, signing secret import, public pins and verified release configuration are outstanding. Panels discover a published version by checking the signed offer. Installation requires restart consent, interruption checks and any Android approval. Managed delivery is separate. Exercise actual install, refusal, interruption and higher-version recovery in J11.

## Update procedure

1. After each implementation, update the checkpoint, recent change, affected rows, tests actually run, failures, remaining blockers and first actionable next step. Use `git log -p -- handoff.md` for prior checkpoints. Never invent a future commit hash.
2. Recalculate the two summary rows after changing statuses. Verify the requirement IDs and totals with `python3 tools/check_specs.py`. Run the affected tests. Stage `handoff.md` alongside the implementation. The [review script](tools/review.py) checks staged changes under Android, web, backend, assets, contracts, tools, Git hooks and workflows. Markdown-only changes do not trigger this rule. Reviewers must check the substance.
3. Follow [AGENTS.md](AGENTS.md). On a fresh checkout run `tools/setup-review`. Use Graphify, Ponytail and Ponytail Review on the exact staged snapshot. Write detailed Conventional Commits. Require an independent agent to review each exact commit twice and record both passes before pushing. Recheck any amended commit. Never bypass hooks.
4. Keep the latest checkpoint short at the top. Record results against one candidate in the [release evidence format](docs/quality/release-criteria.md) when qualification begins. Source coverage, passing fixtures and documentation completeness do not establish production readiness.

## Functional requirements

**Complete** means implemented with direct repeatable local evidence for the specified software behavior. **In progress** means partial implementation, source-only review or a remaining required integration or verification. **Pending** means no implementation or qualifying evidence for the specified work. The counts cannot predict effort or establish release readiness. Use the linked specifications for full wording, scenarios and success criteria.

### [001 · Launcher and dashboard](specs/001-launcher-dashboard/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 001 FR-001 | Launcher and factory return | Complete | `android/app/src/main/AndroidManifest.xml` registers HOME and LAUNCHER. `PanelTools.kt` exposes Home settings. `DrivingTest.factoryShortcutNeedsExactlyOneSystemHomeWithoutGps` checks factory selection. |
| 001 FR-002 | Optional setup | Complete | `compatibility/PanelCheck.kt` offers local use, appearance, account and voice. `WelcomeTest.lateStorageCannotReintroduceADismissedInvitation` and `CapabilitiesTest.handoffsNeverReportDirectVehicleOrPhoneControl` check startup and update capability. |
| 001 FR-003 | Immediate Home and factory priority | In progress | `DashboardJourneyTest.firstLaunchKeepsTheDockAndOpensSettingsAndAppsWithoutGps` covers startup. `MainActivity.kt` yields on focus loss. The opt-in greeting has local timing, variation and audio guard tests. Camera and alert priority need panel tests. |
| 001 FR-004 | Eight one-touch actions | In progress | `DashboardJourneyTest.firstLaunchKeepsTheDockAndOpensSettingsAndAppsWithoutGps` checks eight clickable actions. `Panel.kt` can report a media key sent without knowing whether a player is available. |
| 001 FR-005 | Personal dock and pins | Complete | `PanelTools.kt` offers editing and reset. `PreferencesTest.rapidEditsApplyToTheLatestStoredLayout`, `DockLayoutTest.replacingOneUnavailableFavoriteDoesNotReorderOtherSlots` and `DrivingTest.dockSurvivesThemeAndDriverSideChanges` verify preservation. |
| 001 FR-006 | Idle and guidance priorities | In progress | `Dashboard.kt` swaps the car for guidance. `DrivingTest.staleFrozenAndFutureReadingsAreUnknown` covers unknown speed. Compact views omit source details and Home lacks consistent connection status. |
| 001 FR-007 | Installed apps and projection | In progress | `Panel.kt` lists launcher and Home activities. `HomeFavorites.kt` offers app shortcuts. Android Auto, CarPlay and the return path need verification with installed connection apps. |
| 001 FR-008 | Resizing and regional layouts | In progress | `DockLayoutTest.everySupportedWidthPreservesEightReachableActionsAndDriverOrder` and `PanelFormatsTest.weatherUsesTheChosenUnitAndRegionalDecimalSeparator` cover layout and units. `garage/GaragePage.kt` uses transient draft state. Resize recovery remains unverified. |
| 001 FR-009 | Private resume on wake | In progress | `DriversTest.firstUseIsOfflineAndSharedOrProtectedPanelsWakeNeutral` and `TripsTest.restartingRequiresExplicitResumeAndRetainsOneIdentity` cover isolation and recovery. Combined wake, source availability and queue privacy need a journey test. |

### [002 · Themes and personalization](specs/002-themes-personalization/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 002 FR-001 | Six offline designs | In progress | `Instruments.kt` varies gauge, font and motion. `AppearanceTest.textAndControlPairsMeetContrastAcrossAllTwelvePalettes` checks colors. Android rendering of all six distinct designs still needs comparison. |
| 002 FR-002 | Themes across driving states | In progress | `Dashboard.kt` applies shared colors and `Instruments.kt` respects reduced motion. No Android test covers every theme in guidance, media and calls under both lighting and motion settings. |
| 002 FR-003 | Preview and persistent appearance | Complete | `Appearance.kt` stages edits and discards unapplied changes. `AppearanceTest.resetIsStagedAndRetainsMotionAccessibility` and `PreferencesTest.reducedMotionIsLocalToEachDriverAndSurvivesReopening` verify reset and isolation. |
| 002 FR-004 | Preserve driver state | In progress | `AppearanceTest.applyingOnlyTouchesTheDesignOnTheLatestLayout` covers units, pins, driver side and dock. A theme switch during playback and an active trip with a customized car remains untested. |
| 002 FR-005 | Readability and focus | In progress | `AppearanceTest.textAndControlPairsMeetContrastAcrossAllTwelvePalettes` verifies contrast. `DockLayout.kt` sizes controls. Clipping, focus visibility and readability across sizes and both driver sides still need display checks. |
| 002 FR-006 | Adaptive live 3D | In progress | `garage/HomePreview.kt` limits resolution and cadence. `HomePreviewTest.twoGigabytePanelsKeepTheSameModelWithBoundedFrameCost` checks policy only. Independent effects and geometry scaling plus physical 2 GB performance remain unverified. |
| 002 FR-007 | Safe scene theme changes | Complete | `scenes/DriveScene.kt` limits layout edits. `AppearanceTest.scenesAndRemoteChangesPreserveLocalMotionChoice` and `SceneTest.reversibleActionsLeaveEssentialControlsAndIndependentManualEditsAlone` verify preservation. |

### [003 · Vehicle garage](specs/003-vehicle-garage/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 003 FR-001 | Correct scoped preview | In progress | `garage/Catalog.kt` chooses a scoped study or labeled generic body. `GarageTest.studiesRequireMatchingGenerationYearAndTrim` checks matching. All three dedicated studies still lack approval. |
| 003 FR-002 | Vehicle appearance | Complete | `garage/GaragePage.kt` offers paint, wheels, removable text badges and per-car regional plates. `NumberPlate.kt` builds two textured faces in memory. `GarageFinishTest.eachShippedBodyKeepsEveryIndexAndOnlySplitsItsWheelFaces` and `GarageFinishTest.badgeAndRevertingVisualChangesLeaveIdentityAndUnsupportedTrimIntact` check finish controls. |
| 003 FR-003 | Camera and welcome scene | In progress | `garage/Studio.kt` provides orbit, zoom, lighting and reset. `garage/GaragePage.kt` saves or discards edits. The camera movement lacks a separately offered, skippable welcome sequence. |
| 003 FR-004 | Restrained Home motion | Complete | `garage/HomePreview.kt` limits motion to the active, uninterrupted Home screen. `HomePreviewTest.guidanceCallsVoiceLifecycleAndUserPreferencePreemptThePreview` checks interruptions. `Dashboard.kt` prioritizes guidance over the car. |
| 003 FR-005 | Verified vehicle indicators | Pending | `compatibility/Capabilities.kt` reports unknown vehicle signals. No verified door or light source, stale-reading transition or observed-state renderer is implemented. |
| 003 FR-006 | Private art imports | Pending | `garage/Catalog.kt` uses bundled models and text badges. No personal model or emblem importer, validation, removal or fallback workflow exists. |
| 003 FR-007 | Renderer failure recovery | In progress | `PreviewResourcesTest.partialConstructorOrModelFailuresCleanUpBeforeEscape` checks teardown. `garage/Studio.kt` offers a still on failure. No simplified same-car geometry recovery is implemented. |
| 003 FR-008 | Offline Pakistan catalog | Complete | `assets/vehicles/pakistan.json` and `garage/Catalog.kt` support local search. `GarageTest.inclusiveYearsAliasesAndEngineSizesWorkOffline` and `GarageTest.everyBodyAndStudyHasAnOfflinePaintableModelAndPoster` exercise bundled coverage. |
| 003 FR-009 | Search without trim guessing | Complete | `garage/GaragePage.kt` keeps selection explicit and offers filter reset. `GarageTest.inclusiveYearsAliasesAndEngineSizesWorkOffline` and `GarageTest.savedCarsRoundTripWithoutInventingATrimOrChangingTheOtherCar` cover overlaps and blank trims. |
| 003 FR-010 | Rights and visual approvals | In progress | `tools/check_art.py` checks review scope and rejects unapproved releases. `assets/vehicles/artwork.json` lists Civic X, Cultus and Corolla XLi as studies. Dedicated approvals and cleared manufacturer marks remain outstanding. |
| 003 FR-011 | Multiple private vehicles | Complete | `garage/Catalog.kt` supports editing, removal and primary selection. `GarageFinishTest.interruptedEditsAndGuestSessionsCannotChangeAnotherGarage` verifies isolation. `sync/PortableSettings.kt` excludes garage data. |
| 003 FR-012 | Lightweight lists and fallback | In progress | `web/site/tests/garage.e2e.ts` checks missing-study fallback. Android `garage/Studio.kt` falls back to a still on load failure instead of retrying the generic body for a missing dedicated file. |

### [004 · Integrated navigation](specs/004-navigation/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 004 FR-001 | Search and route planning | In progress | `navigation/RoutePage.kt` supports saved places, stop ordering and ETA. Comparing routes still needs a current GPS origin. A manually chosen origin is pending. `PlannerTest.avoidsSelectedRoadTypesAndPreservesStopOrder` covers routing inputs. End-to-end Android search through route selection remains unverified. |
| 004 FR-002 | Downloadable map editions | In progress | `navigation/RegionPage.kt` manages editions. `RegionsTest.interruptionResumesOnlyTheMissingBytesAndKeepsTheWorkingCopy` exercises recovery. No validated coverage is published in the approved catalog. |
| 004 FR-003 | Offline navigation chain | In progress | `navigation/OfflinePlanner.kt` and `navigation/OfflineRouteMap.kt` use local data. `MapContentTest.allHttpRequestsFailLocallyWithoutEchoingSensitiveUrls` checks network isolation. A full disconnected Android journey with spoken rerouting remains unverified. |
| 004 FR-004 | Guidance layout | In progress | `navigation/RoutePage.kt` prioritizes the map, next turn, lanes and progress. `PlannerTest.laneHintsRequireAnEditionThatSupportsThem` checks lane eligibility. Visibility with the dock on short panels needs rendering tests. |
| 004 FR-005 | Authorized traffic and fallback | In progress | `navigation/DepartureBrief.kt` gates regional requests. `ConditionsTest.unavailableStatesDoNotMakeClaimsAboutTraffic` checks offline messaging. `backend/CONDITIONS.md` lists no enabled, approved feed. |
| 004 FR-006 | Recovery versus route edits | Complete | `navigation/DepartureBrief.kt` requires Confirm replacement. `GuidanceTest.reroutingCannotApplyAnElectiveEdit` and `DetourTest.onlyAnExplicitCurrentDecisionCanReplaceTheItinerary` separate recovery from approved changes. |
| 004 FR-007 | Guidance through interruptions | In progress | `navigation/Navigation.kt` silences prompts when ineligible. `GuidanceTest.eachApproachSpeaksOnceAndSkippingACallCueDoesNotReplay` covers skipped cues. Compatible in-call speech, camera priority and visual recovery remain unverified. |
| 004 FR-008 | External navigator | In progress | `DrivingTest.externalNavigationRequiresTheSelectedInstalledNavigationComponent` checks the chosen app. `Cockpit.kt` blocks launch during built-in guidance. `QuickHandoffTest` exercises targeted Maps intents. External guidance status and the return journey remain unverified. |
| 004 FR-009 | Arrival and trip completion | In progress | `navigation/Navigation.kt` ends guidance independently of trips. `TripsTest.withoutSavingOnlyTheArrivalIsShown` checks the final summary. Arrival through Home to parked trip completion lacks an integrated test. |
| 004 FR-010 | Credential-free covered routing | Complete | `navigation/RoutePage.kt` explains alternate-route limits. `PlannerTest.configUsesOnlyOneLocalTileExtractAndNoEndpoint` and `PlannerTest.invalidAndUncoveredPointsNeverReachTheRouter` verify local routing constraints on fixtures. |

### [005 · Music library and playback](specs/005-media-player/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 005 FR-001 | Local and USB music | In progress | `media/MusicPage.kt` supports browsing and refresh. `MusicBookTest.titlesArtistAlbumAndSourceFilterLocally` exercises filters. Offline decoding and playback from both storage types still need device tests. |
| 005 FR-002 | Favorites and playlists | In progress | `media/MusicPage.kt` removes only playlist references. `MusicBookTest.processRestartWaitsForAvailabilityAndRestoresPlaylistEdits` checks favorites, rename and order. Explicit playlist deletion with original files intact lacks a regression test. |
| 005 FR-003 | Transport and queue | In progress | `media/PlaybackService.kt` and `media/MusicPage.kt` implement Media3 transport and queue edits. `MusicBookTest.queueEditsKeepExistingOrderAndRejectUnknownItems` checks edits. Background playback and all transport modes need integration tests. |
| 005 FR-004 | Now playing and dock | In progress | `media/MusicPage.kt` shows artwork and progress for local tracks on tall layouts. `Dashboard.kt` retains transport during guidance. Panel playback lacks rich metadata and compact views omit track details. |
| 005 FR-005 | Actual source capabilities | In progress | `media/Music.kt` switches between local and panel playback. `Panel.kt` dispatches media keys. Spotify and YouTube have confirmed playback or search intents. Per-player session access, source-specific Bluetooth and radio controls and physical key feedback remain incomplete. |
| 005 FR-006 | Safe playback resume | In progress | `media/CallPlayback.kt` handles eligible local playback. `CallRecoveryTest.consentGuestForegroundAndSourceChangesAreIrrevocable` checks suppression. Combined driver switch, wake and output changes need device verification. |
| 005 FR-007 | Approved passenger queue | In progress | `media/Music.kt` appends verified requests. `SharedCatalogTest.editsAndForgettingSourcesDoNotMakeAnOldRequestPlayableAgain` checks eligibility. Uninterrupted Media3 playback during append needs an integration test. |

### [006 · Audio controls and sound tuning](specs/006-audio-controls/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 006 FR-001 | One-touch entertainment volume | In progress | `DashboardJourneyTest.firstLaunchKeepsTheDockAndOpensSettingsAndAppsWithoutGps` checks all three buttons. `Panel.kt` reads back media volume and mute. Button-to-feedback behavior on adjustable and fixed targets needs tests. |
| 006 FR-002 | Distinct volume targets | In progress | `Panel.kt` reads Android music volume, maximum and mute. Separate call, guidance and shared levels plus physical control synchronization across those targets are missing. |
| 006 FR-003 | Factory and call priority | In progress | `navigation/GuidanceSpeaker.kt` requests transient ducking. `media/CallRecovery.kt` handles calls. Actual mixing, assistant interruption, camera audio and warning priority require factory hardware checks. |
| 006 FR-004 | Restore eligible audio only | Complete | `media/CallRecovery.kt` tracks owner, item, output and session. `CallRecoveryTest.simultaneousCallAndGuidanceWaitForOneQuietIntervalAndRestoreOnce` and `CallRecoveryTest.manualPauseWhenAlreadyPausedCannotBeReplayedAfterHangup` verify overlapping events and intent. |
| 006 FR-005 | Edit and restore presets | In progress | `audio/SoundPage.kt` edits local EQ. `SoundTest.previewAlwaysReturnsToLastConfirmedSettings` verifies cancellation. Balance and fader use factory controls and cannot be captured in VELOX presets. |
| 006 FR-006 | Scoped preset recall | In progress | `scenes/SceneControls.kt` supports Home, scene and spoken recall. `QuickSoundTest.aTapCannotCrossAChangedSessionOrPin` checks stale taps. End-to-end volume and mute preservation across all three paths remains unverified. |
| 006 FR-007 | Verified local-only EQ | Complete | `audio/SoundPage.kt` exposes the factory handoff. `SoundTest.zeroOrMissingLocalSessionCanNeverAffectTheGlobalMix` and `SoundTest.incorrectReadbackRestoresPreviousSettings` check session scope and failed writes. |

### [007 · Bluetooth devices and hands-free calls](specs/007-bluetooth-calling/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 007 FR-001 | Paired devices and active roles | In progress | `calls/PairedDevices.kt` and `calls/PhonePolicyTest.kt` cover accessory links and unknown roles. Handset roles and pairing outcomes remain unverified. |
| 007 FR-002 | Factory and system handoff | In progress | `calls/PhoneBridge.kt` opens Bluetooth settings, dialer and managed calls without replacing the dialer. Verify return and refresh on a panel. |
| 007 FR-003 | Split roles and quick switching | In progress | `calls/PhonePage.kt` warns before opening Android settings and `Cockpit.kt` blocks handoff during calls. No stored role preferences or quick switch. |
| 007 FR-004 | In-call and wheel controls | In progress | `calls/PhoneBridge.kt` requests Android’s in-call screen. Answer, reject, mic mute and hang-up depend on that app. No mirrored wheel controls. |
| 007 FR-005 | Call interruptions during navigation | In progress | `Cockpit.kt`, `media/CallRecoveryTest.kt` and `navigation/GuidanceTest.kt` cover local pause and skipped prompts. Verify simultaneous calls and guidance on hardware. Quiet spoken prompts are absent. |
| 007 FR-006 | Authorized contacts and calling | In progress | `calls/PhoneFavoritesTest.kt` covers exact review of typed favorites before dialer handoff. Handset-scoped contacts, recents, one-touch and voice dialing are missing. |
| 007 FR-007 | Invalidate private phone choices | In progress | `calls/PhoneFavoritesTest.kt` covers driver and dialer changes. Guest access is gated in `Cockpit.kt`. Changing handsets behind one dialer is not detected. |

### [008 · Contextual voice assistant](specs/008-ai-assistant/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 008 FR-001 | Voice activation and status | In progress | `VoiceJourneyTest.kt` simulates push-to-talk, cancellation and lock. `voice/VoiceOrbTest.kt`, `voice/VoiceButtonTest.kt`, `voice/WakeTest.kt`, `LegacyVoiceJourneyTest` and `WakeInterruptionsTest` cover local activation, missing recognition and interruptions. Verify real wheel events and mic release on interruptions. |
| 008 FR-002 | Offline commands and touch fallback | Complete | `voice/OfflineSpeechTest.kt` exercises volume, mute, playback, next, Home and cancel. `Cockpit.kt` dispatches locally and `DockLayoutTest.kt` checks all eight controls. |
| 008 FR-003 | Per-driver provider selection | Complete | `voice/VoicePage.kt` discloses destination, shared text and costs before replacing one setup. `voice/ProviderTest.kt` checks all five protocols and driver binding with fixtures. |
| 008 FR-004 | Protected provider credentials | In progress | `voice/VoiceVault.kt` and `voice/ProviderTest.kt` cover owner binding, HTTPS and keyless loopback. Verify hardware-backed storage, lock interruption and removal on a panel. |
| 008 FR-005 | Neutral provider test and errors | Complete | `voice/OpenAiTransport.kt`, `voice/VoiceTest.kt` and `voice/ProviderTest.kt` cover neutral requests, connectivity, authorization, model, limit and inconclusive responses using fixtures. |
| 008 FR-006 | Per-request consent and context | In progress | `voice/Commands.kt` and `voice/ProviderTest.kt` enforce named activation and one supported command. `voice/VoicePage.kt` offers one text consent without category-specific choices. |
| 008 FR-007 | Contextual voice actions | In progress | `navigation/DetourTest.kt` covers fuel stops and exact confirmation. `scenes/SceneTest.kt` covers ambiguous names. Local app requests and saved Home handoff are implemented. General destination search, recipient selection and sharing by voice remain incomplete. |
| 008 FR-008 | Safe proposal execution | In progress | `voice/VoiceTest.kt` checks stale targets and rejects unsupported commands. `voice/OpenAiVoice.kt` rechecks proposals. No end-to-end test covers a reconnect or private-action request. |

### [009 · Drive Scenes and smart suggestions](specs/009-drive-scenes/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 009 FR-001 | Scene editor | In progress | `scenes/ScenePage.kt` provides the editor. `scenes/SceneTest.kt` covers persistence, naming, protected examples and removal. Duplicate, preview and reset lack a complete editor test. |
| 009 FR-002 | Scene actions and layout safety | In progress | `scenes/SceneControls.kt` handles all six action types. `scenes/SceneTest.kt` checks layout preservation. Combined EQ, playback and trip activation remains unverified. |
| 009 FR-003 | Pinned and spoken activation | In progress | `scenes/SceneTest.kt` checks exact names, ambiguity and stored pins. Verify that actual pin and speech dispatch enforce the same action gates and preview has no side effects. |
| 009 FR-004 | Scene results and undo | In progress | `scenes/SceneControls.kt` reports applied, requested and skipped actions. `scenes/SceneTest.kt` covers manual layout overrides. Combined undo after an EQ session change lacks a test. |
| 009 FR-005 | Opt-in scene suggestions | In progress | `scenes/DriveScene.kt` and `scenes/RainSuggestionTest.kt` cover hour and regional rain offers. Phone, location, saved place, active route and traffic triggers are absent. |
| 009 FR-006 | Quiet suggestions and dismissal | In progress | `scenes/RainSuggestionTest.kt` covers repeated events and trip dismissal. `Cockpit.kt` gates offers. Dismissal is session-only and camera takeover remains unverified. |

### [010 · Trip brief, instruments and journal](specs/010-trip-intelligence/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 010 FR-001 | Departure brief | In progress | `navigation/RoutePage.kt` shows plans, stops and ETA. `navigation/ConditionsTest.kt` and `backend/src/tests_conditions.rs` use fixtures. No approved live feed ships. |
| 010 FR-002 | GPS speed and trip progress | In progress | `DrivingTest.kt` and `trip/TripTest.kt` cover units and signal loss. In compact guidance `Dashboard.kt` hides trip progress and `navigation/RoutePage.kt` shows remaining route estimates instead. |
| 010 FR-003 | Independent trip and guidance lifecycle | In progress | `trip/TripsTest.kt` covers resume and `passenger/PassengerHostTest.kt` covers offline closure. Verify that ending guidance preserves both an active trip and its passenger session together. |
| 010 FR-004 | Journal, parking and milestones | Complete | `trip/TripPage.kt`, `trip/JournalTest.kt` and `trip/ItineraryTest.kt` cover arrival history, parking, favorites, saved itineraries and milestone recalculation after single or bulk deletion. |
| 010 FR-005 | Separate capture and backup consent | Complete | `trip/JournalTest.kt`, `trip/TracksTest.kt` and `sync/BackupTest.kt` exercise summary opt-out, per-trip GPS consent, immediate recording stop, retained samples and independent upload permission. |
| 010 FR-006 | Private trip card sharing | Complete | `trip/TripPage.kt` previews and sends the same confirmed card through the chooser. `trip/TripTest.kt` checks redaction and `DrivingTest.kt` checks unlocked journal access. |

### [011 · Driver profiles and cloud sync](specs/011-profiles-cloud-sync/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 011 FR-001 | Driver and Guest isolation | In progress | `profile/DriversTest.kt` and `trip/TracksTest.kt` cover protected startup, isolated PINs and temporary Guest data. Full profile switching and secure storage need shared-panel verification. |
| 011 FR-002 | Optional phone identity hint | Pending | `calls/PairedDevices.kt` only inspects accessories. `profile/DriverHost.kt` has no phone-to-driver match or match-based resume offer. |
| 011 FR-003 | Single-use QR and email login | In progress | `link/PanelLinkTest.kt` and `web/site/tests/connected.mjs` cover approval, proof exchange, deadlines and cancellation. The ten-minute email expiry still requires provider configuration and verification. |
| 011 FR-004 | Signed-out access boundaries | In progress | `navigation/RegionsTest.kt` checks public downloads and `link/PanelLinkTest.kt` checks gated services. Local AI works independently of linking. The approved map catalog is empty. |
| 011 FR-005 | Category consent and account recovery | Complete | `sync/BackupPage.kt`, `sync/BackupTest.kt` and `backend/src/tests_sync.rs` cover six independent categories, separate track consent and account-authorized restore without a recovery code. |
| 011 FR-006 | Backup privacy and local permissions | In progress | `sync/PortableSettings.kt` restricts exported fields and `sync/BackupTest.kt` checks portable subsets. Verify fresh permission and credential prompts after restoring to a replacement panel. |
| 011 FR-007 | Offline retries and conflicts | Complete | `sync/BackupPage.kt`, `sync/BackupTest.kt` and `backend/src/tests_sync.rs` cover status, withdrawal, optional cloud erasure, deduplicated retries and explicit conflict resolution. |
| 011 FR-008 | Owner control and data export | Complete | `web/site/tests/website.e2e.ts`, `backend/src/tests_account.rs` and `link/PanelLinkPage.kt` cover linked devices, revoke, export, local removal, deletion confirmation and offline-copy warnings. |
| 011 FR-009 | Deletion and retention deadlines | In progress | `backend/src/tests_account.rs`, `backend/src/tests_sync.rs` and `profile/DriverStore.kt` cover revocation, replay denial and local erasure. Verify 24-hour removal and 30-day backup expiry operationally. |

### [012 · Passenger music requests](specs/012-passenger-experience/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 012 FR-001 | Driver selects the shared catalog | Complete | `passenger/PassengerPage.kt`, `PassengerHostTest` and `SharedCatalogTest` check session authorization and explicit track selection. |
| 012 FR-002 | Timed invitations and approval | Complete | `backend/src/passenger.rs` binds temporary labels and two-minute invitations to guests. `passenger/PassengerHost.kt` gates admission. See expiry and approval tests in `backend/src/tests.rs`. |
| 012 FR-003 | Mobile search across networks | In progress | `web/passenger/tests/guest.spec.ts` covers filtered requests and feedback. Repeat over independent phone and panel networks. |
| 012 FR-004 | Queue requests only | Complete | `backend/src/passenger.rs` limits guest actions to the approved list and requests. Guest scope and revocation tests in `backend/src/tests.rs` pass. |
| 012 FR-005 | Shared metadata privacy | Complete | `passenger/SharedCatalog.kt` maps tracks to random IDs. `SharedCatalogTest` and guest browser tests cover visibility. Drivers must review fallback titles. |
| 012 FR-006 | Exactly-once additions | In progress | `PassengerHostTest` covers lost receipts, call deferral and revocation. Verify ten requests during guidance on a real panel with no source change. |
| 012 FR-007 | Revoke or end a session | In progress | `PassengerHostTest` covers four-hour expiry and failed closure. Remote metadata can remain visible after offline shutdown until server closure or expiry. |

### [013 · Hosted service administration](specs/013-admin-console/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 013 FR-001 | Staff MFA and driver isolation | In progress | `backend/src/admin/session.rs` and `backend/src/tests_admin.rs` check roles and MFA against a stub. Validate live identity and cookie boundaries. |
| 013 FR-002 | Service policies and periods | Complete | `backend/src/admin/policy.rs`, `web/admin/tests/admin.e2e.ts` and `backend/src/tests_admin.rs` cover defaults, overrides, periods and storage. |
| 013 FR-003 | Effective limits and pauses | Complete | `backend/src/usage.rs` and `backend/src/tests_admin.rs` cover expiry, override precedence and suspension. `web/admin/src/Review.tsx` shows the proposal. |
| 013 FR-004 | Review, accrued use and storage | Complete | `web/admin/src/Review.tsx` shows policy impact. `backend/src/tests_admin.rs` covers concurrent confirmation, accrued use and preserved backups. |
| 013 FR-005 | Driver allowances and resets | Complete | `web/site/src/AccountUsage.tsx` gives UTC resets, free space and cleanup steps. `web/site/tests/website.e2e.ts` checks usage and stale owner changes. |
| 013 FR-006 | Pause, resume and audit history | Complete | `web/admin/tests/admin.e2e.ts` exercises staff workflows. `backend/src/tests_admin.rs` checks attributable changes and access. |
| 013 FR-007 | Minimized operator views | In progress | `backend/src/admin/policy.rs` limits projections. Seed private data and inspect all history, reasons and exports before sign-off. |
| 013 FR-008 | Limits isolated from local use | In progress | `backend/src/usage.rs` separates hosted meters. Exercise each exhausted service alongside offline navigation and local commands in J09. |
| 013 FR-009 | Release operator and retention | In progress | `backend/src/tests_admin.rs` checks scope and retention. Stable receipts require manual import. Managed delivery, compatibility and retention operations need integration. |

### [014 · Driver safety and privacy](specs/014-safety-privacy/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 014 FR-001 | Factory takeover priority | In progress | `MainActivity.kt` yields focus. Test actual reverse, emergency and warning takeovers before declaring any panel supported. |
| 014 FR-002 | Access independent of telemetry | In progress | `Driving.kt` and `DrivingTest` separate speed validity from editor access. `DashboardJourneyTest` covers missing permission and `MovingCockpitTest` exercises moving and stale GPS. Complete the device matrix on real panels. |
| 014 FR-003 | Moving and uncertain access | In progress | `Dashboard.kt`, `PanelTools.kt` and `DashboardJourneyTest` cover the dock and lock. Complete the moving-state matrix for every tool. |
| 014 FR-004 | Precise, expiring confirmation | In progress | `voice/OpenAiVoice.kt`, `calls/PhonePolicy.kt` and `navigation/Navigation.kt` have distinct paths. Check clarification, timeout and interruption across all paths. |
| 014 FR-005 | Profile unlock for private edits | In progress | `Cockpit.kt` gates settings and driver actions. Exercise re-entry from shortcuts, scenes and voice during profile changes. |
| 014 FR-006 | Permission refusal and revocation | In progress | `PanelTools.kt` and `DashboardJourneyTest` exercise startup without GPS permission. Test refusal and revocation during each live integration. |
| 014 FR-007 | Local wake and provider consent | In progress | `voice/WakePhrase.kt`, `voice/VoiceVault.kt`, `WakeTest` and `ProviderTest` cover local rules. Check live context disclosure and key exclusion. |
| 014 FR-008 | Wake, trips and sharing defaults | In progress | `profile/DriverHost.kt`, `trip/Trips.kt` and `sync/BackupPage.kt` separate controls. Verify shared cards and wake privacy end to end. |
| 014 FR-009 | Permission help and skip | In progress | `PanelTools.kt` offers Skip for optional GPS. Check denials, help and retries for each integration on hardware. |
| 014 FR-010 | Local diagnostic retention and export | In progress | `DiagnosticsTest` covers 14-day expiry and explicit redacted export. Connect private storage, event collection, expiry scheduling and explicit review in [the next step](#next-implementation). |
| 014 FR-011 | Recheck every action | In progress | `Cockpit.kt` and `updates/PrivateInstaller.kt` enforce local checks. Test interruptions at final execution across every action origin. |

### [015 · Panel compatibility and performance](specs/015-device-compatibility/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 015 FR-001 | Published firmware register | In progress | [Compatibility matrix](docs/quality/compatibility.md) records unverified targets. Add dated real results and surface them publicly. |
| 015 FR-002 | Core support qualification | Pending | Run J01 and J10 with navigation, audio, factory Home recovery, warnings and camera on an identified panel. |
| 015 FR-003 | Capability labels and recheck | Complete | `compatibility/PanelCheck.kt` and `CapabilitiesTest` distinguish direct, read-only, handoff, permission, offline, unsupported and unknown states. |
| 015 FR-004 | Panel and integration report | In progress | `compatibility/Capabilities.kt` reports known and unknown roles. Confirm projection, radio, phone, steering and vehicle signals on each firmware. |
| 015 FR-005 | Layout, units and regional formats | In progress | `DockLayoutTest` and `PanelFormatsTest` cover layout, clock and temperature logic. Complete scaled portrait, wide and driver-side validation. |
| 015 FR-006 | Adaptive graphics and priority | In progress | `garage/HomePreview.kt`, `garage/Studio.kt`, `HomePreviewTest` and `VoiceOrbTest` exercise tiers. Measure concurrent rendering and controls on 2 GB. |
| 015 FR-007 | Qualification report | Pending | Collect timing, telemetry availability, setup, interruption and takeover results following the [performance protocol](docs/quality/performance.md). |
| 015 FR-008 | Minimum panel measurements | Pending | Record the real 64-bit Android environment, GPU, RAM, firmware and measured behavior on the target tier. |

### [016 · Automatic application updates and versioned releases](specs/016-application-updates/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 016 FR-001 | Automatic and manual discovery | In progress | `updates/PanelUpdater.kt` schedules checks. Confirm startup, reconnect and periodic work on firmware with background restrictions. |
| 016 FR-002 | Settings and transfer policy | In progress | `updates/UpdatePage.kt` and `PanelUpdatesTest` cover controls and network rules. Exercise progress, waiting reasons and retry on device. |
| 016 FR-003 | Feed and package validation | In progress | `updates/SignedRelease.kt` and `PanelUpdatesTest` reject invalid offers. Verify every supported data upgrade path and actual Android package parsing. |
| 016 FR-004 | Restart approval and final check | In progress | `updates/PrivateInstaller.kt` and `PanelUpdatesTest` recheck eligibility. Verify calls, guidance, external navigation and factory takeover. |
| 016 FR-005 | Android approval and refusal | In progress | `updates/PrivateInstaller.kt` respects installer decisions. Test prompts, denial and authorized unattended behavior on each firmware. |
| 016 FR-006 | Interrupted update and migration | In progress | `updates/InstallerRecoveryTest.kt` simulates missing callbacks. Verify durable data after signed upgrades and power interruption. |
| 016 FR-007 | Managed delivery | In progress | `backend/src/admin/policy.rs` records controls. Connect authorized operator changes to actual private and managed distribution. |
| 016 FR-008 | Separate stable and evaluation offers | In progress | `web/site/src/stable.test.ts` and `PanelUpdatesTest` reject invalid metadata. Verify separation with real managed and paused channels. |
| 016 FR-009 | Automatic release per tag | In progress | [Workflow](.github/workflows/release.yml) and `tools/release/smoke.py` exercise publication checks locally. Hosted disposable signing passed. Original identities, a qualified tag and panel discovery remain unverified. |

### [017 · Public website, downloads and QR access](specs/017-public-website/spec.md)

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| 017 FR-001 | Seven public routes | Complete | `web/site/src/routes.ts`, `web/site/tests/website.e2e.ts` and `tools/test-connected` cover direct entry, public exploration and guest separation. |
| 017 FR-002 | Product and installation guidance | Complete | `web/site/src/Home.tsx` describes bundled models, media handoff and coverage limits. `web/site/tests/website.e2e.ts` checks the fallback navigator and parked update steps. |
| 017 FR-003 | Verified download availability | In progress | `web/site/src/stable.test.ts` and browser fixtures verify metadata and unavailable states. Public prerelease assets and the live Pages download passed. Verify the production feed separately. |
| 017 FR-004 | Verified email and session | In progress | `web/site/src/session.tsx` and website tests cover retry, token refresh, account isolation and logout. Verify live mail and sign-out. |
| 017 FR-005 | Local camera, image and paste | Complete | `web/site/src/Scan.tsx` and `web/site/tests/website.e2e.ts` test explicit camera use, decode, failure, shutdown and manual alternatives. |
| 017 FR-006 | First-party invitation parsing | Complete | `web/site/src/invitations.ts`, `web/site/src/policy.test.ts` and backend expiry tests reject invalid requests and separate decoding from grants. |
| 017 FR-007 | Distinct guest and panel grants | Complete | `web/site/tests/connected.mjs` and website tests verify explicit approval, matching owner and server success using fixture identities. |
| 017 FR-008 | Data minimization and recovery | In progress | `web/site/src/Scan.tsx` and browser tests cover failed services. Check deployed logs, headers and diagnostics with privacy sentinels. |
| 017 FR-009 | Responsive accessibility | In progress | `web/site/tests/website.e2e.ts` and `web/site/tests/garage.e2e.ts` exercise layouts. Check focus, contrast, assistive technology and panel touch targets. |
| 017 FR-010 | Catalog, generics and trim fidelity | In progress | `web/site/src/catalog.test.ts` and `tools/check_art.py` cover selection and fallbacks. All three dedicated studies await accuracy and rights approval. |
| 017 FR-011 | On-demand viewer and recovery | Complete | `web/site/src/studio.ts`, `web/site/tests/garage.e2e.ts` and `web/site/tests/preview.pages.ts` exercise lazy loading, poster recovery and fullscreen teardown. |
| 017 FR-012 | Browser-local saved appearance | Complete | `web/site/tests/garage.e2e.ts` covers save, reload, clearing, unavailable storage and local-only selection. |

## Non-functional requirements

Read the [full NFR register](docs/quality/non-functional-requirements.md) for measurement methods and journey IDs. A pending measurement can coexist with implemented functionality.

| ID | Scope | Status | Evidence and remaining work |
|---|---|---|---|
| NFR-001 | Home startup and wake | Pending | Measure ten cold launches and ten wakes after Android hands off Home. Targets are 2 s and 500 ms. |
| NFR-002 | One-touch response | In progress | `DockLayoutTest` and `DashboardJourneyTest` cover reachability. Measure feedback within 100 ms on both driver sides. |
| NFR-003 | Animated guidance | Pending | Capture 30 fps or better guidance traces with audio and graphics competing for resources. |
| NFR-004 | Full experience on 2 GB | In progress | `HomePreviewTest` covers tier logic. Measure six themes, interactive 3D at 15–30 fps and 50–75% linear resolution. |
| NFR-005 | Idle and hidden rendering | In progress | `garage/HomePreview.kt`, `voice/VoiceOrb.kt` and web studio teardown limit work. Check native memory and frame traces over repeated entry and exit. |
| NFR-006 | Four-hour endurance | Pending | Run a mixed workload on an identified rig. Record heat, kills, hangs and functional loss. |
| NFR-007 | Offline voice latency | Pending | Measure recognition-to-dispatch p95 against 300 ms for the local corpus. |
| NFR-008 | Read and theme latency | Pending | Measure populated local reads at p95 ≤ 50 ms and cached theme changes within 500 ms. |
| NFR-009 | Rerouting speed | Pending | Qualify a region and replay fixed deviations against p95 ≤ 5 s. |
| NFR-010 | Factory priority | In progress | Focus and lock simulations cover interruption. Compare factory camera, physical controls and warnings with the baseline. |
| NFR-011 | Access independent of motion | In progress | `DashboardJourneyTest` and `MovingCockpitTest` cover missing and changing GPS. Repeat with every shortcut, voice action, automation and installer path. |
| NFR-012 | Honest telemetry | In progress | `CapabilitiesTest` and `DrivingTest` cover missing signals. Verify disconnect and reconnect behavior on firmware. |
| NFR-013 | Offline independence | In progress | Local commands, files and route fixtures exist. Repeat J02, J04 and J09 signed out with downloads, airplane mode and suspension. |
| NFR-014 | Recovery and durability | In progress | Map, journal and installer recovery tests cover interruptions. Cut power around each persistent write on a test rig. |
| NFR-015 | Consent and conflict safety | In progress | `sync/BackupTest.kt` and `backend/src/tests_sync.rs` cover retries. Repeat with two real panels and delayed responses. |
| NFR-016 | Guest queue integrity | In progress | `PassengerHostTest` and connected browser tests cover retries. Verify actual playback and queue persistence under host interruption. |
| NFR-017 | Firmware compatibility | Pending | No Android 9+ ARM64 firmware has a dated full capability report. |
| NFR-018 | Eligible update reach | In progress | Signed rehearsal and policy tests pass locally. Verify reconnect, latest stable, managed exclusion, restart consent and Android approval on actual panels. |
| NFR-019 | Local credential protection | In progress | `link/AndroidVault.kt` and `voice/VoiceVault.kt` exist. Verify lock removal, Keystore invalidation and backup exclusions. |
| NFR-020 | Account and role boundaries | In progress | PostgreSQL staff, guest and panel tests pass with fixture identities. Repeat with actual MFA and revoked sessions. |
| NFR-021 | Microphone and stale actions | In progress | `VoiceJourneyTest` covers lock and cancellation. Confirm microphone closure during calls and transitions, plus zero ambient transmission. |
| NFR-022 | Transport and storage protection | In progress | HTTPS rules and local vaults exist. Verify deployed TLS, device and service encryption and restoration. |
| NFR-023 | Local-only diagnostics | In progress | Administrative projections are bounded. Complete 014 FR-010 and trace privacy sentinels through logs, reports and outbound traffic. |
| NFR-024 | Withdrawal and deletion | In progress | `backend/src/tests_account.rs` and sync tests cover deletion. Restore an isolated backup and retry an old transfer. |
| NFR-025 | Invitation separation | In progress | Local image, synthetic camera, paste, expiry and revocation checks pass. Repeat on real cameras and origins. |
| NFR-026 | API latency | Pending | Benchmark warm p95 ≤ 300 ms and cold p95 ≤ 2 s with provider time separated. |
| NFR-027 | Guest acknowledgement latency | Pending | Measure durable panel receipts over two networks at p95 ≤ 2 s. |
| NFR-028 | Service availability | Pending | Collect monthly availability against 99.5% and exercise provider outages with a working local cockpit. |
| NFR-029 | Capacity | Pending | Seed 1,000 isolated accounts and simulate 100 daily users. Qualify at 50 concurrent panels. |
| NFR-030 | Disaster recovery | Pending | Rehearse isolated restore and demonstrate both recovery time and data loss within 24 hours. |
| NFR-031 | Service budget | In progress | [Operations plan](docs/operations/service-operations.md) sets a USD 50 monthly ceiling. Verify free-tier eligibility, spend alerts and suspension behavior. |
| NFR-032 | Atomic limits | In progress | `backend/src/tests.rs` and `backend/src/tests_admin.rs` cover last-unit contention and accrued use. Repeat across services and two real devices. |
| NFR-033 | Stateless service restart | In progress | PostgreSQL persists accepted work. Replace handlers mid-request and verify retry and authorization outcomes. |
| NFR-034 | Accessible driving layouts | In progress | `AppearanceTest` and `DockLayoutTest` cover palettes and reach. Exercise focus, scale and motion on real displays. |
| NFR-035 | Text, units and formats | In progress | `PanelFormatsTest` checks regional values. Externalize remaining inline English text and test unit clipping on rotation. |
| NFR-036 | Public access across screens | In progress | Website browser suites cover responsive public routes. Confirm full keyboard access and real anonymous download on panel browsers. |
| NFR-037 | Truthful unavailable states | Complete | Website tests cover unavailable metadata, blocked storage, aborted login, rejected codes, revoked grants and service loss. |
| NFR-038 | Contracts and adapters | In progress | [HTTP contract](contracts/openapi/velox.yaml) and typed adapters exist. Verify substitutions and API compatibility across clients. |
| NFR-039 | Portable delivery | In progress | Strict builds and disposable signing pass. Prove clean provisioning, migration and restore with independent infrastructure. |
| NFR-040 | Distribution rights | In progress | [License](LICENSE) and [notices](third-party/README.md) exist. Clear artwork, dependencies and regional rights, then complete private acceptance. |
