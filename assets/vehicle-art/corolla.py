"""Pakistan-market facelift Corolla, 2011 XLi exterior study, dimensions in metres."""

from itertools import pairwise
from math import cos, exp, hypot, pi, sin, sqrt

from civic import curve, steps


def circle(n):
    return steps(0, 2 * pi, n)


def build_corolla(surface, grid, tube, ring, mats):
    def finish(name, color, metallic=0, roughness=0.32, alpha=1, emission=0):
        m = surface(name, color, metallic, roughness, emission)
        node = mats[m].node_tree.nodes["Principled BSDF"]
        if alpha < 1:
            mats[m].surface_render_method = "BLENDED"
            node.inputs["Alpha"].default_value = alpha
        if name == "Paint":
            node.inputs["Coat Weight"].default_value = 0.94
            node.inputs["Coat Roughness"].default_value = 0.12
        return m

    paint = finish("Paint", "EAEAE7", 0.18, 0.245)
    black = finish("Deep grille", "0C0D10", 0.04, 0.55)
    dark = finish("Grained trim", "25272A", 0.07, 0.34)
    trim = finish("Mirror caps", "17191B", 0.25, 0.205)
    line = finish("Shut lines", "373536", 0.12, 0.55)
    glass = finish("Tempered glass", "253946", 0.30, 0.093, 0.49)
    cabin = finish("Fawn upholstery", "756E63", 0.02, 0.71)
    chrome = finish("Polished metal", "E2E5E8", 0.88, 0.14)
    silver = finish("Wheel covers", "C9CBCE", 0.66, 0.265)
    reflector = finish("Lamp bowls", "A7B1BE", 0.79, 0.136)
    rib = finish("Prismatic lens", "D2DFE8", 0.52, 0.184)
    lens = finish("Headlamp cover", "C0CFD9", 0.23, 0.064, 0.20)
    amber = finish("Amber bulbs", "DA640A", 0.43, 0.17)
    ruby = finish("Tail lamp surround", "690817", 0.24, 0.203)
    red = finish("Tail lamp lens", "B8060B", 0.27, 0.156, 1, 0.113)
    rubber = finish("Tyre rubber", "222326", 0, 0.72)
    tread = finish("Sipes", "101115", 0, 0.88)
    L = 2.27
    wheels = (-1.345, 1.255)
    R = 0.317
    arch = 0.373
    floor = 0.187
    # Wheel arches, arched shoulder and rounded sill on one continuous skin.
    height = curve(
        [
            (-L, 0.826),
            (-2.10, 0.872),
            (-1.86, 0.912),
            (-1.55, 0.938),
            (-1.18, 0.956),
            (-0.91, 0.955),
            (-0.33, 0.965),
            (0.25, 0.98),
            (1.15, 1.013),
            (1.56, 1.03),
            (1.965, 1.056),
            (2.185, 1.065),
            (L, 1.04),
        ]
    )
    width = curve(
        [
            (-L, 0.844),
            (-2.12, 0.855),
            (-1.78, 0.861),
            (-1.35, 0.865),
            (-0.95, 0.861),
            (-0.34, 0.864),
            (0.36, 0.865),
            (0.88, 0.862),
            (1.26, 0.868),
            (1.82, 0.865),
            (2.06, 0.856),
            (L, 0.837),
        ]
    )
    hip = curve(
        [
            (0, 0.061),
            (0.025, 0.031),
            (0.068, 0.019),
            (0.091, 0.021),
            (0.115, 0.032),
            (0.145, 0.037),
            (0.27, 0.026),
            (0.48, 0.009),
            (0.61, 0.013),
            (0.74, 0.014),
            (0.808, 0.005),
            (0.822, 0.003),
            (0.853, 0.01),
            (0.932, 0.029),
            (0.98, 0.047),
            (1, 0.069),
        ]
    )
    face_front = curve(
        [
            (0.187, 2.229),
            (0.205, 2.246),
            (0.236, 2.252),
            (0.279, 2.249),
            (0.45, 2.267),
            (0.493, 2.269),
            (0.541, 2.263),
            (0.582, 2.232),
            (0.6, 2.219),
            (0.75, 2.175),
            (0.814, 2.133),
            (0.826, 2.116),
        ]
    )
    face_back = curve(
        [
            (0.187, 2.13),
            (0.226, 2.183),
            (0.335, 2.244),
            (0.425, 2.265),
            (0.512, 2.265),
            (0.59, 2.246),
            (0.64, 2.211),
            (0.70, 2.205),
            (0.85, 2.215),
            (0.906, 2.229),
            (0.999, 2.212),
            (1.04, 2.187),
        ]
    )

    def face(e, y, z, d=0):
        a = abs(y) / 0.83
        if e < 0:
            return -(face_front(z) - 0.153 * a * a - 0.152 * a**8 + d), y, z
        return face_back(z) - 0.069 * a * a - 0.136 * a**8 + d, y, z

    def side(s, x, z, d=0):
        t = (z - floor) / (height(x) - floor)
        rho = hypot(min(abs(x - a) for a in wheels), max(0, z - R))
        shoulder = exp(-((max(0, rho - arch) / 0.06) ** 2))
        end = max(0, 1 - (L - abs(x)) / 0.657)
        y = width(x) - hip(t) * (1 - 0.34 * end**2 - 0.54 * shoulder * (1 - t)) + 0.017 * shoulder
        e = -1 if x < 0 else 1
        return x + (face(e, y, z)[0] - e * L) * end**1.29, s * (y + d), z

    def panel(s, x, t, d=0):
        return side(s, x, floor + t * (height(x) - floor), d)

    def body(x, u):
        _, w, z = panel(1, x, 1)
        e = -1 if x < 0 else 1
        end = max(0, 1 - (L - abs(x)) / 0.657)
        px = x + (face(e, w * u, z)[0] - e * L) * end**1.29
        f = max(0, min(1, (x + L) / 1.13))
        crest = exp(-(((abs(u) - 0.71 - 0.21 * f) / 0.079) ** 2))
        return px, u * w, z + 0.038 * (1 - u * u) * min(1, (L - abs(x)) / 0.14) + 0.017 * crest * sin(pi * f)

    A, E = -1.178, 1.613
    for s in (-1, 1):
        xs = set(steps(-L, L, 74))
        for a in wheels:
            xs.update(a + arch * cos(v) for v in steps(0, pi, 36))
        rows = []
        for x in sorted(xs):
            dx = min(abs(x - a) for a in wheels)
            low = R + sqrt(arch**2 - dx**2) if dx < arch - 0.00001 else floor
            t0 = (low - floor) / (height(x) - floor)
            shape = [
                0,
                0.019,
                0.041,
                0.068,
                0.091,
                0.115,
                0.145,
                0.21,
                0.27,
                0.4,
                0.48,
                0.61,
                0.74,
                0.78,
                0.803,
                0.822,
                0.84,
                0.873,
                0.932,
                0.958,
                0.98,
                0.994,
                1,
            ]
            rows.append([panel(s, x, max(t, t0 + 0.021 * t)) for t in shape])
        grid(rows, paint)
        grid([[r[0], (r[0][0], 0, r[0][2])] for r in rows], black)
        for a in wheels:
            rim = (
                [(a - arch, floor)]
                + [(a + arch * cos(v), R + arch * sin(v)) for v in steps(pi, 0, 36)]
                + [(a + arch, floor)]
            )
            grid([[side(s, x, z, d) for d in [-0.23, -0.012, 0]] for x, z in rim], black)
            tube([side(s, x, z, 0.001) for x, z in rim], 0.0055, paint)
            wheel(grid, ring, s, a, R, rubber, tread, dark, silver, black)
        # Two side doors, curved rear cut, inset sill and three-piece black handles.
        for points in [
            [(0.113, -0.878), (0.17, -0.918), (0.27, -0.928), (0.749, -0.94), (0.92, -0.957), (1, -0.996)],
            [(0.113, 0.172), (0.39, 0.19), (0.78, 0.174), (1, 0.153)],
            [
                (0.113, 0.71),
                (0.2, 0.793),
                (0.414, 0.885),
                (0.59, 1.029),
                (0.73, 1.156),
                (0.84, 1.214),
                (0.925, 1.215),
                (1, 1.184),
            ],
        ]:
            cut = curve(points)
            tube([panel(s, cut(t), t, 0.001) for t in steps(0.113, 1, 38)], 0.0031, line)
        tube([panel(s, x, 0.112, 0.002) for x in steps(-0.878, 0.71, 25)], 0.0031, line)
        for x in (0.023, 1.027):
            _, y, z = panel(s, x, 0.786)
            ring(x, y, z, 0.066, 0.005, 0.032, line, 18)
            ring(x, y + s * 0.001, z - 0.004, 0.057, 0.005, 0.026, paint, 18)
            tube(
                [
                    (x + t, y + s * (0.0175 * (1 - (t / 0.095) ** 2) + 0.004), z + 0.005)
                    for t in steps(-0.091, 0.091, 12)
                ],
                0.013,
                trim,
                8,
            )
            for h in (-0.076, 0.079):
                ring(x + h, y + s * 0.008, z + 0.005, 0.023, 0.016, 0.016, trim)
            ring(x + 0.083, y + s * 0.024, z + 0.005, 0.006, 0.002, 0.005, silver)
        if s < 0:
            tube(
                [side(s, 1.54 + 0.075 * cos(a), 0.858 + 0.076 * sin(a), 0.002) for a in circle(24)],
                0.0021,
                line,
            )
        for end, start, hlow, hhigh in [(-L, -1.705, 0.414, 0.646), (L, 1.618, 0.492, 0.602)]:
            tube(
                [
                    side(s, start + (end - start) * t, hlow + (hhigh - hlow) * t**0.75, 0.002)
                    for t in steps(0, 1, 23)
                ],
                0.0027,
                line,
            )
        wrap = [
            (0.821, 0.766, 2.25),
            (0.845, 0.78, 2.123),
            (0.88, 0.782, 2.003),
            (0.912, 0.781, 1.978),
            (0.936, 0.772, 2.13),
        ]

        def rear_wing(i, t, s=s, wrap=wrap):
            z, tip, x = wrap[i]
            if t <= 0.39:
                edge = side(s, L, z, 0.007)
                return face(1, s * (tip + (abs(edge[1]) - tip) * (t / 0.39)), z, 0.014)
            return side(s, L + (x - L) * (t - 0.39) / 0.61, z, 0.009)

        grid([[rear_wing(i, t) for t in steps(0, 1, 15)] for i in range(len(wrap))], red)
        for i in [0, 4]:
            tube([rear_wing(i, t) for t in steps(0, 1, 15)], 0.0036, ruby)
        tube([rear_wing(i, 1) for i in range(len(wrap))], 0.004, ruby)
    for e in (-1, 1):
        grid(
            [
                [face(e, y * u, z) for u in steps(-1, 1, 56)]
                for t in steps(0, 1, 48)
                for _, y, z in [panel(1, e * L, t)]
            ],
            paint,
        )
    for lo, hi in [(-L, A), (E, L)]:
        grid([[body(x, u) for u in steps(-1, 1, 40)] for x in steps(lo, hi, 24)], paint)
    for s in (-1, 1):
        tube([body(x, s * (0.727 + 0.22 * (x + L) / (A + L))) for x in steps(-L, A, 30)], 0.0029, line)
        tube([body(x, s * (0.851 - 0.08 * (x - E) / (L - E))) for x in steps(E, L, 19)], 0.0029, line)
    greenhouse(grid, tube, ring, panel, height, A, E, paint, glass, cabin, dark, black, trim, line, reflector)
    lamps(
        grid, tube, ring, face, paint, black, dark, trim, line, chrome, reflector, rib, lens, red, ruby, amber
    )
    return 1.476, 2 * L


