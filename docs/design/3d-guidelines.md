# Vehicle art and rendering

Every real vehicle in the [catalog](vehicle-catalog.md) must look like the actual selected model and year. Apply this requirement to every make, generation, market, facelift, visible trim, theme, rendering tier and still image. A generic body with a matching color, name or badge is never acceptable. Keep fictional vehicles clearly named and selectable only in their own right. Separate personal uploads from the public collection.

## From real references to cockpit

1. **Identify the specific car.** Establish its market, production years, generation, facelift and visible variant differences. Collect dated photographs or manufacturer reference views from the front, side, rear and three-quarter angles. Include published dimensions and wheelbase where available. Avoid mixing markets or model years. Document the source and permitted use of each reference.
2. **Record provenance.** Keep the creator, source, license, distribution terms, allowed territories and evidence for each mesh, poster, badge, texture and lighting asset. Confirm trademark permissions separately. Reference photos require their own rights if redistributed.
3. **Model the exterior in Blender.** Work at real scale. Set the axle centers, wheelbase, track, front and rear overhang, wheel and tire sizes, stance and ground clearance. Trace the roofline, glass openings, pillars, door cuts and mirror positions. Match the grille, bumpers, lamp shapes and light signatures at both ends. Use a consistent front direction, wheel grounding and orbit pivot. Separate paint, trim, glass, wheels, badges and lights. Give opening panels accurate pivots.
4. **Prepare matching views.** Export a self-contained GLB and render the matching WebP from the same reviewed geometry. Preserve part identities, silhouette, wheels, glass and distinctive details when simplifying. Bake costly lighting where practical. Optimize via glTF Transform and use KTX2 textures on compatible paths. A reduced-detail model must still be recognizable without its badge.
5. **Review visual accuracy.** Compare front, side, rear and three-quarter renders with the documented references at comparable angles and scale. Check dimensions, proportions, body lines, windows, wheels, lamps, grille and trim before custom paint or parts. Compare all levels of detail and the poster. Capture discrepancies and require a dated reviewer decision tied to the exact asset version and vehicle scope. Recheck changes to geometry, image, mapping or allowed years.
6. **Verify delivery.** Run the Khronos glTF Validator and inspect the result in the target viewers. Reject broken geometry, missing references or unsupported required extensions. Check normals, transparency, color space, transforms and material changes. Record installed size, memory, first display and sustained frame timings on the minimum panel. Technical validation alone cannot establish a visual match.

## When art is missing

During development, label a car-specific study as work in progress. For a vehicle with no such artwork, show **Model in preparation**. Keep search, selection, optional variant and paint available. Omit the vehicle from the dashboard until a valid match exists. Never borrow a nearby year, an unrelated car, a generic silhouette or the last loaded asset. Public release requires matching images and approved 3D coverage for every catalog generation and visible variant.

## Personal imports

Start with self-contained GLB models and transparent PNG badges as the proposed import formats. Show accepted formats, measured limits and a preview before applying. Reject broken, over-budget or externally linked content without disturbing the existing vehicle. Give an actionable reason. An imported model lacking named parts may offer view-only use. Show customization options only for available parts. Let drivers remove personal files.

## Truth and interaction

- Only validated fresh door and light signals may change live indicators. A closed-looking decorative mesh cannot imply a verified closed door. Use explicit unavailable state when necessary.
- Restrict orbit, zoom, camera reset and lighting exploration to parked use. Keep scale, wheel grounding and material response coherent. Paint choice must not tint glass, chrome or lamps.
- Render when content changes. Reuse the active scene and cached thumbnails. Avoid rendering an independent car in every list item. Stop hidden work, release unused resources and test re-entry after camera takeover.
- Missing lighting, a rejected import or graphics initialization failure must preserve a usable cockpit. Reduce reflections, shadows, resolution and motion before showing the matching still. Never lower legibility to maintain 3D.

See [feature 003](../../specs/003-vehicle-garage/spec.md) and the [performance protocol](../quality/performance.md).
