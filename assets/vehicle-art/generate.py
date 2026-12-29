"""Blender 4.3. Build original VELOX vehicle meshes and transparent studio posters."""

import bpy, bmesh
from math import pi, sin, cos, radians
from mathutils import Vector
from pathlib import Path
import os, sys

ROOT = Path(__file__).resolve().parents[2]
OUT = Path(os.getenv("VELOX_OUTPUT", ROOT / "web/site/public/models"))
OUT.mkdir(parents=True, exist_ok=True)

sys.path.insert(0, str(Path(__file__).resolve().parent))


def surface(name, color, metal=0.0, rough=0.36, glow=0):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    node = m.node_tree.nodes.get("Principled BSDF")
    c = tuple(
        i / 12.92 if i <= 0.04045 else ((i + 0.055) / 1.055) ** 2.4
        for i in (b / 255 for b in bytes.fromhex(color))
    ) + (1,)
    m.diffuse_color = c
    for socket, value in [
        ("Base Color", c),
        ("Metallic", metal),
        ("Roughness", rough),
        ("Emission Color", c),
        ("Emission Strength", glow),
    ]:
        node.inputs[socket].default_value = value
    mats.append(m)
    return len(mats) - 1


def grid(rows, material, smooth=True):
    rows = list(rows)
    start = len(verts)
    n = len(rows[0])
    for i, row in enumerate(rows):
        verts.extend(row)
        if i:
            for j in range(n - 1):
                k = start + i * n + j
                faces.append((k - n, k - n + 1, k + 1, k))
                styles.append((material, smooth))


def tube(points, radius, material, edge_count=5):
    pts = list(map(Vector, points))
    rows = []
    v = Vector((0, 0, 1))
    for i, pt in enumerate(pts):
        axis = (pts[min(i + 1, len(pts) - 1)] - pts[max(0, i - 1)]).normalized()
        if abs(v.dot(axis)) > 0.98:
            v = axis.orthogonal()
        u = axis.cross(v).normalized()
        v = u.cross(axis).normalized()
        rows.append([pt + radius * (cos(a) * u + sin(a) * v) for a in circle(edge_count)])
    grid(rows, material)


def ring(cx, cy, cz, rx, ry, rz, m, n=10):
    grid(
        [
            [(cx + rx * cos(a) * sin(b), cy + ry * sin(a) * sin(b), cz + rz * cos(b)) for a in circle(n)]
            for b in steps(0.001, pi - 0.001, 5)
        ],
        m,
    )


def steps(lo, hi, n):
    return [lo + (hi - lo) * i / n for i in range(n + 1)]


def circle(n=32):
    return steps(0, 2 * pi, n)


def build(name):
    if name == "corolla-2011":
        from corolla import build_corolla

        H, length = build_corolla(surface, grid, tube, ring, mats)
    elif name in ("civic-x", "cultus-2007"):
        from civic import build_civic
        from cultus import build_cultus

        model = build_civic if name == "civic-x" else build_cultus
        H, length = model(surface, grid, tube, ring, mats)
    else:
        from concepts import build_concept

        H, length = build_concept(name, surface, grid, tube, ring, steps, circle)
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], faces)
    for mat in mats:
        mesh.materials.append(mat)
    for f, (m, smooth) in zip(mesh.polygons, styles):
        f.material_index = m
        f.use_smooth = smooth
    bm = bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm, faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    bpy.ops.export_scene.gltf(
        filepath=str(OUT / (name + ".glb")),
        export_format="GLB",
        use_selection=True,
        export_texcoords=False,
        export_yup=True,
    )
    return H, length


