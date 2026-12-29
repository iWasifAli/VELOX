# Product requirements at a glance

**Release** First complete public edition · **Status** Specification draft and initial website implementation · **Audience** Drivers, designers, implementers and reviewers

A driver can use VELOX without an account. A driver with a free account can use hosted features within individual service limits. AI has its own setup and never requires a VELOX subscription. Each row links to the feature that defines its behavior. The number identifies the document, independent of priority.

## Cockpit and driving

| Feature | What a driver must be able to do |
|---|---|
| [001 · Launcher and dashboard](../../specs/001-launcher-dashboard/spec.md) | Enter Home, customize a stable dock and open installed apps, including the panel’s own projection app. |
| [002 · Themes](../../specs/002-themes-personalization/spec.md) | Select six distinct designs. Keep reach, readability and driver preferences across day, night and reduced motion. |
| [003 · Vehicle garage](../../specs/003-vehicle-garage/spec.md) | Find Pakistani cars offline. Preview every selection in 3D with a dedicated model or a labeled generic body style. Save multiple cars, choose a primary, customize paint, parts and badges, import personal artwork and distinguish live readings from decoration. |
| [004 · Navigation](../../specs/004-navigation/spec.md) | Search, plan, follow and recover a route offline inside downloaded regions. Use live data where available. |
| [005 · Media](../../specs/005-media-player/spec.md) | Browse a local or USB library, manage queues and control the actual active source. |
| [006 · Sound](../../specs/006-audio-controls/spec.md) | Mute, adjust levels and recall presets with accurate output scope. |
| [007 · Calling](../../specs/007-bluetooth-calling/spec.md) | Select phones, call a favorite and talk without losing the next turn on compatible hardware. |

## Personal experiences

| Feature | What a person must be able to do |
|---|---|
| [008 · Voice and AI](../../specs/008-ai-assistant/spec.md) | Test a chosen AI provider, use offline commands, activate wake listening only in the visible cockpit and confirm consequential requests. |
| [009 · Drive Scenes](../../specs/009-drive-scenes/spec.md) | Create and undo routines, see why a scene was suggested and decline it. |
| [010 · Trips](../../specs/010-trip-intelligence/spec.md) | Review a departure brief, GPS instruments, parking location, milestones and privacy-preserving trip cards. |
| [011 · Profiles and cloud sync](../../specs/011-profiles-cloud-sync/spec.md) | Drive locally, use Guest, sign in by QR or email, choose backup categories and revoke access. |
| [012 · Passenger music](../../specs/012-passenger-experience/spec.md) | Join an approved session in a phone browser and request a song from a restricted list. |

## Operation and trust

| Feature | What must hold across the system |
|---|---|
| [013 · Admin console](../../specs/013-admin-console/spec.md) | Administrators can manage service limits and audit changes without access to private content. Drivers can see their usage and resets. |
| [014 · Safety and privacy](../../specs/014-safety-privacy/spec.md) | Factory alerts take priority. Use the same identity, consent and platform checks across all entry points. No interaction requires a parking check. |
| [015 · Compatibility](../../specs/015-device-compatibility/spec.md) | Publish verified capability by panel and firmware, including live 3D on the supported 2 GB tier. |

## Public access and distribution

| Feature | What visitors and drivers must be able to do |
|---|---|
| [016 · Application updates](../../specs/016-application-updates/spec.md) | Discover each approved stable release on the next successful check. Every eligible panel receives the offer. Use Settings for progress, preferences and any required Android approval. Confirm restart without interrupting a call, guidance or factory takeover. |
| [017 · Public website](../../specs/017-public-website/spec.md) | Preview cars and themes, obtain the public APK when released, verify an account by email and scan panel or passenger invitations. |

The responsive site in `web/site` serves `/`, `/garage`, `/download`, `/signup`, `/login`, `/account` and `/scan`. The two unapproved garage studies cover local 2016–2018 Civic X with 1.8 Oriel or unspecified trim and local 2007 Cultus with unspecified trim. Other choices, including unsupported trims, get a clearly labeled generic body-style preview. Launch requires all seven styles and verified rights for distributed art. The [catalog](../design/vehicle-catalog.md) tracks further dedicated models as future work. The current checkout has no production APK, authentication settings or live pairing service. Unavailable operations must show a truthful status. A browser reading a QR code cannot independently authorize a connection.

## Access and failure behavior

| Capability | Minimum access | If unavailable |
|---|---|---|
| Home, local audio, basic voice | Local installation and relevant permission or source | Keep touch controls and explain the affected feature |
| Panel garage | Bundled [Pakistan catalog](../design/vehicle-catalog.md) and local profile | Preserve the identity, optional trim and paint. Use a labeled generic body style when no approved model matches |
| Website garage | Public browsing, browser storage for local saves | Keep search, variant and paint controls usable. Identify the poster and 3D view as generic, a study or verified |
| Public map downloads | Internet and storage, signed out allowed | Preserve usable downloaded regions |
| Routing inside a downloaded region | Local region and location for live position | Mark loss of position, keep route context |
| Personal AI | Chosen provider, consent, reachable endpoint and local protection for any saved key | Keep local commands and the current provider choice |
| Live weather and traffic | Account, connectivity, regional coverage and allowance | Remove stale live claims, continue offline navigation |
| Cloud backup | Verified account, protected panel session, consent by category and space | Keep local changes and show pending or blocked state |
| Passenger hosting | Account, allowance, internet and approved session | End access on expiry, leave local playback untouched |
| Passenger requests | A valid invitation and host approval | Reject expired or unapproved requests |
| Service management | Authorized admin role with multi-factor authentication | Deny access without disclosing user information |
| First installation | Publicly cleared signed APK, no account required | Show release status and setup guidance, omit the package link |
| App update | A compatible installed updater, eligible verified build, sufficient space, restart approval and Android authorization | Retain the working version, indicate the waiting reason and retry when eligible |
| Website account | Verified email session | Keep private information hidden and offer retry or sign-in |
| QR scanner | Camera permission on a secure page, QR image or pasted first-party link | Offer alternatives and keep recognized codes separate from server approval |

## Reading the specifications

The [constitution](../../.specify/memory/constitution.md) governs every feature. A reference such as **008 / FR-005** means requirement 005 inside feature 008. SC numbers identify measurable outcomes. Priorities organize private delivery and testing. Every listed feature belongs to the first public release.

Use the [decision register](decisions.md) to trace interview answers and [cross-feature journeys](user-journeys.md) to review behavior at the boundaries. No app behavior has been certified by the document checks.

## From requirements to verification

- [System architecture](../architecture/overview.md) connects the [Android stack](../architecture/android.md), [offline navigation](../architecture/navigation.md), [voice and AI](../architecture/voice.md), [web and services](../architecture/cloud.md) and [data ownership](../architecture/data.md).
- [Architecture decisions](../architecture/decisions.md), [service contracts](../architecture/contracts.md) and the [delivery sequence](../architecture/delivery.md) connect those choices to implementation and acceptance.
- [Non-functional requirements](../quality/non-functional-requirements.md) define the targets for [performance](../quality/performance.md), [device compatibility](../quality/compatibility.md) and [privacy](../security/privacy-and-security.md).
- [Service operations](../operations/service-operations.md), [testing and delivery](../operations/testing-and-delivery.md) and the [release criteria](../quality/release-criteria.md) describe the evidence required before launch.