def wheel(grid, ring, s, x, R, rubber, tread, dark, silver, black):
    """195/65 R15 tyre with a vented pressed cover and five inset lug seats."""

    def point(r, d, a):
        return x + r * cos(a), s * (0.76 + d), R + r * sin(a)

    def lathe(mat, profile, n=54):
        grid([[point(r, d, a) for a in circle(n)] for r, d in profile], mat)

    profile = [(0.191, -0.083), (0.246, -0.098), (0.29, -0.094), (0.312, -0.083), (0.317, -0.067)]
    for d in [-0.05, -0.016, 0.016, 0.05]:
        profile.extend([(0.317, d - 0.005), (0.309, d - 0.003), (0.309, d + 0.003), (0.317, d + 0.005)])
    profile.extend(
        [
            (0.317, 0.071),
            (0.312, 0.083),
            (0.305, 0.09),
            (0.293, 0.095),
            (0.272, 0.098),
            (0.25, 0.098),
            (0.232, 0.096),
            (0.213, 0.091),
            (0.203, 0.086),
            (0.195, 0.079),
        ]
    )
    lathe(rubber, profile)
    for r, d in [(0.286, 0.096), (0.239, 0.097), (0.219, 0.093)]:
        lathe(tread, [(r - 0.001, d), (r, d + 0.0015), (r + 0.001, d)])
    for a in circle(50)[:-1]:
        grid(
            [
                [point(r, d, a + o + k) for k in [0, 0.012]]
                for r, d, o in [
                    (0.3174, 0.055, 0),
                    (0.317, 0.072, 0.011),
                    (0.311, 0.086, 0.031),
                    (0.297, 0.095, 0.052),
                ]
            ],
            tread,
        )
    lathe(black, [(0.001, 0.055), (0.166, 0.061), (0.192, 0.077), (0.189, -0.071), (0.001, -0.068)])
    lathe(
        silver,
        [
            (0.198, 0.076),
            (0.2, 0.084),
            (0.197, 0.09),
            (0.191, 0.092),
            (0.181, 0.09),
            (0.169, 0.084),
            (0.165, 0.073),
        ],
    )
    lathe(
        silver,
        [
            (0.001, 0.105),
            (0.036, 0.105),
            (0.04, 0.1),
            (0.049, 0.102),
            (0.063, 0.103),
            (0.078, 0.101),
            (0.088, 0.097),
            (0.085, 0.078),
        ],
    )
    for a in circle(9)[:-1]:
        grid(
            [
                [
                    point(r, d - 0.018 * max(0, abs(k) - 0.81) / 0.19, a + w * k)
                    for k in [-1, -0.865, -0.81, -0.4, 0, 0.4, 0.81, 0.865, 1]
                ]
                for r, d, w in [
                    (0.077, 0.101, 0.32),
                    (0.089, 0.103, 0.281),
                    (0.104, 0.104, 0.201),
                    (0.145, 0.101, 0.145),
                    (0.166, 0.097, 0.192),
                    (0.177, 0.091, 0.254),
                    (0.184, 0.089, 0.319),
                ]
            ],
            silver,
        )
    for a in circle(5)[:-1]:
        ring(*point(0.056, 0.103, a), 0.012, 0.003, 0.012, dark)
        ring(*point(0.056, 0.105, a), 0.008, 0.003, 0.008, silver, 6)


