"""Unbranded VELOX body styles, separate from the vehicle-specific studies."""

from math import sin, cos, sqrt, pi

# Length, half width, tyre radius, ground clearance, belt and roof heights,
# axle centres, four greenhouse stations and the default paint in sRGB.
cars = {
    "sedan": (4.82, 0.925, 0.35, 0.17, 1.01, 1.49, -1.5, 1.41, -1.18, -0.35, 0.74, 1.63, "354F6C"),
    "hatchback": (4.04, 0.87, 0.32, 0.16, 0.963, 1.49, -1.25, 1.21, -1.21, -0.43, 1.02, 1.78, "16A99B"),
    "suv": (4.83, 0.98, 0.41, 0.23, 1.125, 1.78, -1.49, 1.44, -1.25, -0.48, 1.54, 2.17, "EAE6DB"),
    "pickup": (5.33, 0.99, 0.424, 0.27, 1.18, 1.84, -1.71, 1.5, -1.54, -0.82, 0.65, 0.96, "B95328"),
    "van": (4.72, 0.9, 0.349, 0.19, 1.06, 1.99, -1.45, 1.44, -1.97, -1.24, 1.91, 2.22, "859CA5"),
    "wagon": (4.88, 0.925, 0.345, 0.17, 1.02, 1.53, -1.49, 1.45, -1.2, -0.41, 1.57, 2.2, "456A5B"),
    "coupe": (4.48, 0.946, 0.347, 0.132, 0.898, 1.298, -1.38, 1.32, -0.98, -0.07, 0.5, 1.68, "BE2636"),
}


