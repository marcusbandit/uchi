#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy", "shapely"]
# ///
"""Draws the logo: the katakana u in its three brush strokes, in the order they are written.

1. the tick on top, 2. the drop on the left, 3. the bar that turns at the shoulder and sweeps down,
where the brush runs dry. Everything is drawn on a 1024 square. Usage: assets/make.py
"""
from pathlib import Path

import numpy as np
from shapely import minimum_bounding_circle, minimum_bounding_radius
from shapely.affinity import affine_transform
from shapely.geometry import Polygon
from shapely.ops import unary_union

ROOT = Path(__file__).resolve().parent.parent
INK, BACK = "#0D0E11", "#4DB8FF"


def curve(a, b, c, d, n=240):
    a, b, c, d = (np.array(p, float) for p in (a, b, c, d))
    t = np.linspace(0, 1, n)[:, None]
    return (1 - t) ** 3 * a + 3 * t * (1 - t) ** 2 * b + 3 * t**2 * (1 - t) * c + t**3 * d


def sweep(outer, inner, hairs):
    """The stroke between two edges. Each hair (lane from, lane to, root, tip) leaves the stroke at
    root and narrows to a point at tip, so the gaps between hairs open as thin wedges."""
    n = len(outer)
    k = np.linspace(0, 1, n)

    def at(t, lane):
        o = np.array([np.interp(t, k, outer[:, 0]), np.interp(t, k, outer[:, 1])])
        i = np.array([np.interp(t, k, inner[:, 0]), np.interp(t, k, inner[:, 1])])
        return o + (i - o) * lane

    out = []
    for lo, hi, root, tip in hairs:
        solid = np.linspace(0, root, 160)
        dry = np.linspace(root, tip, 90)[1:]
        u = (dry - root) / (tip - root)
        aim = lo + (hi - lo) * (0.5 + 0.35 * (((lo + hi) / 2) - 0.5))
        side = lambda edge: [at(t, edge) for t in solid] + [at(t, edge + (aim - edge) * v**1.25) for t, v in zip(dry, u)]
        out.append(Polygon(side(lo) + side(hi)[::-1]).buffer(0.25))
    return unary_union(out).buffer(-0.2)


# The way the brush goes through each stroke, filled in by draw().
LINES = []


def draw():
    # A thin gap, as wide as the one in Itadaki's kana, keeps the strokes apart.
    tick = Polygon([*curve((574, 146), (575, 208), (572, 260), (566, 315)), *curve((454, 315), (458, 260), (459, 208), (458, 146))])
    drop = Polygon([*curve((290, 330), (291, 430), (284, 520), (262, 612)), *curve((150, 612), (170, 520), (177, 430), (176, 330))])
    outer = curve((866, 364), (820, 640), (650, 806), (292, 976))
    inner = curve((742, 330), (724, 590), (580, 726), (228, 884))
    hairs = [
        (0.00, 0.20, 0.70, 0.97), (0.18, 0.31, 0.63, 0.83), (0.29, 0.50, 0.73, 1.00), (0.50, 0.60, 0.55, 0.80),
        (0.60, 0.80, 0.66, 0.99), (0.79, 0.88, 0.60, 0.77), (0.86, 1.00, 0.68, 0.91),
    ]
    bar = Polygon([(305, 330), (800, 330), (866, 364), (800, 434), (305, 434)])
    turn = unary_union([bar, sweep(outer, inner, hairs)])
    shapes = [tick, drop, turn]
    x0, y0, x1, y1 = unary_union(shapes).bounds
    dx, dy = 512 - (x0 + x1) / 2, 512 - (y0 + y1) / 2
    middle = (outer + inner) / 2
    lines = [[(516, 120), (510, 340)], [(234, 300), (205, 640)], [(280, 382), (790, 382), *middle[24::12], *middle[-1:]]]
    LINES[:] = [[(x + dx, y + dy) for x, y in line] for line in lines]
    return [affine_transform(s, [1, 0, 0, 1, dx, dy]) for s in shapes]


def path(shape, k=1.0, x=0.0, y=0.0, digits=1):
    shape = shape.simplify(0.15)
    parts = getattr(shape, "geoms", [shape])
    ring = lambda r: "M" + "L".join(f"{px * k + x:.{digits}f} {py * k + y:.{digits}f}" for px, py in list(r.coords)[:-1]) + "Z"
    return "".join(ring(p.exterior) + "".join(ring(h) for h in p.interiors) for p in parts)


def svg(strokes, back=BACK, ink=INK):
    marks = "".join(f'<path fill="{ink}" d="{path(s)}"/>' for s in strokes)
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024"><rect x="14" y="14" width="996" height="996" rx="225" fill="{back}"/>{marks}</svg>\n'


def vector(strokes, dp, view, radius, ink):
    """An Android drawable with the strokes centred in a circle, so no launcher shape cuts them."""
    ring = minimum_bounding_circle(unary_union(strokes))
    k = radius / minimum_bounding_radius(unary_union(strokes))
    x, y = view / 2 - ring.centroid.x * k, view / 2 - ring.centroid.y * k
    paths = "".join(f'    <path android:fillColor="{ink}" android:pathData="{path(s, k, x, y, 2)}" />\n' for s in strokes)
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by assets/make.py -->\n'
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{dp}dp" android:height="{dp}dp" '
        f'android:viewportWidth="{view}" android:viewportHeight="{view}">\n{paths}</vector>\n'
    )


def kotlin(strokes):
    """The strokes and the way the brush goes, for the app to paint them one after another."""
    line = lambda points: "M" + "L".join(f"{x:.0f} {y:.0f}" for x, y in points)
    rows = "".join(f'    "{path(s)}" to\n        "{line(way)}",\n' for s, way in zip(strokes, LINES))
    return (
        "// Made by assets/make.py\npackage com.marcusrosado.uchi.ui\n\n"
        "/** The kana in its three strokes on a 1024 square, each with the way the brush goes. */\n"
        f"internal val KanaStrokes = listOf(\n{rows})\n"
    )


if __name__ == "__main__":
    res = ROOT / "app/src/main/res"
    strokes = draw()
    (ROOT / "assets/logo.svg").write_text(svg(strokes))
    (res / "drawable/ic_front.xml").write_text(vector(strokes, 108, 108, 29.5, INK))
    (res / "drawable/ic_mark.xml").write_text(vector(strokes, 24, 108, 53, "#FFFFFF"))
    (ROOT / "app/src/main/java/com/marcusrosado/uchi/ui/Strokes.kt").write_text(kotlin(strokes))
    (res / "values/colors.xml").write_text(
        f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="icon_back">{BACK}</color>\n</resources>\n'
    )
