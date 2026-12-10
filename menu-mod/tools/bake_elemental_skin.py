#!/usr/bin/env python3
"""Rasterize the authored first-layer paths. No player textures enter the build."""
import json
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


def generate(path, output):
    authored = json.loads(path.read_text())
    output.mkdir(parents=True, exist_ok=True)
    for slim in (False, True):
        arm = 3 if slim else 4
        overlay = [(32, 0, 8, 8, 8), (16, 32, 8, 12, 4), (40, 32, arm, 12, 4),
                   (48, 48, arm, 12, 4), (0, 48, 4, 12, 4), (0, 32, 4, 12, 4)]
        for theme, name in [('M', 'magma'), ('W', 'wind')]:
            mask = bytearray(64 * 64)
            for limb, faces in authored[theme].items():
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
