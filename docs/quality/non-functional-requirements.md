# Non-functional requirements

These are the release targets for [all feature groups](../product/requirements.md). They describe what must remain true when the hardware slows down, a permission disappears, multiple people use the car or a hosted service fails. No hardware measurements or provider guarantees are implied.

**Reading the register.** Each ID identifies a single acceptance check across features. Follow the [numbered journeys](../product/user-journeys.md) and linked protocols to collect evidence. An engineering target needs a measurement before anyone claims it. Operating objectives guide deployment and recovery. They do not guarantee service levels on free infrastructure.

## Panel and driving experience

Use the [performance protocol](performance.md) for timing, load and sampling. Test the least capable supported hardware first.

| ID | Acceptance target | Verification |
|---|---|---|
| NFR-001 | Usable Home within 2 seconds cold and 500 ms on resume after Android handoff. Record every cold start above 4 seconds separately. | J01, ten launches and ten wakes |
| NFR-002 | Default essential actions reachable in one touch with no scrolling and visible feedback within 100 ms. | J03 and J10, both driver sides |
| NFR-003 | Active animated guidance sustains at least 30 fps with concurrent audio. The car’s rendering cannot consume this budget. | J02, J10, separate frame traces |
| NFR-004 | Every supported 2 GB panel offers all six themes, interactive 3D and customization. Target 15–30 fps and 50–75% linear resolution for the active car layer on that tier. | J05, J10, full gallery and live scene |
| NFR-005 | No idle scene redraws while content is unchanged. Limit caches, release hidden work and avoid unbounded resource growth. | Idle trace, repeated scene entry and exit |
| NFR-006 | Complete a four-hour mixed workload without an app crash, unresponsive application, memory kill or lost essential function. | Endurance and thermal run |
| NFR-007 | Local command dispatch after recognition at p95 ≤ 300 ms, independent of provider availability. | J04, offline command corpus |
| NFR-008 | Common local reads at p95 ≤ 50 ms. Cached theme changes visible within 500 ms. | J05, J06, populated profiles |
| NFR-009 | Offline reroute at p95 ≤ 5 seconds within the supported regional workload. | J02, fixed route deviations |

## Availability, integrity and safety

Use the [compatibility matrix](compatibility.md) to distinguish a device limitation from an application failure.

| ID | Acceptance target | Verification |
|---|---|---|
| NFR-010 | No delayed or covered factory camera, missed warning, blocked physical control or interrupted command replay. | J01 and J10, compare factory baseline |
| NFR-011 | No app interaction requires a parking prompt, gear signal or speed check. Missing GPS affects only features using actual location data. Apply the same profile, permission and platform checks to touch, voice, scenes and shortcuts. | J04, J05 and J10, GPS denial, simulated travel and interruptions |
| NFR-012 | No stale GPS value, fictional vehicle state or unsupported operation presented as successful. | J02, J03 and J10, disconnect and reconnect |
| NFR-013 | Local profiles, basic voice, playback, controls and downloaded routes work signed out, in airplane mode and during service suspension. | J02, J04 and J09, deny each dependency |
| NFR-014 | After process death, power loss or a cancelled download, retain the last complete state, region and usable installation. Recover without duplicating a trip or resuming private actions. | J01, J08 and J11, interrupt each commit stage |
| NFR-015 | Synchronize only approved categories. Resolve revision conflicts without silent data loss. Duplicated operations apply once. | J06, J08, two panels and a delayed retry |
| NFR-016 | Each acknowledged passenger request appends once to the right queue, with no playback or source takeover. | J07, retries, expiry and profile switch |
| NFR-017 | On Android 9+ qualification panels across ARM64, ARMv7 with NEON, x86 and x86_64, validate Home or app mode, all core functions and explicit optional capability fallbacks per firmware. | J01 and J10, dated device report |
| NFR-018 | Every approved stable tag must reach 100% of compatible eligible installations at their next successful check. Check and download automatically on reconnect by default. Install only a newer verified build with restart approval, no active guidance, call or factory takeover and any required Android approval. | J11, tag validation, stable feed, managed rollout and rejection tests |

## Privacy and security

Apply the [security and retention policy](../security/privacy-and-security.md) on the panel, web surfaces and service boundaries.