def build_concept(name, surface, grid, tube, ring, steps, circle):

    def interp(x, pairs):
        for (a, b), (c, d) in zip(pairs, pairs[1:]):
            if x <= c:
                return b + (d - b) * max(0, (x - a) / (c - a))
        return pairs[-1][1]

    def wheel(x, s):

        def polar(r, y, a):
            return (x + R * r * cos(a), s * (W + R * y), R * (1 + r * sin(a)))

        def lathe(profile, m):
            grid([[polar(r, y, a) for a in circle(36)] for r, y in profile], m)

        rim = 0.61 if van else 0.68 if tall else 0.714
        lathe(
            [
                (rim - 0.03, -0.63),
                (0.86, -0.64),
                (0.951, -0.58),
                (0.996, -0.5),
                (1, -0.15),
                (0.968, -0.074),
                (0.9, -0.021),
                (0.83, -0.019),
                (rim, -0.045),
                (rim - 0.03, -0.07),
            ],
            rubber,
        )
        lathe([(0.001, -0.62), (0.98, -0.54), (0.98, -0.22), (0.001, -0.22)], dark)
        lathe([(0.54, -0.2), (0.55, -0.19), (0.54, -0.18), (0.01, -0.18)], steel)
        lathe(
            [
                (rim - 0.07, -0.19),
                (rim - 0.07, -0.056),
                (rim - 0.052, -0.02),
                (rim, -0.025),
                (rim + 0.012, -0.058),
            ],
            alloy,
        )
        lathe([(0.001, 0.015), (0.14, 0.015), (0.18, -0.031), (0.186, -0.13)], alloy)
        lathe([(0.001, 0.024), (0.085, 0.024), (0.085, 0.012)], steel)
        count = 6 if tall else 5
        for a in circle(count)[:-1]:
            arms = [(-0.162, 0.076), (0.16, 0.076)]
            for offset, size in arms:
                rows = []
                for r, y, b, w in [
                    (0.13, -0.015, 0, 0.242),
                    (0.31, -0.022, offset * 0.65, 0.145),
                    (rim - 0.04, -0.037, offset, size),
                    (rim - 0.017, -0.077, offset, size),
                ]:
                    rows.append(
                        [
                            polar(r, y - 0.08, a + b - w),
                            polar(r, y, a + b - w),
                            polar(r, y, a + b + w),
                            polar(r, y - 0.08, a + b + w),
                        ]
                    )
                grid(rows, alloy, False)
            ring(*polar(0.121, 0.018, a), 0.009, 0.005, 0.009, dark, 6)

    length, W, R, g, B, H, ax, bx, A, C, D, E, paint = cars[name]
    L = length * 0.5
    van, truck, coupe = (name == "van", name == "pickup", name == "coupe")
    tall = truck or name == "suv"
    P = surface("Paint", paint, 0.39, 0.215)
    glass = surface("Smoked glass", "192D3A", 0.38, 0.145)
    dark = surface("Grille", "0D1219", 0.15, 0.38)
    rubber = surface("Rubber", "212329", 0.015, 0.65)
    steel = surface("Graphite", "414852", 0.6, 0.34)
    alloy = surface("Machined aluminium", "D3D9E0", 0.74, 0.205)
    lens = surface("Reflector", "81A4BB", 0.56, 0.18)
    led = surface("Daylight", "D9F4FF", 0.15, 0.2, 0.82)
    red = surface("Tail", "E41223", 0.35, 0.23, 0.19)
    roundness = 0.07 if van else 0.11 if tall else 0.154
    drop = 0.119 if tall else 0.184

    def belt(x):
        return interp(
            x,
            [
                (-L, B - drop),
                (ax - 0.27, B - 0.082),
                (ax, B - 0.055),
                (max(A + 0.18, ax + 0.07), B - 0.028),
                (0, B),
                (bx, B + 0.036),
                (L - 0.32, B + 0.037),
                (L, B + 0.012),
            ],
        )

    def shift(x):
        return max(0, 1 - (L - abs(x)) / min(0.39, L + A if x < 0 else L - E)) ** 2

    def width(x):
        return W - 0.047 * shift(x) + 0.011 * sum((max(0, 1 - abs(x - j) / 0.66) for j in (ax, bx)))

    profile = [
        (0, 0.76),
        (0.025, 0.906),
        (0.08, 0.954),
        (0.15, 0.973),
        (0.26, 0.978),
        (0.32, 0.981),
        (0.55, 0.997),
        (0.68, 0.998),
        (0.76, 1),
        (0.785, 0.995),
        (0.89, 0.982),
        (0.94, 0.966),
        (0.985, 0.916),
        (1, 0.825),
    ]

    def shell(x, t, u=None):
        z = g + t * (belt(x) - g)
        u = interp(t, profile) if u is None else u
        taper = 0.051 * (t - 0.56) ** 2 * 4
        return (x - (1 if x > 0 else -1) * shift(x) * (roundness * abs(u) ** 3 + taper), width(x) * u, z)

    arch = R + 0.056
    xs = set(steps(-L, L, 35) + [ax, bx, A, E, 0])
    for j in (ax, bx):
        xs.update((j + arch * cos(a) for a in steps(0, pi, 20)))
    xs = sorted(xs)
    for s in [-1, 1]:
        rows = []
        for x in xs:
            dx = min((abs(x - j) for j in (ax, bx)))
            floor = R + sqrt(max(0, arch**2 - dx**2)) if dx < arch - 0.0001 else g
            t0 = (floor - g) / (belt(x) - g)
            row = []
            for t, u in profile:
                h = max(t0 + 0.022 * t, t)
                offset = interp(t0, [(0, 0), (0.05, 0.008), (0.7, 0.016)]) * max(0, min(1, (1 - h) * 3))
                px, y, z = shell(x, h)
                row.append((px, s * (y + offset), z))
            row = [(row[0][0], s * (abs(row[0][1]) - 0.2), row[0][2])] + row
            rows.append(row)
        grid(rows, P)
        grid([[row[0], (row[0][0], 0, row[0][2])] for row in rows], dark)
        for j in (ax, bx):
            wheel(j, s)
            arc = (
                [(j - arch, g)]
                + [(j + arch * cos(a), R + arch * sin(a)) for a in steps(pi, 0, 24)]
                + [(j + arch, g)]
            )
            grid([[(x, s * (width(x) + 0.01 - d), z) for d in [0, 0.24]] for x, z in arc], dark)
            tube(
                [(x, s * (width(x) + 0.006 - 0.046 * max(0, (R - z) / (R - g))), z) for x, z in arc],
                0.023 if tall else 0.01,
                dark if tall else P,
            )
        for end in [-1, 1]:
            grid(
                [
                    [(xx, s * y, z) for xx, y, z in [shell(end * L, t, q * u) for q in steps(0, 1, 14)]]
                    for t, u in profile
                ],
                P,
            )
        for start, stop in [(ax + arch + 0.018, bx - arch - 0.018)]:
            tube([(x, s * (W - 0.031), g + 0.061) for x in steps(start, stop, 8)], 0.037, dark if tall else P)
            tube(
                [(x, s * (W - 0.004), g + 0.08) for x in steps(start, stop, 8)],
                0.008,
                alloy if tall else steel,
            )
        if van:
            tube(
                [(x, s * width(x), g + 0.38 * (belt(x) - g)) for x in steps(ax + arch, bx - arch, 8)],
                0.031,
                dark,
            )

    def deck(x, u):
        px, y, z = shell(x, 1, 0.825 * u)
        crease = 0
        return (px, y, z + 0.046 * (1 - u * u) * min(1, (L - abs(x)) / 0.135) + crease)

    for start, stop in [(-L, A), (E, L)]:
        grid(
            [[deck(x, u) for u in steps(-1, 1, 10)] for x in steps(start, stop, 11)],
            dark if truck and start == E else P,
        )
    for s in [-1, 1]:
        tube([deck(x, s * (0.57 + 0.2 * (x + L) / (A + L))) for x in steps(-L + 0.1, A - 0.02, 12)], 0.006, P)
    slope = [
        (A, 0),
        (A + 0.11 * (C - A), 0.108),
        (C - 0.28 * (C - A), 0.826),
        (C - 0.1 * (C - A), 0.959),
        (C, 0.991),
        ((C + D) / 2, 1),
        (D, 0.977),
        (D + 0.15 * (E - D), 0.929),
        (D + 0.73 * (E - D), 0.32),
        (E, 0),
    ]

    def height(x):
        return interp(x, slope)

    def side(x, h, s, extra=0):
        return (
            x,
            s * (0.825 * width(x) - (0.13 if not van else 0.091) * h + 0.038 * sin(pi * h) + extra),
            belt(x) + (H - 0.046 - belt(x)) * h,
        )

    def top(x, u):
        _, y, z = side(x, height(x), 1)
        return (x, y * u, z + 0.046 * (1 - u * u))

    for start, stop, mat in [
        (A, A + 0.054, P),
        (A + 0.054, C - 0.07, glass),
        (C - 0.07, D + 0.07, P),
        (D + 0.07, E - 0.056, glass),
        (E - 0.056, E, P),
    ]:
        if stop > start:
            grid([[top(x, u) for u in steps(-1, 1, 12)] for x in steps(start, stop, 9)], mat)
    post = A + (E - A) * (0.5 if truck else 0.45)
    for s in [-1, 1]:
        xvals = steps(A, E, 41)
        grid([[side(x, height(x) * t, s) for t in steps(0, 1, 6)] for x in xvals], P)

        def line(x):
            return 0.032 + 0.074 * ((x - A) / (E - A)) ** 3

        for j, (start, stop) in enumerate([(A + 0.126, E - (0.23 if tall or van else 0.34))]):
            gx = steps(start, stop, 36)

            def glasspoint(x, t, depth=0.006):
                h = line(x) + (max(line(x) + 0.006, height(x) - 0.099) - line(x)) * t
                return side(x, h, s, depth)

            grid([[glasspoint(x, t) for t in steps(0, 1, 6)] for x in gx], glass)
            for t in [0, 1]:
                tube([glasspoint(x, t, 0.008) for x in gx], 0.011, dark if t else alloy)
            for x in [start, stop]:
                tube([glasspoint(x, t, 0.008) for t in steps(0, 1, 10)], 0.013, dark)
            for x in (
                []
                if coupe
                else [post] + ([bx - 0.12] if tall and (not truck) or van or name == "wagon" else [])
            ):
                grid(
                    [
                        [glasspoint(x + dx + 0.054 * t, t, 0.016) for dx in [-0.061, 0.061]]
                        for t in steps(0, 1, 10)
                    ],
                    dark,
                )
        front_seam = max(A + 0.2, ax + arch + 0.024)
        for x, d in [(front_seam, -0.01), (post, 0)] + (
            [] if coupe else [(min(E - 0.35, bx - 0.091), -0.29)]
        ):
            linepts = []
            for h in steps(1, 0.096, 27):
                xx = x + d * (1 - h) ** 1.55
                if (
                    abs(xx - bx) < arch
                    and g + h * (belt(xx) - g) < R + sqrt(max(0, arch**2 - (xx - bx) ** 2)) + 0.021
                ):
                    break
                px, y, z = shell(xx, h)
                lip = 0.012 * min(1, (1 - h) * 3) if abs(xx - bx) < arch else 0
                linepts.append((px, s * (y + 0.004 + lip), z))
            if len(linepts) > 1:
                tube(linepts, 0.0052, dark, 5)
            if x > front_seam + 0.1:
                y = s * width(x - 0.146) * 0.996
                z = g + 0.82 * (belt(x - 0.146) - g)
                ring(x - 0.146, y, z, 0.094, 0.017, 0.026, steel)
                ring(x - 0.146, y + s * 0.013, z + 0.006, 0.088, 0.019, 0.016, alloy if tall else P)
        mx = A + 0.285
        mz = belt(mx) + 0.067
        tube([(mx + 0.025, s * (W - 0.159), mz), (mx - 0.015, s * (W + 0.032), mz + 0.035)], 0.034, dark)
        ring(mx, s * (W + 0.089), mz + 0.06, 0.093, 0.124, 0.066, dark)
        ring(mx - 0.01, s * (W + 0.089), mz + 0.078, 0.092, 0.125, 0.059, P)
        ring(mx + 0.068, s * (W + 0.088), mz + 0.072, 0.022, 0.097, 0.042, alloy)
        if tall and (not truck) or name == "wagon":
            tube([top(x, s * 0.823) for x in steps(C, D, 20)], 0.027, dark)
            tube([(x, y, z + 0.03) for x, y, z in [top(x, s * 0.823) for x in steps(C, D, 20)]], 0.016, alloy)
    for end in [-1, 1]:

        def fascia(u, t, d=0.011):
            x, y, z = shell(end * L, t, u)
            if abs(u) > 0.925:
                f = (abs(u) - 0.925) / 0.075
                x -= end * 0.29 * f
                y = (1 if u > 0 else -1) * (
                    0.925 * width(L) + f * (width(L - 0.3) * 1.009 - 0.925 * width(L))
                )
                z += f * 0.072
            return (x + end * d, y, z)

        def patch(points, m, d=0.011):
            rows = []
            for idx, ((u, a, b), (v, c, e)) in enumerate(zip(points, points[1:])):
                for t in steps(0, 1, 1 + int(abs(u - v) * 9))[1 if idx else 0 :]:
                    rows.append(
                        [fascia(u + (v - u) * t, h, d) for h in steps(a + (c - a) * t, b + (e - b) * t, 3)]
                    )
            grid(rows, m)

        def strip(points, m, r=0.012, d=0.018):
            pos = []
            for idx, ((u, a), (v, b)) in enumerate(zip(points, points[1:])):
                for t in steps(0, 1, 1 + int(abs(u - v) * 16))[1 if idx else 0 :]:
                    pos.append(fascia(u + (v - u) * t, a + (b - a) * t, d))
            tube(pos, r, m)

        if end < 0:
            if tall:
                patch(
                    [(-0.61, 0.49, 0.923), (-0.5, 0.35, 0.92), (0.5, 0.35, 0.92), (0.61, 0.49, 0.923)], dark
                )
                for t in [0.45, 0.533, 0.616, 0.699, 0.782, 0.865]:
                    strip([(-0.5, t), (0.5, t)], steel, 0.016)
                strip(
                    [
                        (-0.604, 0.92),
                        (-0.594, 0.53),
                        (-0.48, 0.38),
                        (0.48, 0.38),
                        (0.594, 0.53),
                        (0.604, 0.92),
                    ],
                    alloy,
                    0.019,
                )
                patch(
                    [(-0.77, 0.14, 0.26), (-0.59, 0.092, 0.309), (0.59, 0.092, 0.309), (0.77, 0.14, 0.26)],
                    dark,
                )
            else:
                patch(
                    [
                        (-0.615, 0.742, 0.898),
                        (-0.382, 0.509, 0.899),
                        (0.382, 0.509, 0.899),
                        (0.615, 0.742, 0.898),
                    ],
                    dark,
                )
                for t in [0.568, 0.62, 0.676, 0.732]:
                    strip([(-0.37, t), (0.37, t)], steel, 0.006)
                strip(
                    [(-0.66, 0.874), (-0.36, 0.846), (0, 0.81), (0.36, 0.846), (0.66, 0.874)],
                    alloy,
                    0.014,
                    0.031,
                )
                patch(
                    [(-0.61, 0.15, 0.2), (-0.415, 0.14, 0.41), (0.415, 0.14, 0.41), (0.61, 0.15, 0.2)], dark
                )
                for t in [0.174, 0.247, 0.32]:
                    strip([(-0.45, t), (0.45, t)], steel, 0.006)
            for s in [-1, 1]:

                def mpatch(coords, m, d):
                    patch([(s * u, a, b) for u, a, b in coords], m, d)

                def mstrip(coords, m, r, d):
                    strip([(s * u, t) for u, t in coords], m, r, d)

                low = 0.566 if tall else 0.651
                mpatch(
                    [
                        (0.464, low + 0.05, 0.839),
                        (0.68, low, 0.895),
                        (0.88, low + 0.042, 0.928),
                        (0.947, 0.736, 0.929),
                        (0.991, 0.808, 0.862),
                    ],
                    dark,
                    0.025,
                )
                mpatch(
                    [
                        (0.54, low + 0.078, 0.806),
                        (0.72, low + 0.044, 0.857),
                        (0.875, low + 0.077, 0.888),
                        (0.94, 0.8, 0.896),
                    ],
                    lens,
                    0.032,
                )
                mstrip(
                    [
                        (0.495, low + 0.069),
                        (0.68, low + 0.032),
                        (0.889, low + 0.079),
                        (0.941, 0.799),
                        (0.976, 0.824),
                    ],
                    led,
                    0.013,
                    0.046,
                )
                for u in [0.64, 0.738, 0.831]:
                    x, y, z = fascia(s * u, 0.798 if not tall else 0.744, 0.043)
                    ring(x, y, z, 0.021, 0.041, 0.043, steel)
                    ring(x - 0.016, y, z, 0.013, 0.022, 0.021, led)
                mpatch(
                    [
                        (0.633, 0.172, 0.285),
                        (0.72, 0.158, 0.423),
                        (0.88, 0.212, 0.454),
                        (0.933, 0.275, 0.474),
                    ],
                    dark,
                    0.018,
                )
                mstrip([(0.71, 0.229), (0.864, 0.27), (0.914, 0.395)], steel, 0.015, 0.039)
                mstrip([(0.753, 0.289), (0.855, 0.323)], led, 0.011, 0.041)
        else:
            patch(
                [(-0.92, 0.119, 0.2), (-0.72, 0.065, 0.229), (0.72, 0.065, 0.229), (0.92, 0.119, 0.2)],
                dark,
                0.016,
            )
            strip([(-0.851, 0.457), (-0.57, 0.435), (0.57, 0.435), (0.851, 0.457)], steel, 0.008)
            for s in [-1, 1]:
                if tall or van:
                    patch(
                        [(s * 0.687, 0.49, 0.91), (s * 0.9, 0.465, 0.969), (s * 0.977, 0.582, 0.936)],
                        red,
                        0.022,
                    )
                    strip([(s * 0.705, 0.684), (s * 0.941, 0.684)], led, 0.025, 0.035)
                else:
                    patch(
                        [
                            (s * 0.378, 0.793, 0.883),
                            (s * 0.801, 0.671, 0.932),
                            (s * 0.955, 0.648, 0.918),
                            (s * 0.985, 0.871, 0.912),
                        ],
                        dark,
                        0.022,
                    )
                    strip(
                        [
                            (s * 0.376, 0.827),
                            (s * 0.811, 0.89),
                            (s * 0.945, 0.873),
                            (s * 0.963, 0.719),
                            (s * 0.843, 0.624),
                            (s * 0.63, 0.626),
                        ],
                        red,
                        0.027,
                        0.041,
                    )
                    strip([(s * 0.646, 0.785), (s * 0.874, 0.78)], lens, 0.011, 0.04)
                strip([(s * 0.673, 0.31), (s * 0.888, 0.325)], red, 0.011, 0.026)
        mid = 0.417 if end < 0 else 0.55
        patch([(-0.227, mid - 0.093, mid + 0.094), (0.227, mid - 0.093, mid + 0.094)], dark, 0.046)
        patch([(-0.209, mid - 0.069, mid + 0.069), (0.209, mid - 0.069, mid + 0.069)], alloy, 0.052)
        strip([(-0.94, 0.11), (-0.67, 0.066), (0, 0.059), (0.67, 0.066), (0.94, 0.11)], dark, 0.026, 0.01)
    return (H, length)
