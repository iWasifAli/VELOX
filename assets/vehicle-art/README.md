# Vehicle selector art

The Android garage and website share ten original GLB models and matching WebP posters. The local Civic X, 2007 Cultus and [2011 Corolla XLi facelift](corolla-2011.md) are exterior studies awaiting [visual and rights review](../../docs/design/3d-guidelines.md). Keep all three within the [registered scopes](../vehicles/artwork.json). Use the catalog's generic body style for other vehicles, including unsupported trims. Keep the selected identity and paint, and label the preview visibly and accessibly. No additional dedicated models are scheduled.

## Rebuild

From the repository root, run Blender 4.3 with Cycles, the bundled Studio world and WebP support. Use a fresh process since the script resets the scene between cars.

```sh
VELOX_OUTPUT=build/vehicle-previews blender -b -noaudio -t 2 --python-exit-code 1 \
  -P assets/vehicle-art/generate.py -- civic-x cultus-2007 corolla-2011
```

The three studies are the default. To rebuild a generic preview, pass one or more of `sedan hatchback suv van wagon pickup coupe` after `--`. Omitting `VELOX_OUTPUT` overwrites the selected assets in `web/site/public/models/`. Set `VELOX_MESH_ONLY=1` to skip poster rendering. The posters use a transparent 920 × 543 frame, 14 samples and two render threads. Adjust `VELOX_WIDTH`, `VELOX_SAMPLES`, `VELOX_THREADS`, `VELOX_ANGLE` and `VELOX_ELEVATION` for review views. Denoising and encoding vary by Blender distribution.

Each self-contained glTF 2.0 model faces **−X** with **+Y** up. Recolor only the `Paint` material in linear space. Check glass, tyres, trim and lights under viewer lighting and compare the matching poster with the default paint. A poster with fixed paint cannot demonstrate a paint change.

## Reference notes

- [Civic FC, local front quarter](https://github.com/iAhsanJaved/Pakistani-License-Number-Plates-Data-Set/blob/c55d61563d3ef4be0fb5e8d3499270720876fd03/Cars/DSC_0486.jpg) informed the pre-facelift lights and grille. The 1.8 Oriel study uses a 2.70 m wheelbase, 215/55 R16 tyre proportions, machined spokes, roof glass and hooked rear lights. [Additional Civic angles](https://github.com/ranlt/civic_honda/tree/167a4048e547bb15202f2a7f48048c41b3f55230/tpl/app/assets/images/s-color/white) informed the silhouette and rear glass only. The trim and market differ.
- The five-door Cultus study uses a 2.365 m wheelbase, black rub strips, rectangular lamps, rear wiper and two-tone rear lights. See [Pakistani street photographs](https://github.com/iAhsanJaved/Pakistani-License-Number-Plates-Data-Set/tree/c55d61563d3ef4be0fb5e8d3499270720876fd03/Cars), especially DSC_0865, DSC_0872, DSC_0874, DSC_0877 and the bumper and grille differences in DSC_0888 and DSC_0907. Exact year and trim require further confirmation.

The photos were used for visual comparison only. The project distributes no reference photos, manufacturer CAD, imported car geometry or embedded manufacturer marks in these models.

## Review

Run `python3 tools/check_art.py --list`, the Khronos glTF Validator and the [catalog checks](../vehicles/README.md). Review each file in both viewers. A reviewer records the approved model, poster and scope SHA-256 values alongside the date, decision, source and rights evidence in `assets/vehicles/reviews/<asset>.md`. Run the listing with the proposed verified mapping to obtain its scope digest. The release gate rejects studies and stale evidence. Technical checks alone cannot approve a visual match.
