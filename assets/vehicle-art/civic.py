"""2016 Civic FC saloon, original exterior study. Stations and section lines in metres."""

from math import sin, cos, pi, sqrt, exp, hypot
from bisect import bisect_right


def steps(lo, hi, count):
    return [lo + (hi - lo) * i / count for i in range(count + 1)]


def curve(points):
    """Cubic station interpolant with bounded tangents at local extrema."""
    xs, ys = zip(*points)
    slopes = [(b - a) / (v - u) for (u, a), (v, b) in zip(points, points[1:])]
    m = (
        [slopes[0]]
        + [2 * a * b / (a + b) if a * b > 0 else 0 for a, b in zip(slopes, slopes[1:])]
        + [slopes[-1]]
    )

    def value(x):
        j = min(len(xs) - 2, max(0, bisect_right(xs, x) - 1))
        dx = xs[j + 1] - xs[j]
        f = max(0, min(1, (x - xs[j]) / dx))
        return (
            ys[j]
            + f * f * (3 - 2 * f) * (ys[j + 1] - ys[j])
            + dx * f * (1 - f) * ((1 - f) * m[j] - f * m[j + 1])
        )

    return value


def build_civic(surface, grid, tube, ring, mats):
    paint = surface("Paint", "F3F3F0", 0.23, 0.245)
    bsdf = mats[paint].node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Coat Weight"].default_value = 1
    bsdf.inputs["Coat Roughness"].default_value = 0.105
    black = surface("Grille", "0B0D10", 0.06, 0.38)
    trim = surface("Black lacquer", "111417", 0.35, 0.19)
    rubber = surface("Rubber", "202124", 0.0, 0.72)
    tread = surface("Tread channels", "0D1013", 0.0, 0.89)
    seam = surface("Panel gap", "232527", 0.14, 0.48)
    fabric = surface("Cabin", "414345", 0.02, 0.81)
    metal = surface("Gunmetal", "404448", 0.79, 0.255)
    alloy = surface("Machined aluminium", "DBDCDE", 0.88, 0.225)
    chrome = surface("Chrome wing", "E1E5E7", 0.86, 0.146)
    badge = surface("Badge mount", "090C10", 0.23, 0.15)
    glass = surface("Solar glass", "23343E", 0.28, 0.108)
    mats[glass].surface_render_method = "BLENDED"
    mats[glass].node_tree.nodes["Principled BSDF"].inputs["Alpha"].default_value = 0.53
    lens = surface("Projector", "354556", 0.62, 0.075)
    reflector = surface("Reflector", "9DA4AD", 0.8, 0.146)
    cover = surface("Lens cover", "A7BBCE", 0.15, 0.07)
    mats[cover].surface_render_method = "BLENDED"
    mats[cover].node_tree.nodes["Principled BSDF"].inputs["Alpha"].default_value = 0.146
    white = surface("Daylight", "EBF6FF", 0.08, 0.23, 1.35)
    amber = surface("Indicator", "DD630B", 0.46, 0.22)
    red = surface("Tail", "C30B16", 0.37, 0.183, 0.12)
    ruby = surface("Tail surround", "630612", 0.42, 0.146)
    L, radius = 2.299, 0.3215
    axles = -1.406, 1.294
    loop = lambda n: steps(0, 2 * pi, n)
    # A continuous belt, rolled fender shoulder and dished lower-door swage.
    sill = curve(
        [
            (-L, 0.743),
            (-2.15, 0.788),
            (-1.84, 0.856),
            (-1.44, 0.893),
            (-1.13, 0.905),
            (-0.56, 0.901),
            (0.25, 0.923),
            (0.93, 0.953),
            (1.44, 0.99),
            (1.86, 1.025),
            (2.22, 1.049),
            (L, 1.035),
        ]
    )
    breadth = curve(
        [
            (-L, 0.811),
            (-2.15, 0.852),
            (-1.84, 0.885),
            (-1.42, 0.892),
            (-0.85, 0.876),
            (0.10, 0.871),
            (0.78, 0.882),
            (1.35, 0.898),
            (1.85, 0.881),
            (2.09, 0.854),
            (L, 0.781),
        ]
    )
    waist = curve(
        [
            (0, 0.079),
            (0.042, 0.031),
            (0.085, 0.018),
            (0.119, 0.022),
            (0.14, 0.037),
            (0.20, 0.044),
            (0.235, 0.044),
            (0.246, 0.04),
            (0.254, 0.035),
            (0.45, 0.017),
            (0.672, 0.009),
            (0.798, 0.004),
            (0.828, 0.0),
            (0.838, 0.0),
            (0.866, 0.007),
            (0.932, 0.027),
            (0.977, 0.063),
            (1, 0.117),
        ]
    )
    arch = 0.368

    def flank(x, t, d=0):
        dist = min(abs(x - a) for a in axles)
        span = max(0, 1 - (abs(x) / 1.024) ** 6)
        z = 0.157 + t * (sill(x) - 0.157)
        z += 0.088 * (x + 0.97) * span * exp(-(((t - 0.25) / 0.172) ** 2))
        rho = hypot(dist, max(0, z - radius)) - arch
        flare = exp(-(max(rho, 0) ** 2) / 0.009) * 0.012
        y = breadth(x) - waist(t) * (1 - 0.48 * exp(-(max(rho, 0) ** 2) / 0.016) * (1 - t)) + flare + d
        return y, z

    def face_x(e, y, t):
        # Plan curvature wraps the lamp into the leading or trailing wing.
        curve_in = 0.128 if e < 0 else 0.084
        taper = 0.039 * abs(2 * t - 1) ** 2 + (0.046 if e < 0 else 0.032) * max(0, (t - 0.70) / 0.3)
        return e * (L - taper - curve_in * (y / 0.82) ** 2 - 0.087 * (y / 0.82) ** 8)

    def side(s, x, t, d=0):
        y, z = flank(x, t, d)
        e = 1 if x > 0 else -1
        blend = max(0, 1 - (L - abs(x)) / 0.505) ** 2
        return x + (face_x(e, y, t) - e * L) * blend, s * y, z

    for s in (-1, 1):
        xs = set(steps(-L, L, 81))
        for a in axles:
            xs.update(a + arch * cos(v) for v in steps(0, pi, 36))
        rows = []
        for x in sorted(xs):
            dx = min(abs(x - a) for a in axles)
            bottom = radius + sqrt(arch**2 - dx**2) if dx < arch - 0.00001 else 0.157
            t0 = (bottom - 0.157) / (sill(x) - 0.157)
            ts = [
                0,
                0.016,
                0.042,
                0.085,
                0.119,
                0.14,
                0.2,
                0.235,
                0.246,
                0.254,
                0.33,
                0.45,
                0.56,
                0.672,
                0.76,
                0.798,
                0.828,
                0.838,
                0.866,
                0.90,
                0.932,
                0.957,
                0.977,
                0.99,
                1,
            ]
            row = [side(s, x, t0 + (1 - t0) * t if t <= 0.016 else max(t0 + 0.015 * t, t)) for t in ts]
            rows.append(row)
        grid(rows, paint)
        grid([[r[0], (r[0][0], 0, r[0][2])] for r in rows], black)
        for a in axles:
            cut = (
                [(a - arch, 0.157)]
                + [(a + arch * cos(v), radius + arch * sin(v)) for v in steps(pi, 0, 36)]
                + [(a + arch, 0.157)]
            )

            def lip(x, z, d=0):
                return side(s, x, (z - 0.157) / (sill(x) - 0.157), d)

            grid([[lip(x, z, d) for d in [-0.305, -0.007, 0]] for x, z in cut], tread)
            tube([lip(x, z) for x, z in cut], 0.0055, paint, 6)
            wheel(grid, ring, a, s, radius, rubber, tread, metal, alloy, black)
        tube([side(s, x, 0.11, 0.002) for x in steps(-1.016, 0.889, 32)], 0.0037, seam)
        # Door edges, handle pockets and the shut line around the quarter panel.
        for cut in [
            curve([(0, -0.954), (0.15, -0.982), (0.74, -1.01), (1, -1.068)]),
            curve([(0, 0.13), (0.43, 0.152), (1, 0.128)]),
            curve([(0, 0.80), (0.28, 0.885), (0.52, 0.96), (0.77, 1.131), (0.95, 1.21), (1, 1.206)]),
        ]:
            path = []
            for t in steps(1, 0.11, 56):
                x = cut(t)
                p = side(s, x, t, 0.001)
                if hypot(max(0, p[2] - radius), x - axles[1]) < arch + 0.001:
                    break
                path.append(p)
            tube(path, 0.0033, seam)
        for x in [-0.015, 1.02]:
            _, y, z = side(s, x, 0.784)
            ring(x, y, z, 0.071, 0.005, 0.032, seam, 20)
            ring(x, y + s * 0.002, z - 0.004, 0.062, 0.006, 0.026, paint, 20)
            grid(
                [
                    [
                        (x + t, s * (abs(y) + d + 0.014 * cos(17 * t)), z + 0.009 + h)
                        for d, h in [
                            (0, -0.013),
                            (0.013, -0.010),
                            (0.015, 0.008),
                            (0.010, 0.014),
                            (-0.005, 0.012),
                        ]
                    ]
                    for t in steps(-0.091, 0.091, 12)
                ],
                chrome,
            )
        if s > 0:
            tube(
                [side(s, 1.62 + 0.079 * cos(a), 0.694 + 0.09 * sin(a), 0.002) for a in loop(38)], 0.0025, seam
            )

    for e in (-1, 1):
        grid(
            [
                [(face_x(e, y * u, t), y * u, z) for u in steps(-1, 1, 48)]
                for t in steps(0, 1, 40)
                for y, z in [flank(e * L, t)]
            ],
            paint,
        )
    # Fit the bonnet and boot across the shoulder curve.
    A, E = -1.278, 1.87

    def deck(x, u):
        _, y, z = side(1, x, 1)
        outer = face_x(1 if x > 0 else -1, y * u, 1)
        g = max(0, 1 - (L - abs(x)) / 0.505) ** 2
        px = x + (outer - (L if x > 0 else -L)) * g
        f = max(0, min(1, (x + L) / (L + A)))
        ridge = exp(-(((abs(u) - 0.628 - 0.237 * f) / 0.084) ** 2))
        return px, y * u, z + 0.049 * (1 - u * u) * min(1, (L - abs(x)) / 0.142) + 0.038 * ridge * sin(f * pi)

    for lo, hi in [(-L, A), (E, L)]:
        grid([[deck(x, u) for u in steps(-1, 1, 40)] for x in steps(lo, hi, 28)], paint)
    for s in (-1, 1):
        tube([deck(x, s * (0.783 + 0.196 * (x + L) / (A + L))) for x in steps(-L, A, 32)], 0.003, seam)
    cabin(grid, tube, ring, side, sill, A, E, paint, glass, black, trim, chrome, seam, fabric, reflector)
    fascia(
        grid,
        tube,
        ring,
        face_x,
        paint,
        black,
        trim,
        metal,
        alloy,
        chrome,
        badge,
        lens,
        reflector,
        white,
        amber,
        red,
        ruby,
        seam,
        cover,
    )
    return 1.433, 4.63


