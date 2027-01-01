# Release criteria

**Current phase** Specifications, website development and release automation. Hardware, published APK, hosted integration and production service evidence remain separate from document quality. No Android build or public rollout is certified here.

## Release record

For each run record the build, date, tester, relevant requirement and scenario IDs, panel and firmware or browser and viewport, region edition, permissions, connectivity, expected behavior, actual result and evidence. Use **Passed**, **Failed**, **Blocked** or **Unrun**. Record synthetic or simulated results separately from physical, live and production tests. A capability outside the published scope needs a documented fallback result. Use synthetic profiles for testing and retest after a relevant change.

Each row traces the [feature specifications](../product/requirements.md) and [non-functional register](non-functional-requirements.md) to the [complete journeys](../product/user-journeys.md).

| Gate and features | Required evidence | Journeys | NFR IDs |
|---|---|---|---|
| Cockpit 001–003 | Six-theme gallery, fixed essential positions, both driver sides, lighting, motion and rich 3D on 2 GB | J01, J05, J10 | 001–005, 034–035 |
| Vehicle identity 003, 017 | Complete generic coverage of seven body styles, explicit labels, usable 3D and posters for every selection. Verify real references and permissions separately for each released dedicated model. | J05, J10, J12 | 004, 034–036, 040 |
| Hardware and safety 014–015 | Camera and warning priority, access without location, system restrictions, accurate instruments, factory exit and no interrupted-action replay | J01, J10 | 010–012, 017 |
| Navigation and trips 004, 010 | Local setup, region download, search, alternatives, missed turns, spoken and visual guidance, coverage loss, journal and parking | J02, J08 | 009, 012–015, 031 |
| Media and calls 005–007 | USB removal, phone and radio control or handoff, split and single phone reports, tuning scope, foreground guidance and manual pause respected | J03 | 002, 010, 012–013 |
| Voice and scenes 008–009 | Test OpenAI, Gemini, Claude, Ollama and a compatible endpoint. Include rejected credentials, unknown model, quota, cancellation, ambiguity, partial results and undo. | J04, J05 | 007, 019, 021–023 |
| Profiles and privacy 011, 014 | Guest isolation, QR and email login, protected wake, selective sync, no key leakage, deletion, revocation and account recovery | J06, J08 | 015, 019–025 |
| Passenger 012 | Independent phone network, approved catalog, expiry, queue retries, revocation and no playback takeover | J07 | 016, 020, 025, 027 |
| Administration 013 | Account isolation, usage windows, override expiry, pause, backup cap, audit minimization and local continuity | J09 | 020, 023, 032 |
| Performance 015 | Lowest supported panel traces, frame pacing, response times, cached changes, regional workloads and endurance | J01–J05, J10 | 001–009 |
| Updates 016 | Stable tag validation, signed feed and APK for all eligible panels, interrupted transfer, compatibility and signature rejection, Android approval variants, managed pause and higher-version recovery | J11 | 010–011, 014, 018 |
| Public site 017 | Seven direct routes including the local garage preview, responsive access, real signed download or clear unavailability, email verification, sign-out, all scanner modes, approval separation and camera release | J12 | 019–020, 022–025, 034, 036–037 |
| Hosted deployment | Capacity, availability, latency, recovery, free-tier eligibility and operator spend controls | J07–J09, J11–J12 | 024, 026–033 |
| Open distribution | Reproducible builds, API compatibility, migration evidence, licensed code and media, source availability, rights notices, regional agreements and compatibility reports | All | 038–040 |

## Vehicle coverage gate

Require **100% generic fallback coverage** across the [vehicle catalog](../design/vehicle-catalog.md). For each year, market and optional trim, verify a working generic 3D model and matching image for its `body` value, even if a detailed asset also exists. Check sedan, hatchback, SUV, pickup, van, wagon and coupe independently. Missing styles, absent or misleading labels, incorrect shapes and uncleared content fail acceptance. Exercise paint, orbit, reduced detail, stills, rapid changes and recovery without showing an old selection.

Track dedicated coverage separately in the [artwork register](../../assets/vehicles/artwork.json). Before publishing a model as accurate, check every boundary year, market, facelift and visible trim against [actual side, front, rear and angled references](../design/3d-guidelines.md). Verify the poster, detail levels, source, permissions, reviewer, date and asset version. Run `python3 tools/check_art.py --release` and inspect the supporting evidence. A missing dedicated model goes on the backlog and uses the labeled generic preview. It does not delay launch.

Both detailed studies remain unapproved. The local 2016–2018 Civic X study covers 1.8 Oriel or unspecified trim. The local 2007 Cultus study covers unspecified trim only. Verify the work-in-progress labels in development and test a different trim of each car. Unsupported trims must resolve to the correct generic body. An unapproved study cannot ship as a verified vehicle.

## Before a public release

For every Android candidate, run the [2 GB head-unit lab](../../tools/lab/README.md) on Android 10 and 15. Attach exact build and install evidence, then exercise the supported journeys and upgrade recovery. Require separate physical evidence for panel qualification.

- Run every story’s independent test and all acceptance scenarios and success criteria. Resolve failed, blocked and unrun required checks. Priorities order private work within the complete first release.
- Qualify physical devices against the [compatibility matrix](compatibility.md) and [performance protocol](performance.md). Record exact OS and firmware, storage and memory budgets, platform restrictions, source freshness and accepted import limits.
- Validate actual regional downloads, update frequency, free traffic coverage, weather permissions and attribution. Publish region-specific limitations and configure account allowances within the [service budget](../operations/service-operations.md).
- Apply Apache 2.0 to VELOX-owned software. Verify redistribution terms separately for dependencies, artwork, logos, text, speech models, typography, maps and data. Provide all six design galleries and seven clearly labeled generic vehicle styles.
- Complete [security and retention checks](../security/privacy-and-security.md), applicable privacy, driving and data-transfer reviews, provider eligibility and tested support and recovery procedures.
- Exercise a new tag, changed tag, wrong signer, interrupted draft, stale version and unavailable credentials in an isolated release environment. Confirm every eligible test panel can discover the same approved stable release while signed out.
- Complete the [delivery process](../operations/testing-and-delivery.md). A website may explain prerelease status while distribution remains closed. Confirm actual release metadata and a verified first-install package before enabling public download.

A successful document check establishes the presence and consistency of written requirements. Only recorded tests against the intended build and target environment establish release readiness.
