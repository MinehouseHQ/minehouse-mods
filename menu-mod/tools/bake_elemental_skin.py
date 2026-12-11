#!/usr/bin/env python3
"""Rasterize the authored first-layer paths. No player textures enter the build."""
import json
import math
import sys
from pathlib import Path


def segment(a, b):
    x, y = map(int, a)
    tx, ty = map(int, b)
    dx, dy = abs(tx - x), -abs(ty - y)
    sx, sy = (1 if tx > x else -1), (1 if ty > y else -1)
    err = dx + dy
    while True:
        yield x, y
        if (x, y) == (tx, ty):
            break
        e = 2 * err
        if e >= dy:
            err += dy
            x += sx
        if e <= dx:
            err += dx
            y += sy


def hash01(*a):
    n = 2166136261
    for v in a:
        n = ((n ^ (v & 0xFFFFFFFF)) * 16777619) & 0xFFFFFFFF
    n ^= n >> 15
    n = (n * 2246822519) & 0xFFFFFFFF
    return ((n ^ (n >> 13)) & 0xFFFF) / 65535.0


def wind_strips(mask, slim, authored):
    """Wind as continuous gust ribbons around every limb.

    The four side faces of a limb are contiguous in the texture, so one wave drawn along that strip
    wraps seamlessly. Each ribbon is broken into gusts of different length, and the pulse phase runs
    along the ribbon so the light travels with the wind. The head's front stays clean (eyes, mouth).
    """
    arm = 3 if slim else 4
    bands = {'head': 1, 'body': 3, 'ra': 2, 'la': 2, 'rl': 2, 'll': 2}
    for limb, count in bands.items():
        u, v, w, h, d, _ = authored['parts'][limb]
        w = arm if limb in ('ra', 'la') else w
        perimeter = 2 * d + 2 * w
        top = v + d
        for band in range(count):
            # evenly spread, never on the very first/last row of the limb
            centre = (band + .5) / count * (h - 1)
            amp = max(.6, h * .09) if limb != 'head' else .8
            waves = 1 if limb in ('ra', 'la', 'rl', 'll') or band % 2 else 2
            phase0 = band * 1.7 + hash01(band, ord(limb[0])) * 3
            pts = []
            for x in range(perimeter):
                y = centre + amp * math.sin(math.tau * (waves * x / perimeter) + phase0)
                pts.append((x, round(y)))
            # gust pattern: runs of 4-8 pixels, gaps of 1-3, offset per ribbon
            x, on = int(hash01(band, 7) * 3), True
            alive = set()
            while x < perimeter + 12:
                run = 4 + int(hash01(band, x, 1) * 5) if on else 1 + int(hash01(band, x, 2) * 3)
                if on:
                    alive.update(range(x, x + run))
                x += run
                on = not on
            prev = None
            for x, y in pts:
                if x not in alive:
                    prev = None
                    continue
                if limb == 'head' and d <= x < d + w:  # the face
                    prev = None
                    continue
                ys = [y] if prev is None else range(min(prev, y), max(prev, y) + 1)
                for yy in ys:
                    yy = min(max(yy, 0), h - 1)
                    px, py = u + x, top + yy
                    mask[py * 64 + px] = 1 + round(((x / perimeter + band * .17) % 1.0) * 216) % 216
                prev = y


def generate(path, output):
    authored = json.loads(path.read_text())
    output.mkdir(parents=True, exist_ok=True)
    for slim in (False, True):
        arm = 3 if slim else 4
        overlay = [(32, 0, 8, 8, 8), (16, 32, 8, 12, 4), (40, 32, arm, 12, 4),
                   (48, 48, arm, 12, 4), (0, 48, 4, 12, 4), (0, 32, 4, 12, 4)]
        for theme, name in [('M', 'magma'), ('W', 'wind')]:
            mask = bytearray(64 * 64)
            if theme == 'W':
                wind_strips(mask, slim, authored)
            for limb, faces in ({} if theme == 'W' else authored[theme]).items():
                u, v, w, h, d, ofs = authored['parts'][limb]
                w = arm if limb in ('ra', 'la') else w
                charts = {'front': (u+d, v+d, w, h), 'right': (u, v+d, d, h),
                          'left': (u+d+w, v+d, d, h), 'back': (u+2*d+w, v+d, w, h),
                          'top': (u+d, v, w, d)}
                for face, strokes in faces.items():
                    ox, oy, fw, fh = charts[face]
                    for stroke in strokes:
                        if w == 4 and limb in ('ra', 'la') and face in ('front', 'back'):
                            stroke = [(round(x*1.5), y) for x, y in stroke]
                        for a, b in zip(stroke, stroke[1:]):
                            for x, y in segment(a, b):
                                if (not 0 <= x < fw or not 0 <= y < fh or
                                        any(px <= ox+x < px+2*pw+2*pd and py <= oy+y < py+ph+pd
                                            for px, py, pw, ph, pd in overlay)):
                                    raise ValueError((name, limb, face, x, y))
                                mask[(oy+y)*64+ox+x] = 1 + round((min(31, ofs+y)/32 - .018*x)*216) % 216
            if not 90 <= sum(bool(x) for x in mask) <= 450:
                raise ValueError(f'Unexpected stroke coverage: {name}')
            (output / f'{name}-{"slim" if slim else "wide"}.mask').write_bytes(mask)


if __name__ == '__main__':
    generate(Path(sys.argv[1]), Path(sys.argv[2]) / 'assets/minehouse-menu/elemental-skin')