def greenhouse(
    grid, tube, ring, panel, height, A, E, paint, glass, cabin, dark, black, trim, line, reflector
):
    roof = curve(
        [
            (A, height(A)),
            (-1.03, 1.041),
            (-0.805, 1.173),
            (-0.62, 1.278),
            (-0.452, 1.355),
            (-0.28, 1.407),
            (-0.05, 1.429),
            (0.244, 1.437),
            (0.571, 1.426),
            (0.741, 1.398),
            (0.881, 1.357),
            (1.09, 1.269),
            (1.4, 1.121),
            (E, height(E)),
        ]
    )

    def wall(s, x, z, d=0):
        _, w, base = panel(1, x, 1)
        return x, s * (w - 0.191 * (z - base) - 0.391 * (z - base) ** 2 + d), z

    def top(x, u, lift=0):
        w = wall(1, x, roof(x))[1]
        rake = 0.044 * sin(pi * (x - A) / 0.87) if x < -0.308 else 0
        return x - rake * (1 - u * u), u * w, roof(x) + 0.038 * (1 - u * u) + lift

    # Front and rear glass, roof, narrow drip rails and seals.
    for lo, hi, m in [
        (A, A + 0.044, black),
        (A + 0.044, -0.335, glass),
        (-0.335, -0.31, black),
        (-0.31, 0.78, paint),
        (0.78, 0.813, black),
        (0.813, 1.57, glass),
        (1.57, E, trim),
    ]:
        grid([[top(x, u) for u in steps(-1, 1, 24)] for x in steps(lo, hi, 16 if hi - lo > 0.1 else 2)], m)
    for x in steps(1.02, 1.55, 8):
        tube([top(x, u, 0.0018) for u in steps(-0.94, 0.94, 13)], 0.0009, line, 4)
    for s in [-1, 1]:
        tube([top(x, s * 0.978, 0.003) for x in steps(A, E, 42)], 0.006, trim)
        tube(
            [top(A + 0.061 + 0.037 * u, s * 0.447 + 0.402 * u, 0.012) for u in steps(-1, 1, 18)],
            0.009,
            black,
            6,
        )
        tube([top(A + 0.031 + 0.029 * u, s * 0.354 + 0.366 * u, 0.019) for u in steps(0, 1, 9)], 0.006, dark)
        # Seatbacks, head restraints, dash and wheel visible through tinted glass.
        for x, h in [(0.091, 0.808), (1.011, 0.796)]:
            ring(x, 0.357 * s, h, 0.13, 0.246, 0.318, cabin, 18)
            ring(x + 0.012, 0.357 * s, h + 0.302, 0.087, 0.143, 0.116, cabin, 16)
        start, end = -0.993, 1.189
        win = curve(
            [
                (start, 0.989),
                (-0.936, 1.018),
                (-0.71, 1.156),
                (-0.501, 1.269),
                (-0.33, 1.34),
                (-0.182, 1.365),
                (0.24, 1.379),
                (0.56, 1.366),
                (0.745, 1.333),
                (0.914, 1.257),
                (1.068, 1.16),
                (1.16, 1.071),
                (end, 1.036),
            ]
        )

        def pane(x, t, d=0, s=s, win=win):
            low = height(x) + 0.016
            z = low + (win(x) - low) * t
            return wall(s, x, z, d)

        for lo, hi in [(A, start), (end, E)]:
            grid(
                [
                    [wall(s, x, height(x) + (roof(x) - height(x)) * u) for u in steps(0, 1, 9)]
                    for x in steps(lo, hi, 12)
                ],
                paint,
            )
        xs = steps(start, end, 54)
        grid([[wall(s, x, height(x)), pane(x, 0)] for x in xs], paint)
        grid([[pane(x, 1), wall(s, x, roof(x))] for x in xs], paint)
        grid([[pane(x, t) for t in steps(0, 1, 9)] for x in xs], glass)
        for t in [0, 1]:
            tube([pane(x, t, 0.005) for x in xs], 0.012, trim, 7)
            tube([pane(x, t, 0.015) for x in xs], 0.004, dark, 6)
        for x0, x1, w in [(0.150, 0.209, 0.065), (0.932, 0.912, 0.019)]:
            grid(
                [[pane(x0 + (x1 - x0) * t + w * k, t, 0.006) for k in (-1, 0, 1)] for t in steps(0, 1, 13)],
                trim,
            )
            tube([pane(x0 + (x1 - x0) * t, t, 0.013) for t in steps(0, 1, 13)], 0.0024, black)
        # Painted top frame of the doors and short C-pillar return.
        tube(
            [wall(s, x, roof(x) - 0.017, 0.003) for x in steps(-0.948, 0.729, 36)]
            + [
                wall(s, x, z, 0.003)
                for x, z in [
                    (0.812, 1.358),
                    (0.942, 1.289),
                    (1.057, 1.194),
                    (1.156, 1.098),
                    (1.186, 1.033),
                    (1.184, height(1.184)),
                ]
            ],
            0.0026,
            line,
        )
        # XLi's unpainted mirror base, pod and silvered insert.
        grid(
            [
                [pane(x, t, 0.015) for t in [0, 0.98 * (1 - u)]]
                for u in steps(0, 1, 8)
                for x in [start + 0.288 * u]
            ],
            trim,
        )
        tube(
            [(-0.883, s * 0.775, 0.988), (-0.881, s * 0.847, 0.995), (-0.867, s * 0.934, 1.041)],
            0.031,
            trim,
            10,
        )
        for m, profile in [
            (dark, [(-0.068, 0.24), (-0.05, 0.82), (-0.028, 0.968), (-0.017, 1)]),
            (trim, [(-0.017, 1), (0.007, 1), (0.041, 0.888), (0.066, 0.616), (0.074, 0.219), (0.075, 0.017)]),
        ]:
            grid(
                [
                    [
                        (
                            -0.858 + 0.087 * r * cos(a) + 0.026 * r * sin(a),
                            s * (0.938 + 0.129 * r * sin(a)),
                            1.059 + h + 0.012 * sin(a) * r,
                        )
                        for a in circle(28)
                    ]
                    for h, r in profile
                ],
                m,
            )
        ring(-0.786, s * 0.93, 1.061, 0.011, 0.108, 0.052, reflector, 20)
    ring(-0.906, 0, 0.897, 0.314, 0.739, 0.108, dark, 24)
    ring(-0.474, 0, 1.289, 0.039, 0.117, 0.036, trim, 18)
    tube([(-0.53, 0.0, 1.319), (-0.473, 0, 1.291)], 0.016, black)
    tube(
        [(-0.564 + 0.047 * sin(a), -0.366 + 0.168 * cos(a), 0.89 + 0.156 * sin(a)) for a in circle(32)],
        0.017,
        black,
        8,
    )
    ring(-0.567, -0.366, 0.89, 0.039, 0.078, 0.062, dark)
    grid(
        [
            [(x, y, z) for y in (-0.727, 0.727)]
            for x, z in [(A, 0.916), (-0.6, 0.52), (0.69, 0.51), (1.113, 0.907), (E, 1.018)]
        ],
        dark,
    )


