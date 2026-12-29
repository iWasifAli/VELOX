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

### User Story 2 - Customize safely on a panel without a gear signal (Priority: P1)

**Why this priority** A stationary reading at a traffic light or a lost signal in a tunnel cannot establish that someone has parked.

**Independent Test** Attempt to open the garage editor with trusted Park, trusted Drive at zero speed, missing signals, sustained stationary evidence and conflicting motion.

**Acceptance Scenarios**

1. **Given** reliable Park and no conflicting motion, **When** the driver opens a parked tool, **Then** editing is available subject to profile protection.
2. **Given** no trusted gear input but credible sustained stationary evidence, **When** the driver explicitly confirms parking, **Then** setup opens for that stationary period only.
3. **Given** uncertain movement, a brief traffic stop, a lone GPS zero or trusted Drive, **When** the user requests a restricted task, **Then** it stays locked and driving controls remain available.
4. **Given** an unfinished edit, **When** movement begins or qualifying evidence disappears, **Then** VELOX immediately closes the editor, conceals private fields and requires fresh eligibility before continuing.
5. **Given** a new installation without gear data or location permission, **When** the driver declines the evidence permission, **Then** Home and permission help remain available and the editor stays locked.

### User Story 3 - Keep a passenger from changing private settings (Priority: P1)

**Why this priority** A spoken request or paired device cannot prove the account owner's identity.

**Independent Test** Try voice, touch, shortcuts and scenes while driving and in a parked, locked profile. Deny microphone, contacts and location permissions separately.

**Acceptance Scenarios**

1. **Given** a passenger asks to export trips, **When** they confirm by voice, **Then** no export occurs without parked, unlocked screen interaction.
2. **Given** local voice activation is disabled, **When** cabin conversation includes the wake phrase, **Then** VELOX sends no request and takes no action.
3. **Given** contact access is refused, **When** the driver opens the phone view, **Then** the view explains the missing access while unrelated controls continue to work.
4. **Given** a recorded crash or performance failure, **When** a parked, unlocked driver reviews the local diagnostic export, **Then** the driver can save a redacted report manually and no automatic analytics or crash upload occurs.
5. **Given** a pending action, **When** 15 seconds elapse or the active driver, target or safety eligibility changes, **Then** the confirmation expires and cannot complete the previous request.

### Edge Cases

- A stale speed sample becomes unavailable. A missing sample never implies a stop.
- A conflicting motion signal overrides even a reported Park state. A restart clears a previous manual confirmation.
- A factory app opening or a profile change cancels pending sensitive confirmations. Returning to Home cannot silently complete an old request.

## Requirements

### Functional Requirements

- **FR-001** Factory cameras, emergency functions and warnings MUST retain priority in every VELOX state. Physical vehicle controls MUST stay with the factory interface.
- **FR-002** VELOX MUST require trusted Park without contrary evidence before enabling parked tools. If no trusted gear input exists, require sustained credible stationary evidence plus explicit parked confirmation. Loss of eligibility MUST relock the tools immediately.
- **FR-003** Moving or uncertain states MUST restrict typing, deep browsing, video, detailed customization, 3D manipulation, new passenger approvals and account configuration. Keep daily touch controls, voice activation, directions, call handling and access to existing safety functions available.
- **FR-004** Outgoing calls and elective edits to an active itinerary MUST require specific confirmation by voice or touch. A driver MUST be able to cancel. Require clarification for ambiguous targets. Pending action confirmations expire after 15 seconds or immediately when the driver, target or relevant safety state changes. Answering or rejecting an incoming call takes a deliberate single action. Automatic rerouting toward unchanged stops requires no new consent.
- **FR-005** Profile changes, credentials, exports, sharing personal information and account changes on the panel MUST require parked, unlocked screen interaction. Voice, scenes, phone recognition and shortcuts MUST respect the same restrictions.
- **FR-006** Request permissions at the relevant action and explain their purpose. Refusals and revocation MUST disable affected access, hide obsolete readings and leave unrelated features usable.
- **FR-007** Wake detection MUST be local, optional and limited to the visible, unlocked, call-free cockpit. After activation, online assistance MUST disclose the selected provider and send only the necessary authorized context. Only previously authorized requests may proceed while driving. Grant new provider or context access while parked and unlocked. Keep AI credentials out of diagnostics and backups.
- **FR-008** Before personal content returns after wake or a driver switch, verify appropriate profile access. Keep exact journey recording and cloud backup independently optional. Hide journey endpoints on shared trip cards by default.
- **FR-009** A panel that needs permission to establish stationary evidence MUST offer minimal permission help and a skip action before detailed setup. The driver can request that specific permission when stationary. No editing unlocks until evidence qualifies. A missing signal from a normally trusted gear source MUST be treated as uncertainty.
- **FR-010** Keep client diagnostics local and discard them after 14 days. Permit only a manual redacted export while parked and unlocked. Never send automatic analytics or crash reports. Exclude credentials, conversations, addresses, routes, contacts and music titles.
- **FR-011** Every proposed action MUST pass the same current capability, permission, driver identity and safety checks before execution, regardless of touch, voice, shortcut or automation origin. Defer application installation and related prompts outside safe parked conditions.

### Key Entities

- **Parking eligibility** reflects current driving evidence, its reliability and any valid parked confirmation.
- **Consent** covers a particular person, purpose and data category. A **confirmation** applies only to the described action.

## Success Criteria

### Measurable Outcomes

- **SC-001** Zero camera obstructions, swallowed warnings or pending-action replays occur in the factory takeover matrix.
- **SC-002** Every moving, unsupported and conflicting-signal test blocks restricted operations across all entry points.
- **SC-003** Every refusal, revocation and locked-profile test prevents subsequent unauthorized use or disclosure while essential unaffected controls remain reachable.
- **SC-004** No automatic client diagnostics leave the device in normal or failure testing. No cancelled, timed-out or superseded request can complete an action.

## Assumptions

The [compatibility report](../015-device-compatibility/spec.md) records verified parking evidence for each tested panel. Without a credible path to establish parking, offer the basic driving experience and explain the limitation. See [voice](../008-ai-assistant/spec.md) and [profiles](../011-profiles-cloud-sync/spec.md). See [application updates](../016-application-updates/spec.md) for additional installation restrictions.
