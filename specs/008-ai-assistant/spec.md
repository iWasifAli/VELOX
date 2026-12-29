# Feature Specification — Contextual voice assistant

**Feature directory** `specs/008-ai-assistant`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Let a driver operate the cockpit conversationally, choose an AI provider and verify it from Settings without needing a VELOX account.

## User Scenarios & Testing

### User Story 1 - Use voice without connectivity (Priority: P1)

I can press the microphone button to control playback and sound in a tunnel. I can choose a wake phrase if my panel supports local listening.

**Why this priority** Voice basics should work before sign-in and remain available when a hotspot drops.

**Independent Test** With no credentials or network, activate by touch and supported steering-wheel control, then repeat with wake detection enabled and disabled.

**Acceptance Scenarios**

1. **Given** no provider, **When** I say “Turn it down” after activation, **Then** VELOX lowers the applicable volume one step and confirms the result locally.
2. **Given** an unsupported offline request, **When** I ask for live conditions, **Then** VELOX states the limitation without fabricating an answer or disabling touch controls.
3. **Given** denied microphone permission, **When** I press voice, **Then** I see how to enable it while parked and can return immediately to the dashboard.
4. **Given** wake detection enabled, **When** another application covers VELOX or a call begins, **Then** the assistant releases its microphone and wake words cause no actions until the cockpit is visible and call-free again.

### User Story 2 - Choose and test a provider (Priority: P1)

As a parked driver, I want one way to check credentials, server availability and the model I plan to use.

**Why this priority** A reachable server can still reject the chosen model or credential.

**Independent Test** Test each provider with valid and intentionally unusable settings in a private profile. Inspect the outbound test content and visible diagnostic messages.

**Acceptance Scenarios**

1. **Given** a selected model, **When** I tap Test API once, **Then** a small neutral request verifies a usable response and shows provider, model, result and time.
2. **Given** a rejected credential, **When** the test completes, **Then** I see a suggested correction with the key concealed, and my previously working configuration stays intact.
3. **Given** an unresponsive provider, **When** I cancel or the test times out, **Then** the test stops without sending the request elsewhere.
4. **Given** a reachable Ollama server permitting keyless access, **When** the selected model responds, **Then** setup succeeds without an unrelated credential.
5. **Given** a panel without a secure screen lock or VELOX PIN, **When** the driver tries to save an AI key, **Then** the panel requires local protection before storing the credential and preserves keyless local functions.

### User Story 3 - Combine requests and follow up (Priority: P1)

I ask “Find a petrol station on my route, avoid a big detour, and turn the music down.” After hearing a suggestion, I can say “What about the next one?” or cancel.

**Why this priority** A compound request can mix harmless adjustments with changes that require approval.

**Independent Test** Run the example during guidance with two candidate stops, then repeat with no results, a changed route and a lost connection.

**Acceptance Scenarios**

1. **Given** a suitable station, **When** the assistant responds, **Then** music is quieter and the driver hears the station and added travel time before any route change.
2. **Given** a pending stop, **When** the driver asks for another, **Then** the assistant replaces the proposal and only a fresh spoken or tapped confirmation applies it.
3. **Given** no suitable station, **When** volume has changed successfully, **Then** VELOX reports both outcomes without repeating the volume change.
4. **Given** a provider proposes a call or an unsupported vehicle action, **When** the driver leaves the request unanswered for 15 seconds, **Then** no call occurs, the confirmation expires and the unsupported action is never sent.

### Edge Cases

- A passenger, recording or wake phrase alone cannot authorize private changes.
- A call, profile switch, changed target, cancellation or expired prompt invalidates pending confirmations.
- Late provider responses cannot resume a cancelled action. A retry must not place a second call.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST offer push-to-talk, supported steering-wheel activation and optional on-device wake detection with visible listening, processing, cancellation and microphone-off states. Wake listening MUST stay on the device and operate only while VELOX is visible and call-free. Release the microphone when hidden, locked or interrupted by a call. Show a cyan liquid-metal orb that reacts to active speech and shifts to violet for thinking and replies. On Android 10 and newer, support a driver-chosen wake phrase such as “Hey Cultus”, local command recognition and explicit AI requests without requiring the Android 12 speech API. Keep the phrase local, discard passive audio before taking a command and require separate opt-in for named provider requests after wake. Pair each state with text. Suppress ambient wake animation, honor reduced motion and preserve space for guidance and cancellation. Keep a one-touch liquid-metal orb in the dock when idle or waiting for activation. A tap must bypass the wake phrase without mixing ambient audio into the command. Provide a distinct stop control throughout.
- **FR-002** Local commands MUST cover volume steps, mute, playback, next track, Home and cancellation offline. Retain one-touch operation if voice fails.
- **FR-003** Each profile MUST support one active provider and model chosen from OpenAI, Gemini, Claude, Ollama or a compatible custom endpoint. Allow server address and provider-specific credentials where required. Explain destination, possible provider charges and shared context before enabling access.
- **FR-004** Configuration, testing and credential removal MUST require parked, unlocked access. Require a secure device lock or VELOX PIN before storing a key. Credentials MUST stay on the panel apart from direct authentication to the chosen destination. Require secure remote connections and allow a keyless local connection on the same device. Exclude them from sync, diagnostics, exports, prompts and admin views. Never transfer credentials automatically to another host.
- **FR-005** The one-tap test MUST distinguish connectivity, authorization, model and usage-limit errors when known. Report inconclusive results honestly. Never send contacts, trip data or recorded audio as test content.
- **FR-006** Online assistance MUST be opt-in and activated per interaction. Authorize a provider and context categories while parked and unlocked. In motion, send only the necessary, previously authorized context to that destination. Defer any new disclosure permission until parked. Never transmit ambient wake listening or silently switch providers.
- **FR-007** Support contextual destinations and place search, playback, calls, sound, scenes and dashboard actions. Ask about ambiguity. Apply ordinary reversible actions directly. Confirm outgoing calls, elective active route edits and sharing against the precise proposed action. Recognize explicit music and navigation shortcuts locally, before any provider request. Bind the parked review to the requested app, exact target and operation. Cancel after 15 seconds or on loss of eligibility. Keep track titles and destinations out of AI requests.
- **FR-008** Enforce parked unlock for private changes, exports and sharing even after voice confirmation. Reject unsupported vehicle operations. Report actual outcomes with short driving responses. Treat provider suggestions as proposals and recheck action support, current driver, permissions and safety at execution. Never replay a stale command after reconnection.

### Key Entities

- **Provider selection** — driver, destination, model, credential status and last test.
- **Interaction** — activation, temporary context, requested actions and verified results.
- **Pending confirmation** — one proposed action tied to its driver and target.

## Success Criteria

### Measurable Outcomes

- **SC-001** All six offline command categories work with connectivity disabled and no configured provider.
- **SC-002** All five provider choices support a single-action test without leaking private test data.
- **SC-003** No cancelled, stale or unconfirmed consequential action executes in the compound-request tests.
- **SC-004** Recognized local actions respond within 300 ms after recognition. In all hidden, locked and in-call tests the assistant captures zero wake audio.

## Assumptions

Advanced features depend on the chosen model. [Safety](../014-safety-privacy/spec.md), [calling](../007-bluetooth-calling/spec.md) and [scene](../009-drive-scenes/spec.md) restrictions apply equally to voice and touch.