def wheel(grid, ring, x, s, R, rubber, tread, metal, alloy, black):
    """215/55 R16, five forked and diamond-cut spokes over a brake disc."""

    def p(r, d, a):
        return (x + r * cos(a), s * (0.77 + d), R + r * sin(a))

    def lathe(mat, profile):
        grid([[p(r, d, a) for a in steps(0, 2 * pi, 64)] for r, d in profile], mat)

    profile = [
        (0.201, -0.082),
        (0.253, -0.105),
        (0.286, -0.106),
        (0.306, -0.10),
        (0.317, -0.089),
        (0.321, -0.071),
    ]
    for d in [-0.052, -0.017, 0.017, 0.052]:
        profile.extend([(0.3215, d - 0.005), (0.314, d - 0.004), (0.314, d + 0.004), (0.3215, d + 0.005)])
    profile.extend(
        [
            (0.321, 0.075),
            (0.318, 0.087),
            (0.313, 0.094),
            (0.304, 0.101),
            (0.289, 0.106),
            (0.262, 0.108),
            (0.254, 0.107),
            (0.246, 0.108),
            (0.232, 0.105),
            (0.218, 0.099),
            (0.209, 0.095),
            (0.201, 0.081),
        ]
    )
    lathe(rubber, profile)
    for r, d in [(0.286, 0.106), (0.292, 0.105), (0.22, 0.1), (0.235, 0.106)]:
        lathe(tread, [(r - 0.001, d), (r, d + 0.001), (r + 0.001, d)])
    for a in steps(0, 2 * pi, 65)[:-1]:
        for edge in [-1, 1]:
            grid(
                [
                    [p(r, edge * d, a + o + k) for k in [0, 0.01]]
                    for r, d, o in [
                        (0.322, 0.055, 0),
                        (0.32, 0.085, 0.021),
                        (0.314, 0.095, 0.052),
                        (0.302, 0.103, 0.065),
                    ]
                ],
                tread,
            )
    lathe(black, [(0.001, -0.085), (0.195, -0.085), (0.195, 0.079)])
    lathe(metal, [(0.003, 0.012), (0.141, 0.012), (0.144, 0.003)])
    lathe(
        alloy,
        [
            (0.207, 0.04),
            (0.214, 0.082),
            (0.213, 0.093),
            (0.21, 0.096),
            (0.204, 0.096),
            (0.201, 0.088),
            (0.201, 0.067),
        ],
    )
    lathe(metal, [(0.203, 0.079), (0.194, 0.078), (0.193, 0.045)])
    lathe(alloy, [(0.002, 0.099), (0.037, 0.099), (0.043, 0.096), (0.062, 0.09), (0.068, 0.065)])
    lathe(metal, [(0.002, 0.101), (0.032, 0.101), (0.032, 0.095)])
    ring(x + 0.128, s * 0.799, 0.33, 0.043, 0.021, 0.076, metal, 12)
    for a in steps(0, 2 * pi, 5)[:-1]:
        for sign in [-1, 1]:
            for base, m in [(True, metal), (False, alloy)]:
                strip = []
                for r, ofs, w in [
                    (0.045, 0.075, 0.286),
                    (0.079, 0.16, 0.217),
                    (0.132, 0.229, 0.119),
                    (0.18, 0.28, 0.089),
                    (0.201, 0.313, 0.083),
                    (0.205, 0.321, 0.077),
                ]:
                    theta = a + sign * ofs + 0.46 * r
                    w *= 1.48 if base else 0.82
                    d = 0.087 + 0.01 * sin((r - 0.065) * 19) - 0.01 * base
                    strip.append(
                        [
                            p(r, d - 0.033, theta - w),
                            p(r, d, theta - w),
                            p(r, d + 0.002, theta + 0.67 * w),
                            p(r, d - 0.001, theta + w),
                            p(r, d - 0.036, theta + w),
                        ]
                    )
                grid(strip, m, False)
        ring(*p(0.049, 0.095, a + 0.62), 0.011, 0.004, 0.011, black, 8)
        ring(*p(0.049, 0.099, a + 0.62), 0.006, 0.005, 0.006, alloy, 6)


