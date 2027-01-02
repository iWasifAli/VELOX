# Feature Specification — Vehicle garage

**Feature directory** `specs/003-vehicle-garage`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Let drivers find Pakistani vehicles offline, keep a personal garage, customize a 3D preview and see trustworthy vehicle state wherever the panel provides it.

## User Scenarios & Testing

### User Story 1 - Choose and customize a car (Priority: P1)

A driver selects their car by model, year and optional trim, changes the paint, wheels and emblem, and views the result from several angles.

**Why this priority** Drivers recognize a car by its proportions, window line, lights and wheels. An unrelated shape under the chosen model name makes the selection misleading.

**Independent Test** Start offline with a fresh local profile. Compare dedicated models and matching images against real front, side, rear and angled references. Exercise the seven generic previews. Adjust paint, rotate and zoom, then save and return Home. Repeat with a missing asset.

**Acceptance Scenarios**

1. **Given** a dedicated model claiming to depict the selected car, **When** the driver opens the preview, **Then** proportions, wheel placement, roof, windows, doors, lights, grille and trim details match the reviewed model year and market.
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

A driver imports a model or badge for personal use and can recover from a bad file.

**Why this priority** Import supports vehicle identities beyond the bundled catalog.

**Independent Test** Preview an accepted personal model and emblem. Attempt a broken import, then remove the active custom asset.

**Acceptance Scenarios**

1. **Given** a usable import, **When** the driver previews it, **Then** supported customization choices are shown before confirmation.
2. **Given** an invalid or excessively demanding file, **When** import fails, **Then** a concise explanation appears and the previous selection remains usable.
3. **Given** a removed personal file, **When** the saved vehicle can no longer load, **Then** Home restores the approved model for the selected car or its labeled generic body preview and preserves the chosen identity.
4. **Given** two saved cars of the same make, **When** the driver previews a transparent emblem and saves it for one, **Then** the selected car alone uses it on the grille, in 3D and during an eligible startup. Locking the panel or changing drivers before confirmation discards the selection. Removing the emblem and saving restores the available make artwork or an unmarked car.

### User Story 4 - Find a Pakistani car and choose the primary vehicle (Priority: P1)

A driver owns a white 2016 Honda Civic X 1.8 Oriel and a silver 2007 Suzuki Cultus. They want to keep both cars in a private garage and choose which one appears on Home. They have not specified the Cultus trim.

**Why this priority** A local name and generation can distinguish vehicles that share a model year. A driver may use more than one car with distinct colors and equipment.

**Independent Test** Start with a fresh signed-out installation and no network. Find both [reference vehicles](../../docs/design/vehicle-catalog.md), save different appearances and switch the primary car. Restart, switch to Guest and restore the original profile.

**Acceptance Scenarios**

1. **Given** the bundled Pakistan catalog, **When** the driver searches by local alias, manufacturer, model, generation, year or variant, **Then** relevant results show the make, generation, covered years and supported variant choices for that market.
2. **Given** a silver 2007 Suzuki Cultus, **When** the driver saves without choosing a trim, **Then** the year and silver paint survive a restart. The trim and fuel system remain unspecified.
3. **Given** an ambiguous name or a year shared by two generations, **When** the driver reviews the results, **Then** VELOX shows the alternatives and asks the driver to choose without silently assigning a generation or trim.
4. **Given** a selection without dedicated artwork, **When** the driver selects it or changes to an unsupported trim, **Then** a clearly labeled generic preview matches the body style. Year, optional variant, paint and saving remain available.
5. **Given** two saved cars, **When** the driver changes the primary car and restarts, **Then** Home shows the chosen car, both appearances remain distinct and another driver or Guest cannot see this private garage.
6. **Given** a missing year or variant, **When** the driver cannot find an exact match, **Then** they can clear filters, leave the trim unspecified or explicitly start a different selection. Existing saves stay unchanged.

### Edge Cases

