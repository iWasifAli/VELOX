# Pakistan vehicle catalog and personal garage

**Decision D28** · [Android garage](../../specs/003-vehicle-garage/spec.md) · [Public garage](../../specs/017-public-website/spec.md) · [Acceptance journeys J05 and J12](../product/user-journeys.md)

A driver should find a familiar Pakistani car by the name they use every day, select its model year and recognize that exact car on Home. The vehicle record, model fidelity and permission to display a badge are independent decisions.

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
- **Recover** from a missing entry by clearing filters, keeping an incomplete selection or importing a personal model. A fictional design is available only as an independent choice. Never assign another car to a real selection.

Bundle the searchable index, matching images, approved models and cleared badges with the Android release so first use works offline. The public website delivers its catalog with the garage page and loads 3D on demand. It does not require a vehicle lookup service.

## Each car must look like the selected car

Resolve the vehicle by make, model, generation, market, year, facelift and any selected trim that changes its appearance. Confirm which body and details that combination uses. A similarity in name or body class cannot justify reusing a model. Reuse geometry across years or trims only when documented references verify the same visible features. Never select an asset solely because the car is a sedan, hatchback, SUV or other body type.

A 2016 Civic IX must never use the Civic X model. A later facelift cannot inherit the earlier nose or tail. For an unknown trim, depict only the exterior common to the possible variants. If a visible distinction remains unresolved, retain the choice and ask for clarification while parked. No default fuel system, variant-specific equipment or unrelated model may fill that gap.

### Prerelease browser previews

| Vehicle selection | Expected display |
|---|---|
| Local Honda Civic X (FC), 2016–2018 | A dedicated Civic X study marked as work in progress. The quick pick is the white 2016 1.8 Oriel. |
| Local Suzuki Cultus, 2007 | A dedicated first-generation study marked as work in progress. The silver quick pick leaves the trim and fuel system open. |
| Any other selection, including nearby years or another generation | Show **Model in preparation**, with no substitute image, silhouette or 3D model. Keep search, year, optional variant, paint selection and local save available. |

These two studies still require accuracy review. A study never counts toward approved coverage. Clear a previous image and viewer as soon as the selection changes. Suppress a late image or model for any previous selection, including one restored from browser storage.

### Art, badges and publication

For every generation, prepare a self-contained **GLB** and a matching compact **WebP** for lists and lightweight previews. Include every visible change by market, model year, facelift and trim. Prepare the same car for all rendering tiers. Follow the [art pipeline](3d-guidelines.md) for real references, measured proportions, material slots, part names, reduced detail and review. When a static poster shows fixed paint, keep the selected paint visible as a separate swatch and label the limitation.

Record independent permission for manufacturer logos. Allow removal and use plain text or omit the emblem when permission is unavailable. Keep personal badges private. A badge cannot establish that the underlying shape matches a model or grant access to vehicle data.

Public acceptance requires **100% reviewed coverage**. Count every generation and visually distinct year, market and variant in the catalog. Require both a matching image and model, accurate reduced-detail views, documented rights and an accuracy sign-off for each. A missing mapping, unapproved study, expired permission or substitute body blocks publication. Report uncovered selections by name so the team can complete them.

## Save and restore

**Android panel.** While parked, save multiple cars per profile, edit each independently and designate one primary car for Home. Store a stable reference, selected year, optional generation details and variant, paint, finish, wheels and badge. Avoid row positions as identifiers. If a catalog revision replaces an asset, preserve the choice and paint, invalidate obsolete art and require the replacement to pass the same identity and accuracy checks. Keep Home usable without artwork while the match is unavailable. Keep an empty garage usable. Guest starts neutral. [Appearance backup](../../specs/011-profiles-cloud-sync/spec.md) requires explicit consent and covers eligible references and preferences only. Personal asset files stay local.

**Public website.** At `/garage`, browse and paint without signing in. Offer a browser-local save, restore and clear action. Explain that people sharing this browser may see the preview and that clearing site data removes it. No profile upload, panel changes or automatic pairing. If storage fails, preserve the current draft and report the limitation. Offer 3D only for the selected car's available model. Load it on request. Discard late results after a selection change and release graphics resources on exit.

## Review before release

1. **Check vehicle facts.** Keep a record of source, provider, market, checked date and supported fields for each family. Prefer Pakistani manufacturer brochures and local distributor specifications. Cross-check discontinued models and imports with independent historical references. Flag disputed years and variants for review. An initial hand-curated catalog is incomplete evidence for a public claim of verified coverage.
2. **Check permissions.** Record terms for offline bundling, public website use, derivatives, redistribution, territory, attribution and expiry separately for provider data, geometry, images, textures and marks. A public listing, API subscription or available download alone does not grant redistribution. Exclude uncleared artwork and keep the affected vehicle in the coverage report until cleared artwork exists.
3. **Check consistency.** Reject invalid year ranges, duplicate identities, missing references and visual mismatches. Check every selection against the artwork register, including all scope boundaries and ambiguous years. Review overlaps, search aliases and renamed entries. Run both reference searches offline and verify a save survives an update. Check unavailable assets, revoked rights, Guest isolation and failed browser storage.
4. **Check the minimum panel.** Use thumbnails for lists and one interactive vehicle at a time. On a supported 2 GB panel, keep live orbit, paint and zoom under normal load. Adapt scene detail, shadows, resolution and frame rate before considering a still. Reserve stills in the active Android view for explicit preference, severe pressure or rendering failure. Verify recovery, input latency and factory takeover under the [performance protocol](../quality/performance.md).
