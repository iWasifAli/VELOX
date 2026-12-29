# Feature Specification — Bluetooth devices and hands-free calls

**Feature directory** `specs/007-bluetooth-calling`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Keep directions in front while drivers answer calls, choose their phone and let a passenger supply music where the panel supports it.

## User Scenarios & Testing

### User Story 1 - Talk while following a route (Priority: P1)

As a driver approaching a turn, I can answer, mute my microphone and hang up without losing sight of directions.

**Why this priority** Switching to a full-screen phone application at a junction can hide the next maneuver.

**Independent Test** Start a route and a track, receive a call, accept it, pass a turn and hang up. Repeat with rejection and a remote hang-up.

**Acceptance Scenarios**

1. **Given** a panel exposing incoming call controls, **When** a call arrives, **Then** a compact answer/reject strip appears without covering the next turn or replacing the map.
2. **Given** an accepted call, **When** the route changes, **Then** the map, maneuver and arrival time keep updating while microphone mute and end-call actions remain accessible.
3. **Given** a factory phone app that takes over the display, **When** VELOX regains focus, **Then** it returns to the active route at the current location and reflects the actual call state.

### User Story 2 - Choose phones by role (Priority: P1)

I want my phone to handle calls and a passenger's phone to play music without changing my driver profile.

**Why this priority** Selecting the wrong phone may expose contacts or interrupt an active call.

**Independent Test** Pair two phones while parked, reconnect them in reverse order, and exercise both a split-role panel and one supporting a single active phone.

**Acceptance Scenarios**

1. **Given** support for separate roles, **When** the driver assigns music to the passenger, **Then** the driver's phone remains assigned to calls and each role shows its actual connected device.
2. **Given** a single-phone panel, **When** the driver selects a second phone, **Then** VELOX explains which connection would be lost and waits for an explicit switch.
3. **Given** a missing preferred phone, **When** another paired phone connects, **Then** the display identifies the connection without exposing the missing phone's contacts or changing profile ownership.

### User Story 3 - Call a favorite safely (Priority: P2)

With permission, I can find a recent caller or favorite and confirm an outgoing call from the correct phone.

**Why this priority** Shortcuts reduce the need to search contacts during a drive.

**Independent Test** Exercise voice dialing with duplicate names, a pinned favorite, revoked contact access and a panel offering only its native dialer.

**Acceptance Scenarios**

1. **Given** two contacts named Sam, **When** the driver asks to call Sam, **Then** VELOX disambiguates, identifies the destination and waits for confirmation before dialing.
2. **Given** denied contact access, **When** a call arrives, **Then** available call controls remain usable without exposing stored names or history.
3. **Given** the panel exposes no direct call controls, **When** the driver chooses the available factory handoff, **Then** the existing phone application opens without requiring VELOX to become the default dialer.

### Edge Cases

- A phone disconnects during dialing. Cancel pending actions and report loss of connection without redialing.
- A call begins during a switch. Preserve the call and require a fresh switch request afterward.
- A physical button or the remote caller ends a call. Clear the strip and reconcile playback once.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST show paired devices, active call and music roles, connection progress and verified results. Allow parked discovery, pairing, preference selection, connection, disconnection and forgetting where supported.
- **FR-002** VELOX MUST route restricted pairing, radio power, call or connection actions to the appropriate factory or Android screens where available and refresh state on return. Keep existing phone software usable without requiring a change of default dialer.
- **FR-003** VELOX MUST preserve split-role preferences where supported and offer an explicit quick switch on single-phone panels without interrupting active calls.
- **FR-004** VELOX MUST expose answer, reject, microphone mute and hang-up as appropriate to the current call, mirroring supported steering-wheel controls.
- **FR-005** During a call, VELOX MUST keep built-in navigation running in front wherever it controls the screen, pause or quiet entertainment and suspend assistant listening and speech. Keep turn prompts visual by default and allow quiet spoken prompts where supported.
- **FR-006** VELOX MUST restrict contacts, favorites and recent calls to an authorized driver and selected phone. Provide parked browsing and favorite management, one-touch shortcuts and voice dialing. Require explicit confirmation of outgoing calls.
- **FR-007** Changing phone, profile or access rights MUST immediately hide unrelated caller information and invalidate pending dialing choices. Guest mode MUST conceal private history.

### Key Entities

- **Paired phone** — known device with supported roles, actual connection and driver preference.
- **Call** — selected phone, permission-limited caller identity, state and available actions.
- **Calling shortcut** — favorite or recent entry scoped to one driver and phone.

## Success Criteria

### Measurable Outcomes

- **SC-001** On panels supporting direct controls, every tested incoming and active call action takes one touch and keeps the current maneuver visible.
- **SC-002** In split-role and single-phone tests, zero unconfirmed switches terminate a call and zero outgoing calls reach an unintended phone or recipient.
- **SC-003** No names, favorites or recent entries from the previous driver remain visible after switching to guest or revoking access.

## Assumptions

Factory screens may take priority. The [compatibility report](../015-device-compatibility/spec.md) must make this distinction visible. See [navigation](../004-navigation/spec.md), [audio](../006-audio-controls/spec.md), [assistant](../008-ai-assistant/spec.md) and [profiles](../011-profiles-cloud-sync/spec.md). Messaging and dictated replies are outside the calling scope.