- Real brand rights may differ by model, emblem or territory. Do not advertise clearance for an unapproved combination.
- A reverse signal or incoming safety alert during editing interrupts the garage without committing a draft.
- Registration year can differ from model year, especially for imports. Preserve the driver's selected model year. A missing trim stays unspecified even when only one trim is listed.
- A catalog update may retire an asset or correct a year range. Preserve the saved identity and paint. Remove invalid artwork, show the appropriate generic preview and request review. Removing a primary car must leave a usable neutral Home until a replacement is chosen.
- A badge change never establishes a data connection or proves vehicle compatibility.
- A severe thermal or memory event can require a labeled still of the same preview. If that image is unavailable, omit the vehicle while keeping Home responsive. Restore the saved interactive vehicle when safe, respecting any deliberate still-image preference.

## Requirements

### Functional Requirements

- **FR-001** The offline catalog MUST offer an interactive preview for each selection. Use an approved dedicated model for its recorded generation, market, year, facelift and visible trim. Otherwise use the corresponding generic sedan, hatchback, SUV, pickup, van, wagon or coupe. Label the generic style visibly and accessibly. Never present it as an exact car or substitute an unrelated model.
- **FR-002** Settings MUST provide vehicle selection, paint color, finish, wheels, badge choice and removal. Show which options a particular vehicle supports. Every vehicle, including a generic preview, MUST support entering, changing and clearing a decorative number plate. Offer regional designs for Islamabad, all four provinces, Gilgit-Baltistan and Azad Jammu and Kashmir and a plain design. Offer distinct Punjab and Sindh series, preserve the driver’s entered groups and use relief lettering. Render the same number upright on both ends in 3D. On the Android Home reference, fit it to the front bumper with no separate inset. Keep the enlarged preview on garage editing stills. Show the selected brand logo on the front and rear when available and cleared for the build. Omit missing or unapproved marks. Never substitute a typeset nameplate on the body. Preserve the independent optional text badge. Keep the plate local to the car and driver. The public browser preview MUST keep plate data in memory only.
- **FR-003** Garage previews MUST support orbit, zoom, lighting changes, restoring a useful camera angle, saving and discarding. Offer an optional short, skippable welcome scene. Default Startup animation to on. Let each driver turn it off in Appearance without changing the spoken greeting or local reduced motion. When sharing Appearance, include the setting in review and restore. Skip or stop it immediately if eligibility is lost, reduced motion applies or a factory interruption begins. Never delay controls.
- **FR-004** On wide displays Home MUST show the primary model beside the speedometer, using a clearly marked temporary example until a car is selected. Keep animation restrained and prioritize guidance. Turn wheels about their individual hubs using elapsed time, radius and current speed. Stop speed-driven rolling for speeds up to 0.2 m/s, stale or missing readings, loss of focus and interruptions. During the eligible cold opening only, animate one separate wheel turn, a short trail of tire smoke and two front light pulses on the same clock as the instrument sweep. Resume the current phase when 3D becomes available. Keep the build’s available make emblem on the front grille in both views. End the opening on interaction, detected travel or interruption. Respect reduced motion and power limits, preserve actual telemetry and fall back to a labeled reference when 3D is unavailable. Offer free camera controls and detailed editing in the garage regardless of location permission or speed.
- **FR-005** Only fresh verified door and light data MAY drive live indicators. Preserve the distinction between observed, unavailable and decorative states on full 3D, simplified and still views.
- **FR-006** VELOX MUST keep personal models and emblems separate from the public catalog. Explain supported formats and limits before import, allow removal and recover safely from unsupported content. Android MUST allow a saved driver to choose a local, static transparent PNG for one saved vehicle. Require a visible preview and explicit save. Store only the fitted artwork locally, exclude it from sync and exports, and discard stale results. Preserve the vehicle and plate if the file cannot be read. Keep Guest outside this import flow.
- **FR-007** A rejected model or renderer failure MUST leave a usable cockpit. Prefer a simplified version of the same model that preserves its identifying details. Use a still only for actual rendering failure, severe pressure or explicit driver choice. Memory class alone cannot disable 3D.
- **FR-008** Bundle a searchable Pakistan catalog spanning Toyota, Honda, Suzuki and other common local and imported vehicles, with make, model, generation, model years, supported variants, body style and local aliases. Browsing, matching, previewing and saving MUST work from first launch without an account or network.
- **FR-009** Offer direct search and guided filtering. Provide a dedicated 2011 Pakistan Corolla XLi 1.3 VVT-i facelift preview. Keep the earlier 2011 body and unrelated trims distinct. Preserve an unspecified trim, distinguish overlapping generations and incompatible year or trim choices, and offer recovery from no results. Changing the selected identity requires explicit reselection. An unspecified trim may use a dedicated study only within its documented scope. It never implies a named variant.
- **FR-010** Verify rights for distributed data, geometry, images and manufacturer marks. Include cleared logos. Check every dedicated accuracy claim against real references, including visible trim differences. Document the exact scope and reviewer decision. Label development studies as work in progress. Keep further dedicated models on the backlog.
- **FR-011** Let a driver add, edit and remove multiple private vehicles, choose one primary vehicle for Home and switch without losing other appearances. Persist by profile and keep Guest separate. Only explicit appearance backup consent permits eligible settings to leave the panel.
- **FR-012** Keep catalog lists lightweight. Thumbnails, interactive models, lower-detail versions and stills MUST maintain the same scoped preview and label. A missing dedicated asset must route to the generic body style. Keep search, selection, optional variant, paint and saving available. A missing badge must never block the garage.

