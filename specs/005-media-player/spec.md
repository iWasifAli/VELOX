# Feature Specification — Music library and playback

**Feature directory** `specs/005-media-player`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Play a driver's own music offline and keep familiar controls available when switching between USB, Bluetooth, radio and installed players.

## User Scenarios & Testing

### User Story 1 - Play a local collection (Priority: P1)

While parked, a driver connects a USB drive, finds an album and starts a playlist that also includes music stored on the panel.

**Why this priority** A sign-in, phone or network failure must leave drivers with useful entertainment.

**Independent Test** With no account or internet connection, connect a collection containing playable files, missing metadata and an unreadable item. Create a playlist, start playback and reconnect the drive.

**Acceptance Scenarios**

1. **Given** permission to access music, **When** the driver searches by title, artist or album, **Then** matching playable local and USB items appear with their source distinguished.
2. **Given** tracks from both locations, **When** the driver marks favorites, saves a playlist and returns after restart, **Then** the same profile can find its saved selections.
3. **Given** USB playback, **When** the drive is removed, **Then** VELOX stops playing the missing item, marks affected entries unavailable and preserves the playlist for reconnection.
4. **Given** active local playback, **When** another app covers VELOX without requesting audio, **Then** music continues and the driver can pause through supported media controls.

### User Story 2 - Switch sources without leaving the route (Priority: P1)

The driver moves between local playback, Bluetooth music, radio and an installed player while keeping directions visible wherever the panel allows.

**Why this priority** A shared control bar must act on the intended source even when several players are available.

**Independent Test** Switch from a local song to phone music, a radio with limited controls and an installed player. Verify the target of each dock and steering-wheel action.

**Acceptance Scenarios**

1. **Given** a connected phone and active local song, **When** the driver selects Bluetooth music, **Then** the source display changes upon confirmation, the old song stops competing and its queue remains available.
2. **Given** a radio controlled only through its factory screen, **When** the driver opens that source, **Then** VELOX offers the factory handoff and avoids displaying unverified station information.
3. **Given** an app exposing pause but no skip, **When** its session becomes active, **Then** pause targets that session and skip is unavailable.
4. **Given** a driver declines additional access to other players, **When** they select a third-party source, **Then** available handoffs remain visible and unrelated local playback works without the additional permission.

### User Story 3 - Keep control during interruptions (Priority: P2)

The driver takes a call, receives a passenger track request and decides when to continue listening.

**Why this priority** Voice, calls and passenger features must respect deliberate playback choices.

**Independent Test** Start a local queue, accept a call, add an authorized passenger request and manually pause before hanging up.

**Acceptance Scenarios**

1. **Given** an interrupted queue, **When** an approved request is accepted, **Then** the track appears once at the end without changing source, position or call state.
2. **Given** a deliberate pause during an interruption, **When** the interruption ends, **Then** audio remains paused until explicitly resumed.

### Edge Cases

- Missing titles use recognizable file names. Missing artwork uses a local placeholder and never leaves the previous track's cover visible.
- A corrupt item must allow a skip, with a clear stopped state if nothing playable remains.
- If a device disconnects or an external player withdraws access, clear stale controls and offer available alternatives. Avoid starting an unrelated source.
- Denied library or media access leaves other permitted sources available with parked recovery guidance.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST play supported local and USB music directly offline. Offer parked browsing by track, artist and album, text search, source filtering and library refresh.
- **FR-002** Drivers MUST be able to save favorites and create, edit, reorder, rename and remove playlists without deleting the original files.
- **FR-003** The local player MUST provide play, pause, next, previous, seek, shuffle, repeat and queue management. Continue local playback when VELOX is hidden, subject to driver intent and interruptions. Keep detailed browsing and queue editing for parked use.
- **FR-004** The cockpit MUST show active source, track or station, artist, artwork and progress as available. Provide single-touch play/pause and next where supported, including during guidance.
- **FR-005** Source selection MUST reflect actual capabilities for Bluetooth music, factory radio and installed players. Ask for optional session access only when needed and explain how to decline it. Mirror supported physical buttons, indicate unavailable actions and preserve an explicit factory access path where possible. For explicit track requests, prefer playback by search in the named installed Spotify, YouTube Music or YouTube app. If only search is supported, label it clearly. Require parked confirmation before sending the title or opening that app. Never report playback from an intent alone.
- **FR-006** Playback MUST respect calls, prompts, user pauses, source changes and driver changes. Offer resume for the same driver and available source without exposing another driver's queue.
- **FR-007** Passenger requests MUST be limited to the approved playable selection. An accepted addition MUST leave playback and driver control intact.

### Key Entities

- **Library item** — a track, its location, metadata and availability.
- **Playlist** — a named, ordered collection saved to one driver profile.
- **Playback session** — active source, available actions, current item, position and play state.
- **Queue** — ordered upcoming tracks under driver control, including accepted passenger requests.

## Success Criteria

### Measurable Outcomes

- **SC-001** A signed-out driver can complete local and USB search, playlist creation and playback offline with zero network requests required.
- **SC-002** Across the supported source matrix, zero tested transport actions reach the wrong player. Every unavailable source has a clear state.
- **SC-003** Every tested manual pause survives call completion. Reconnecting the same library preserves saved playlists without duplicating entries.

## Assumptions

Third-party libraries remain in their respective apps. See [audio priorities](../006-audio-controls/spec.md), [phone roles](../007-bluetooth-calling/spec.md), [passenger permissions](../012-passenger-experience/spec.md) and [panel capabilities](../015-device-compatibility/spec.md).
