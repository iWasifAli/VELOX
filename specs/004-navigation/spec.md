# Feature Specification — Integrated navigation

**Feature directory** `specs/004-navigation`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Navigate everyday journeys and road trips inside VELOX with downloadable regions, persistent guidance during calls and an optional external navigator.

## User Scenarios & Testing

### User Story 1 - Navigate without a hotspot (Priority: P1)

A signed-out driver downloads a region while parked, then completes a new trip without a phone connection.

**Why this priority** Many aftermarket panels lose internet service as soon as the driver leaves Wi-Fi.

**Independent Test** Download a supported region, disconnect all network access, restart VELOX and search for a local address and a place. Start a trip and miss a turn.

**Acceptance Scenarios**

1. **Given** public region access, **When** the driver reviews a download, **Then** the panel shows its area, size and available services before installation.
2. **Given** installed coverage and an offline panel, **When** the driver chooses a found destination, **Then** route choices, travel estimates and spoken guidance work inside VELOX.
3. **Given** a missed turn within coverage, **When** the panel has a reliable location, **Then** directions update offline from the current position and the destination remains unchanged.

### User Story 2 - Plan and adapt a road trip (Priority: P1)

The driver saves frequent destinations, chooses an alternate route and adds a stop along the way.

**Why this priority** Route changes must be understandable and deliberate, especially when requested by voice.

**Independent Test** Plan a multi-stop route with an avoidance, request a fuel stop and compare the result of rejecting and accepting the proposed detour.

**Acceptance Scenarios**

1. **Given** multiple viable routes, **When** the driver compares alternatives, **Then** time, distance, estimated arrival and relevant constraints are visible.
2. **Given** active guidance, **When** a voice request proposes a stop, **Then** the driver hears the proposed place and estimated detour before confirming any change.
3. **Given** a declined suggestion, **When** the proposal closes, **Then** the original route, stops and avoidances remain active.

### User Story 3 - Stay oriented through interruptions (Priority: P1)

The driver can take a call, lose live traffic information and continue following the route.

**Why this priority** Navigation must remain dependable during normal interruptions.

**Independent Test** Simulate a call near a turn, a traffic service outage, a location gap and recovery.

**Acceptance Scenarios**

1. **Given** VELOX is guiding, **When** the driver answers a supported call, **Then** the route and next turn remain in front alongside compact call controls.
2. **Given** a loss of location, **When** the vehicle enters a tunnel, **Then** the panel indicates uncertainty and avoids presenting a stale position or maneuver as current.
3. **Given** location has recovered, **When** the vehicle is off route, **Then** guidance updates toward the existing destination and pending stops.

### Edge Cases

- An interrupted region update or insufficient storage must leave the previous usable download intact.
- If a requested route crosses an uncovered area, explain the gap before departure and offer the missing region or an available external navigator.
- If a route cannot satisfy all avoidances, ask before relaxing them.
- A location permission denial must leave parked map browsing and destination planning from a chosen origin available.

## Requirements

### Functional Requirements

- **FR-001** Drivers MUST be able to search addresses, places and saved destinations, select a route, add or reorder stops, choose avoidances and review distance, duration and arrival estimates.
- **FR-002** The region catalog MUST publish validated coverage, including limitations on search, lane guidance and traffic. Allow signed-out download, update and removal of available regions.
- **FR-003** Within downloaded coverage, maps, search, route calculation, rerouting, visual directions and voice prompts MUST function offline without an account or AI provider.
- **FR-004** Active guidance MUST take the largest dashboard area, with the next maneuver, distance, route progress, available lane instructions and quick audio controls visible.
- **FR-005** Live traffic MUST require eligible account access and regional availability. On outage, quota exhaustion or sign-out, identify the loss of live estimates and maintain available offline directions.
- **FR-006** VELOX MUST distinguish automatic recovery after a missed turn from elective changes. Confirm proposed changes to the active itinerary or selected route before applying them.
- **FR-007** Navigation MUST yield to factory safety functions, remain visible during compatible calls and resume after interruptions. Use visual prompts by default during calls with optional spoken guidance where supported.
- **FR-008** Drivers MUST be able to select a preferred external navigator, launch it and return to Home. State clearly which app is guiding. Avoid duplicate prompts.
- **FR-009** Arrival or ending guidance MUST return the dashboard to the car view, without closing the trip record. Offer the final summary once the driver ends the trip while parked.

### Key Entities

- **Region** — validated area, installed edition, download size and available services.
- **Itinerary** — origin, ordered stops, destination, constraints and selected route.
- **Guidance session** — progress, upcoming maneuver, current location confidence and estimated arrival.

## Success Criteria

### Measurable Outcomes

- **SC-001** For each advertised offline region, a signed-out test completes address and place search, trip start, voice guidance, missed-turn recovery and arrival with zero network access.
- **SC-002** Every tested rejected change preserves the prior itinerary. All accepted stops remain after rerouting.
- **SC-003** All supported in-panel call scenarios retain visible directions. Every simulated loss of live data is distinguishable from a fresh update.

## Assumptions

Coverage varies internationally. See [calling](../007-bluetooth-calling/spec.md), [voice confirmation](../008-ai-assistant/spec.md), [trip summaries](../010-trip-intelligence/spec.md) and [driving restrictions](../014-safety-privacy/spec.md). Specialist EV and commercial routing are outside the agreed launch journeys.
