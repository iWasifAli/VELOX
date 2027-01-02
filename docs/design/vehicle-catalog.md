# Pakistan vehicle catalog and personal garage

**Decision D28** · [Android garage](../../specs/003-vehicle-garage/spec.md) · [Public garage](../../specs/017-public-website/spec.md) · [Acceptance journeys J05 and J12](../product/user-journeys.md)

A driver should find a familiar Pakistani car by the name they use every day, select its model year and preview its paint and body style on Home. The vehicle record, model fidelity and permission to display a badge are independent decisions.

## Two reference vehicles

| Driver’s car | Search and selection | Expected result |
|---|---|---|
| White 2016 Honda Civic X 1.8 Oriel | Search `Civic X 2016 1.8 Oriel` or choose Honda → Civic → X (FC) → 2016 → 1.8 Oriel | Offer the tenth-generation 1.8 Oriel entry in white. The catalog expands this to “1.8 Oriel i-VTEC CVT”. A 2016-only search must also allow the outgoing generation. |
| Silver 2007 Suzuki Cultus | Search `Cultus 2007` or `کلٹس 2007`, choose the first-generation hatchback and silver | Offer 2007 without requiring a trim. Both carburetor and EFI entries cover that year. Keep fuel system and variant unspecified unless the owner supplies them. No automatic VX, VXR, VXL or VXRi assignment. |

Use both as quick picks. Choosing one fills a preview that the visitor can change or discard. Never add these examples to a new driver's saved vehicles without their action.

## Coverage and search

The bundled seed in `assets/vehicles/pakistan.json` covers locally sold cars and imports seen in Pakistan. Prioritize common Toyota, Honda and Suzuki families, then expand across other makes, body types, older models, facelifts, new releases and imported variants. Track missing coverage explicitly. A long list of variants alone says little about the number of distinct models or accurate 3D assets.

- **Browse** by make, model, generation or facelift, model year and optional variant. Include body type and local or import context. Display year ranges inclusively. A registration date cannot establish an import's model year.
- **Search** on the device. Match names, trim tokens, engine sizes, generation codes, local nicknames and available Urdu aliases. Normalize case, spacing and punctuation while preserving meaningful distinctions such as 1.5 versus 1.8 and X versus XI.
- **Disambiguate** overlapping years, import names and shared aliases. Rank precise matches first. Keep unspecified details visible as such. Show other possibilities when a year or trim is incompatible and let the driver clear individual filters.
- **Recover** from a missing entry by clearing filters, keeping an incomplete selection or importing a personal model. Preserve the chosen identity when a generic body preview appears. Never assign another car to a real selection.

Bundle the searchable index, all seven generic previews, matching images, approved models and cleared badges with the Android release so first use works offline. The public website delivers its catalog with the garage page and loads 3D on demand. It does not require a vehicle lookup service.

## Choosing a preview

Resolve the selected make, model, generation, market, year, facelift and optional trim against the [artwork register](../../assets/vehicles/artwork.json). Match the registered variant exactly. An empty variant covers **unspecified trim only**. It cannot authorize a named variant. Reuse a dedicated model across years or trims only with evidence of a shared exterior. A 2016 Civic IX must never inherit Civic X artwork.

| Vehicle selection | Prerelease preview |
|---|---|
| Local Honda Civic X (FC), 2016–2018, 1.8 Oriel i-VTEC CVT or unspecified trim | Civic X study, labeled work in progress. The quick pick is the white 2016 Oriel. |
| Local Suzuki Cultus, 2007, unspecified trim only | First-generation study, labeled work in progress. The silver quick pick leaves the fuel system open. Both overlapping series must support this shared preview. |
| Local Toyota Corolla X (E140) facelift, 2011, XLi 1.3 VVT-i only | [Pakistan facelift study](../../assets/vehicle-art/corolla-2011.md) in white. Exclude the overlapping pre-facelift. |
| All other selections, including unsupported trims | A clearly labeled generic 3D preview and corresponding poster for the selected body style. Preserve the real identity, year, optional variant and paint. |

All three studies await review. They cannot establish approved accuracy. Clear the previous viewer and poster as soon as the selection changes. Discard late results, including after restoring a saved selection.

### Seven body styles

Use the catalog’s `body` field to choose one original generic model for each of `sedan`, `hatchback`, `suv`, `pickup`, `van`, `wagon` and `coupe`. A visitor selecting a trim outside the 2007 Cultus study sees “Generic hatchback preview”. A 2016 Civic X Turbo gets “Generic sedan preview”. Keep the actual vehicle name and the preview label distinct, including in accessible descriptions. Explain that the preview illustrates shape and paint. A generic model must never imply verified factory equipment, branding or physical compatibility.

