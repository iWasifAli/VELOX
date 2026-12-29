# Feature Specification — Hosted service administration

**Feature directory** `specs/013-admin-console`\
**Created** 2026-12-29\
**Status** Draft\
**Input** VELOX hosts optional online services for free. Operators need per-user cost controls and drivers need to see which services will remain available.

## User Scenarios & Testing

### User Story 1 - Set fair limits per account and service (Priority: P1)

An administrator sets shared defaults for traffic lookups and cloud storage, then raises a single driver's allowance for a limited period.

**Why this priority** The project needs to control each hosted cost independently without charging drivers or disrupting the cockpit.

**Independent Test** Configure two accounts with a daily limit of two traffic lookups each. Grant one an override to four and use both accounts across two panels.

**Acceptance Scenarios**

1. **Given** a daily default and a temporary user override, **When** both accounts request a third lookup, **Then** only the account with an allowance of four succeeds.
2. **Given** two panels signed in to the same account, **When** they use traffic lookups, **Then** they share the same allowance while weather, storage and passenger allowances stay unchanged.
3. **Given** an expiring override, **When** its end time arrives, **Then** the current default applies to usage already recorded in the period and the account can see the resulting allowance.

### User Story 2 - Understand a limit during a trip (Priority: P1)

A driver exhausts live traffic access while following a downloaded route.

**Why this priority** A driver must be able to continue a journey even if an optional service runs out.

**Independent Test** Exhaust a request budget mid-route and separately reduce a storage cap below existing usage.

**Acceptance Scenarios**

1. **Given** a traffic limit has been reached, **When** guidance refreshes, **Then** the route and downloaded guidance continue, live traffic is marked unavailable and account details show the next reset.
2. **Given** storage already exceeds a new cap, **When** the panel tries to add a backup, **Then** no existing data is discarded and the driver can review usage, download or remove existing backups.

### User Story 3 - Pause a service and review changes (Priority: P2)

**Why this priority** Operators need reversible controls during outages with enough history to explain a decision.

**Independent Test** Pause passenger hosting, inspect a normal driver's view and the administrative history, then restore hosting.

**Acceptance Scenarios**

1. **Given** a paused service, **When** a driver below the limit attempts to use it, **Then** VELOX reports the pause separately from an exhausted allowance.
2. **Given** a restored service, **When** the administrator reviews its history, **Then** both changes show actor, time, scope and reason with no passenger activity or journey content.
3. **Given** an administrator who has only supplied one authentication factor, **When** they try to pause a rollout or view another account, **Then** the action is blocked until authorized multi-factor sign-in completes.
4. **Given** a paused release, **When** the authorized operator reviews the audit history, **Then** the change includes its actor, reason, affected scope and time without disclosing individual journeys.

### Edge Cases

- Invalid limits and already-expired overrides do not replace a working policy.
- Concurrent requests for the last unit cannot both consume it. A failed operation or duplicate retry cannot consume an extra unit.
- If usage cannot be verified, report temporary unavailability of that hosted operation and preserve unsynced local changes.

## Requirements

### Functional Requirements

- **FR-001** A dedicated web console MUST restrict policy changes and cross-account usage views to authorized administrators who complete multi-factor authentication. Drivers MUST only see their own usage.
- **FR-002** Administrators MUST be able to set default and account-specific limits independently for live traffic, weather, backup storage and passenger hosting. Offer daily or monthly request windows and a separate storage cap.
- **FR-003** Each policy MUST show its unit, scope, current value and effective period. An active override replaces its account's default for that service until revoked or expired. A service pause suspends access regardless of remaining allowance.
- **FR-004** Before confirming a change, show its affected users, previous value, new effect and expiry if applicable. Changes MUST preserve usage already accrued in the active period. Lowering a storage cap below current use blocks additional uploads without deleting existing backups.
- **FR-005** Drivers MUST see per-service usage, allowance, availability and exact reset time where applicable. Storage MUST show space used and available and explain how to free space.
- **FR-006** Administrators MUST be able to pause and resume services and review an audit history of actor, affected service and account scope, time, reason and before/after policy.
- **FR-007** Administrative usage and history MUST exclude destinations, routes, precise locations, contacts, music titles, AI conversations, credentials, backup contents and private profile settings.
- **FR-008** Hosted-service limits MUST leave local capabilities, downloaded navigation, public map downloads and application updates and direct driver-configured AI access intact. No ads, subscription, checkout or automatic paid overage applies.
- **FR-009** Release controls MUST be restricted to authorized release operators. Record stable and private channel changes, compatibility rules, staged percentages and pauses. Retain minimal administrative audit metadata for 180 days.

### Key Entities

- A **service policy** defines a default, measurement unit and period. An **override** changes it for one account.
- A **usage record** counts consumption for a single service and account. An **audit entry** describes a policy change.

## Success Criteria

### Measurable Outcomes

- **SC-001** Two-account tests enforce the correct allowance across all devices at the last unit, first refused unit, reset and override expiry.
- **SC-002** Every successful policy edit has one attributable audit entry and every unauthorized attempt leaves effective policy unchanged.
- **SC-003** Exhaustion or suspension of each service leaves all independent driving controls usable in the release test matrix.

## Assumptions

Operations staff set numerical allowances before release. Usage counts successful hosted operations and stored data. AI provider charges remain between the driver and their provider. See [profiles](../011-profiles-cloud-sync/spec.md), [passenger requests](../012-passenger-experience/spec.md) and [privacy](../014-safety-privacy/spec.md). [Release management](../016-application-updates/spec.md) defines update controls. Review usage against the project spending ceiling separately from driver quotas.
