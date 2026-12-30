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

The catalogue supplies factual labels and a `body` value for each entry. Provide a clearly labeled generic 3D preview and matching poster for every body style. Cover sedan, hatchback, SUV, pickup, van, wagon and coupe. These original designs illustrate silhouette and paint. Never present one as the selected real model. Keep personal imports private. Record redistribution rights separately for every model, image and mark.

The [artwork register](artwork.json) maps dedicated assets by make, model, generation, market, inclusive model years and `variants`. An empty string applies only to an unspecified trim. It is never a wildcard. Three original studies remain **unapproved**.

- Local Toyota Corolla X (E140) facelift, 2011, `XLi 1.3 VVT-i` only. The pre-facelift, unspecified and GLi selections use a generic sedan.
- Local Honda Civic X (FC), 2016–2018, `1.8 Oriel i-VTEC CVT` or unspecified trim.
- Local Suzuki Cultus, 2007, unspecified trim only. The overlapping carburetor and EFI entries share this preview.

Use a generic preview for every other selection, including other trims, and retain the selected year, variant and paint. A later dedicated asset must match any visible trim differences before it can claim that variant. See the [vehicle art requirements](../../docs/design/vehicle-catalog.md).

## Checking artwork coverage

Run `python3 tools/check_art.py` from the repository root to inspect the mappings. Check complete generic coverage before release. Track additional dedicated models separately as future work. Before marking an asset verified, record the [visual checks and permissions](../../docs/design/3d-guidelines.md) in `assets/vehicles/reviews/<asset>.md`. Identify the exact model years, market and visible trim differences or document the evidence for a shared exterior. A reviewer must compare the actual geometry, trim, images and references.

## Decorative plate art

Android and the website share the [design table](plate-styles.json), [blank templates](plates/), [letter paths](plate-type.json) and [mounts](plates.json). These are original, illustrative designs for a vehicle preview. Registration scenes use sample data. Never encode a driver’s plate in a file name, URL or distributed texture. The illustrations omit government seals, verification codes and security markings.

| Selection | Reference and interpretation |
|---|---|
| Islamabad | The [ICT samples](https://github.com/Ahadhassan-2003/PakALPR-YOLOv11/tree/4bad774fac05090456b28eabc00dde4b3ac9ef10/predicted_images_easyocr) show a blue landscape and mosque on the left with ICT-ISLAMABAD beneath the number. |
| Punjab and Punjab · White | [Photographs](https://github.com/iAhsanJaved/Pakistani-License-Number-Plates-Data-Set/tree/c55d61563d3ef4be0fb5e8d3499270720876fd03/Plates) and [multiple layouts](https://github.com/mhdatheek136/P-LPCD/tree/0f1bd37750fd7db785360e191873a1344647be55/dataset_info) inform the older green panel with a plant motif and the newer white plate with the name above the digits. The preview uses one line and never invents a registration year. |
| Sindh and Sindh · Yellow | A [recent illustration](https://github.com/AbdulRehman-98/ajrak-number-plates/blob/53a6a46c6ec04b1d20fcbff3529d19f8ac7f3459/car-number-plate.png) informed the top Ajrak band. An [older plate photo](https://github.com/zubair-source/Sindh_Number_Plate/tree/e57788086e4bc1b0e57d6721aa56fa47d092e1fc) informed the yellow alternative. Verify current dimensions against physical examples. |
| Khyber Pakhtunkhwa, Balochistan, Gilgit-Baltistan and Azad Jammu and Kashmir | Illustrative regional colours, landscape and labels pending checks against specific series. |
| Plain | A neutral metal surround without a jurisdiction. |

The frames, relief, glyphs and decorations were drawn for VELOX. The external references remain with their respective owners. To regenerate the blanks, run `node assets/vehicle-art/plates.mjs` from the project root with Inkscape and DejaVu Sans installed. Check the resulting 768 × 255 PNGs against the [sample sheet](../../docs/media/plate-styles.png) and retest both clients. Changing a design must preserve registration length, separators, contrast and screw clearance.

## Chrome emblems

The [front and rear mounts](badges.json) use model metres, with an outward normal following each body’s tilt. Each of the 35 makes has a transparent 384 × 256 identification study. The shape, open areas and proportions are preserved on both clients. Some brands use a stylized wordmark as their logo. No generic typeset plaque is placed on a car. Changing the optional text overlay has no effect on the grille.

- [Simple Icons 16.42.0](../../third-party/simple-icons/sources.json) provides the 17 recorded silhouettes including Honda, Suzuki and Toyota. The [collection license](../../third-party/simple-icons/LICENSE.md) and [disclaimer](../../third-party/simple-icons/DISCLAIMER.md) do not establish individual trademark rights.
- [Local vector profiles](../vehicle-art/emblem-profiles.json) cover the remaining 18 makes. They are stylized studies drawn for identification, using [reference material](../../third-party/README.md) and Pakistan-market car listings for [Prince](https://raw.githubusercontent.com/MuhammadAhmed120/practice-project3/master/Images/prince-2018.png) and [United](https://raw.githubusercontent.com/aizazahmed001/Pakwheels-Website-Clone/main/PAKWHEELS%20CLONE/united.png). Those photographs and third-party bitmap files are excluded from the pack. Some symbols, such as the Isuzu pillars and JAC star, represent earlier eras. The pack is keyed by make. It does not claim a factory-correct badge for each model year.
- Generated relief uses a metallic gradient with a fine dark edge. To regenerate, install `sharp@0.35.5` and `simple-icons@16.42.0` in an isolated tools directory, set `NODE_PATH` to its `node_modules` and run `node assets/vehicle-art/emblems.cjs "$NODE_PATH/simple-icons"` from the project root. Check the result on dark and white paint and at small display sizes.
- These are development studies. Before enabling a public mark, record the allowed use, approval evidence, territory and expiry. Public Android binaries and Pages exclude the study pack. Web production omits all marks by default. Check the [distribution policy](../../docs/design/vehicle-catalog.md) separately from shape accuracy.