def poster(name, h, length):
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.render.threads_mode = "FIXED"
    sc.render.threads = int(os.getenv("VELOX_THREADS", "2"))
    sc.cycles.samples = int(os.getenv("VELOX_SAMPLES", "14"))
    sc.cycles.use_adaptive_sampling = False
    sc.cycles.use_denoising = bool(sc.cycles.denoiser)
    sc.cycles.max_bounces = 2
    sc.cycles.diffuse_bounces = 1
    sc.cycles.glossy_bounces = 1
    sc.use_nodes = not sc.cycles.use_denoising
    if sc.use_nodes:
        nt = sc.node_tree
        smooth = nt.nodes.new("CompositorNodeBilateralblur")
        smooth.sigma_space = 1.55
        smooth.sigma_color = 0.23
        nt.links.new(nt.nodes["Render Layers"].outputs["Image"], smooth.inputs["Image"])
        nt.links.new(nt.nodes["Render Layers"].outputs["Image"], smooth.inputs["Determinator"])
        alpha = nt.nodes.new("CompositorNodeSetAlpha")
        alpha.mode = "REPLACE_ALPHA"
        nt.links.new(smooth.outputs[0], alpha.inputs["Image"])
        nt.links.new(nt.nodes["Render Layers"].outputs["Alpha"], alpha.inputs["Alpha"])
        nt.links.new(alpha.outputs[0], nt.nodes["Composite"].inputs["Image"])
    sc.render.film_transparent = True
    sc.render.image_settings.file_format = "WEBP"
    sc.render.image_settings.quality = 96
    sc.render.image_settings.color_mode = "RGBA"
    sc.render.resolution_x = int(os.getenv("VELOX_WIDTH", "920"))
    sc.render.resolution_y = round(sc.render.resolution_x * 0.59)
    sc.render.resolution_percentage = 100
    sc.view_settings.view_transform = "AgX"
    sc.view_settings.look = "AgX - Medium High Contrast"
    sc.world = bpy.data.worlds.new("Studio")
    sc.world.use_nodes = True
    nt = sc.world.node_tree
    env = nt.nodes.new("ShaderNodeTexEnvironment")
    env.image = bpy.data.images.load(
        next(l.path for l in bpy.context.preferences.studio_lights if l.name == "studio.exr")
    )
    if name in ("civic-x", "cultus-2007", "corolla-2011"):
        mapping = nt.nodes.new("ShaderNodeMapping")
        mapping.inputs["Rotation"].default_value[2] = 0.71
        nt.links.new(nt.nodes.new("ShaderNodeTexCoord").outputs["Generated"], mapping.inputs["Vector"])
        nt.links.new(mapping.outputs["Vector"], env.inputs["Vector"])
    nt.links.new(env.outputs["Color"], nt.nodes["Background"].inputs["Color"])
    nt.nodes["Background"].inputs["Strength"].default_value = 0.64
    for xyz, power, size, color in [
        ((-1, -4, 5), 375, 4, (0.88, 0.94, 1)),
        ((1, 3, 4), 510, 4, (1, 0.98, 0.94)),
        ((-4, -0.9, 2), 100, 2, (1, 0.94, 0.89)),
        ((3, -2, 3), 160, 3, (0.79, 0.9, 1)),
    ]:
        bpy.ops.object.light_add(type="AREA", location=xyz)
        light = bpy.context.object
        light.visible_glossy = xyz[0] > 1.5
        light.data.energy = power
        light.data.color = color
        light.data.shape = "RECTANGLE"
        light.data.size = size
        light.data.size_y = 1.14
        light.rotation_euler = (Vector((0, 0, 0.58)) - light.location).to_track_quat("-Z", "Y").to_euler()
    # Softbox cards are visible in the clear coat without casting additional shadows.
    for xyz, w, h_card, power in [
        ((-5, 2, 1.86), 6, 0.84, 2.6),
        ((-4, 4, 0.2), 3, 1.4, 1.7),
        ((3.5, -4, 2.2), 6, 1.14, 2.25),
        ((0.4, 3.8, 3.7), 5, 1.1, 2.6),
    ]:
        bpy.ops.mesh.primitive_plane_add(size=1, location=xyz)
        panel = bpy.context.object
        panel.scale = (w, h_card, 1)
        panel.rotation_euler = (Vector((0, 0, 0.74)) - panel.location).to_track_quat("Z", "Y").to_euler()
        panel.visible_camera = panel.visible_shadow = panel.visible_diffuse = False
        card = bpy.data.materials.new("Softbox")
        card.use_nodes = True
        card.cycles.emission_sampling = "NONE"
        tree = card.node_tree
        emit = tree.nodes.new("ShaderNodeEmission")
        emit.inputs["Strength"].default_value = power
        tree.links.new(emit.outputs[0], tree.nodes["Material Output"].inputs["Surface"])
        panel.data.materials.append(card)
    bpy.ops.mesh.primitive_plane_add(size=26, location=(0, 0, 0))
    bpy.context.object.is_shadow_catcher = True
    bpy.ops.object.camera_add()
    cam = bpy.context.object
    sc.camera = cam
    angle = {"civic-x": "41", "corolla-2011": "43"}.get(name, "38")
    theta = radians(float(os.getenv("VELOX_ANGLE", angle)))
    el = radians(float(os.getenv("VELOX_ELEVATION", "8")))
    target = Vector((-0.10, 0, h * 0.463))
    cam.location = target + Vector((-sin(theta) * cos(el), -cos(theta) * cos(el), sin(el))) * length * 2.55
    cam.rotation_euler = (target - cam.location).to_track_quat("-Z", "Y").to_euler()
    cam.data.lens = 80
    sc.render.filepath = str(OUT / (name + ".webp"))
    bpy.ops.render.render(write_still=True)


for name in sys.argv[sys.argv.index("--") + 1 :] if "--" in sys.argv else ("civic-x", "cultus-2007", "corolla-2011"):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    verts, faces, styles, mats = [], [], [], []
    dimensions = build(name)
    if not os.getenv("VELOX_MESH_ONLY"):
        poster(name, *dimensions)
