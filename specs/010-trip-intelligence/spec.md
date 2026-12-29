# Feature Specification — Trip brief, instruments and journal

**Feature directory** `specs/010-trip-intelligence`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Give drivers useful information before departure, a clear GPS speedometer during travel and a private record of completed drives.

## User Scenarios & Testing

### User Story 1 - Check the trip before leaving (Priority: P1)

I want to review arrival time, stops, traffic and weather before setting off, including what I can still rely on when the hotspot is unavailable.

**Why this priority** Drivers need to know whether a delay or arrival estimate includes live conditions.

**Independent Test** Prepare a multiple-stop route in a downloaded region, first with current live data and then offline or signed out.

**Acceptance Scenarios**

1. **Given** a planned route with available live coverage, **When** I open the departure brief, **Then** I see ETA, upcoming stops, relevant traffic and weather with freshness information.
2. **Given** no live access, **When** I open the same brief, **Then** available route estimates remain visible, live conditions are marked unavailable and I can depart without signing in.
3. **Given** stale weather information and no verified regional traffic feed, **When** the driver opens the departure brief, **Then** the screen distinguishes unavailable conditions from the current offline route estimate.

### User Story 2 - Read speed and progress (Priority: P1)

I want to glance at speed, distance and elapsed time even on a drive with no destination.

**Why this priority** A stale measurement that looks current can mislead a driver.

**Independent Test** Replay a trip with a known distance, a stationary period, a GPS outage in a tunnel and a return to a valid fix. Repeat in both unit systems.

**Acceptance Scenarios**

1. **Given** a fresh reliable fix, **When** the vehicle moves, **Then** the speedometer displays the measured speed and selected unit alongside trip distance and duration.
2. **Given** a lost or unreliable fix, **When** the measurement becomes invalid, **Then** the speed changes to an unavailable indication, distance stops accumulating from unreliable fixes and elapsed time continues.
3. **Given** a valid fix returns, **When** the driver exits the tunnel, **Then** live speed resumes and the missing segment cannot create a false distance spike.

### User Story 3 - Find the parked car and revisit a drive (Priority: P2)

After parking, I can review my trip, save a parking spot, revisit a favorite route and share a card without giving away where I live.

**Why this priority** Personal history is valuable only when the driver controls its detail and audience.

**Independent Test** Finish drives as a local driver, a driver with route recording enabled and a guest. Inspect each journal, cloud selection and share preview.

**Acceptance Scenarios**

1. **Given** default personal settings, **When** I explicitly end a drive, **Then** a local summary appears without an exact track or automatic cloud copy.
2. **Given** a fresh parking fix, **When** I explicitly save the spot, **Then** I can retrieve, replace or clear it independently of the trip summary.
3. **Given** recorded route details, **When** I prepare a shared card, **Then** precise endpoints, personal labels and parking coordinates are hidden and sending requires my confirmation.
4. **Given** a saved itinerary without a recorded track, **When** I mark it as a favorite, **Then** I can plan another drive from its chosen stops without reconstructing past movement.
5. **Given** a guest drive, **When** the session ends, **Then** no guest trip appears in a personal journal.

### Edge Cases

- A brief stop, red light or lost signal must not finish a trip. Preserve an interrupted trip for a resume or finish choice when safe.
- Ending guidance leaves the current trip open for the driver to finish explicitly. Keep sharing under separate profile and confirmation checks.
- With no reliable parking fix, explain the limitation instead of saving the last known location as current.
- If a quota or connectivity problem prevents backup, distinguish locally saved data from a confirmed cloud copy.

## Requirements

### Functional Requirements

- **FR-001** Provide a departure brief with the current trip plan, arrival estimate, stops and available weather and traffic from authorized free sources. Clearly identify estimates, missing coverage and unavailable live services.
- **FR-002** Provide a supplemental GPS speedometer with km/h or mph, trip distance and elapsed duration with or without navigation. Never substitute a previous speed or zero for an invalid reading or imply the display replaces factory instruments.
- **FR-003** Support starting a trip independently or with guidance and ending it explicitly. Ending guidance alone MUST keep the trip and any unexpired passenger session open. End the session when the trip closes. Mark incomplete distance records and avoid duplicate summaries on resume.
- **FR-004** Offer an arrival summary, explicit parking-location save and a personal journal with favorites, favorite routes, distance and trip-count milestones and individual or complete history deletion. Recalculate milestones from retained summaries after deletion.
- **FR-005** Save summaries locally by default for personal profiles with a clear opt-out. Require independent consent for exact track recording and cloud backup. Disabling capture MUST stop further collection without silently deleting existing history.
- **FR-006** Require an unlocked personal profile for export and sharing. Preview the exact card, conceal sensitive locations by default and require explicit approval before release.

### Key Entities

- **Trip** — start, duration, measured distance, completeness, optional route and live context.
- **Journal entry** — owner, summary, favorites, optional track and backup status.
- **Parking spot** — explicitly saved position and time separate from the journal.

## Success Criteria

### Measurable Outcomes

- **SC-001** Both unit modes complete the outage test with zero invalid speed values displayed as current.
- **SC-002** Every completed personal drive with default settings produces exactly one local summary, no exact track and no cloud copy.
- **SC-003** All guest, offline and restricted-sharing scenarios preserve privacy and leave basic instruments available with valid GPS.

## Assumptions

The launch scope covers GPS essentials. Engine diagnostics and additional vehicle telemetry are excluded. See [navigation](../004-navigation/spec.md), [profiles](../011-profiles-cloud-sync/spec.md), [service limits](../013-admin-console/spec.md) and [access rules](../014-safety-privacy/spec.md).