### Key Entities

- **Vehicle entry** — vehicle identity, body type, available options, content origin and distribution status.
- **Garage vehicle** — an independently saved selection with year, optional trim, appearance and owning profile. A primary selection determines which car Home shows.
- **Saved appearance** — the selected vehicle’s paint, finish, wheels and emblem.
- **Artwork match** — the generic body style or dedicated model, its image, detail levels, rights and preview status. Dedicated artwork also records vehicle scope, real references and accuracy review.
- **Observed state** — a specific vehicle signal, its availability and freshness, kept independent from cosmetic settings.

## Success Criteria

### Measurable Outcomes

- **SC-001** Every bundled model, image and emblem has recorded distribution permission. All released vehicle selections work offline.
- **SC-002** Across all six themes, each saved supported customization survives a restart and a round trip through guidance.
- **SC-003** Zero stale or unsupported test signals appear as current vehicle facts. Every rejected import preserves the last valid appearance and Home access.
- **SC-004** Every supported test panel including the 2 GB tier provides orbit, zoom and material previews under ordinary load. No hidden or unchanged vehicle requires continuous redraw.
- **SC-005** Every reference search works offline on first launch. The white 2016 Honda Civic X 1.8 Oriel and silver 2007 Suzuki Cultus retain their colors, years and supplied details through restart. Zero ambiguous or incompatible searches produce an automatically assigned trim or generation.
- **SC-006** In two profiles and Guest, switching primary vehicles, removing one, restarting and restoring a profile never reveal another driver’s garage or overwrite an unrelated car’s settings.
- **SC-007** Public release requires 100% generic fallback coverage across all seven body styles, including every catalog year, market and optional trim. Zero generic previews appear as verified cars. Every published dedicated match has an approved reference review for its scope. Missing dedicated artwork alone cannot block release.

## Assumptions

The [vehicle catalog](../../docs/design/vehicle-catalog.md) defines Pakistan coverage, reference cars and artwork review. The [public website](../017-public-website/spec.md) provides a separate browser preview. [Profile rules](../011-profiles-cloud-sync/spec.md) govern private settings and optional backup. Specific branded releases require documented rights. [Compatibility](../015-device-compatibility/spec.md) determines available observations. [Themes](../002-themes-personalization/spec.md) govern lighting and visual quality. [Safety](../014-safety-privacy/spec.md) governs editing and interruptions.
