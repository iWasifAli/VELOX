# Feature Specification — Drive Scenes and smart suggestions

**Feature directory** `specs/009-drive-scenes`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Let a driver combine appearance, sound, shortcuts and trip actions in one named routine, then offer relevant routines in response to real conditions.

## User Scenarios & Testing

### User Story 1 - Prepare a scene while parked (Priority: P1)

I want to start with a built-in scene and adjust it for my evening commute. Before saving, I want to see exactly what it will do.

**Why this priority** A driver should understand each effect before activating a routine on the road.

**Independent Test** Edit a copy of a built-in scene, preview the changes, cancel the preview, save the copy and reopen it after a restart.

**Acceptance Scenarios**

1. **Given** an editable copy of Night drive, **When** I choose Elegant, lower brightness, add a sound preset and pick a playlist, **Then** the preview lists those changes without starting playback or modifying my default scene.
2. **Given** a selected preset that cannot affect the current source, **When** I preview the scene, **Then** I see which action is unavailable before I save it.
3. **Given** a saved scene, **When** I pin it, **Then** its chosen shortcut persists independently of future theme changes.

### User Story 2 - Apply and undo a routine (Priority: P1)

As a driver, I can invoke a scene by name or shortcut, then reverse its changes without rebuilding the dashboard.

**Why this priority** The benefit is fewer interactions without losing control over calls, navigation or personal preferences.

**Independent Test** Activate a scene from a pin and by voice, decline its route action, adjust one setting manually and select Undo.

**Acceptance Scenarios**

1. **Given** an active route, **When** a scene includes a new destination, **Then** ordinary reversible changes can apply but the existing route remains until I explicitly approve the replacement.
2. **Given** a missing playlist, **When** I activate the scene, **Then** available independent actions complete, the player keeps its current source and the summary names the skipped item.
3. **Given** I change brightness manually after applying a scene, **When** I undo it, **Then** my newer brightness setting remains while other eligible settings return to their previous values.

### User Story 3 - Receive a useful suggestion (Priority: P2)

I want timely suggestions, such as a higher-contrast scene when rain is forecast along my route, without the dashboard changing by itself.

**Why this priority** Suggestions improve convenience only when the driver can trust their timing and dismiss them easily.

**Independent Test** Simulate changing trip conditions, deny a signal, dismiss a suggestion and repeat the same event during that trip.

**Acceptance Scenarios**

1. **Given** enabled weather suggestions and current route conditions, **When** rain is forecast, **Then** VELOX may offer a relevant saved scene with a short explanation and apply or dismiss actions.
2. **Given** a dismissed suggestion, **When** the same condition repeats during the trip, **Then** the same prompt stays suppressed.
3. **Given** guest mode, **When** the car approaches a driver's saved home, **Then** VELOX reveals neither the place nor a personal routine.
4. **Given** an unanswered rain prompt, **When** updated forecasts repeat the same rain event, **Then** the prompt does not repeat.
5. **Given** expired traffic data, **When** the last known incident matches a suggestion rule, **Then** no suggestion appears until fresh authorized data is available.

### Edge Cases

- If several cues coincide, show at most one suggestion. Recheck relevance after a call or maneuver.
- If a source, account or permission disappears, skip its dependent actions without redirecting to another account.
- Resetting or deleting a scene clears orphaned pins and suggestion references without deleting underlying presets or playlists.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST provide built-in examples and parked creation, editing, duplication, naming, preview, saving, reset and removal of driver-owned scenes.
- **FR-002** Scene actions MUST support theme, permitted brightness, sound preset, playback, favorite shortcuts and trip actions. Keep essential control positions, reduced-motion preferences and visibility limits intact.
- **FR-003** VELOX MUST support one-touch pinned activation and spoken scene names, ask about ambiguous names, and enforce every action's usual permissions and confirmation rules. Preview MUST never initiate a call, share information or change a route.
- **FR-004** Show a concise result for applied, skipped and pending actions. A single Undo MUST restore the latest scene's reversible settings that remain unchanged by later actions. Exclude completed calls, external disclosures and confirmed trip changes from automatic undo.
- **FR-005** Smart suggestions MUST be opt-in. Support permitted time, connected phone, current location, saved places, active route, weather and traffic events. Show the reason and require explicit acceptance before applying any scene.
- **FR-006** Keep suggestions quiet during critical maneuvers, calls, camera takeover or warnings. Allow at most one prompt per continuous event. After dismissal suppress that suggestion for the rest of the trip. Ignore stale signals and let drivers disable each trigger while parked.

### Key Entities

- **Scene** — named driver routine and selected actions.
- **Suggestion** — eligible scene, permitted trigger, reason and dismissal state.
- **Activation** — actual outcomes and settings eligible for undo.

## Success Criteria

### Measurable Outcomes

- **SC-001** One tap applies an available reversible scene and one tap undoes its eligible changes.
- **SC-002** All test activations identify skipped actions and preserve subsequent manual adjustments on undo.
- **SC-003** Repeated, private or stale triggers cause zero unapproved scene changes or repeated dismissed prompts on the same trip.

## Assumptions

Manual routines work offline for local actions. Live traffic and weather depend on signed-in services and fresh data from authorized free sources. A stale or unavailable feed cannot trigger a suggestion. See [themes](../002-themes-personalization/spec.md), [sound](../006-audio-controls/spec.md), [voice](../008-ai-assistant/spec.md) and [trip context](../010-trip-intelligence/spec.md).
