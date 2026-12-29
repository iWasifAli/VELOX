# Feature Specification — Driver safety and privacy

**Feature directory** `specs/014-safety-privacy`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Preserve factory safety functions and driver attention. Minimize personal exposure in a shared vehicle, including when signals, connectivity or permissions disappear.

## User Scenarios & Testing

### User Story 1 - Reverse during startup (Priority: P1)

The driver starts the car, shifts immediately into reverse and needs the existing camera and alerts even while VELOX is starting.

**Why this priority** A delayed or covered reversing view creates an immediate hazard.

**Independent Test** Compare factory behavior with VELOX cold, waking, displaying a dialog, rendering a car and recovering from an interruption.

**Acceptance Scenarios**

1. **Given** a factory reversing display, **When** reverse engages, **Then** no VELOX prompt, call, animation or control obstructs the camera or suppresses its warnings.
2. **Given** an active route, **When** the panel releases the camera, **Then** current guidance returns where supported, without replaying an introduction or a pending command.
3. **Given** a package ready for installation, **When** the reversing display appears before submission, **Then** the updater defers installation and suppresses approval prompts.

### User Story 2 - Use the cockpit without a parking check (Priority: P1)

**Why this priority** A panel can have no gear sensor or GPS reception. A driver can decline location or lose a fix mid-edit. None of these conditions changes who may use the cockpit.

**Independent Test** On a test rig, open Apps, Settings and a garage editor with location denied. Replay zero, changing, stale and conflicting readings. Repeat with an Android Automotive restriction, a lock and a factory takeover.

**Acceptance Scenarios**

1. **Given** a first launch with no gear signal and no GPS, **When** the driver taps Settings, **Then** Settings opens directly without a parking prompt, location request or wait. Initial setup remains optional.
2. **Given** a permitted profile, **When** the driver opens Apps or a favorite, **Then** the installed app can be selected without proving that the car has stopped.
3. **Given** a simulated moving or uncertain signal, **When** a user requests a feature by touch, voice or shortcut, **Then** the same permissions and confirmations apply as at zero speed.
4. **Given** an unfinished edit, **When** the speed changes or a fix expires, **Then** the draft remains usable and the speed display reflects only current reliable data.
5. **Given** Android restricts a requested activity, **When** a shortcut or voice request targets it, **Then** VELOX respects the restriction and never claims the activity opened.

### User Story 3 - Keep a passenger from changing private settings (Priority: P1)

**Why this priority** A spoken request or paired device cannot prove the account owner's identity.

**Independent Test** Try voice, touch, shortcuts and scenes in unlocked and locked profiles. Deny microphone, contacts and location permissions separately.

**Acceptance Scenarios**

1. **Given** a passenger asks to export trips, **When** they confirm by voice, **Then** no export occurs without explicit approval on the unlocked driver screen.
2. **Given** local voice activation is disabled, **When** cabin conversation includes the wake phrase, **Then** VELOX sends no request and takes no action.
3. **Given** contact access is refused, **When** the driver opens the phone view, **Then** the view explains the missing access while unrelated controls continue to work.
4. **Given** a recorded crash or performance failure, **When** an unlocked driver reviews the local diagnostic export, **Then** the driver can save a redacted report manually and no automatic analytics or crash upload occurs.
5. **Given** a pending action, **When** 15 seconds elapse or the active driver, target or authorization changes or a call or factory takeover interrupts the request, **Then** the confirmation expires and cannot complete the previous request.

### Edge Cases

- A stale speed sample becomes unavailable. A missing sample never implies a stop.
- A missing, conflicting or simulated signal cannot authorize a private action or close an editor. An actual platform restriction takes priority.
- A factory app opening or a profile change cancels pending sensitive confirmations. Returning to Home cannot silently complete an old request.

## Requirements

### Functional Requirements

- **FR-001** Factory cameras, emergency functions and warnings MUST retain priority in every VELOX state. Physical vehicle controls MUST stay with the factory interface.
- **FR-002** VELOX MUST open enabled features without requiring gear data, location permission, a zero-speed reading, a delay or parking confirmation. Only operations that actually use position or speed may require valid location data.
- **FR-003** Changes in motion or signal quality MUST NOT close, hide or disable app interactions, including typing, browsing, video, customization, 3D controls, approvals and account settings. Respect Android, Automotive and factory restrictions. Keep essential actions within easy reach and advise drivers to stop before distracting tasks.
- **FR-004** Outgoing calls and elective edits to an active itinerary MUST require specific confirmation by voice or touch. A driver MUST be able to cancel. Require clarification for ambiguous targets. Pending action confirmations expire after 15 seconds or immediately when the driver, target or authorization changes or a call or factory takeover interrupts the request. Answering or rejecting an incoming call takes a deliberate single action. Automatic rerouting toward unchanged stops requires no new consent.
- **FR-005** Profile changes, credentials, exports, sharing personal information and account changes on the panel MUST require explicit screen interaction by the authorized, unlocked driver. Voice, scenes, phone recognition and shortcuts MUST respect the same restrictions.
- **FR-006** Request permissions at the relevant action and explain their purpose. Refusals and revocation MUST disable affected access, hide obsolete readings and leave unrelated features usable.
- **FR-007** Wake detection MUST be local, optional and limited to the visible, unlocked, call-free cockpit. After activation, online assistance MUST disclose the selected provider and send only the necessary authorized context. Require an unlocked driver’s explicit approval for new provider or context access. Keep AI credentials out of diagnostics and backups.
- **FR-008** Before personal content returns after wake or a driver switch, verify appropriate profile access. Keep exact journey recording and cloud backup independently optional. Hide journey endpoints on shared trip cards by default.
- **FR-009** Location MUST be optional during setup. Ask when enabling a location feature and offer a way back. A refusal, revoked permission or stale fix disables affected readings and capture only. Never fabricate a speed or position.
- **FR-010** Keep client diagnostics local and discard them after 14 days. Permit only a manual redacted export by the unlocked driver. Never send automatic analytics or crash reports. Exclude credentials, conversations, addresses, routes, contacts and music titles.
- **FR-011** Every proposed action MUST pass the same current capability, permission, driver identity and safety checks before execution, regardless of touch, voice, shortcut or automation origin. Defer application installation and related prompts during calls, active guidance, loss of foreground access or factory takeover.

### Key Entities

- **Interaction eligibility** depends on the active profile, permissions, foreground state, interruptions and platform capabilities. A **position fix** supplies measurements for location features only.
- **Consent** covers a particular person, purpose and data category. A **confirmation** applies only to the described action.

## Success Criteria

### Measurable Outcomes

- **SC-001** Zero camera obstructions, swallowed warnings or pending-action replays occur in the factory takeover matrix.
- **SC-002** Across every supported entry path, speed and gear changes produce zero denials, delays or cancellations of requested actions by VELOX. Losing GPS affects only operations using live location data. Every platform restriction under test is respected.
- **SC-003** Every refusal, revocation and locked-profile test prevents subsequent unauthorized use or disclosure while essential unaffected controls remain reachable.
- **SC-004** No automatic client diagnostics leave the device in normal or failure testing. No cancelled, timed-out or superseded request can complete an action.

## Assumptions

The [compatibility report](../015-device-compatibility/spec.md) records platform restrictions and factory handoffs for each tested panel. Use a stationary rig for qualification and simulate travel. See [voice](../008-ai-assistant/spec.md) and [profiles](../011-profiles-cloud-sync/spec.md). See [application updates](../016-application-updates/spec.md) for additional installation restrictions.
