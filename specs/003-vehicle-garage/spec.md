# Feature Specification — Vehicle garage

**Feature directory** `specs/003-vehicle-garage`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Let drivers personalize a convincing 3D representation of their car and see trustworthy vehicle state wherever the panel provides it.

## User Scenarios & Testing

### User Story 1 - Choose and customize a car (Priority: P1)

While parked, a driver finds a matching body shape, changes the paint, wheels and emblem, and views the result from several angles.

**Why this priority** Drivers need a meaningful choice even when the exact make is unavailable.

**Independent Test** Start offline with a fresh local profile. Pick a body style, adjust its appearance, rotate and zoom, then save and return Home.

**Acceptance Scenarios**

1. **Given** an unavailable make, **When** the driver browses the local collection, **Then** customizable original alternatives are available with accurate labels.
2. **Given** a selected vehicle, **When** the driver changes paint, finish, wheels and badge, **Then** each supported change appears in the preview before saving.
3. **Given** saved changes, **When** Home appears and later another theme is selected, **Then** the same vehicle retains its colors and equipment under the new lighting.

### User Story 2 - Distinguish live status from decoration (Priority: P1)

The driver can tell whether a depicted door or light reflects a real observation.

**Why this priority** A false indication of a closed door or an active light could mislead a driver.

**Independent Test** Present fresh door state, an unsupported light signal and then a lost connection. Repeat with a vehicle that has no separately movable doors.

**Acceptance Scenarios**

1. **Given** a verified open door, **When** Home depicts the vehicle, **Then** the correct door or an explicit status label indicates the observation.
2. **Given** a previously valid reading, **When** that source becomes stale, **Then** the live indication clears and an unavailable state replaces it without implying the door is closed.
3. **Given** no vehicle connection, **When** the driver changes preview lighting, **Then** the change is clearly decorative and sends no physical command.

### User Story 3 - Bring personal artwork (Priority: P2)

A parked driver imports a model or badge for personal use and can recover from a bad file.

**Why this priority** Import supports vehicle identities beyond the bundled catalog.

**Independent Test** Preview an accepted personal model and emblem. Attempt a broken import, then remove the active custom asset.

**Acceptance Scenarios**

1. **Given** a usable import, **When** the driver previews it, **Then** supported customization choices are shown before confirmation.
2. **Given** an invalid or excessively demanding file, **When** import fails, **Then** a concise explanation appears and the previous selection remains usable.
3. **Given** a removed personal file, **When** the saved vehicle can no longer load, **Then** Home shows an original replacement and offers parked reselection.

### Edge Cases

- Real brand rights may differ by model, emblem or territory. Do not advertise clearance for an unapproved combination.
- A reverse signal, incoming safety alert or movement during editing interrupts the garage without committing a draft.
- A badge change never establishes a data connection or proves vehicle compatibility.
- A driver may have a complete car design saved on a device that can only display a still rendering during navigation.

## Requirements

### Functional Requirements

- **FR-001** The offline catalog MUST contain openly distributable original body styles and emblems, plus the models and manufacturer logos cleared for that release. Identify exact makes separately from generic alternatives.
- **FR-002** Settings MUST provide parked vehicle selection, paint color, finish, wheels, badge choice and removal. Show which options a particular vehicle supports.
- **FR-003** Parked previews MUST support orbit, zoom, lighting changes, restoring a useful camera angle, saving and discarding. Offer an optional short, skippable welcome scene only when parked. Skip or stop it immediately if eligibility is lost, reduced motion applies or a factory interruption begins. Never delay controls.
- **FR-004** Home MUST keep driving motion restrained and prioritize guidance. Lock free camera interaction and detailed editing outside parked use.
- **FR-005** Only fresh verified door and light data MAY drive live indicators. Preserve the distinction between observed, unavailable and decorative states on full 3D, simplified and still views.
- **FR-006** VELOX MUST keep personal models and emblems separate from the public catalog. Explain supported formats and limits before import, allow removal and recover safely from unsupported content.
- **FR-007** An unavailable model or renderer MUST leave a usable cockpit. Retain vehicle identity where possible through a lower-detail representation or still image.

### Key Entities

- **Vehicle entry** — vehicle identity, body type, available options, content origin and distribution status.
- **Saved appearance** — a profile's chosen vehicle, finish, wheels and emblem.
- **Observed state** — a specific vehicle signal, its availability and freshness, kept independent from cosmetic settings.

## Success Criteria

### Measurable Outcomes

- **SC-001** Every bundled model and emblem has recorded distribution permission, and a complete original selection works offline.
- **SC-002** Across all six themes, each saved supported customization survives a restart and a round trip through guidance.
- **SC-003** Zero stale or unsupported test signals appear as current vehicle facts. Every rejected import preserves the last valid appearance and Home access.

## Assumptions

Specific branded releases require documented rights. [Compatibility](../015-device-compatibility/spec.md) determines available observations. [Themes](../002-themes-personalization/spec.md) govern lighting and visual quality. [Safety](../014-safety-privacy/spec.md) governs editing and interruptions.
