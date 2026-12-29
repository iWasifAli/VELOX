# Vehicle art and rendering

An offline original catalog gives every driver a usable starting point. Include every make-specific asset cleared for the release and territory. Distinguish original designs from licensed replicas in the picker. A personal upload stays separate from the public catalog.

## From model to cockpit

1. **Establish provenance.** Record creator, source, license, distribution terms, allowed territories and evidence for the mesh, badges, textures and lighting. Confirm trademark permissions separately. Ship originals where rights are unavailable.
2. **Author in Blender.** Use consistent real-world scale, ground contact, front direction, wheel centers and orbit pivot. Separate paint, trim, glass, wheels, badges and lights. Give opening panels correct pivots when the asset actually supports them.
3. **Prepare variants.** Export self-contained GLB files. Preserve part identities through mesh simplification. Prepare full, simplified and still presentations with matching framing. Bake costly lighting detail where practical. Optimize via glTF Transform and use KTX2 textures on compatible paths.
4. **Validate.** Run the Khronos glTF Validator. Investigate warnings and reject broken geometry, missing references or unsupported required extensions. Check normals, transparency, color space, part transforms and material changes in the target viewer.
5. **Measure.** Record download and installed sizes, peak memory, first display time and sustained frame timing on target devices. Set per-tier limits from evidence. A model that exceeds the budget must simplify or fall back independently of Home.

## Personal imports

Start with self-contained GLB models and transparent PNG badges as the proposed import formats. Show accepted formats, measured limits and a preview before applying. Reject broken, over-budget or externally linked content without disturbing the existing vehicle. Give an actionable reason. An imported model lacking named parts may offer view-only use. Show customization options only for available parts. Let drivers remove personal files.

## Truth and interaction

- Only validated fresh door and light signals may change live indicators. A closed-looking decorative mesh cannot imply a verified closed door. Use explicit unavailable state when necessary.
- Restrict orbit, zoom, camera reset and lighting exploration to parked use. Keep scale, wheel grounding and material response coherent. Paint choice must not tint glass, chrome or lamps.
- Render when content changes. Reuse the active scene and cached thumbnails. Avoid rendering an independent car in every list item. Stop hidden work, release unused resources and test re-entry after camera takeover.
- Missing lighting, a rejected import or graphics initialization failure must preserve a usable cockpit. Reduce reflections, shadows, resolution and motion before showing the matching still. Never lower legibility to maintain 3D.

See [feature 003](../../specs/003-vehicle-garage/spec.md) and the [performance protocol](../quality/performance.md).
