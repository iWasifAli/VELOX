# VELOX Constitution

## Core Principles

### I. Driving takes priority

A driver MUST be able to reach essential actions in one touch without scrolling. Every theme MUST respect the driver's chosen positions. Factory warnings, cameras and physical controls MUST retain priority from startup through recovery. A decorative surface MUST never block these functions. If the panel cannot meet those conditions it cannot be listed as supported.

### II. Access is independent of vehicle motion

VELOX MUST allow interaction without a Park signal, a stationary timer or a parking declaration. Changes in speed or fix quality MUST NOT grant or revoke access. Only features using actual position or speed may depend on that data. Apply Android and Android Automotive restrictions, foreground checks, factory priority, identity and consent consistently across touch, voice, shortcuts, remote requests and automation. Recommend stopping safely before a task that needs sustained attention.

### III. Honest vehicle integration

Every integration MUST distinguish direct control, read-only information, factory handoff and unavailability. Show confirmation only for a verified outcome. Never infer actual vehicle state from decorative animation. Supplemental speed MUST distinguish unavailable from stopped. Physical vehicle control belongs to the factory interface.

### IV. Offline independence

Installation, local profiles, basic voice and touch commands, local playback and downloaded navigation MUST remain usable without login, a hosted allowance or AI. Failures MUST preserve the last safe working state and offer an actionable recovery. An unavailable online feature cannot block Home. Integrated navigation MUST use locally available data and software without a paid navigation API. Show live traffic only with current, authorized free coverage.

### V. Consent follows the person

A recognized phone MAY suggest a profile. It MUST NOT unlock private content. Guest, passenger, administrator and driver data boundaries apply on every display. Local summary history, precise tracking, synchronization, microphone activation and AI sharing are separate decisions. Wake recognition MUST run locally and release the microphone when the cockpit is hidden, locked or interrupted by a call. AI credentials remain on the device and go only to the configured provider when needed. Saving a panel session or AI key MUST require a secure system lock or a VELOX PIN. Restoring selected backup categories after account login MUST keep device credentials local. Client diagnostics MUST stay local unless a person explicitly exports a redacted copy. Outgoing calls and elective changes to an active itinerary require confirmation. Private changes require an authorized, unlocked profile.

### VI. Performance and access are product features

Preserve usable controls before loading graphics. The lowest supported panel MUST meet the [performance targets](../../docs/quality/performance.md) under representative load. Support driver-side layouts, meaningful labels, reduced motion, day and night readability and a static fallback across all six themes. All supported tiers, including 2 GB panels, MUST provide live 3D and interactive customization under normal load. Adjust the vehicle layer's frame rate and resolution independently of controls and animated guidance. Reserve still imagery for user choice, rendering failure or severe resource pressure. Degrade decorative work before interaction quality.

### VII. Open, complete and accountable

VELOX-owned software MUST be released under Apache 2.0. The original design system MUST be open source. Ship a usable original vehicle catalog with provenance. Redistribute outside work only within its permissions. Hosted services remain free with visible per-user limits. No ads or subscription gate. The entire agreed feature set MUST pass private acceptance before public release.

### VIII. Trusted distribution and access

The [public website](../../specs/017-public-website/spec.md) MUST offer the approved signed Android package without requiring an account and show an honest unavailable state before publication. A camera scan MUST require explicit activation. Reading an invitation MUST never grant access. Verify the request and obtain the correct driver's approval for the identified panel or restricted passenger session.

The [updater](../../specs/016-application-updates/spec.md) MUST check automatically on reconnection and support manual checks in Settings. Download eligible packages according to the driver's network preference. Verify authenticity, compatibility, rollout eligibility and permission to restart without interrupting guidance, calls or factory functions before installation. Respect Android approval requirements. On interruption, preserve the current installation and local data and offer a safe retry.

## Product boundaries

VELOX runs on existing aftermarket Android installations. It provides optional Home selection and an ordinary app fallback. It does not replace firmware, assume privileged access or certify a vehicle instrument. Each supported region and panel needs an accurate capability report.

## Development and review

A change starts with its feature specification, independent test and measurable outcome. Review cross-feature consequences using [the journeys](../../docs/product/user-journeys.md). Separate product outcomes from library selections. Before a compatibility or performance claim, retain repeatable evidence with panel, firmware, data coverage, test conditions and result. A document review can establish specification completeness only.

## Governance

This constitution governs product documents and later plans. Record proposed changes with rationale, affected decisions, user impact, tests and migration needs. Obtain maintainer agreement, update the decision register and affected specifications together, then repeat validation. Increment the major version for incompatible changes, minor for new principles and patch for clarifications. Review every release against [the release gates](../../docs/quality/release-criteria.md).

**Version** 2.0.0 · **Ratified** 2026-12-29 · **Last Amended** 2026-12-29
