# Feature Specification — Driver profiles and cloud sync

**Feature directory** `specs/011-profiles-cloud-sync`\
**Created** 2026-12-29\
**Status** Draft\
**Input** A family shares one panel. Each driver wants a personal cockpit, optional cloud backup and a safe way to lend or sell the car.

## User Scenarios & Testing

### User Story 1 - Start a drive without signing in (Priority: P1)

The owner can skip both login and AI setup and use Home immediately. After lending the car, they want their private details to stay out of view.

**Why this priority** A missing hotspot or a passenger's paired phone must never block basic driving or expose a different driver's information.

**Independent Test** Create two local drivers, protect one with a PIN, disconnect the network, then wake the panel with both phones nearby.

**Acceptance Scenarios**

1. **Given** a fresh offline installation, **When** the driver skips both prompts, **Then** Home opens with local controls and offers setup later while parked.
2. **Given** a single recognized phone, **When** the panel wakes, **Then** it may suggest the matching profile but keeps personal content hidden until selection and any required unlock.
3. **Given** conflicting matches or a locked profile, **When** someone chooses Guest, **Then** no previous destination, recent call, personalized suggestion or playback title appears.
4. **Given** a panel without a secure screen lock, **When** a driver declines a profile PIN, **Then** basic local functions remain usable and no cloud session or AI key is saved.

### User Story 2 - Take selected settings to another panel (Priority: P1)

The driver signs in from a phone or uses an email code and chooses which parts of the cockpit to restore.

**Why this priority** Backup is only useful when the driver can predict which information leaves the car.

**Independent Test** Sign in on two panels, synchronize only appearance, edit both offline and reconnect.

**Acceptance Scenarios**

1. **Given** a parked, unlocked panel, **When** the driver approves a sign-in QR on their phone or enters an emailed code, **Then** the panel identifies the account and offers separate sync choices.
2. **Given** only appearance is enabled, **When** the driver restores on a second panel, **Then** its theme returns while trip history, secrets and unselected data stay absent.
3. **Given** conflicting offline changes, **When** connectivity returns, **Then** both choices remain recoverable until the driver selects a version while parked.
4. **Given** a replacement panel and no access to the old one, **When** the driver signs in and restores selected cloud data, **Then** the authorized account can recover synced categories without a separate backup recovery code and must reconfigure device-only secrets.
5. **Given** a sign-in challenge from a parked panel, **When** the driver scans it through the website after its two-minute lifetime, **Then** the site refuses authorization and the panel can issue a fresh challenge.

### User Story 3 - Remove access after selling the car (Priority: P2)

**Why this priority** Drivers need to revoke a lost panel and distinguish local erasure from account deletion.

**Independent Test** Revoke a disconnected second device and check its access after reconnecting.

**Acceptance Scenarios**

1. **Given** a revoked device, **When** it next contacts VELOX, **Then** hosted access ends before any pending upload and the account owner can see that revocation.
2. **Given** two local profiles, **When** one driver removes their local profile, **Then** their local contents disappear and the other driver's settings remain intact.
3. **Given** a driver confirms account deletion, **When** deletion completes, **Then** linked access ends, private backups are removed and a previously offline panel cannot recreate the account from queued edits.

### Edge Cases

- Expired, reused or canceled sign-in challenges allow a fresh attempt. Local driving remains available.
- Insufficient cloud space leaves the local copy intact and shows unsynced changes, the applicable limit and recovery options.
- An unavailable vehicle model or unsupported sound preset on a second panel uses a compatible default without overwriting the saved choice.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST separate local driver settings, destinations, scenes, journal, favorites and personal access settings. A PIN is optional for local basics. Persisted cloud sessions and AI credentials require a secure screen lock or a VELOX PIN. Guest sessions MUST start neutral and discard personal activity on exit.
- **FR-002** Matching phones MAY suggest identity. A match MUST never authenticate a driver or automatically dial, resume a route or start playback. An active driver may accept a resume offer.
- **FR-003** Account setup MUST offer single-use phone QR approval and an email-code alternative. Expire panel QR challenges after two minutes and email codes after ten minutes. A phone login alone cannot grant the panel a session. Drivers MUST be able to skip, cancel and revisit both login and AI configuration.
- **FR-004** Signed-out users MUST retain local features, public map downloads and their own AI connection. Live traffic and weather, cloud backup and passenger hosting require a free account.
- **FR-005** Sync MUST be opt-in by category. Drivers MUST independently control appearance, controls and scenes, saved places, summaries and exact tracks. Recording consent alone MUST never authorize upload. Authenticated account access MUST allow recovery of authorized cloud data without a separate recovery code.
- **FR-006** Provider credentials, PINs, phone pairings, contact copies and access tokens MUST remain outside backups. A restored profile MUST request any needed local permissions and credentials again.
- **FR-007** Sync MUST show pending, complete, blocked or conflicting changes. Turning a category off MUST stop pending transfers of that category and offer removal of existing cloud copies. Apply each retried offline change only once and retain competing versions for a parked resolution.
- **FR-008** Account owners MUST be able to review linked devices, revoke access remotely, export their data and delete their account. Distinguish local removal, remote sign-out and cloud deletion before confirmation. Explain that remote sign-out cannot guarantee erasure of disconnected local copies.
- **FR-009** Account deletion MUST remove personal cloud copies, revoke linked access and prevent restoration from pending uploads. Revoke access immediately on confirmed deletion. Remove active cloud data within 24 hours and expire disaster-recovery copies within 30 days. A driver MUST be able to remove their local profile independently.

### Key Entities

- A **driver profile** owns local preferences and private records on one panel.
- An **account** links authorized devices and only the categories selected for backup.
- A **guest session** has temporary local access without another driver's identity.

## Success Criteria

### Measurable Outcomes

- **SC-001** Both sign-in methods and the offline skip path reach a usable cockpit in every first-run scenario.
- **SC-002** In a two-driver, two-panel restore, all selected compatible settings return with zero unselected records or device secrets transferred.
- **SC-003** No guest, failed unlock or revoked-device test reveals another driver's private content or permits a new unauthorized upload.

## Assumptions

Local summaries default on for driver profiles under [trip intelligence](../010-trip-intelligence/spec.md). [Safety and privacy](../014-safety-privacy/spec.md) governs parked changes and unlocks. [Service limits](../013-admin-console/spec.md) apply only to hosted capabilities. The [website](../017-public-website/spec.md) covers signup, login, browser sign-out and scanned panel approval.
