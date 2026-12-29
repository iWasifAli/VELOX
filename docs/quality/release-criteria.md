# Release criteria

**Current phase** Requirements review. All application and hardware gates below are pending. This document does not certify a build.

## Release record

For each run record the build, date, tester, panel and firmware, region and edition, relevant permissions and connectivity, expected behavior, actual result and evidence. Use Passed, Failed, Blocked or Unrun. A capability outside the published scope needs a documented fallback result. Keep synthetic data in test artifacts. Retest after a relevant change.

| Gate | Required evidence | Journey |
|---|---|---|
| Cockpit | Complete six-theme gallery, stable essentials, both driver sides, light modes, motion settings and all supported shapes | J01, J05, J10 |
| Hardware and safety | Camera and warning priority, parked evidence boundaries, no stale instruments, safe exit to factory and no interrupted-action replay | J01, J10 |
| Offline and regional | Fresh local setup, valid region download, address search, alternatives, missed turns, voice and visual guidance, loss and recovery | J02 |
| Media and calls | USB player, phone and radio control or handoff, split and single phone reports, tuning scope, foreground guidance and manual pause respected | J03 |
| AI | Test OpenAI, Gemini, Claude, Ollama and a compatible endpoint, including offline, denied credentials, unknown model, quotas, cancellation, ambiguity and partial action | J04 |
| Profiles and privacy | Guest isolation, QR and email login, protected wake, selective sync, no key leakage, deletion, revocation and account recovery paths | J06, J08 |
| Passenger | Independent phone network, restricted catalog, expired invitation, queue retries, revocation and no playback takeover | J07 |
| Hosted operations | Account isolation, usage windows, override expiry, pause, backup cap, audit minimization and local continuity | J09 |
| Performance | Lowest-supported-device records for startup, resume, touch, sustained guidance and repeated interruptions | J01, J03, J10 |
| Open distribution | Source and licenses for client and service software, required notices, cleared assets, redistributable fallback, regional data agreements and supported-device reports | All |

Every feature specification must also pass its independent tests and success criteria. The [journeys](../product/user-journeys.md) cover interactions across them. A partial public preview, reduced feature edition or release with untested safety behavior falls outside the agreed plan.

## Decisions that require implementation evidence

- Qualify actual panels and set minimum supported OS, memory, graphics tiers, parked evidence timing and resource budgets from measured hardware.
- Publish exact coverage, map update policy and live service limits after data rights and capacity checks. Set default quotas through the admin policy.
- Choose the VELOX source license and document trademark and content rights before public distribution. Tool license notices apply only to their respective components.
- Define production retention, deletion timing, support processes and applicable privacy and driving obligations before connecting real users. Use synthetic profiles for validation.
- Supply original approved artwork, typography and all six release galleries. Validate the personal import formats, limits and fallback behavior on target devices.

## Specification review versus release approval

A completed feature checklist means its requirements are written and reviewable. It does not mean any test ran on a panel. Before a public release, attach evidence for every required outcome, correct failures, and rerun affected cases across the [compatibility matrix](compatibility.md) and [performance protocol](performance.md).
