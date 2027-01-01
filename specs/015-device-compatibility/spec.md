# Feature Specification — Panel compatibility and performance

**Feature directory** `specs/015-device-compatibility`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Give drivers of aftermarket Android panels a dependable everyday cockpit and an honest account of what works on their particular hardware and firmware.

## User Scenarios & Testing

### User Story 1 - Know what the panel can do (Priority: P1)

A driver installing VELOX wants to discover whether calls, radio, sound tuning and the Home button will work before relying on them.

**Why this priority** Two panels with similar displays can expose completely different controls.

**Independent Test** Compare a unit that allows default Home selection with a locked launcher that provides only factory Bluetooth and sound screens.

**Acceptance Scenarios**

1. **Given** a panel allowing launcher selection, **When** the user chooses VELOX as Home, **Then** pressing Home returns to the cockpit and an option explains how to restore the original launcher.
2. **Given** a locked Home setting, **When** the driver opens VELOX, **Then** it works as an ordinary app and reports that the panel controls its own Home button.
3. **Given** a factory-only equalizer, **When** the driver selects sound tuning, **Then** VELOX labels and opens that screen where available without claiming a sound change.

### User Story 2 - Drive on a modest panel (Priority: P1)

**Why this priority** The time to reach a control matters more than keeping a high-detail car on screen.

**Independent Test** On the least powerful supported panel, cold-start and resume with an offline route, local audio and the most demanding available theme. Repeat under sustained load.

**Acceptance Scenarios**

1. **Given** slow vehicle asset loading, **When** the dashboard starts, **Then** essential controls work independently of the car, online services and phone connection.
2. **Given** sustained visual load, **When** performance falls, **Then** vehicle reflections, shadows, resolution and motion adapt independently while navigation and essential controls stay usable. A static vehicle requires severe resource pressure, rendering failure or an explicit preference.
3. **Given** portrait, horizontal or ultrawide displays, **When** the driver changes driving side or units, **Then** controls stay readable and reachable and the new preferences survive wake.
4. **Given** a 2 GB panel under normal load, **When** a live vehicle is visible alongside an animated route and local playback, **Then** the vehicle can run at 15–30 frames per second while guidance sustains at least 30 and the dock remains sharp.

### User Story 3 - Recover after a firmware or permission change (Priority: P2)

**Why this priority** Previously available integrations can disappear without warning during ownership.

**Independent Test** Remove a permission, disconnect a phone and simulate an updated panel with a missing factory shortcut. Repeat discovery after restoring access.

**Acceptance Scenarios**

1. **Given** a formerly live signal, **When** it becomes stale, **Then** the display shows unknown and no longer implies a verified vehicle state.
2. **Given** a restored capability, **When** the driver rechecks support, **Then** the report distinguishes newly available controls from those still requiring a factory app or permission.

### Edge Cases

- An unknown panel may expose a feature without proving that its control works. Keep the feature unverified until the outcome is observable.
- A supported panel can be outside a live-data coverage area. Report regional availability separately from device support.
- With no location or gear signal, verify that setup and editing remain usable and that unsupported measurements stay unavailable.

## Requirements

### Functional Requirements

- **FR-001** The public compatibility list MUST identify tested panel and firmware combinations, available display formats, launch mode, test date and limitations. Unknown combinations MUST remain unverified.
- **FR-002** To qualify for core support, a panel MUST provide reliable Home or app operation, navigation, local audio, essential touch controls and unobstructed factory safety handoffs. Optional integrations MUST be reported separately.
- **FR-003** Setup and Settings MUST distinguish direct control, read-only status, factory handoff, missing permission, temporary unavailability and unsupported or unverified functions. Offer a recheck after relevant changes.
- **FR-004** Report update permission requirements, Bluetooth calling and music roles, player and radio control, sound tuning, steering-wheel actions, projection shortcuts, positioning, operating-system restrictions, voice and available door or light status. Never imply successful execution without confirmation.
- **FR-005** VELOX MUST adapt to landscape, portrait and ultrawide panels, left- or right-hand driving layouts, English labels, km/h or mph, and regional clock and temperature formats.
- **FR-006** Every supported tier including 2 GB MUST offer all themes, an interactive garage and live vehicle rendering with adaptive detail and reduced-motion options. On capable devices target 60 frames per second where sustainable. Preserve audio, navigation and input priority during visual degradation.
- **FR-007** Panel qualification MUST document startup, resume, touch response and guidance performance under concurrent audio and graphics load. Verify access with GPS denied, missing or changing measurements and no gear data. Record system restrictions and test camera and warning priority during start, wake and interruptions. Identify any unavailable functions. For every Android release, include separate [2 GB emulator](../../tools/lab/README.md) evidence on API 29 and 35 for installation, startup, upgrades and core journeys. Retain the physical checks for hardware behavior and performance.
- **FR-008** The minimum qualification target is an Android 9 or later panel with a supported Android ABI (ARM64, ARMv7 with NEON, x86 or x86_64), 2 GB RAM and compatible graphics. Every feature, including wake activation, voice assistance and AI requests, MUST offer an Android 10+ path with the relevant hardware, permissions and services. Retain Android 9 installation compatibility. Report actual measured results per panel separately from nominal specifications.

### Key Entities

- A **panel configuration** groups model, firmware, display and tested connections.
- A **capability report** maps each function to verified behavior, limitations and available alternatives.

## Success Criteria

### Measurable Outcomes

- **SC-001** On the lowest supported configuration, usable Home appears within 2 seconds of cold application start and 500 milliseconds of resume, excluding panel boot time.
- **SC-002** Essential touches show feedback within 100 milliseconds. Animated guidance sustains at least 30 frames per second with local playback active.
- **SC-003** Every tested display and driving-side combination keeps all essential actions reachable without scrolling. No tested unavailable feature falsely indicates success.
- **SC-004** Every listed configuration passes the core checks and documents its verified optional capabilities.
- **SC-005** In a four-hour endurance run each supported tier keeps the driving controls and safety handoffs usable. The 2 GB tier retains live 3D at 15–30 frames per second in active vehicle scenes under normal mixed load.

## Assumptions

The owner's 2025 aftermarket panel is a candidate for testing. Its model, firmware, memory and capabilities remain unverified. See [launcher](../001-launcher-dashboard/spec.md), [themes](../002-themes-personalization/spec.md) and [safety](../014-safety-privacy/spec.md). The [website](../017-public-website/spec.md) distinguishes these targets from tested support. [Application updates](../016-application-updates/spec.md) are subject to system approval and panel policy.
