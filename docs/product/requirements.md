# Product requirements at a glance

**Release** First complete public edition · **Status** Specification draft · **Audience** Drivers, designers, implementers and reviewers

A driver can use VELOX without an account. A driver with a free account can use hosted features within individual service limits. AI has its own setup and never requires a VELOX subscription. Each row links to the feature that defines its behavior. The number identifies the document, independent of priority.

## Cockpit and driving

| Feature | What a driver must be able to do |
|---|---|
| [001 · Launcher and dashboard](../../specs/001-launcher-dashboard/spec.md) | Enter Home, customize a stable dock and open installed apps, including the panel’s own projection app. |
| [002 · Themes](../../specs/002-themes-personalization/spec.md) | Select six distinct designs. Keep reach, readability and driver preferences across day, night and reduced motion. |
| [003 · Vehicle garage](../../specs/003-vehicle-garage/spec.md) | Choose a cleared or original vehicle, edit paint and parts, import personal content and distinguish live readings from decoration. |
| [004 · Navigation](../../specs/004-navigation/spec.md) | Search, plan, follow and recover a route offline inside downloaded regions. Use live data where available. |
| [005 · Media](../../specs/005-media-player/spec.md) | Browse a local or USB library, manage queues and control the actual active source. |
| [006 · Sound](../../specs/006-audio-controls/spec.md) | Mute, adjust levels and recall presets with accurate output scope. |
| [007 · Calling](../../specs/007-bluetooth-calling/spec.md) | Select phones, call a favorite and talk without losing the next turn on compatible hardware. |

## Personal experiences

| Feature | What a person must be able to do |
|---|---|
| [008 · Voice and AI](../../specs/008-ai-assistant/spec.md) | Test a chosen AI provider, use local commands, combine actions and confirm consequential requests. |
| [009 · Drive Scenes](../../specs/009-drive-scenes/spec.md) | Create and undo routines, see why a scene was suggested and decline it. |
| [010 · Trips](../../specs/010-trip-intelligence/spec.md) | Review a departure brief, GPS instruments, parking location, milestones and privacy-preserving trip cards. |
| [011 · Profiles and cloud sync](../../specs/011-profiles-cloud-sync/spec.md) | Drive locally, use Guest, sign in by QR or email, choose backup categories and revoke access. |
| [012 · Passenger music](../../specs/012-passenger-experience/spec.md) | Join an approved session in a phone browser and request a song from a restricted list. |

## Operation and trust

| Feature | What must hold across the system |
|---|---|
| [013 · Admin console](../../specs/013-admin-console/spec.md) | Administrators can manage service limits and audit changes without access to private content. Drivers can see their usage and resets. |
| [014 · Safety and privacy](../../specs/014-safety-privacy/spec.md) | Factory alerts take priority. Driving restrictions and disclosure rules apply to every way of requesting an action. |
| [015 · Compatibility](../../specs/015-device-compatibility/spec.md) | Publish verified capability by panel and firmware, with honest fallbacks and measured responsiveness. |

## Access and failure behavior

| Capability | Minimum access | If unavailable |
|---|---|---|
| Home, local audio, basic voice | Local installation and relevant permission or source | Keep touch controls and explain the affected feature |
| Public map downloads | Internet and storage, signed out allowed | Preserve usable downloaded regions |
| Routing inside a downloaded region | Local region and location for live position | Mark loss of position, keep route context |
| Personal AI | Chosen provider, consent, reachable endpoint and credentials if required | Keep local commands and the current provider choice |
| Live weather and traffic | Account, connectivity, regional coverage and allowance | Remove stale live claims, continue offline navigation |
| Cloud backup | Account, consent by category and space | Keep local changes and show pending or blocked state |
| Passenger hosting | Account, allowance, internet and approved session | End access on expiry, leave local playback untouched |
| Passenger requests | A valid invitation and host approval | Reject expired or unapproved requests |
| Service management | Authorized admin role | Deny access without disclosing user information |

## Reading the specifications

The [constitution](../../.specify/memory/constitution.md) governs every feature. A reference such as **008 / FR-005** means requirement 005 inside feature 008. SC numbers identify measurable outcomes. Priorities organize private delivery and testing. Every listed feature belongs to the first public release.

Use the [decision register](decisions.md) to trace interview answers and [cross-feature journeys](user-journeys.md) to review behavior at the boundaries. No app behavior has been certified by the document checks.
