# Feature Specification — Audio controls and sound tuning

**Feature directory** `specs/006-audio-controls`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Give drivers immediate control of sound and let them tune each available output while parked.

## User Scenarios & Testing

### User Story 1 - Adjust sound by feel (Priority: P1)

While following directions, I can lower the music or mute it without leaving the map. When a call connects, I know which volume I am changing.

**Why this priority** A wrong or delayed volume change can distract the driver or hide an important cue.

**Independent Test** Play a local track, show guidance, change volume by touch and a supported physical control, then enter a call.

**Acceptance Scenarios**

1. **Given** active music and guidance, **When** the driver taps volume down once, **Then** the applicable level changes by one step and the current target and level appear without closing guidance.
2. **Given** muted entertainment, **When** the driver unmutes, **Then** playback returns to its previous permitted level unless a more recent adjustment supersedes it.
3. **Given** an active call, **When** volume changes, **Then** the display identifies the call or shared output, and microphone mute remains a separate control.

### User Story 2 - Preserve intent through interruptions (Priority: P1)

As a driver I want a call or spoken direction to interrupt playback predictably, even when a second interruption overlaps the first.

**Why this priority** Unexpected playback after a call can be startling and may reveal private audio.

**Independent Test** Interrupt a playing track with a navigation prompt and then a call. Repeat with a manual pause or source switch during the call.

**Acceptance Scenarios**

1. **Given** audible guidance over music, **When** the driver accepts a call, **Then** music stays quiet or paused, guidance stays visible, and ending the prompt cannot restore music mid-call.
2. **Given** VELOX paused music for a call, **When** the driver manually pauses or switches source, **Then** ending the call respects that choice.
3. **Given** music was paused before a prompt, **When** the prompt ends, **Then** music remains paused.

### User Story 3 - Build a sound preset (Priority: P2)

While parked, I can tune bass, treble and speaker position, save the result, and see whether it applies to USB playback, another source or the whole panel.

**Why this priority** Meaningful tuning depends on knowing which outputs the panel lets VELOX change.

**Independent Test** Create a named preset on a panel with tuning controls, then apply it on a panel with only local equalization.

**Acceptance Scenarios**

1. **Given** an available equalizer and speaker controls, **When** the driver saves and recalls a preset, **Then** the supported values and their scope match the saved selection.
2. **Given** a local-only equalizer, **When** the driver switches to factory radio, **Then** VELOX no longer indicates that the local preset affects the radio and offers the factory sound screen where available.
3. **Given** a factory-only output, **When** a saved preset requests a local sound effect, **Then** that setting is skipped and the output keeps its existing sound.

### Edge Cases

- A disconnected output invalidates its displayed level. Refresh the target before accepting further adjustments.
- Simultaneous physical and touch changes settle on the last confirmed level. Never amplify a stale output on reconnect.
- If parking evidence disappears during editing, close detailed controls and preserve the last committed preset.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST provide persistent, single-touch volume up, volume down and entertainment mute controls in the default dock, with clear feedback for the active target.
- **FR-002** VELOX MUST distinguish media, guidance, call and shared levels where the panel exposes them, mirror supported physical adjustments and respect panel limits.
- **FR-003** VELOX MUST leave factory warnings and camera audio under factory control. Calls take priority over assistant speech and entertainment. Spoken navigation reduces competing entertainment audio where supported.
- **FR-004** VELOX MUST restore only changes it made once all relevant interruptions have ended, provided the same source, device and user intent remain active.
- **FR-005** Parked drivers MUST be able to preview, name, save, rename, reset and delete presets, including available equalizer bands, balance and fader. Cancelling a preview MUST restore previous settings where still supported.
- **FR-006** Presets MUST identify output scope, show skipped controls and support recall through pinned actions, scenes and voice. Recall MUST preserve current volume and mute.
- **FR-007** Unsupported controls MUST be identified or omitted with a factory handoff when available. Unconfirmed changes MUST never appear successful. Limit local-only sound effects to VELOX playback.

### Key Entities

- **Audio target** — the source or output, available controls, level and mute state.
- **Preset** — driver-owned sound settings and applicable output scope.
- **Interruption** — the competing activity and any playback or level changes VELOX may safely reverse.

## Success Criteria

### Measurable Outcomes

- **SC-001** Each default volume or mute action requires one tap and shows feedback within 100 ms on supported panels.
- **SC-002** All combinations of paused, playing, manually changed and disconnected sources retain the expected state after overlapping interruptions.
- **SC-003** Every tested preset restores all supported values and identifies each unsupported setting without claiming a change on the wrong source.

## Assumptions

The panel determines available output controls. Test against both shared and independent levels. See [media](../005-media-player/spec.md), [calling](../007-bluetooth-calling/spec.md), [scenes](../009-drive-scenes/spec.md) and [panel compatibility](../015-device-compatibility/spec.md).