def cabin(grid, tube, ring, side, sill, A, E, paint, glass, black, trim, chrome, seam, fabric, reflector):
    # Curved screen, roof and backlight. Glass occupies real openings in the side frame.
    roof = curve(
        [
            (A, 0.905),
            (-1.075, 1.009),
            (-0.64, 1.225),
            (-0.43, 1.303),
            (-0.29, 1.336),
            (-0.02, 1.36),
            (0.22, 1.37),
            (0.53, 1.35),
            (0.83, 1.305),
            (1.12, 1.222),
            (1.45, 1.117),
            (E, 1.025),
        ]
    )

    def span(x):
        return side(1, x, 1)[1]

    def at(x, h, s, d=0):
        dz = roof(x) - sill(x)
        return x, s * (span(x) - dz * (0.244 * h + 0.118 * h * h) + d), sill(x) + dz * h

    def top(x, u, lift=0):
        # Bow the lower edge of the windscreen and rake the upper corners.
        bow = 0.053 * sin(pi * (x - A) / (0.98)) if x < -0.298 else 0
        return x - bow * (1 - u * u), at(x, 1, 1)[1] * u, roof(x) + 0.049 * (1 - u * u) + lift

    for lo, hi, m in [
        (A, A + 0.026, black),
        (A + 0.026, -0.315, glass),
        (-0.315, -0.276, black),
        (-0.276, 0.736, paint),
        (0.736, 0.763, black),
        (0.763, 1.809, glass),
        (1.809, E, trim),
    ]:
        grid([[top(x, u) for u in steps(-1, 1, 22)] for x in steps(lo, hi, 18)], m)
    grid([[top(x, u, 0.004) for u in steps(-0.69, 0.69, 18)] for x in steps(-0.194, 0.25, 10)], trim)
    for a in (-1, 1):
        tube(
            [top(A + 0.045 + 0.035 * f, a * 0.44 + f * 0.408, 0.012) for f in steps(-1, 1, 14)], 0.009, black
        )
        tube([top(A + 0.027 + 0.031 * f, a * 0.37 + 0.348 * f, 0.021) for f in steps(0, 1, 8)], 0.006, seam)
        for m, h, w in [(fabric, 0.765, 0.246), (seam, 1.07, 0.128)]:
            ring(0.116, a * 0.366, h, 0.118, w, 0.31 if m == fabric else 0.121, m, 18)
            ring(1.067, a * 0.36, h - 0.04, 0.103, w, 0.272 if m == fabric else 0.093, m, 16)
    ring(-0.935, 0, 0.819, 0.346, 0.713, 0.11, seam, 18)
    ring(-0.425, 0, 1.212, 0.038, 0.122, 0.04, trim, 14)
    tube(
        [
            (-0.579 + 0.051 * sin(a), -0.365 + 0.177 * cos(a), 0.833 + 0.161 * sin(a))
            for a in steps(0, 2 * pi, 36)
        ],
        0.018,
        black,
        8,
    )
    grid(
        [
            [(x, y, z) for y in [-0.69, 0.69]]
            for x, z in [(A, 0.83), (-0.65, 0.41), (0.85, 0.4), (1.44, 0.923), (E, 0.98)]
        ],
        black,
    )
    for s in [-1, 1]:
        start, end = -1.102, 1.46

        def opening(x, t, d=0.0):
            dz = roof(x) - sill(x)
            bottom = 0.012 + 0.046 * max(0, (x - 0.98) / 0.48) ** 1.78
            top_gap = 0.042 + 0.023 * max(0, (x - 0.924) / 0.536)
            # End the fixed rear quarter pane in a crisp tapered point.
            z0 = min(dz - 0.016, bottom)
            return at(x, (z0 + (max(z0 + 0.003, dz - top_gap) - z0) * t) / dz, s, d)

        for lo, hi in [(A, start), (end, E)]:
            grid([[at(x, t, s) for t in steps(0, 1, 9)] for x in steps(lo, hi, 12)], paint)
        xs = steps(start, end, 55)
        grid([[at(x, 0, s), opening(x, 0)] for x in xs], paint)
        grid([[opening(x, 1), at(x, 1, s)] for x in xs], paint)
        grid([[opening(x, t) for t in steps(0, 1, 10)] for x in xs], glass)
        for t in (0, 1):
            tube([opening(x, t, 0.007) for x in xs], 0.012, trim, 6)
            tube([opening(x, t, 0.014) for x in xs], 0.008 if t else 0.004, chrome, 6)
        tube([top(x, s * 0.986, 0.002) for x in steps(A, E, 47)], 0.006, black)
        for x0, x1, w in [(0.132, 0.221, 0.065), (1.113, 0.96, 0.043), (-1.022, -0.982, 0.044)]:
            grid(
                [
                    [opening(x0 + (x1 - x0) * t + k * w, t, 0.009) for k in [-1, 0, 1]]
                    for t in steps(0, 1, 12)
                ],
                trim,
            )
            tube([opening(x0 + (x1 - x0) * t, t, 0.012) for t in steps(0, 1, 10)], 0.002, black)
        # Sail and aerodynamic mirror pod, indicator strip and reflective rear face.
        grid(
            [
                [opening(x, t, 0.017) for t in [0, 0.92 * (1 - f)]]
                for f in steps(0, 1, 8)
                for x in [start + 0.254 * f]
            ],
            trim,
        )
        tube(
            [(-0.984, s * 0.748, 0.937), (-0.98, s * 0.835, 0.947), (-0.958, s * 0.929, 0.986)],
            0.031,
            trim,
            9,
        )
        for m, section in [
            (trim, [(-0.064, 0.3), (-0.051, 0.74), (-0.029, 0.972), (-0.007, 1)]),
            (paint, [(-0.007, 1), (0.009, 1), (0.034, 0.89), (0.057, 0.56), (0.065, 0.07)]),
        ]:
            grid(
                [
                    [
                        (
                            -0.95 + 0.087 * r * cos(a) + 0.03 * sin(a),
                            s * (0.957 + 0.125 * r * sin(a)),
                            1.018 + h + 0.013 * sin(a) * r,
                        )
                        for a in steps(0, 2 * pi, 26)
                    ]
                    for h, r in section
                ],
                m,
            )
        ring(-0.878, s * 0.943, 1.019, 0.014, 0.096, 0.048, reflector, 16)
        tube(
            [
                (-0.95 - 0.087 * cos(a) + 0.03 * sin(a), s * (0.957 + 0.126 * sin(a)), 1.015 + 0.013 * sin(a))
                for a in steps(0, 1.53, 14)
            ],
            0.0045,
            chrome,
        )


