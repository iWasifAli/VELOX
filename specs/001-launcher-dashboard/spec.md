# Feature Specification — Launcher and dashboard

**Feature directory** `specs/001-launcher-dashboard`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Give drivers a familiar Home screen on aftermarket Android panels with immediate access to daily controls, directions and their personalized vehicle.

## User Scenarios & Testing

### User Story 1 - Start or wake the car (Priority: P1)

A driver can reach the cockpit before the phone connects, even when the car starts in an underground garage.

**Why this priority** Every drive depends on reliable access to Home and factory safety functions.

**Independent Test** Cold-start a signed-out panel offline. Repeat with a sleeping panel, a locked profile and an immediate reverse maneuver.

**Acceptance Scenarios**

1. **Given** a fresh install, **When** the driver skips login and AI setup, **Then** usable Home controls appear with a neutral local experience and a way to finish setup later.
2. **Given** a recognized phone on wake, **When** the matching profile is protected, **Then** the panel offers that profile while hiding personal content until unlock.
3. **Given** Home is loading, **When** the factory camera takes over, **Then** no welcome scene, permission request or VELOX control covers it.
4. **Given** an eligible release downloading on a hotspot, **When** a route starts while the panel wakes, **Then** the dock and guidance remain usable and no installer dialog appears.
5. **Given** the startup meter is sweeping, **When** the driver taps Settings once, **Then** the opening ends, Settings opens on that tap and returning Home does not replay the opening. Use the [first-tap lab check](../../tools/lab/README.md#interrupt-the-opening-with-the-first-tap) alongside physical timing and takeover checks.
6. **Given** the Guest dock is visible while the only unprotected driver loads, **When** a short Settings tap spans automatic driver selection, **Then** Settings opens once. Cancelled, expired or interrupted presses must never perform an action on the new profile.

### User Story 2 - Reach controls without hunting (Priority: P1)

The driver skips a song, mutes audio and checks the route without scrolling, including during a call.

**Why this priority** Fast, predictable interaction is the main reason to replace the stock Home screen.

**Independent Test** Start guidance and a call while playing audio. Check the default dock on both driver sides and each supported screen shape.

**Acceptance Scenarios**

1. **Given** no active route, **When** guidance starts, **Then** the map gets the largest region while pinned controls retain their positions.
2. **Given** active guidance, **When** a supported call arrives, **Then** a compact call strip leaves the next maneuver visible while the driver answers, talks and hangs up.
3. **Given** the trip ends, **When** guidance closes, **Then** the personalized vehicle returns and the authorized driver can review a completed trip.

### User Story 3 - Make Home fit the car (Priority: P2)

A driver rearranges shortcuts offline, opens a favorite app and returns to VELOX.

**Why this priority** Personalization helps a driver trust a replacement launcher over time.

**Independent Test** Pin the installed projection app, move a default action, change themes, restart, then remove the pinned app.

**Acceptance Scenarios**

1. **Given** a saved arrangement, **When** the theme changes or the panel restarts, **Then** the same driver finds the same action order and favorite icons.
2. **Given** a missing app, **When** its shortcut is selected, **Then** VELOX explains its availability and offers a replacement without moving other icons.

### Edge Cases

- If Android locks the default Home choice, expose normal app launch and explain the limitation once.
- If a phone disconnects during wake, keep a neutral view until the driver chooses a profile.
- If the available area shrinks, retain essential targets and move optional pins to the Apps list.
- If the panel handles a call or projection full screen, defer to it and restore active guidance upon return.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST offer selection as Android Home where supported, ordinary app access elsewhere and a path back to factory Home or launcher settings. Use an explicit Android choice for the default. On every driving dashboard, Exit MUST remain accessible without GPS or prior app discovery. Open a single visible factory launcher or offer a choice among several. When blocked, offer Home settings and an explicit close action. Exiting alone MUST preserve the default. Keep parked builds out of the Home role.
- **FR-002** Initial setup MUST allow local use, show a panel capability summary and offer optional login, AI configuration and customization without delaying essential controls. Open Settings directly and offer setup there. Include an Updates entry in Settings for builds with updates.
- **FR-003** Home MUST work before network, location, vehicle artwork, update checks and Bluetooth are ready. Factory alerts and cameras always take priority. On Android 10 or later offer an optional personal welcome. Use an installed offline English voice, the panel’s local morning, afternoon or evening, a driver-chosen name and a randomly selected calm seat belt reminder. Exclude the last spoken line. Play a quiet, short ascending accompaniment under the first words. Offer preview and stop without GPS. Skip a late or interrupted welcome. Detected travel suppresses automatic startup audio only. Never enable a microphone, delay Home, override mute or compete with guidance and calls.
- **FR-004** The default VELOX driving dock MUST expose volume up/down, mute, play/pause, next, voice, Home and navigation in one touch each without scrolling. Unavailable actions MUST communicate their state.
- **FR-005** Drivers MUST be able to rearrange essentials, manage favorite pins and restore defaults per profile. Themes MUST preserve the chosen layout.
- **FR-006** Home MUST favor the vehicle when idle and guidance during a route, with time, source, connection state and supplemental speed visible where appropriate. Unknown speed MUST be distinct from zero.
- **FR-007** VELOX MUST offer an installed app browser, factory shortcuts and access to existing Android Auto or CarPlay connection apps. Provide a quick return where supported.
- **FR-008** Layouts MUST adapt to landscape, portrait, ultrawide, driver side and regional units. Preserve task state when resizing.
- **FR-009** On wake, VELOX MUST offer safe trip and playback resumption for the intended driver without exposing a previous driver's history.

### Key Entities

- **Home arrangement** — driver side, action order and favorite pins belonging to one profile.
- **Dashboard state** — current trip, source, phone, availability and any higher-priority interruption.

## Success Criteria

### Measurable Outcomes

- **SC-001** On the lowest supported panel, Home accepts input within 2 seconds of a cold application start and 500 ms of resume. Visible touch feedback occurs within 100 ms. Count any cold start beyond the driver's 4-second ceiling separately. The meter sweep MUST NOT delay the first action.
- **SC-002** Each available default driving action takes one tap and zero scrolls in the cockpit and guidance views on every supported layout.
- **SC-003** Every tested camera takeover remains unobstructed through cold start, wake and active guidance.

## Assumptions

Timing starts when Android hands control to VELOX. Default Home and projection depend on [panel compatibility](../015-device-compatibility/spec.md). [Safety](../014-safety-privacy/spec.md), [profiles](../011-profiles-cloud-sync/spec.md), [calling](../007-bluetooth-calling/spec.md) and [navigation](../004-navigation/spec.md) govern interruptions and disclosure. The [public website](../017-public-website/spec.md) handles first download. [Updates](../016-application-updates/spec.md) govern later installation and restart.
