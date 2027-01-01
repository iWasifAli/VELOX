# Feature Specification — Themes and personalization

**Feature directory** `specs/002-themes-personalization`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Give every driver a distinctive cockpit without making them relearn a daily action or sacrifice legibility.

## User Scenarios & Testing

### User Story 1 - Pick a cockpit (Priority: P1)

A driver previews all six designs with their own vehicle and familiar controls before choosing one.

**Why this priority** Distinct, usable instruments and materials define VELOX's visual identity.

**Independent Test** With the panel offline and location permission denied, preview the six themes in sequence. Apply Elegant, restart, then cancel a preview of Sport.

**Acceptance Scenarios**

1. **Given** a customized dock, **When** the driver previews another theme, **Then** instrument styling and vehicle lighting change while the same actions remain in their chosen positions.
2. **Given** a preview, **When** the driver cancels or leaves without applying it, **Then** the saved design remains intact.
3. **Given** an applied theme, **When** the same profile returns after restart, **Then** the chosen theme and accessibility preferences return together.

### User Story 2 - Read the road information in bright sun or at night (Priority: P1)

The driver can identify the next turn, current speed and mute state at a glance as cabin lighting changes.

**Why this priority** A beautiful theme fails its purpose when it obscures driving information.

**Independent Test** Inspect each theme in day, night and reduced-motion settings, with an active trip, an incoming call and an unavailable speed reading.

**Acceptance Scenarios**

1. **Given** an active route, **When** day mode changes to night, **Then** guidance stays visible, audio continues and the panel avoids a bright flash.
2. **Given** reduced motion, **When** the driver returns Home or applies a scene, **Then** a stable result replaces ornamental sweeps, camera motion and looping effects.
3. **Given** missing speed data, **When** a theme draws its instruments, **Then** an unavailable indicator replaces any numeric reading or needle position that implies a measured speed.

### User Story 3 - Keep the look on an older panel (Priority: P2)

A driver on limited hardware can still use the selected design with simpler effects.

**Why this priority** A broad audience uses aftermarket head units with very different graphics capability.

**Independent Test** Compare the same theme at full and minimum visual quality while following a route and playing music.

**Acceptance Scenarios**

1. **Given** a panel struggling with motion, **When** visual quality falls, **Then** the selected design, information hierarchy and interactive targets remain recognizable.
2. **Given** a driver who selected reduced motion, **When** performance improves, **Then** ornamental motion stays off.
3. **Given** a supported 2 GB panel, **When** the driver switches through all six themes with cached artwork, **Then** each design retains the live vehicle, original control positions and readable instruments.

### Edge Cases

- A missing visual asset falls back to a readable local equivalent. The saved selection remains recoverable.
- A lost GPS fix or change of speed leaves the preview intact. A call or loss of focus closes the editor and restores the last applied design.
- Where automatic day/night information is absent or unreliable, keep a stable appearance and expose a manual choice.
- A muted state, stale measurement or selected action must remain identifiable without relying on color alone.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST ship six complete offline cockpit themes. Each MUST vary instrument design, typography, surface treatment, lighting and motion while preserving control placement.

| Theme | Intended distinguishing features |
| --- | --- |
| Clean | Bright, precise instruments, generous space and quiet surfaces |
| Modern | Layered panels, contemporary gauges and coordinated accents |
| Futuristic | Luminous dimensional instruments and an illuminated car silhouette |
| Elegant | Fine analog dials, warm illumination and restrained material highlights |
| Simple | Large high-contrast numerals and minimal decoration |
| Sport | Performance-oriented gauges, bold shapes and prominent speed markings |

- **FR-002** Every theme MUST cover idle Home, route guidance, media controls and call states with day and night treatments. Reduced motion MUST work independently in both. On the first eligible cold Home, the dial or linear scale MUST sweep once to full scale and back within the welcome sequence. Keep the digits and accessible speed tied to live data. Omit the sweep with reduced motion, during detected travel, guidance or calls, and on warm returns. User input or loss of focus ends the sequence immediately.
- **FR-003** Drivers MUST be able to preview, apply, cancel or restore a default design. Start new profiles in Night mode and preserve explicit Day, Night and System choices on upgrade. Selections MUST persist separately per profile.
- **FR-004** A theme change MUST preserve physical control locations within the same layout, driver side, shortcut choices, units, active trip, playback and vehicle customization.
- **FR-005** Instrument labels, controls, status and focus indicators MUST remain readable at supported sizes in both driver-side layouts.
- **FR-006** Every supported panel MUST offer all six themes and live 3D. Adapt reflections, shadows, scene resolution, geometry and frame rate independently from guidance and controls. Reserve a still car for a driver preference, actual rendering failure or severe resource pressure.
- **FR-007** A saved scene MAY change an applied theme through a permitted quick action. It MUST respect reduced motion and preserve the driver's essential controls.

### Key Entities

- **Cockpit theme** — a visual family with paired day and night treatments.
- **Appearance preferences** — profile selections for theme, light mode and motion. Hardware quality may further limit effects.

## Success Criteria

### Measurable Outcomes

- **SC-001** All 24 theme, light and motion combinations pass the Home, guidance and call checks without clipped essential text, displaced controls or missing status indicators.
- **SC-002** Every canceled or interrupted preview leaves the saved selection unchanged across restart.
- **SC-003** The lowest supported panel sustains at least 30 frames per second during animated guidance with each theme, using adaptive quality as needed.
- **SC-004** A cached theme change completes within 500 ms on the supported test panel while retaining visible controls and the selected vehicle.

## Assumptions

The visual descriptions guide art direction. [Home](../001-launcher-dashboard/spec.md) owns layout, [the garage](../003-vehicle-garage/spec.md) owns vehicle identity and [Drive Scenes](../009-drive-scenes/spec.md) owns multi-action changes.