def fascia(
    grid,
    tube,
    ring,
    face_x,
    paint,
    black,
    trim,
    metal,
    alloy,
    chrome,
    badge,
    lens,
    reflector,
    white,
    amber,
    red,
    ruby,
    seam,
    cover,
):
    """Station strips wrap past the bumper corners. The FC nose has two separate intakes."""
    for e in [-1, 1]:
        front = e < 0

        def point(y, z, d):
            u = abs(y)
            t = (z - 0.157) / (0.586 if front else 0.878)
            b = min(u, 0.78)
            x = face_x(e, b, t)
            v = max(0, (u - 0.78) / 0.32)
            p = b
            if v:
                rear = 1.755 if not front else 1.818
                x = x * (1 - v) + e * rear * v
                p = 0.78 + (0.112 if front else 0.109) * (1 - (1 - v) ** 3)
            return (x + e * d * (1 - v), (-1 if y < 0 else 1) * (p + v * d), z)

        def path(knots, d, s=1):
            result = []
            for i, (a, b) in enumerate(zip(knots, knots[1:])):
                for t in steps(0, 1, max(2, int(abs(a[0] - b[0]) * 48)))[int(i > 0) :]:
                    y, *zs = [u + t * (v - u) for u, v in zip(a, b)]
                    if len(zs) == 2:
                        zs = steps(zs[0], zs[1], 5)
                    result.append([point(s * y, z, d) for z in zs])
            return result

        def band(knots, m, d=0.012, s=1):
            grid(path(knots, d, s), m)

        def strip(knots, m, r=0.004, d=0.018, s=1):
            tube([row[0] for row in path(knots, d, s)], r, m, 6)

        def mirror(points):
            return [(-y, *z) for y, *z in points[:0:-1]] + points

        if front:
            band(
                mirror(
                    [
                        (0, 0.482, 0.745),
                        (0.305, 0.49, 0.745),
                        (0.384, 0.536, 0.747),
                        (0.482, 0.565, 0.742),
                        (0.552, 0.608, 0.735),
                    ]
                ),
                trim,
                0.014,
            )
            for z in (0.54, 0.572):
                strip([(-0.32, z + 0.008), (0, z), (0.32, z + 0.008)], metal, 0.004, 0.024)
            # Bright brow and black upper slot join the individual headlamp housings.
            band(
                mirror(
                    [
                        (0, 0.603, 0.708),
                        (0.28, 0.61, 0.711),
                        (0.371, 0.62, 0.732),
                        (0.456, 0.676, 0.744),
                        (0.663, 0.721, 0.754),
                        (0.813, 0.745, 0.768),
                        (0.976, 0.783, 0.794),
                    ]
                ),
                chrome,
                0.035,
            )
            strip(
                mirror([(0, 0.606), (0.282, 0.61), (0.37, 0.62), (0.464, 0.68), (0.7, 0.733)]),
                chrome,
                0.006,
                0.036,
            )
            strip(mirror([(0, 0.702), (0.309, 0.707), (0.462, 0.734), (0.805, 0.768)]), chrome, 0.006, 0.037)
            strip(
                mirror([(0, 0.683), (0.337, 0.688), (0.48, 0.702), (0.708, 0.741), (0.89, 0.77)]),
                alloy,
                0.005,
                0.04,
            )
            strip(
                mirror([(0, 0.74), (0.33, 0.74), (0.67, 0.757), (0.93, 0.782), (1.056, 0.812)]),
                seam,
                0.003,
                0.012,
            )
            band(mirror([(0, 0.175, 0.358), (0.296, 0.175, 0.364), (0.398, 0.177, 0.189)]), black, 0.015)
            for z in (0.19, 0.268, 0.338):
                w = 0.394 - (z - 0.19) * 0.52
                strip([(-w, z), (0, z - 0.006), (w, z)], metal, 0.008, 0.024)
            for j in range(-4, 5):
                strip([(j * 0.069, 0.19), (j * 0.067, 0.345)], trim, 0.006, 0.021)
            for s in [-1, 1]:
                band(
                    [
                        (0.397, 0.654, 0.695),
                        (0.477, 0.56, 0.714),
                        (0.624, 0.58, 0.728),
                        (0.773, 0.64, 0.759),
                        (0.883, 0.682, 0.778),
                        (0.955, 0.778, 0.791),
                        (0.988, 0.791, 0.794),
                    ],
                    black,
                    0.021,
                    s,
                )
                band(
                    [
                        (0.435, 0.65, 0.688),
                        (0.494, 0.578, 0.698),
                        (0.632, 0.602, 0.726),
                        (0.763, 0.655, 0.741),
                        (0.86, 0.697, 0.761),
                        (0.929, 0.764, 0.776),
                    ],
                    reflector,
                    0.029,
                    s,
                )
                for y, z, r in [(0.527, 0.642, 0.051), (0.665, 0.686, 0.047)]:
                    x, y0, z = point(s * y, z, 0.035)
                    ring(x, y0, z, 0.008, r * 1.14, r, chrome, 24)
                    ring(x - 0.009, y0, z, 0.008, r * 0.938, r * 0.84, metal, 22)
                    ring(x - 0.015, y0, z, 0.011, r * 0.77, r * 0.73, lens if y > 0.6 else reflector, 18)
                    if y > 0.6:
                        ring(x - 0.021, y0, z + 0.012, 0.006, 0.015, 0.007, alloy, 12)
                band(
                    [
                        (0.425, 0.642, 0.689),
                        (0.478, 0.572, 0.704),
                        (0.622, 0.589, 0.725),
                        (0.769, 0.647, 0.75),
                        (0.859, 0.694, 0.766),
                        (0.931, 0.768, 0.773),
                    ],
                    cover,
                    0.059,
                    s,
                )
                for j in range(6):
                    strip(
                        [(0.723 + j * 0.015, 0.655 + 0.005 * j), (0.747 + j * 0.015, 0.735 + 0.003 * j)],
                        chrome,
                        0.003,
                        0.036,
                        s,
                    )
                x, y, z = point(s * 0.768, 0.703, 0.042)
                ring(x, y, z, 0.01, 0.018, 0.011, amber, 10)
                strip(
                    [
                        (0.469, 0.618),
                        (0.492, 0.586),
                        (0.621, 0.603),
                        (0.763, 0.651),
                        (0.856, 0.686),
                        (0.923, 0.765),
                    ],
                    white,
                    0.007,
                    0.045,
                    s,
                )
                strip([(0.46, 0.693), (0.617, 0.724), (0.801, 0.758), (0.944, 0.786)], alloy, 0.005, 0.041, s)
                # Curved black corner housing and a deep round fog projector.
                band(
                    [
                        (0.333, 0.364, 0.37),
                        (0.449, 0.237, 0.407),
                        (0.66, 0.25, 0.451),
                        (0.729, 0.252, 0.443),
                        (0.786, 0.277, 0.341),
                        (0.79, 0.293, 0.308),
                    ],
                    black,
                    0.017,
                    s,
                )
                strip(
                    [(0.335, 0.366), (0.448, 0.405), (0.656, 0.449), (0.723, 0.431), (0.784, 0.312)],
                    metal,
                    0.008,
                    0.024,
                    s,
                )
                strip([(0.34, 0.36), (0.44, 0.216), (0.684, 0.22), (0.788, 0.276)], paint, 0.012, 0.022, s)
                strip([(0.395, 0.308), (0.565, 0.31), (0.701, 0.318)], metal, 0.007, 0.031, s)
                for i in range(3):
                    strip(
                        [(0.45 + i * 0.052, 0.333), (0.42 + i * 0.052, 0.379 + 0.009 * i)],
                        metal,
                        0.007,
                        0.027,
                        s,
                    )
                x, y, z = point(s * 0.661, 0.339, 0.036)
                for radius, d, m in [
                    (0.074, 0, trim),
                    (0.058, 0.007, metal),
                    (0.043, 0.012, chrome),
                    (0.036, 0.019, reflector),
                ]:
                    ring(x - d, y, z, 0.016, radius, radius, m, 20)
                # Clear marker just ahead of the wheel opening.
                grid(
                    [
                        [
                            (-1.918 + t * 0.139, s * (0.876 + 0.008 * t), z + 0.017 * t)
                            for z in [0.553 + 0.015 * t, 0.587]
                        ]
                        for t in steps(0, 1, 7)
                    ],
                    reflector,
                )
            plate = 0.381
        else:
            strip(mirror([(0, 1.04), (0.393, 1.037), (0.557, 1.014), (0.804, 0.997)]), paint, 0.015, 0.029)
            strip(
                mirror([(0, 0.53), (0.321, 0.54), (0.402, 0.556), (0.569, 0.87), (0.565, 1.02)]),
                seam,
                0.004,
                0.023,
            )
            strip(mirror([(0, 0.767), (0.298, 0.769), (0.412, 0.696)]), paint, 0.017, 0.037)
            band(mirror([(0, 0.155, 0.292), (0.41, 0.171, 0.288), (0.527, 0.194, 0.205)]), black, 0.022)
            for s in [-1, 1]:
                band(
                    [
                        (0.275, 0.921, 0.942),
                        (0.393, 0.921, 0.993),
                        (0.517, 0.793, 1.004),
                        (0.639, 0.722, 1.011),
                        (0.808, 0.703, 1.008),
                        (0.912, 0.761, 0.964),
                        (1.079, 0.915, 0.922),
                    ],
                    ruby,
                    0.022,
                    s,
                )
                band(
                    [
                        (0.44, 0.834, 0.851),
                        (0.521, 0.759, 0.912),
                        (0.701, 0.774, 0.93),
                        (0.812, 0.842, 0.908),
                    ],
                    reflector,
                    0.033,
                    s,
                )
                band(
                    [
                        (0.255, 0.931, 0.94),
                        (0.387, 0.929, 0.986),
                        (0.631, 0.913, 1.003),
                        (0.819, 0.882, 0.996),
                        (1.062, 0.915, 0.925),
                    ],
                    red,
                    0.036,
                    s,
                )
                band(
                    [
                        (0.453, 0.726, 0.748),
                        (0.692, 0.684, 0.764),
                        (0.781, 0.703, 0.902),
                        (0.924, 0.795, 0.948),
                        (1.06, 0.918, 0.922),
                    ],
                    red,
                    0.037,
                    s,
                )
                strip(
                    [
                        (0.337, 0.957),
                        (0.54, 0.969),
                        (0.762, 0.951),
                        (0.859, 0.897),
                        (0.818, 0.793),
                        (0.72, 0.736),
                        (0.497, 0.735),
                    ],
                    red,
                    0.014,
                    0.048,
                    s,
                )
                strip([(0.565, 0.805), (0.685, 0.818), (0.778, 0.85)], chrome, 0.006, 0.039, s)
                strip([(0.514, 0.732), (0.563, 0.878), (0.578, 1)], black, 0.004, 0.045, s)
                band(
                    [
                        (0.578, 0.302, 0.318),
                        (0.71, 0.288, 0.382),
                        (0.839, 0.312, 0.395),
                        (0.858, 0.349, 0.365),
                    ],
                    black,
                    0.014,
                    s,
                )
                strip([(0.747, 0.317), (0.762, 0.375)], red, 0.015, 0.025, s)
            plate = 0.652
        # Polished badge bezel. Keep marque artwork separate from the model.
        base = 0.615 if front else 0.876
        for u, d, m in [(1, 0.046, chrome), (0.858, 0.054, badge)]:
            band(
                [
                    (y * u, base - h * u, base + h * u)
                    for y, h in [
                        (-0.069, 0.027),
                        (-0.059, 0.046),
                        (-0.042, 0.052),
                        (0, 0.054),
                        (0.042, 0.052),
                        (0.059, 0.046),
                        (0.069, 0.027),
                    ]
                ],
                m,
                d,
            )
        for size, d, m in [(1, 0.039, trim), (0.94, 0.043, alloy)]:
            band(
                [
                    (-0.16 * size, plate - 0.083 * size, plate + 0.083 * size),
                    (0.16 * size, plate - 0.083 * size, plate + 0.083 * size),
                ],
                m,
                d,
            )
        for s in [-1, 1]:
            ring(*point(0.114 * s, plate + 0.055, 0.045), 0.003, 0.005, 0.005, metal, 6)
