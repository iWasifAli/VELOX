# Pakistan vehicle catalogue

[pakistan.json](pakistan.json) is an offline selection list for the [VELOX garage](../../specs/003-vehicle-garage/spec.md). Bundle the UTF-8 file with the application. Searching for a vehicle requires no account, data connection or third-party lookup.

This first editorial edition covers 35 makes, 213 distinct make and model pairs and 402 entries across generations, facelifts and markets. The 112 local entries and 290 import entries offer 1,341 trim choices, counting a trim again when it appears on a different entry. Coverage runs through 2025. A name in this list does not establish vehicle compatibility or permission to distribute its artwork.

## Selecting a car

- For a **2016 Honda Civic X 1.8 Oriel**, choose Honda → Civic → X (FC) → 1.8 Oriel i-VTEC CVT. Some 2016 cars belong to the previous generation. A search for Civic and 2016 alone should return both.
- For a **2007 Suzuki Cultus**, offer both the carburetor and EFI series. Both appear in that year's listings. Allow the driver to leave the trim unspecified. Never infer VXR, VXRi or any other trim from the year alone.
- A **Suzuki Alto 2020** could be the locally assembled HA36 or a Japanese import. Show the market and series before asking for the trim. Ask for the vehicle's model year when known. Import and first-registration dates can differ substantially.
- Match names, generation, aliases and trim words without regard to letter case or hyphens. Local nicknames such as Reborn and Eagle Eye, chassis identifiers and selected Urdu aliases are search aids. Let the driver browse or enter a missing model. A search match must never authorize commands to the physical car.

## Record format

The top level is an array. Each object describes one selectable series.

| Field | Meaning |
|---|---|
| `make`, `model` | Display names. A named derivative such as Corolla Cross is a separate model. |
| `generation` | A series, chassis code, facelift or local-market change that helps identify the car. |
| `from`, `to` | Inclusive numeric model-year bounds for searching. An end year of 2025 may simply be the catalogue cutoff. |
| `variants` | Selected trim, engine and transmission names associated with the series. Availability can change within the date range. |
| `aliases` | Alternative spellings, local names, badges and codes. An alias may match multiple vehicles. |
| `body` | Approximate visual class from `sedan`, `hatchback`, `suv`, `pickup`, `van`, `wagon` or `coupe`. MPVs use the closest available class. |
| `market` | `local` for locally assembled series and `import` for imported examples, including complete vehicles sold by official distributors. Some models have both. Check the actual car's documentation for its origin. |

The list is ordered for browsing. An array position is unsafe as a saved identity. Preserve the selected make, model, market, generation, model year and optional trim when catalogue order changes.

## Evidence and limits

This is a manually written starting list. We checked the prevalence of model names, example trim spellings and reported model years against aggregate observations from two public collections of Pakistani used-car advertisements.

- [Pakistani used-car market analysis, cleaned listings](https://github.com/Mubashir-Rashid-Awan/EDA_of_Pakistani_Used_Car_Market/blob/b415f1b388c506961ff8b3d0ac944fb3b20ccb51/Cleaned_pak_wheel_dataset.csv)
- [PakWheels car price analysis, updated listings](https://github.com/MSA500/pakwheels-car-price-prediction/blob/e222d8cf636ac76b2e59451302df5601eda0927b/updated_pakwheels.csv)

The collections can overlap. They contain inconsistent year labels, unofficial trim names and seller errors. Neither determines production dates, official specifications or national market share. No listings, prices, personal information, photos or source files are redistributed here. Generation breaks, local aliases, market assignments and year ranges are editorial estimates. Exact trim availability by year has not been verified against manufacturer records.

For release review, compare uncertain ranges and recent model changes with dated manufacturer brochures, distributor price lists and Japanese chassis catalogues. Record the exact source and market for corrections. Split a record at a known change in the body or trim range. Keep a shared transition year when both versions are plausible. Check for duplicates, exercise both example vehicles above, and verify that an unknown trim stays unset.

## Artwork

This file contains factual labels only. Logos, photographs and 3D models require separate provenance and redistribution rights for the intended market. Require a real visual match by generation, year, market and visible trim. Never substitute a generic body, nearby model or different vehicle. Keep personal imports private.

The browser offers work-in-progress studies for the local 2016–2018 Civic X and 2007 Cultus only. For other selections, show **Model in preparation** and retain variant and paint choices. Public release requires an approved 3D model and matching image for every catalog generation and visible year or trim change. See the [vehicle art requirements](../../docs/design/vehicle-catalog.md).

## Checking artwork coverage

The [artwork register](artwork.json) maps a make, model, generation, market and inclusive year range to a model and poster. A study is a work in progress. Before marking an asset verified, record the [visual checks and permissions](../../docs/design/3d-guidelines.md) for its exact scope in `assets/vehicles/reviews/<asset>.md`. Include each trim's visible differences or the evidence for a shared exterior.

Run `python3 tools/check_art.py` from the repository root to inspect the mappings. Add `--list` to identify missing reviews by series and year. The `--release` check must pass before publication. It checks coverage and the presence of review records. A reviewer must still compare the actual geometry, trim, images and references.
