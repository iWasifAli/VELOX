# Feature Specification — Vehicle garage

**Feature directory** `specs/003-vehicle-garage`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Let drivers find Pakistani vehicles offline, keep a personal garage, personalize an accurate 3D model of their actual car and see trustworthy vehicle state wherever the panel provides it.

## User Scenarios & Testing

### User Story 1 - Choose and customize a car (Priority: P1)

While parked, a driver selects their car by model, year and optional trim, changes the paint, wheels and emblem, and views the result from several angles.

**Why this priority** Drivers recognize a car by its proportions, window line, lights and wheels. An unrelated shape under the chosen model name makes the selection misleading.

**Independent Test** Start offline with a fresh local profile. Compare each model and matching image against real front, side, rear and angled references. Adjust its appearance, rotate and zoom, then save and return Home. Repeat with a missing asset.

**Acceptance Scenarios**

1. **Given** a real car selection, **When** the driver opens the preview, **Then** proportions, wheel placement, roof, windows, doors, lights, grille and trim details match the reviewed model year. No generic or unrelated car appears.
2. **Given** a selected vehicle, **When** the driver changes paint, finish, wheels and badge, **Then** each supported change appears in the preview before saving.
3. **Given** saved changes, **When** Home appears and later another theme is selected, **Then** the same vehicle retains its colors and equipment under the new lighting.
4. **Given** a supported 2 GB panel in normal operation, **When** the driver previews paint or rotates the vehicle, **Then** the interactive car responds even when the renderer needs lower resolution.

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
3. **Given** a removed personal file, **When** the saved vehicle can no longer load, **Then** Home uses the approved model or still for that exact car if available. Otherwise it omits the car and offers parked reselection.

### User Story 4 - Find a Pakistani car and choose the primary vehicle (Priority: P1)

A driver owns a white 2016 Honda Civic X 1.8 Oriel and a silver 2007 Suzuki Cultus. They want to keep both cars in a private garage and choose which one appears on Home. They have not specified the Cultus trim.

**Why this priority** A local name and generation can distinguish vehicles that share a model year. A driver may use more than one car with distinct colors and equipment.

**Independent Test** Start with a fresh signed-out installation and no network. Find both [reference vehicles](../../docs/design/vehicle-catalog.md), save different appearances and switch the primary car. Restart, switch to Guest and restore the original profile.

**Acceptance Scenarios**

1. **Given** the bundled Pakistan catalog, **When** the driver searches by local alias, manufacturer, model, generation, year or variant, **Then** relevant results show the make, generation, covered years and supported variant choices for that market.
2. **Given** a silver 2007 Suzuki Cultus, **When** the driver saves without choosing a trim, **Then** the year and silver paint survive a restart. The trim and fuel system remain unspecified.
3. **Given** an ambiguous name or a year shared by two generations, **When** the driver reviews the results, **Then** VELOX shows the alternatives and asks the driver to choose without silently assigning a generation or trim.
4. **Given** a prerelease catalog match without a specific model, **When** the driver selects it, **Then** “Model in preparation” appears without unrelated art. Year, optional variant, paint and saving remain available.
5. **Given** two saved cars, **When** the driver changes the primary car and restarts, **Then** Home shows the chosen car, both appearances remain distinct and another driver or Guest cannot see this private garage.
6. **Given** a missing year or variant, **When** the driver cannot find an exact match, **Then** they can clear filters, leave the trim unspecified or explicitly start a different selection. Existing saves stay unchanged.

### Edge Cases

- Real brand rights may differ by model, emblem or territory. Do not advertise clearance for an unapproved combination.
- A reverse signal, incoming safety alert or movement during editing interrupts the garage without committing a draft.
- Registration year can differ from model year, especially for imports. Preserve the driver's selected model year. A missing trim stays unspecified even when only one trim is listed.
- A catalog update may retire an asset or correct a year range. Preserve the saved identity and paint, remove invalid artwork and request review while parked. Never replace it with another model. Removing a primary car must leave a usable neutral Home until a replacement is chosen.
- A badge change never establishes a data connection or proves vehicle compatibility.
- A severe thermal or memory event can require a still image of the same model and year. If that image is unavailable, omit the vehicle while keeping Home responsive. Restore the saved interactive vehicle when safe, respecting any deliberate still-image preference.

## Requirements

### Functional Requirements

