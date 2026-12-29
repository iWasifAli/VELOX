"""Original exterior study of the Pakistani five-door Cultus, approximately 2007.

All coordinates are metres. The nose is at negative X. The 2.365 m wheelbase,
short tail and long sloping bonnet are independent of the other vehicle meshes.
The trim is unspecified. No texture maps or imported vehicle geometry are used.
"""

from math import cos, pi, sin, sqrt


def _samples(a, b, n):
    return [a + (b - a) * i / n for i in range(n + 1)]


def _curve(t, knots):
    for (a, lo), (b, hi) in zip(knots, knots[1:]):
        if t <= b:
            return lo + max(0, (t - a) / (b - a)) * (hi - lo)
    return knots[-1][1]


def _path(stations, n=3):
    """Interpolate a series of sections without changing their corner positions."""
    yield stations[0]
    for a, b in zip(stations, stations[1:]):
        for t in _samples(0, 1, n)[1:]:
            yield tuple(x + (y - x) * t for x, y in zip(a, b))


def build_cultus(surface, grid, tube, ring, mats):
    body = surface("Paint", "B9C0C6", 0.43, 0.20)
    black = surface("Joint", "0A0D10", 0.04, 0.49)
    trim = surface("Anthracite", "24282D", 0.13, 0.36)
    rubber = surface("Tyres", "1D2023", 0.0, 0.70)
    chrome = surface("Reflector", "D7DFE5", 0.91, 0.133)
    silver = surface("Wheel covers", "B9BFC4", 0.51, 0.265)
    brushed = surface("Satin silver", "737F89", 0.58, 0.32)
    halogen = surface("Halogen lens", "D1DDE2", 0.35, 0.19, 0.076)
    amber = surface("Amber", "E67819", 0.42, 0.258, 0.165)
    ruby = surface("Ruby", "B30C1B", 0.23, 0.181, 0.123)
    garnet = surface("Rear optics", "60101B", 0.24, 0.213)
    textile = surface("Upholstery", "79797B", 0.0, 0.84, 0.037)
    glass = surface("Bronze glass", "384D55", 0.18, 0.127)
    glare = surface("Lens cover", "AEC5D8", 0.19, 0.109)
    for idx, opacity in [(glass, 0.405), (glare, 0.168)]:
        mat = mats[idx]
        mat.node_tree.nodes.get("Principled BSDF").inputs["Alpha"].default_value = opacity
        mat.surface_render_method = "BLENDED"

    sides = (-1, 1)
    front_x, rear_x = -1.72, 1.727
    front_axle, rear_axle = -1.105, 1.26
    front_glass, hatch = -0.922, 1.66
    base, radius, opening = 0.159, 0.284, 0.326
    circle = _samples(0, 2 * pi, 34)

    def box(center, half, material, shear=0):
        """Small bevelled interior and exterior pieces, optionally raked with height."""
        x, y, z = center
        l, w, h = half
        contour = [
            (-1, -0.78),
            (-0.94, -0.96),
            (-0.77, -1),
            (0.77, -1),
            (0.94, -0.96),
            (1, -0.78),
            (1, 0.78),
            (0.94, 0.96),
            (0.77, 1),
            (-0.77, 1),
            (-0.94, 0.96),
            (-1, 0.78),
            (-1, -0.78),
        ]
        grid(
            [
                [(x + l * u * k + v * shear, y + w * t * k, z + h * v) for u, t in contour]
                for v, k in [
                    (-1, 0.001),
                    (-1, 0.8),
                    (-0.94, 0.957),
                    (-0.73, 1),
                    (0.73, 1),
                    (0.94, 0.957),
                    (1, 0.8),
                    (1, 0.001),
                ]
            ],
            material,
        )

    def belt(x):
        return _curve(
            x,
            [
                (front_x, 0.664),
                (-1.56, 0.715),
                (-1.29, 0.781),
                (-1.08, 0.827),
                (front_glass, 0.858),
                (-0.62, 0.853),
                (0.13, 0.859),
                (0.85, 0.873),
                (1.23, 0.887),
                (hatch, 0.908),
                (rear_x, 0.898),
            ],
        )

    # Lower steel, belt crease and soft shoulder meet the glass at 715 mm off centre.
    section = [
        (0, 0.691),
        (0.018, 0.738),
        (0.046, 0.753),
        (0.095, 0.76),
        (0.109, 0.747),
        (0.172, 0.749),
        (0.295, 0.764),
        (0.323, 0.771),
        (0.394, 0.779),
        (0.442, 0.785),
        (0.5, 0.787),
        (0.718, 0.793),
        (0.79, 0.794),
        (0.801, 0.787),
        (0.817, 0.791),
        (0.861, 0.788),
        (0.924, 0.773),
        (0.972, 0.747),
        (0.989, 0.73),
        (1, 0.715),
    ]

    def breadth(x, z):
        u = (z - base) / (belt(x) - base)
        taper = _curve(
            x,
            [
                (front_x, 0.032),
                (-1.645, 0.019),
                (-1.551, 0.009),
                (-1.37, 0),
                (-0.95, 0),
                (0.0, 0.005),
                (1, 0),
                (1.49, 0),
                (rear_x, 0.025),
            ],
        )
        return _curve(u, section) - taper

    def arch_min(x):
        dx = min(abs(x - front_axle), abs(x - rear_axle))
        if dx >= opening - 0.00001:
            return base
        return radius + 0.026 + 0.299 * sqrt(1 - (dx / opening) ** 2)

    def edge(x, z, s, d=0):
        nearest = min(abs(x - front_axle), abs(x - rear_axle))
        flare = max(0, 1 - nearest / 0.432) * max(0, 1 - (z - 0.46) ** 2 / 0.103)
        return x, s * (breadth(x, z) + 0.008 * flare + d), z

    def skin(x, t, s, d=0):
        return edge(x, base + t * (belt(x) - base), s, d)

    xs = set(_samples(front_x, rear_x, 34))
    xs.update([front_glass, hatch, -0.62, 0.139, 1.105])
    for axle in [front_axle, rear_axle]:
        xs.update(axle + opening * cos(a) for a in _samples(0, pi, 26))
    xs = sorted(xs)

    for s in sides:
        # Trim the continuous side surface at the wheel openings and fold the return inboard.
        rows = []
        for x in xs:
            lower = arch_min(x)
            row = [edge(x, lower, s, -0.189), edge(x, lower, s, -0.005)]
            for t, _ in section:
                z = max(lower + 0.01 * t, base + t * (belt(x) - base))
                row.append(edge(x, z, s))
            rows.append(row)
        grid(rows, body)
        grid([[row[0], (row[0][0], 0, row[0][2])] for row in rows], black)
        for axle in [front_axle, rear_axle]:
            rim = (
                [(axle - opening, base, 0)]
                + [
                    (axle + opening * cos(a), radius + 0.026 + 0.299 * sin(a), sin(a))
                    for a in _samples(pi, 0, 30)
                ]
                + [(axle + opening, base, 0)]
            )
            grid([[edge(x, z, s, d) for d in [0.002, -0.033, -0.191]] for x, z, _ in rim], rubber)
            # Rolled steel around each arch with painted outer lip.
            arch_rows = []
            for x, z, h in rim:
                u = (x - axle) / opening
                arch_rows.append(
                    [
                        edge(x + u * w, z + h * w, s, d)
                        for w, d in [
                            (-0.002, -0.017),
                            (-0.001, 0.001),
                            (0.004, 0.007),
                            (0.017, 0.007),
                            (0.026, 0.006),
                            (0.035, 0.001),
                        ]
                    ]
                )
            grid(arch_rows, body)
            tube(
                [edge(x + (0.024 * (x - axle) / opening), z + 0.024 * h, s, 0.005) for x, z, h in rim],
                0.0018,
                brushed,
                4,
            )
        # Door shuts continue down the fenders to the sills.
        for line in [
            [(-0.739, 0.996), (-0.746, 0.827), (-0.746, 0.489), (-0.723, 0.18), (-0.711, 0.112)],
            [(0.157, 0.996), (0.158, 0.804), (0.148, 0.438), (0.129, 0.112)],
            [
                (1.144, 0.997),
                (1.136, 0.862),
                (1.105, 0.737),
                (0.991, 0.639),
                (0.941, 0.551),
                (0.894, 0.431),
                (0.872, 0.237),
                (0.862, 0.111),
            ],
        ]:
            tube([skin(x, t, s, 0.0018) for x, t in _path(line, 5)], 0.0037, black, 4)
        tube([skin(x, 0.109, s, 0.002) for x in _samples(-0.709, 0.862, 22)], 0.0033, trim)
        grid(
            [
                [skin(x, t, s, d) for t, d in [(0.02, 0), (0.032, 0.013), (0.084, 0.014), (0.105, 0)]]
                for x in _samples(-0.765, 0.914, 18)
            ],
            body,
        )
        # Replaceable narrow black impact strips, split at the door edges.
        for start, stop in [(-0.767, -0.749), (-0.739, 0.141), (0.158, 0.883), (1.608, 1.711)]:
            rows = []
            for x in _samples(start, stop, 8):
                z = 0.444 + 0.013 * x
                rows.append(
                    [
                        edge(x, z + h, s, d)
                        for h, d in [
                            (-0.018, 0.0),
                            (-0.014, 0.009),
                            (0.007, 0.014),
                            (0.015, 0.011),
                            (0.02, 0.0),
                        ]
                    ]
                )
            grid(rows, trim)
        for x in [0.034, 0.976]:
            z = belt(x) - 0.135
            u = breadth(x, z) + 0.003
            box((x, s * u, z), (0.047, 0.009, 0.033), black)
            box((x, s * (u + 0.011), z + 0.012), (0.047, 0.007, 0.013), trim)
            tube([(x + dx, s * (u + 0.017), z + 0.012) for dx in [-0.047, 0.047]], 0.0022, brushed)
            if x < 0.1:
                ring(x + 0.094, s * (u + 0.003), z - 0.001, 0.012, 0.007, 0.012, chrome)
                ring(x + 0.094, s * (u + 0.01), z - 0.001, 0.007, 0.002, 0.007, black)
        # Linear highlight below the window reveals and narrow bumper break lines.
        tube([skin(x, 0.798, s, 0.002) for x in _samples(-1.552, 1.698, 37)], 0.0024, brushed, 4)
        for a, b, z0, z1 in [(front_x, -1.368, 0.514, 0.522), (1.505, rear_x, 0.503, 0.51)]:
            tube([edge(x, z, s, 0.004) for x, z in _path([(a, z0), (b, z1)], 11)], 0.0037, trim)
            tube([edge(x, z - 0.047, s, 0.004) for x, z in _path([(a, z0), (b, z1)], 11)], 0.0031, brushed)
        for a, b, h in [(front_x, -1.49, 0.217), (1.614, rear_x, 0.198)]:
            grid(
                [
                    [
                        edge(x, h0, s, d)
                        for h0, d in [(h - 0.013, 0.002), (h + 0.002, 0.01), (h + 0.042, 0.004)]
                    ]
                    for x in _samples(a, b, 9)
                ],
                body,
            )
        ring(-0.887, s * 0.795, 0.695, 0.038, 0.012, 0.016, trim)
        ring(-0.889, s * 0.80, 0.696, 0.033, 0.012, 0.014, amber)
        if s < 0:
            tube(
                [edge(1.489 + 0.078 * cos(a), 0.716 + 0.077 * sin(a), s, 0.003) for a in circle], 0.003, trim
            )

    def end(e, y, z, depth=0):
        x = front_x if e < 0 else rear_x
        w = breadth(x, z)
        u = abs(y) / w
        profile = (
            [
                (base, 1.852),
                (0.178, 1.891),
                (0.212, 1.906),
                (0.26, 1.895),
                (0.331, 1.892),
                (0.352, 1.905),
                (0.39, 1.9225),
                (0.447, 1.92),
                (0.483, 1.904),
                (0.502, 1.871),
                (0.512, 1.873),
                (0.621, 1.840),
                (0.664, 1.811),
            ]
            if e < 0
            else [
                (base, 1.839),
                (0.204, 1.873),
                (0.267, 1.905),
                (0.31, 1.915),
                (0.384, 1.9225),
                (0.438, 1.909),
                (0.475, 1.901),
                (0.502, 1.856),
                (0.517, 1.847),
                (0.638, 1.844),
                (0.806, 1.807),
                (0.898, 1.772),
            ]
        )
        px = _curve(z, profile)
        k = 0.30 * u * u + 0.70 * (1 - sqrt(max(0, 1 - u**6)))
        return e * (px - (px - abs(x)) * k + depth), y, z

    # Rounded bumpers blend back into the steel wings at each corner.
    for e, x in [(-1, front_x), (1, rear_x)]:
        zs = {base + t * (belt(x) - base) for t, _ in section}
        zs.update(
            [
                0.175,
                0.212,
                0.246,
                0.285,
                0.326,
                0.351,
                0.373,
                0.412,
                0.43,
                0.447,
                0.477,
                0.486,
                0.502,
                0.507,
                0.513,
                0.612,
            ]
        )
        if e == 1:
            zs.update([0.572, 0.64, 0.689, 0.742, 0.779, 0.824, 0.861])
        points = [-1, -0.998, -0.989, -0.974] + _samples(-0.947, 0.947, 28) + [0.974, 0.989, 0.998, 1]
        rows = [[end(e, q * breadth(x, z), z) for q in points] for z in sorted(zs)]
        grid(rows, body)
        grid([rows[0], [(x, y, base) for _, y, _ in rows[0]]], trim)

    def panel(e, stations, mat, depth, s=1, n=3):
        grid(
            [[end(e, s * y, z, depth) for z in _samples(lo, hi, n)] for y, lo, hi in _path(stations, 4)], mat
        )

    def ridge(e, coords, mat, radius=0.004, depth=0.009, s=1):
        tube([end(e, s * y, z, depth) for y, z in _path(coords, 3)], radius, mat, 5)

    # The narrow upper intake sits under a stepped chrome crossbar.
    panel(
        -1,
        [
            (-0.354, 0.598, 0.644),
            (-0.299, 0.538, 0.641),
            (0, 0.528, 0.632),
            (0.299, 0.538, 0.641),
            (0.354, 0.598, 0.644),
        ],
        black,
        0.005,
    )
    panel(
        -1,
        [
            (-0.342, 0.623, 0.649),
            (-0.265, 0.621, 0.649),
            (0, 0.616, 0.642),
            (0.265, 0.621, 0.649),
            (0.342, 0.623, 0.649),
        ],
        brushed,
        0.008,
    )
    for z in [0.546, 0.566, 0.603, 0.624]:
        w = 0.282 + 0.52 * (z - 0.535)
        ridge(-1, [(-w, z + 0.006), (0, z), (w, z + 0.006)], trim, 0.005, 0.012)
    ridge(
        -1,
        [
            (-0.36, 0.655),
            (-0.306, 0.53),
            (-0.268, 0.521),
            (0, 0.516),
            (0.268, 0.521),
            (0.306, 0.53),
            (0.36, 0.655),
        ],
        silver,
        0.011,
        0.012,
    )
    for s in sides:
        panel(
            -1,
            [(0, 0.569, 0.598), (0.281, 0.58, 0.609), (0.326, 0.586, 0.625), (0.351, 0.636, 0.652)],
            silver,
            0.021,
            s,
        )
        ridge(-1, [(0, 0.592), (0.301, 0.601), (0.333, 0.618), (0.347, 0.65)], halogen, 0.005, 0.03, s)
        ridge(-1, [(0, 0.571), (0.289, 0.581), (0.33, 0.594), (0.349, 0.637)], chrome, 0.003, 0.027, s)
        # Original low lamp profile. Prismatic side markers turn onto the wing.
        panel(
            -1,
            [
                (0.371, 0.508, 0.529),
                (0.414, 0.506, 0.607),
                (0.472, 0.51, 0.653),
                (0.587, 0.515, 0.665),
                (0.674, 0.522, 0.662),
                (0.72, 0.539, 0.639),
                (0.742, 0.558, 0.601),
            ],
            trim,
            0.012,
            s,
        )
        lamp = [
            (0.389, 0.519, 0.529),
            (0.431, 0.517, 0.608),
            (0.491, 0.521, 0.644),
            (0.579, 0.526, 0.65),
            (0.636, 0.532, 0.649),
            (0.644, 0.557, 0.644),
        ]
        panel(-1, lamp, silver, 0.019, s)
        for y, z, w, h in [(0.516, 0.582, 0.076, 0.057), (0.596, 0.584, 0.037, 0.049)]:
            # Faceted fluted parabolic reflectors with inset bulbs.
            rows = []
            for r, d in [(0.07, 0.018), (0.25, 0.022), (0.57, 0.028), (0.86, 0.039), (1, 0.037)]:
                rows.append(
                    [
                        end(-1, s * (y + w * r * cos(a)), z + h * r * sin(a), d)
                        for a in _samples(0, 2 * pi, 18)
                    ]
                )
            grid(rows, chrome, False)
            tube(
                [
                    end(-1, s * (y + w * 0.82 * cos(a)), z + h * 0.82 * sin(a), 0.042)
                    for a in _samples(0, 2 * pi, 18)
                ],
                0.0032,
                brushed,
                4,
            )
            cx, cy, cz = end(-1, s * y, z, 0.036)
            ring(cx - 0.009, cy, cz, 0.013, 0.022, 0.018, halogen)
        panel(-1, lamp, glare, 0.048, s)
        ridge(
            -1,
            [(0.389, 0.519), (0.436, 0.61), (0.49, 0.64), (0.584, 0.651), (0.637, 0.646)],
            chrome,
            0.004,
            0.046,
            s,
        )
        ridge(-1, [(0.391, 0.519), (0.543, 0.524), (0.633, 0.533)], halogen, 0.0045, 0.046, s)
        for y in [0.441, 0.452, 0.463, 0.475, 0.491, 0.55, 0.562, 0.601, 0.615, 0.624]:
            ridge(-1, [(y, 0.532), (y, 0.607 if y < 0.47 else 0.637)], silver, 0.0018, 0.049, s)
        panel(
            -1,
            [(0.643, 0.532, 0.648), (0.681, 0.535, 0.646), (0.714, 0.551, 0.631), (0.74, 0.566, 0.596)],
            chrome,
            0.024,
            s,
        )
        panel(-1, [(0.663, 0.547, 0.585), (0.698, 0.552, 0.591), (0.726, 0.574, 0.593)], amber, 0.031, s)
        panel(-1, [(0.736, 0.541, 0.621), (0.744, 0.537, 0.607), (0.752, 0.543, 0.582)], silver, 0.025, s)
        ridge(-1, [(0.641, 0.531), (0.64, 0.621), (0.635, 0.664)], trim, 0.004, 0.04, s)
        for y in [0.655, 0.674, 0.693, 0.711, 0.722]:
            ridge(-1, [(y, 0.55), (y, 0.639 if y < 0.69 else 0.617)], halogen, 0.0027, 0.036, s)
        # Lower opening, outer end plates and two horizontal silver louvers.
        panel(
            -1,
            [(0, 0.202, 0.336), (0.535, 0.212, 0.341), (0.61, 0.229, 0.343), (0.669, 0.315, 0.345)],
            black,
            0.006,
            s,
        )
        panel(-1, [(0.475, 0.214, 0.33), (0.583, 0.224, 0.336), (0.661, 0.316, 0.341)], brushed, 0.01, s)
        for z in [0.239, 0.284]:
            ridge(
                -1,
                [(0, z), (0.277, z + 0.004), (0.603 + (z - 0.238) * 0.68, z + 0.011)],
                brushed,
                0.008,
                0.016,
                s,
            )
            ridge(-1, [(0.286, z + 0.005), (0.619 + (z - 0.239) * 0.61, z + 0.012)], body, 0.006, 0.026, s)
        ridge(-1, [(0.249, 0.208), (0.312, 0.338)], body, 0.017, 0.024, s)
        panel(-1, [(0.444, 0.216, 0.328), (0.562, 0.219, 0.331), (0.649, 0.313, 0.34)], silver, 0.013, s)
        ridge(-1, [(0, 0.2), (0.529, 0.206), (0.619, 0.221), (0.672, 0.328)], body, 0.009, 0.014, s)
        ridge(-1, [(0, 0.513), (0.36, 0.504), (0.62, 0.511), (0.743, 0.529)], black, 0.004, 0.009, s)
        ridge(-1, [(0, 0.446), (0.468, 0.449), (0.746, 0.46)], trim, 0.003, 0.005, s)
        for y, z, h, mat in [(0.743, 0.529, 0.514, trim), (0.746, 0.46, 0.467, brushed)]:
            corner = [
                end(-1, s * (y + (breadth(front_x, h) - y) * t), z + (h - z) * t, 0.008)
                for t in [0, 0.25, 0.5, 0.75, 0.89, 0.947, 0.997, 1]
            ]
            tube(corner + [edge(front_x, h, s, 0.004)], 0.0035, mat)
    # Clear grille mount for an optional, rights-cleared badge.
    for t, d, m in [(1, 0.039, silver), (0.85, 0.045, trim)]:
        panel(
            -1,
            [
                (y * t, 0.584 - h * t, 0.584 + h * t)
                for y, h in [(-0.046, 0.017), (-0.033, 0.034), (0.033, 0.034), (0.046, 0.017)]
            ],
            m,
            d,
        )
    box((-1.919, 0, 0.355), (0.016, 0.188, 0.082), black)

    # Blanked plate mounts front and rear. No identifying text or manufacturer emblem.
    for e, z in [(-1, 0.358), (1, 0.669)]:
        x = e * (1.922 if e < 0 else 1.856)
        box((x, 0, z), (0.014, 0.177, 0.083), trim)
        box((x + e * 0.012, 0, z), (0.008, 0.166, 0.073), silver)
        for y in [-0.144, 0.144]:
            ring(x + e * 0.02, y, z + 0.049, 0.003, 0.005, 0.005, brushed, 6)

    ridge(1, [(-0.756, 0.49), (-0.49, 0.483), (0, 0.484), (0.49, 0.483), (0.756, 0.49)], trim, 0.004)
    panel(
        1,
        [(-0.419, 0.545, 0.761), (-0.341, 0.516, 0.789), (0.341, 0.516, 0.789), (0.419, 0.545, 0.761)],
        trim,
        0.013,
    )
    for s in sides:
        panel(
            1,
            [(0.382, 0.532, 0.829), (0.658, 0.539, 0.838), (0.722, 0.543, 0.831), (0.749, 0.586, 0.778)],
            black,
            0.015,
            s,
        )
        for z0, z1, mat in [
            (0.546, 0.632, ruby),
            (0.639, 0.688, garnet),
            (0.692, 0.738, ruby),
            (0.745, 0.823, amber),
        ]:
            panel(
                1,
                [(0.401, z0, z1), (0.679, z0 + 0.012, z1 + 0.009), (0.739, z0 + 0.027, z1 - 0.012)],
                mat,
                0.022,
                s,
            )
            for z in _samples(z0 + 0.014, z1 - 0.01, 3):
                ridge(1, [(0.418, z), (0.707, z + 0.014)], mat, 0.0035, 0.026, s)
        panel(1, [(0.405, 0.699, 0.815), (0.511, 0.702, 0.818)], halogen, 0.031, s)
        ridge(1, [(0.411, 0.54), (0.411, 0.787), (0.423, 0.867)], trim, 0.004, 0.037, s)
        # Tapered rear corners turn toward the hatch and join the wing crease.
        for low, high, mat, d in [
            (0.542, 0.846, black, 0.006),
            (0.557, 0.751, ruby, 0.011),
            (0.76, 0.829, amber, 0.012),
        ]:
            corners = [
                [
                    end(1, s * (0.731 + (breadth(rear_x, z) - 0.731) * q), z, d + 0.012)
                    for z in _samples(low, high, 8)
                ]
                for q in [0, 0.25, 0.5, 0.75, 0.9, 0.97, 0.99, 1]
            ]
            wing = [
                [edge(x, z, s, d) for z in _samples(low + 0.04 * t, high - 0.012 * t, 8)]
                for t, x in _path([(0, rear_x), (0.51, 1.676), (1, 1.604)], 5)
            ]
            grid(corners + wing, mat)
        for z in [0.623, 0.687]:
            tube([edge(x, z, s, 0.013) for x in _samples(1.609, rear_x, 7)], 0.0028, garnet)
        tube([edge(1.604, z, s, 0.011) for z in _samples(0.59, 0.84, 6)], 0.005, trim)
        tube([(1.72, s * 0.735, 0.526), (1.612, s * 0.774, 0.503)], 0.004, trim)
        panel(1, [(0.538, 0.242, 0.286), (0.659, 0.26, 0.29)], ruby, 0.013, s)
    box((1.832, 0, 0.79), (0.021, 0.116, 0.024), black)
    ring(1.852, 0, 0.808, 0.011, 0.016, 0.016, chrome)
    ring(1.862, 0, 0.809, 0.006, 0.009, 0.009, black)
    for r, mat in [(0.032, brushed), (0.025, black)]:
        grid(
            [
                [(1.902 - 0.28 * k, 0.388 + r * cos(a), 0.155 + r * sin(a)) for a in _samples(0, 2 * pi, 14)]
                for k in [0, 1]
            ],
            mat,
        )

    # Both windscreens loft from the stamped panels to the roof. Sharing their
    # outlines keeps the A and C pillars continuous when viewed from above.
    def pillar(h, e):
        if e < 0:
            return _curve(
                h,
                [
                    (0, front_glass),
                    (0.48, -0.602),
                    (0.829, -0.349),
                    (0.914, -0.283),
                    (0.973, -0.216),
                    (1, -0.146),
                ],
            )
        return _curve(h, [(0, hatch), (0.48, 1.51), (0.856, 1.342), (0.96, 1.279), (1, 1.209)])

    def greenhouse(x, h, s, d=0):
        top = 1.321 + 0.016 * sin((x + 0.146) * pi / 1.355)
        y = breadth(x, belt(x)) - 0.088 * h - 0.029 * h * h + 0.008 * sin(h * pi)
        return x, s * (y + d), belt(x) * (1 - h) + top * h

    def wind(e, h, u, d=0):
        x, y, z = greenhouse(pillar(h, e), h, 1)
        crown = 1 - u * u
        return (
            x + e * (0.054 + 0.024 * sin(pi * h)) * crown + e * d,
            y * u,
            z + (0.034 + 0.008 * h) * crown + d * 0.51,
        )

    def cap(e, t, u):
        a = front_x if e < 0 else rear_x
        b = front_glass if e < 0 else hatch
        x = a + (b - a) * t
        z = belt(x)
        width = breadth(x, z)
        x0 = end(e, u * breadth(a, belt(a)), belt(a))[0]
        # Twin bonnet creases widen towards the base of the windscreen.
        rise = 0
        if e < 0:
            v = abs(u) - 0.513 - 0.186 * t
            rise = _curve(
                v, [(-0.38, 0), (-0.107, -0.005), (-0.022, -0.011), (0, 0.003), (0.045, 0.014), (0.29, 0)]
            )
            rise *= min(1, t * 8, (1 - t) * 8)
        return (
            x + (x0 - a) * (1 - t) ** 2 + 0.054 * e * (1 - u * u) * t * t,
            u * width,
            z + rise + (1 - u * u) * (0.034 * min(1, 5 * t) + 0.008 * sin(t * pi)),
        )

    def roof(t, u):
        xf, _, _ = wind(-1, 1, u)
        xr, _, _ = wind(1, 1, u)
        x = pillar(1, -1) * (1 - t) + pillar(1, 1) * t
        _, y, z = greenhouse(x, 1, 1)
        return xf + (xr - xf) * t, y * u, z + 0.042 * (1 - u * u)

    grid([[roof(t, u) for u in _samples(-1, 1, 20)] for t in _samples(0, 1, 20)], body)
    for e in sides:
        grid([[cap(e, t, u) for u in _samples(-1, 1, 34)] for t in _samples(0, 1, 22)], body)
        for u0, u1 in [(-1, -0.958), (0.958, 1)]:
            grid([[wind(e, h, u) for u in _samples(u0, u1, 3)] for h in _samples(0, 1, 20)], body)
        for h0, h1, mat in [
            (0, 0.056, trim),
            (0.056, 0.088, black),
            (0.088, 0.892, glass),
            (0.892, 0.918, black),
            (0.918, 1, body),
        ]:
            grid(
                [
                    [wind(e, h, u) for u in _samples(-0.958, 0.958, 22)]
                    for h in _samples(h0, h1, 12 if mat == glass else 4)
                ],
                mat,
            )
        for s in sides:
            for u, m, r in [(0.955, trim, 0.006), (0.932, black, 0.012)]:
                tube([wind(e, h, s * u, 0.002) for h in _samples(0.045, 0.917, 21)], r, m)
            if e < 0:
                tube([cap(-1, t, s * (0.903 + 0.055 * t)) for t in _samples(0, 1, 24)], 0.0036, trim)
                tube(
                    [cap(-1, t, s * (0.523 + 0.18 * t)) for t in _samples(0.064, 0.968, 22)], 0.0024, brushed
                )
                ring(*cap(-1, 0.841, 0.46 * s), 0.014, 0.009, 0.006, black)
                # Parked wiper arms at two slightly different angles.
                offset = 0.399 * s
                tube(
                    [
                        wind(-1, h, u, 0.016)
                        for h, u in [(0.048, offset + 0.311), (0.103, offset + 0.099), (0.12, offset - 0.033)]
                    ],
                    0.0065,
                    black,
                )
                tube(
                    [wind(-1, 0.116 + 0.028 * t, offset + 0.351 * t, 0.02) for t in _samples(-1, 1, 11)],
                    0.007,
                    trim,
                )
            else:
                tube([cap(1, t, s * 0.835) for t in _samples(0, 1, 7)], 0.003, trim)
        for h in [0.061, 0.909]:
            tube([wind(e, h, u, 0.005) for u in _samples(-0.953, 0.953, 24)], 0.006, trim)
    for h in _samples(0.225, 0.792, 9):
        tube([wind(1, h, u, 0.002) for u in _samples(-0.902, 0.902, 11)], 0.00095, brushed, 4)
    tube([wind(1, 0.144 + 0.032 * t, 0.764 * t, 0.019) for t in _samples(-1, 0.13, 10)], 0.007, black)
    tube([wind(1, 0.041, 0, 0.016), wind(1, 0.127, -0.389, 0.017)], 0.009, trim)
    ring(*wind(1, 0.041, 0, 0.018), 0.015, 0.019, 0.018, black)

    for s in sides:
        # The door frames widen slightly at the corners. A fixed narrow pane
        # behind each rear door light follows the rake of the hatch.
        def uprights(h):
            a, b = pillar(h, -1), pillar(h, 1)
            bend = max(0, (h - 0.756) / 0.13) ** 2
            forward = a + 0.049 + 0.027 * bend
            rear = b - 0.199 - 0.051 * bend
            mid = 0.154 + 0.024 * h
            return [a, forward, mid - 0.051, mid + 0.048, 1.041 - 0.072 * h, 1.071 - 0.072 * h, rear, b]

        def window(i, h, t, d=0):
            p = uprights(h)
            x = p[i] + t * (p[i + 1] - p[i])
            return greenhouse(x, h, s, d)

        outlines = [body, glass, body, glass, trim, glass, body]
        for i, mat in enumerate(outlines):
            grid([[window(i, h, t) for t in _samples(0, 1, 9)] for h in _samples(0.031, 0.878, 20)], mat)
            if mat == glass:
                for u in [0, 1]:
                    tube([window(i, h, u, 0.005) for h in _samples(0.033, 0.874, 21)], 0.011, black)
                for h in [0.031, 0.874]:
                    tube([window(i, h, u, 0.004) for u in _samples(0, 1, 17)], 0.011, trim)
        # A shadow groove below the gutters and the hinge-side door shut.
        tube([greenhouse(x, 0.932, s, 0.007) for x in _samples(-0.232, 1.155, 28)], 0.0027, trim)
        tube([greenhouse(pillar(h, -1) + 0.031, h, s, 0.002) for h in _samples(0.11, 0.907, 19)], 0.003, trim)
        for h0, h1, mat in [(0, 0.031, body), (0.878, 1, body)]:
            grid(
                [
                    [greenhouse(x, h, s) for x in _samples(pillar(h, -1), pillar(h, 1), 36)]
                    for h in _samples(h0, h1, 9)
                ],
                mat,
            )
        tube([greenhouse(x, 0.013, s, 0.007) for x in _samples(-0.792, 1.474, 30)], 0.011, trim)
        tube([greenhouse(x, 0.907, s, 0.009) for x in _samples(-0.289, 1.327, 34)], 0.006, trim)
        tube([roof(t, s * 0.972) for t in _samples(0.014, 0.991, 26)], 0.006, trim)
        # Bell-shaped lower rear door corner, narrow central pillar and seals.
        tube([greenhouse(0.157 + 0.025 * h, h, s, 0.002) for h in _samples(0, 0.913, 14)], 0.0038, trim)
        tube(
            [
                greenhouse(x, h, s, 0.004)
                for x, h in _path(
                    [(1.144, 0), (1.18, 0.083), (1.21, 0.413), (1.16, 0.754), (1.114, 0.912)], 7
                )
            ],
            0.003,
            trim,
        )
        grid(
            [
                [greenhouse(x, h, s, 0.014) for x in [pillar(h, -1) + 0.041, -0.694]]
                for h in _samples(0.032, 0.265, 8)
            ],
            trim,
        )
        # Raked mirror housing, seal, rear reflective insert and stalk.
        tube(
            [(-0.746, s * 0.69, 0.906), (-0.726, s * 0.758, 0.922), (-0.716, s * 0.819, 0.942)],
            0.028,
            trim,
            8,
        )
        rows = []
        for t, l, w in [
            (-0.98, 0.2, 0.26),
            (-0.87, 0.72, 0.68),
            (-0.59, 0.96, 0.945),
            (-0.05, 1, 1),
            (0.38, 0.976, 0.957),
            (0.447, 0.928, 0.904),
        ]:
            rows.append(
                [
                    (
                        -0.722 + t * 0.108 + 0.019 * cos(a),
                        s * (0.846 + 0.102 * l * cos(a)),
                        0.964 + 0.068 * w * sin(a),
                    )
                    for a in _samples(0, 2 * pi, 20)
                ]
            )
        grid(rows, trim)
        grid(
            [
                [(x - 0.014 * t, y * (1 - t) + s * 0.846 * t, z * (1 - t) + 0.964 * t) for x, y, z in rows[0]]
                for t in [0, 0.996]
            ],
            trim,
        )
        grid(
            [
                [
                    (x + 0.002 * t, y * (1 - t) + s * 0.846 * t, z * (1 - t) + 0.964 * t)
                    for x, y, z in rows[-1]
                ]
                for t in [0, 0.99]
            ],
            chrome,
        )
        tube(rows[-1], 0.005, black)

    # Dark interior surfaces and restrained right-hand-drive cockpit cues.
    box((0.312, 0, 0.381), (1.15, 0.661, 0.148), trim)
    box((-0.698, 0, 0.786), (0.235, 0.653, 0.106), trim)
    box((-0.576, 0.326, 0.882), (0.139, 0.194, 0.056), black)
    box((1.327, 0, 0.854), (0.237, 0.668, 0.038), trim)
    box((0.803, 0, 0.715), (0.118, 0.66, 0.25), textile, 0.066)
    box((0.693, 0, 0.536), (0.178, 0.666, 0.084), textile)
    for s in sides:
        box((-0.026, s * 0.326, 0.557), (0.229, 0.222, 0.101), textile)
        box((0.052, s * 0.326, 0.823), (0.078, 0.222, 0.235), textile, 0.071)
        box((0.159, s * 0.326, 1.156), (0.067, 0.136, 0.083), textile, 0.008)
        for y in [0.265, 0.396]:
            tube([(0.119, s * y, 0.975), (0.148, s * y, 1.139)], 0.009, brushed)
        box((0.192, s * 0.668, 0.641), (0.952, 0.025, 0.189), trim)
        tube([(0.153, s * 0.689, 0.76), (0.173, s * 0.603, 1.302)], 0.028, black)
        tube([(0.165, s * 0.641, 1.204), (-0.021, s * 0.306, 0.646)], 0.011, trim)
    # Steering and rear-view mirror are visible through the transparent glazing.
    tube(
        [(-0.373 - 0.068 * sin(a), 0.321 + 0.175 * cos(a), 0.847 + 0.156 * sin(a)) for a in circle],
        0.018,
        trim,
        7,
    )
    tube([(-0.547, 0.321, 0.744), (-0.367, 0.321, 0.845)], 0.04, black)
    box((-0.355, 0.321, 0.855), (0.022, 0.083, 0.047), trim)
    for y in [0.151, 0.485]:
        tube([(-0.369, 0.321, 0.839), (-0.374, y, 0.847)], 0.021, trim)
    tube([(-0.267, 0, 1.296), (-0.315, 0, 1.221)], 0.013, black)
    box((-0.317, 0, 1.218), (0.022, 0.111, 0.045), trim)
    for s in sides:
        box((-0.238, s * 0.314, 1.275), (0.026, 0.177, 0.051), textile)
        tube([(-0.297, s * 0.387, 1.31), (0.21, s * 0.412, 1.341), (0.826, s * 0.415, 1.325)], 0.013, trim)

    # Radial cross-section of a narrow 13-inch road tyre. Shoulder blocks,
    # channels and raised bead rings read correctly even from a grazing angle.
    for x in (front_axle, rear_axle):
        for s in sides:

            def radial(r, y, a):
                return x + r * cos(a), s * (0.685 + y), max(0.001, radius + r * sin(a))

            def revolve(profile, mat):
                grid([[radial(r, y, a) for a in circle] for r, y in profile], mat)

            revolve(
                [
                    (0.03, -0.071),
                    (0.194, -0.077),
                    (0.249, -0.072),
                    (0.274, -0.069),
                    (0.284, -0.056),
                    (0.286, -0.034),
                    (0.281, -0.032),
                    (0.281, -0.029),
                    (0.287, -0.026),
                    (0.287, -0.005),
                    (0.282, -0.004),
                    (0.282, 0),
                    (0.287, 0.003),
                    (0.287, 0.027),
                    (0.281, 0.03),
                    (0.281, 0.032),
                    (0.285, 0.035),
                    (0.283, 0.06),
                    (0.274, 0.071),
                    (0.259, 0.077),
                    (0.228, 0.083),
                    (0.205, 0.084),
                    (0.186, 0.077),
                    (0.163, 0.061),
                ],
                rubber,
            )
            for a in _samples(0, 2 * pi, 40)[:-1]:
                for direction in sides:
                    grid(
                        [
                            [radial(r, y * direction, a + b + k) for k in [0, 0.022]]
                            for r, y, b in [
                                (0.286, 0.037, 0.011),
                                (0.283, 0.059, 0.032),
                                (0.275, 0.07, 0.068),
                                (0.263, 0.077, 0.083),
                            ]
                        ],
                        black,
                        False,
                    )
            for r, y in [(0.192, 0.081), (0.211, 0.084), (0.251, 0.079)]:
                revolve([(r - 0.002, y - 0.001), (r, y + 0.001), (r + 0.002, y - 0.001)], rubber)
            revolve([(0.001, 0.061), (0.151, 0.056), (0.173, 0.061), (0.184, 0.077)], black)
            revolve(
                [
                    (0.148, 0.087),
                    (0.159, 0.083),
                    (0.173, 0.076),
                    (0.178, 0.076),
                    (0.181, 0.081),
                    (0.181, 0.084),
                    (0.175, 0.087),
                    (0.168, 0.086),
                    (0.152, 0.094),
                ],
                silver,
            )
            revolve([(0.001, 0.108), (0.041, 0.108), (0.048, 0.102), (0.086, 0.1), (0.104, 0.096)], silver)
            revolve([(0.043, 0.105), (0.046, 0.106), (0.048, 0.104)], brushed)
            # Swept pressed-silver cover with nine reliefs and four recessed lug seats.
            for a in _samples(0, 2 * pi, 9)[:-1]:
                rows = []
                for r, y, sweep, w in [
                    (0.091, 0.097, -0.048, 0.356),
                    (0.108, 0.103, -0.027, 0.294),
                    (0.127, 0.102, 0.012, 0.176),
                    (0.147, 0.098, 0.059, 0.199),
                    (0.16, 0.089, 0.089, 0.285),
                ]:
                    rows.append(
                        [
                            radial(r, y - d, a + sweep + o * w)
                            for o, d in [
                                (-1, 0.018),
                                (-0.951, 0.005),
                                (-0.802, 0.001),
                                (0.66, 0),
                                (0.89, 0.004),
                                (1, 0.021),
                            ]
                        ]
                    )
                grid(rows, silver)
            for a in _samples(0, 2 * pi, 4)[:-1]:
                ring(*radial(0.065, 0.102, a), 0.014, 0.004, 0.014, brushed, 8)
                ring(*radial(0.065, 0.106, a), 0.009, 0.006, 0.009, silver, 6)
            ring(*radial(0.164, 0.087, 0.31), 0.004, 0.011, 0.004, black, 6)

    return 1.38, 3.845