def lamps(
    grid, tube, ring, face, paint, black, dark, trim, line, chrome, reflector, rib, lens, red, ruby, amber
):
    """Local twin blade grille, open reflector lamps, two-piece tail lights and plate brackets."""

    def band(e, s, points, m, d=0.009, steps_across=15):
        grid([[face(e, s * y, z, d) for y in steps(a, b, steps_across)] for z, a, b in points], m)

    def bezel(e, s, points, m, r, d):
        path = [(a, z) for z, a, b in points] + [(b, z) for z, a, b in reversed(points)]
        line = []
        for a, b in zip(path, path[1:] + [path[0]]):
            n = 1 + int(hypot(b[0] - a[0], b[1] - a[1]) / 0.028)
            line.extend(
                face(e, s * (a[0] + (b[0] - a[0]) * k / n), a[1] + (b[1] - a[1]) * k / n, d) for k in range(n)
            )
        tube(line + [line[0]], r, m, 6)

    def outline(e, s, points, m, r, d):
        tube([face(e, s * y, z, d) for y, z in points], r, m, 6)

    def bowl(e, s, cy, cz, w, h, edge, mat):
        def ellipse(r, d, a):
            return face(e, s * (cy + w * r * cos(a)), cz + h * r * sin(a), d)

        grid(
            [
                [ellipse(r, d, a) for a in circle(28)]
                for r, d in [
                    (1, 0.015),
                    (0.933, 0.023),
                    (0.814, 0.022),
                    (0.667, 0.014),
                    (0.483, 0.011),
                    (0.218, 0.009),
                ]
            ],
            mat,
            False,
        )
        tube([ellipse(1, 0.018, a) for a in circle(28)], 0.0031, edge)
        for a in circle(16)[:-1]:
            grid(
                [
                    [ellipse(r, d, a + b) for b in (0, 0.067)]
                    for r, d in [(0.443, 0.012), (0.674, 0.015), (0.838, 0.024)]
                ],
                edge,
                False,
            )
        x, y, z = face(e, s * cy, cz, 0.017)
        ring(x, y, z, 0.008, w * 0.238, h * 0.23, edge, 14)

    # Lower opening and fine horizontal louvres set into the bumper.
    intake = [
        (0.241, -0.478, 0.478),
        (0.247, -0.513, 0.513),
        (0.265, -0.518, 0.518),
        (0.298, -0.502, 0.502),
        (0.337, -0.48, 0.48),
        (0.374, -0.461, 0.461),
        (0.386, -0.445, 0.445),
    ]
    band(-1, 1, intake, black, 0.006, 30)
    bezel(-1, 1, intake, dark, 0.004, 0.011)
    bezel(-1, 1, intake, paint, 0.007, 0.005)
    for z, w in [(0.261, 0.507), (0.286, 0.497), (0.315, 0.481), (0.345, 0.468), (0.373, 0.446)]:
        outline(-1, 1, [(y, z + 0.006 * (y / w) ** 2) for y in steps(-w, w, 32)], dark, 0.0047, 0.014)
    for y in (-0.347, -0.212, 0.212, 0.347):
        outline(-1, 1, [(y, z) for z in steps(0.252, 0.38, 8)], dark, 0.0032, 0.013)
    # The XLi has black corner inserts. No aftermarket fog lamps or LED strips.
    blank = [
        (0.263, 0.665, 0.741),
        (0.269, 0.642, 0.759),
        (0.286, 0.633, 0.767),
        (0.327, 0.641, 0.771),
        (0.392, 0.672, 0.777),
        (0.438, 0.693, 0.78),
        (0.452, 0.719, 0.778),
        (0.458, 0.755, 0.776),
    ]
    grille = [
        (0.564, -0.302, 0.302),
        (0.569, -0.337, 0.337),
        (0.582, -0.364, 0.364),
        (0.606, -0.384, 0.384),
        (0.65, -0.411, 0.411),
        (0.713, -0.461, 0.461),
        (0.739, -0.483, 0.483),
    ]
    band(-1, 1, grille, black, 0.007, 30)
    bezel(-1, 1, grille, dark, 0.004, 0.011)
    bezel(-1, 1, grille, paint, 0.011, 0.005)
    for s in (-1, 1):
        band(-1, s, blank, black, 0.006)
        bezel(-1, s, blank, dark, 0.0049, 0.014)
        bezel(-1, s, blank, paint, 0.008, 0.007)
        for z, w in [
            (0.285, 0.646),
            (0.298, 0.65),
            (0.313, 0.652),
            (0.328, 0.662),
            (0.341, 0.67),
            (0.356, 0.676),
            (0.371, 0.681),
            (0.386, 0.688),
            (0.401, 0.691),
            (0.416, 0.698),
            (0.431, 0.702),
        ]:
            outline(
                -1,
                s,
                [(y, z + 0.012 * (y - w) / (0.766 - w)) for y in steps(w, 0.761, 5)],
                dark,
                0.002,
                0.011,
            )
        band(
            -1, s, [(0.567, 0, 0.045), (0.586, 0, 0.052), (0.632, 0, 0.055), (0.669, 0, 0.066)], paint, 0.024
        )
        # Fins running back from the painted grille blades.
        for y in (0.169, 0.265, 0.347):
            outline(-1, s, [(y + 0.052 * t, 0.577 + 0.158 * t) for t in steps(0, 1, 9)], dark, 0.005, 0.013)
        for points in [
            [(0.055, 0.606), (0.115, 0.606), (0.23, 0.609), (0.305, 0.613), (0.392, 0.624)],
            [
                (0.063, 0.659),
                (0.09, 0.659),
                (0.108, 0.671),
                (0.137, 0.682),
                (0.223, 0.684),
                (0.334, 0.688),
                (0.443, 0.697),
            ],
        ]:
            grid(
                [
                    [
                        face(-1, s * y, z + h, d)
                        for h, d in [
                            (-0.015, 0.008),
                            (-0.011, 0.026),
                            (-0.003, 0.031),
                            (0.009, 0.031),
                            (0.014, 0.023),
                            (0.015, 0.008),
                        ]
                    ]
                    for (a, z0), (b, z1) in pairwise(points)
                    for t in steps(0.001, 0.999, 5)
                    for y, z in [(a + (b - a) * t, z0 + (z1 - z0) * t)]
                ],
                paint,
            )
        outline(
            -1, s, [(y, 0.808 - 0.017 * (y / 0.553) ** 5) for y in steps(0, 0.553, 30)], line, 0.0029, 0.004
        )
        # Curved lens outline with separate high beam, dipped beam and corner indicator.
        head = [
            (0.586, 0.445, 0.468),
            (0.596, 0.447, 0.517),
            (0.613, 0.457, 0.588),
            (0.624, 0.465, 0.659),
            (0.626, 0.466, 0.704),
            (0.64, 0.477, 0.74),
            (0.667, 0.496, 0.778),
            (0.69, 0.512, 0.794),
            (0.734, 0.549, 0.795),
            (0.752, 0.573, 0.793),
            (0.766, 0.615, 0.79),
            (0.783, 0.71, 0.785),
            (0.792, 0.765, 0.781),
        ]
        band(-1, s, head, dark, 0.007, 18)
        bezel(-1, s, head, black, 0.005, 0.013)
        bezel(-1, s, head, reflector, 0.0022, 0.02)
        band(
            -1,
            s,
            [
                (0.599, 0.46, 0.48),
                (0.615, 0.475, 0.577),
                (0.627, 0.482, 0.694),
                (0.642, 0.493, 0.73),
                (0.679, 0.515, 0.779),
                (0.728, 0.557, 0.782),
                (0.753, 0.61, 0.778),
                (0.78, 0.746, 0.772),
            ],
            reflector,
            0.011,
        )
        bowl(-1, s, 0.54, 0.663, 0.054, 0.05, chrome, reflector)
        bowl(-1, s, 0.651, 0.693, 0.074, 0.066, rib, chrome)
        bowl(-1, s, 0.75, 0.72, 0.032, 0.046, amber, reflector)
        for y in steps(0.72, 0.786, 9):
            outline(
                -1, s, [(y, 0.651 + (y - 0.72) * 0.54), (y, 0.765 + (y - 0.72) * 0.1)], rib, 0.0013, 0.022
            )
        outline(
            -1,
            s,
            [(y, 0.749 + 0.033 * (y - 0.565) / 0.223) for y in steps(0.566, 0.784, 12)],
            chrome,
            0.0038,
            0.024,
        )
        band(-1, s, head, lens, 0.033, 18)
        # Split rear cluster. Inner wedge on the boot lid and separate outer lens.
        tail = [
            (0.735, 0.421, 0.452),
            (0.741, 0.403, 0.551),
            (0.762, 0.42, 0.676),
            (0.799, 0.449, 0.74),
            (0.845, 0.492, 0.789),
            (0.889, 0.526, 0.795),
            (0.912, 0.582, 0.793),
            (0.935, 0.742, 0.781),
        ]
        band(1, s, tail, ruby, 0.008)
        bezel(1, s, tail, ruby, 0.005, 0.013)
        band(
            1,
            s,
            [
                (0.749, 0.421, 0.476),
                (0.764, 0.443, 0.656),
                (0.806, 0.474, 0.738),
                (0.856, 0.509, 0.782),
                (0.887, 0.544, 0.779),
                (0.904, 0.602, 0.774),
                (0.924, 0.75, 0.767),
            ],
            red,
            0.014,
        )
        band(
            1,
            s,
            [
                (0.758, 0.44, 0.49),
                (0.775, 0.455, 0.625),
                (0.811, 0.49, 0.741),
                (0.835, 0.519, 0.76),
                (0.854, 0.592, 0.729),
            ],
            rib,
            0.016,
        )
        bowl(1, s, 0.536, 0.801, 0.055, 0.044, reflector, rib)
        bowl(1, s, 0.691, 0.842, 0.064, 0.059, ruby, red)
        for y in steps(0.517, 0.768, 22):
            outline(
                1, s, [(y, 0.862 + 0.056 * (y - 0.52)), (y, 0.875 + 0.146 * (y - 0.52))], ruby, 0.0017, 0.022
            )
        outline(
            1,
            s,
            [(0.598, 0.761), (0.61, 0.82), (0.622, 0.902), (0.637, 0.982), (0.624, 1.04)],
            line,
            0.003,
            0.026,
        )
        outline(
            1,
            s,
            [
                (0.598, 0.758),
                (0.564, 0.708),
                (0.506, 0.663),
                (0.435, 0.65),
                (0.255, 0.643),
                (0.095, 0.641),
                (0.001, 0.641),
            ],
            line,
            0.003,
            0.004,
        )
        for m, d, z in [(black, 0.006, 0.295), (red, 0.011, 0.299)]:
            band(1, s, [(z, 0.573, 0.741), (z + 0.027, 0.631, 0.772), (z + 0.036, 0.721, 0.775)], m, d)
    # Small unlettered badge mounts, trunk garnish and plate recess.
    for e, z in [(-1, 0.69), (1, 0.954)]:
        x, y, _ = face(e, 0, z, 0.027)
        ring(x, 0, z, 0.019, 0.078, 0.052, trim, 24)
        tube([(x + e * 0.009, 0.075 * cos(a), z + 0.051 * sin(a)) for a in circle(40)], 0.0058, chrome, 8)
    band(
        1,
        1,
        [(0.849, -0.478, 0.478), (0.856, -0.484, 0.484), (0.88, -0.492, 0.492), (0.889, -0.499, 0.499)],
        chrome,
        0.027,
        30,
    )
    outline(1, 1, [(y, 0.851) for y in steps(-0.468, 0.468, 27)], black, 0.004, 0.031)
    for e, x, z in [(-1, -2.292, 0.410), (1, 2.244, 0.764)]:
        grid(
            [
                [(x + e * d, w * u, z + h * v) for u, v in [(-1, -1), (-1, 1), (1, 1), (1, -1), (-1, -1)]]
                for d, w, h in [
                    (-0.058, 0.228, 0.067),
                    (-0.006, 0.238, 0.071),
                    (-0.002, 0.237, 0.069),
                    (0, 0.23, 0.062),
                ]
            ],
            dark,
            False,
        )
        grid([[(x, y, z + h) for y in [-0.23, 0.23]] for h in [-0.062, 0.062]], trim, False)