- **FR-001** The offline catalog MUST show only the selected real vehicle, with its correct generation, market, year, facelift and visible factory trim features before customization. Never reuse a generic body, unrelated model or different generation as a substitute. Fictional vehicles may be chosen only as distinct standalone designs.
- **FR-002** Settings MUST provide parked vehicle selection, paint color, finish, wheels, badge choice and removal. Show which options a particular vehicle supports.
- **FR-003** Parked previews MUST support orbit, zoom, lighting changes, restoring a useful camera angle, saving and discarding. Offer an optional short, skippable welcome scene only when parked. Skip or stop it immediately if eligibility is lost, reduced motion applies or a factory interruption begins. Never delay controls.
- **FR-004** Home MUST keep driving motion restrained and prioritize guidance. Lock free camera interaction and detailed editing outside parked use.
- **FR-005** Only fresh verified door and light data MAY drive live indicators. Preserve the distinction between observed, unavailable and decorative states on full 3D, simplified and still views.
- **FR-006** VELOX MUST keep personal models and emblems separate from the public catalog. Explain supported formats and limits before import, allow removal and recover safely from unsupported content.
- **FR-007** A rejected model or renderer failure MUST leave a usable cockpit. Prefer a simplified version of the same model that preserves its identifying details. Use a still only for actual rendering failure, severe pressure or explicit driver choice. Memory class alone cannot disable 3D.
- **FR-008** Bundle a searchable Pakistan catalog spanning Toyota, Honda, Suzuki and other common local and imported vehicles, with make, model, generation, model years, supported variants, body style and local aliases. Browsing, matching, previewing and saving MUST work from first launch without an account or network.
- **FR-009** Offer direct search and guided filtering. Preserve an unspecified trim, distinguish overlapping generations and incompatible year or trim choices, and offer recovery from no results. Changing the selected identity requires explicit reselection. If the trim is unknown, show only verified shared features and leave trim-specific choices open.
- **FR-010** Before public release, verify each 3D model and matching image against real references for the selected car. Record source, scope, accuracy review and permission for the vehicle data, geometry, images and manufacturer marks. Include all cleared logos. Every catalog generation and visually distinct year, market or trim MUST pass.
- **FR-011** Let a parked driver add, edit and remove multiple private vehicles, choose one primary vehicle for Home and switch without losing other appearances. Persist by profile and keep Guest separate. Only explicit appearance backup consent permits eligible settings to leave the panel.
- **FR-012** Keep catalog lists lightweight. Thumbnails, interactive models, lower-detail versions and stills MUST depict the same selected vehicle. For missing art, show “Model in preparation” in the garage and omit the vehicle from Home. Keep search, selection, optional variant, paint and saving available. A missing badge must never block the garage.

### Key Entities

- **Vehicle entry** — vehicle identity, body type, available options, content origin and distribution status.
- **Garage vehicle** — an independently saved selection with year, optional trim, appearance and owning profile. A primary selection determines which car Home shows.
- **Saved appearance** — the selected vehicle’s paint, finish, wheels and emblem.
- **Artwork match** — the matched model, image and detail levels with their scope, real references, rights and accuracy review.
- **Observed state** — a specific vehicle signal, its availability and freshness, kept independent from cosmetic settings.

## Success Criteria

### Measurable Outcomes

- **SC-001** Every bundled model, image and emblem has recorded distribution permission. All released vehicle selections work offline.
- **SC-002** Across all six themes, each saved supported customization survives a restart and a round trip through guidance.
- **SC-003** Zero stale or unsupported test signals appear as current vehicle facts. Every rejected import preserves the last valid appearance and Home access.
- **SC-004** Every supported test panel including the 2 GB tier provides orbit, zoom and material previews under ordinary load. No hidden or unchanged vehicle requires continuous redraw.
- **SC-005** Every reference search works offline on first launch. The white 2016 Honda Civic X 1.8 Oriel and silver 2007 Suzuki Cultus retain their colors, years and supplied details through restart. Zero ambiguous or incompatible searches produce an automatically assigned trim or generation.
- **SC-006** In two profiles and Guest, switching primary vehicles, removing one, restarting and restoring a profile never reveal another driver’s garage or overwrite an unrelated car’s settings.
- **SC-007** Public release requires 100% coverage of all catalog generations and visible year, market and trim differences with reviewed models and matching images. Zero substituted vehicles appear in selection, Home, reduced detail, recovery or saved previews. Missing, unreviewed or uncleared assets fail acceptance.

## Assumptions

The [vehicle catalog](../../docs/design/vehicle-catalog.md) defines Pakistan coverage, reference cars and artwork review. The [public website](../017-public-website/spec.md) provides a separate browser preview. [Profile rules](../011-profiles-cloud-sync/spec.md) govern private settings and optional backup. Specific branded releases require documented rights. [Compatibility](../015-device-compatibility/spec.md) determines available observations. [Themes](../002-themes-personalization/spec.md) govern lighting and visual quality. [Safety](../014-safety-privacy/spec.md) governs editing and interruptions.