### Art, badges and publication

Prepare a self-contained **GLB** and matching compact **WebP** for each preview. Preserve the same shape across rendering tiers. If a poster has fixed paint, label that limitation and keep the selected swatch visible. Follow the [art pipeline](3d-guidelines.md) for real references, measured proportions, material slots, part names, lower detail and review.

Record independent permission for manufacturer logos. Allow removal and omit the emblem when permission is unavailable. Keep personal badges private. A badge cannot establish that the underlying shape matches a model or grant access to vehicle data.

Launch requires **100% generic fallback coverage** across all seven body styles, including selections that also have dedicated art. Verify assets, distribution rights, labels, paint and rendering. For every published claim of a real match, require a separate model and image review against actual references for that year, market and visible trim. Omit unapproved detailed artwork from the verified catalog and use its generic preview. Track further dedicated models and approval gaps as a separate backlog that can continue after launch.

## Decorative plates

[Regional styles](../../assets/vehicles/plate-styles.json) and [front and rear mounts](../../assets/vehicles/plates.json) are shared by both clients. Mounts use the original glTF metre coordinates with +Y up and −X forward. Use the same readable number on both sides. Keep personal text out of the asset, URLs, logs, telemetry, backup and public catalog. A plate is decorative and cannot establish registration or ownership. Android stores it with the individual local car. A website preview forgets it when changing vehicles or leaving the garage.

For Android Home, [Ignition.kt](../../android/app/src/main/java/work/velox/launcher/garage/Ignition.kt) locates the front plate in half-resolution coordinates on each 920 × 543 reference image. Measure the bracket’s upper left corner, width, height and vertical drop from left to right. Check the grille, lamps and bumper with and without a sample plate. Verify replacement and removal during the [startup sequence](../media/civic-plate.mp4). Keep the enlarged inset in the editor only.

Use the shared plate artwork and provenance in `assets/vehicles/README.md`. Preserve existing design IDs in saved profiles. The selected brand symbol sits on [individual front and rear mounts](../../assets/vehicles/badges.json) aligned with each body’s centreline and panel angle. Changes to the selected make must also update the emblem when two cars use the same generic body.

## Save and restore

**Android panel.** Save multiple cars per profile, edit each independently and designate one primary car for Home. Store a stable reference, selected year, optional generation details and variant, paint, finish, wheels and badge. Avoid row positions as identifiers. If a catalog revision replaces an asset, preserve the choice and paint, invalidate obsolete art and require the replacement to pass the same identity and accuracy checks. Use the labeled generic body while a dedicated match is unavailable. Keep an empty garage usable. Guest starts neutral. [Appearance backup](../../specs/011-profiles-cloud-sync/spec.md) requires explicit consent and covers eligible references and preferences only. Personal asset files stay local.

**Public website.** At `/garage`, browse and paint without signing in. Offer a browser-local save, restore and clear action. Explain that people sharing this browser may see the preview and that clearing site data removes it. No profile upload, panel changes or automatic pairing. If storage fails, preserve the current draft and report the limitation. Load the selected dedicated or generic 3D asset only on request. Discard late results after a selection change and release graphics resources on exit.

## Review before release

1. **Check vehicle facts.** Keep a record of source, provider, market, checked date and supported fields for each family. Prefer Pakistani manufacturer brochures and local distributor specifications. Cross-check discontinued models and imports with independent historical references. Flag disputed years and variants for review. An initial hand-curated catalog is incomplete evidence for a public claim of verified coverage.
2. **Check permissions.** Record terms for offline bundling, public website use, derivatives, redistribution, territory, attribution and expiry separately for provider data, geometry, images, textures and marks. A public listing, API subscription or available download alone does not grant redistribution. Exclude uncleared artwork. Use the cleared generic preview while a dedicated asset awaits review.
3. **Check consistency.** Reject invalid year ranges, duplicate identities, missing references and visual mismatches. Check every selection against the artwork register, including all scope boundaries and ambiguous years. Review overlaps, search aliases and renamed entries. Run both reference searches offline and verify a save survives an update. Check unavailable assets, revoked rights, Guest isolation and failed browser storage.
4. **Check the minimum panel.** Use thumbnails for lists and one interactive vehicle at a time. On a supported 2 GB panel, keep live orbit, paint and zoom under normal load. Adapt scene detail, shadows, resolution and frame rate before considering a still. Reserve stills in the active Android view for explicit preference, severe pressure or rendering failure. Verify recovery, input latency and factory takeover under the [performance protocol](../quality/performance.md).