| ID | Acceptance target | Verification |
|---|---|---|
| NFR-019 | No persistent panel credentials or cloud sessions without a device lock or protected VELOX PIN. Personal AI keys stay outside backups and VELOX servers. | J04 and J06, unsecured panel and backup inspection |
| NFR-020 | No cross-account, role or guest disclosure. Require administrator MFA. Deny revoked credentials before accepting new hosted changes. | J06–J09, role and device tests |
| NFR-021 | Release the assistant microphone on loss of foreground, protection lock or call. Local wake audio stays local. Expired or superseded confirmations never execute. | J03, J04, microphone and network checks |
| NFR-022 | Protect network connections with verified TLS and private data with encryption at rest. Forbid credential-bearing cleartext traffic. | J04, J08, transport and storage review |
| NFR-023 | No automatic client diagnostics or analytics uploads. Keep secrets and private content out of logs, exports and administrative history. | J06 and J09, seeded privacy checks |
| NFR-024 | Enforce consent withdrawal, account removal and time limits through backup restoration. A pending transfer cannot recreate deleted data. | J08, expiration tests and restore exercise |
| NFR-025 | Separate panel login from passenger invitations. Reject unknown origins, malformed, expired and replayed credentials. Decode locally and stop camera use when finished. | J07 and J12, camera, photo and paste |

## Cloud service objectives

Use [service operations](../operations/service-operations.md) for measurement boundaries, workload and recovery.

| ID | Objective | Verification |
|---|---|---|
| NFR-026 | Warm API p95 ≤ 300 ms excluding external providers. Cold response p95 ≤ 2 seconds. | Synthetic traffic, separate cold and warm runs |
| NFR-027 | Connected passenger acknowledgement p95 ≤ 2 seconds, including durable receipt on the host panel. | J07, two networks |
| NFR-028 | Target 99.5% monthly hosted availability. A provider outage must leave local driving usable. | Synthetic checks and J09 |
| NFR-029 | Plan for 1,000 accounts, 100 daily users and 25 concurrent panels. Qualify at 50 concurrent panels. | Staging load test with isolated accounts |
| NFR-030 | Restore cloud functions within 24 hours with at most 24 hours of lost cloud changes. | Quarterly isolated recovery exercise |
| NFR-031 | Start with free tiers. Project infrastructure must stay within USD 50 per month. No paid navigation API. | Budget review, usage alerts and suspension drill |
| NFR-032 | Enforce each account’s effective policy atomically across devices. Count successful operations once. No unrelated service interruption or data deletion at the limit. | J09, concurrent requests for final unit |
| NFR-033 | Serverless handlers remain stateless and bounded. Reuse or replace instances without losing accepted writes, access decisions or pending work. | Restart handlers mid-request and retry |

## Access, maintainability and distribution

Apply the [accessibility guidance](../design/accessibility.md) and [delivery checks](../operations/testing-and-delivery.md).

| ID | Acceptance target | Verification |
|---|---|---|
| NFR-034 | Preserve labels, focus, legible contrast, reduced motion and reachable controls on both driver sides, in every theme and light mode. | J05 and J10, physical and assistive checks |
| NFR-035 | Use externalized English interface text, km/h or mph and regional clock and temperature formats. Keep units visible through scaling and rotation. | J02 and J10, layout matrix |
| NFR-036 | Public pages support phone, tablet, desktop and car-panel shapes without clipping or inaccessible actions. No permission, account or camera is required to reach a public release. | J12, responsive and keyboard tests |
| NFR-037 | Absent release metadata, authentication or pairing services produce an accurate, recoverable state. Zero false downloads, signed-in users or scan approvals. | J12, configured, unavailable and denied states |
| NFR-038 | Version service contracts and keep feature modules behind typed boundaries. Changing a map, AI, hardware or media adapter must preserve unrelated core tests. | Contract verification and substitute-adapter tests |
| NFR-039 | Keep deployment portable with documented service dependencies, migratable data and repeatable builds. No signing secret or private test data in source control. | Clean build and isolated restore |
| NFR-040 | Distribute VELOX-owned software under Apache 2.0 and verify independent rights for all dependencies, data and artwork. Publish only validated capabilities after complete private acceptance. | License, asset and [release review](release-criteria.md) |
