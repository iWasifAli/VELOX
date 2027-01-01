# Vehicle art and rendering

Every [catalog](vehicle-catalog.md) selection gets an interactive preview. Original generic designs illustrate body style and paint. A dedicated model claiming to depict a real car must match its make, generation, market, year, facelift and visible trim across every theme, rendering tier and still image. A matching paint color or badge proves no such match. Separate personal uploads from the public collection.

## From real references to cockpit

1. **Identify the specific car.** Establish its market, production years, generation, facelift and visible variant differences. Collect dated photographs or manufacturer reference views from the front, side, rear and three-quarter angles. Include published dimensions and wheelbase where available. Avoid mixing markets or model years. Document the source and permitted use of each reference.
2. **Record provenance.** Keep the creator, source, license, distribution terms, allowed territories and evidence for each mesh, poster, badge, texture and lighting asset. Confirm trademark permissions separately. Reference photos require their own rights if redistributed.
3. **Model the exterior in Blender.** Work at real scale. Set the axle centers, wheelbase, track, front and rear overhang, wheel and tire sizes, stance and ground clearance. Trace the roofline, glass openings, pillars, door cuts and mirror positions. Match the grille, bumpers, lamp shapes and light signatures at both ends. Use a consistent front direction, wheel grounding and orbit pivot. Separate paint, trim, glass, wheels, badges and lights. Give opening panels accurate pivots.
4. **Prepare matching views.** Export a self-contained GLB and render the matching WebP from the same reviewed geometry. Preserve part identities, silhouette, wheels, glass and distinctive details when simplifying. Bake costly lighting where practical. Optimize via glTF Transform and use KTX2 textures on compatible paths. A reduced-detail model must still be recognizable without its badge.
5. **Review visual accuracy.** Compare front, side, rear and three-quarter renders with the documented references at comparable angles and scale. Check dimensions, proportions, body lines, windows, wheels, lamps, grille and trim before custom paint or parts. Compare all levels of detail and the poster. Capture discrepancies and require a dated reviewer decision tied to the exact asset version and vehicle scope. Recheck changes to geometry, image, mapping or allowed years.
6. **Verify delivery.** Run the Khronos glTF Validator and inspect the result in the target viewers. Reject broken geometry, missing references or unsupported required extensions. Check normals, transparency, color space, transforms and material changes. Record installed size, memory, first display and sustained frame timings on the minimum panel. Technical validation alone cannot establish a visual match.

## Generic previews and study boundaries

Prepare a distinct original sedan, hatchback, SUV, pickup, van, wagon and coupe. Export each with its own poster, paint material and recognizable silhouette. Check each for rights, geometry, material response, proportions, wheel contact, orbit and lower-detail integrity. Select by the catalog’s `body` field and keep a clear visible and accessible “Generic [body style] preview” label across images, 3D, Home and restored choices. Avoid manufacturer-specific details that imply a verified match.

Use dedicated assets only within their [documented scope](vehicle-catalog.md). During development, label each study as work in progress. For every unsupported selection, including a distinct trim, show its generic preview and preserve the selected identity and paint. Never borrow an adjacent year, another model or the previous selection. If rendering fails, keep the matching labeled poster and controls available. The seven generic styles provide launch coverage while further dedicated models remain on the backlog.

## Personal imports

Start with self-contained GLB models and transparent PNG badges as the proposed import formats. Show accepted formats, measured limits and a preview before applying. Reject broken, over-budget or externally linked content without disturbing the existing vehicle. Give an actionable reason. An imported model lacking named parts may offer view-only use. Show customization options only for available parts. Let drivers remove personal files.

## Cold-start calibration

The opening depicts a short visual effect on the model. It never controls physical headlights, reports lamp status or contributes to speed and distance. The light pulses, wheel revolution and tire smoke follow the dial’s single 1.68-second clock. A delayed renderer starts at the current phase. Cancellation restores the ordinary driving view with no smoke, extra light or accumulated rotation.

When replacing a mesh, check the four hub transforms and front lens positions in [HomePreview.kt](../../android/app/src/main/java/work/velox/launcher/garage/HomePreview.kt) and [Materials.kt](../../android/app/src/main/java/work/velox/launcher/garage/Materials.kt). Verify the front badge against the body at both ends of the camera movement. Keep the lens highlights on the front housings even when front and rear lights share a material. Check compact and full rendering separately.

For a new reference image, measure both rim ellipses, the grille center and both lamp centers in [Ignition.kt](../../android/app/src/main/java/work/velox/launcher/garage/Ignition.kt). Coordinates include transparent margins and use half the original 920 × 543 dimensions. A missing calibration leaves the image alone. Inspect the [replay](../media/guides.md#opening-the-cockpit) at normal speed and at one-third speed.

## Truth and interaction

- Only validated fresh door and light signals may change live indicators. A closed-looking decorative mesh cannot imply a verified closed door. Use explicit unavailable state when necessary.
- Offer orbit, zoom, camera reset and lighting controls in the garage, including on panels without GPS. Paint must leave glass, chrome and lamps unchanged. Review clear-coat highlights and studio reflections as the car rotates. Check for crushed blacks, clipped whites, shimmering flakes, floating wheels and missing contact shadows on light and dark paint.
- Render when content changes. Reuse the active scene and cached thumbnails. Avoid rendering an independent car in every list item. Stop hidden work, release unused resources and test re-entry after camera takeover.
- Missing lighting, a rejected import or graphics initialization failure must preserve a usable cockpit. Reduce reflections, shadows, resolution and motion before showing the matching still. Never lower legibility to maintain 3D.

See [feature 003](../../specs/003-vehicle-garage/spec.md) and the [performance protocol](../quality/performance.md).
