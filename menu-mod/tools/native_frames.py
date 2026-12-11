"""Expands the 8 imported Magma/Wind keyframes into the smooth 48-frame loop the client plays.

Pure standard library (the CI image has no Pillow). Everything here is deterministic.

Item space: every limb model has its pivot at (8, 8, 8); +Y is up, native limb pixels are 1 unit.
"""
import copy
import math
import struct
import zlib

# Magma: 8 imported keyframes cross-fade over 48 ticks, 2 frames per tick.
MAGMA_TICKS, MAGMA_SAMPLES = 48, 2
MAGMA_FRAMES = MAGMA_TICKS * MAGMA_SAMPLES
# Wind: a calm spiral of pale streaks makes one turn in 120 ticks (6 s). Two strands 180 degrees apart
# repeat every 60 ticks, so only that half turn is baked (2 frames per tick) and it loops seamlessly.
WIND_TICKS, WIND_SAMPLES, WIND_COPIES, WIND_TURN_TICKS = 60, 2, 2, 120
WIND_FRAMES = WIND_TICKS * WIND_SAMPLES
GLOW_LUMA = 135      # lava pixels at least this bright also draw full-bright
JACKET = .25         # vanilla second layer inflate, in pixels

# Limb footprint in item space: (centre x, half width, half depth). Z is always centred on 8.
LIMBS = {
    "right_arm": (7.5, 1.5, 2.0), "left_arm": (8.5, 1.5, 2.0),
    "right_arm_wide": (7.0, 2.0, 2.0), "left_arm_wide": (9.0, 2.0, 2.0),
    "right_leg": (8.0, 2.0, 2.0), "left_leg": (8.0, 2.0, 2.0),
    "body": (8.0, 4.0, 2.0), "body_wide": (8.0, 4.0, 2.0),
}
# Pixels the art moves away from the limb so it clears the opaque second layer (and 3D Skin Layers).
# Only the outward side of arms/legs and both sides of the torso: the inner panels already clear it.
CLEAR = .22
BODY_CLEAR = .4
# The inner side (toward the torso / the other leg) sat only .03-.05 px off the second layer: z-fighting.
INNER_CLEAR = {"arm": .08, "leg": .05}
# Bottom of the limb in item space and how far the art reaches below it, past the second layer's .25.
BOTTOM = {"arm": -2.0, "leg": -4.0}
BOTTOM_EXTRA = .3


# ---------- PNG ----------

def read_png(data):
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    pos, idat, header = 8, b"", None
    while pos < len(data):
        n, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + n]
        pos += 12 + n
        if kind == b"IHDR":
            header = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            idat += body
    w, h, depth, color, _, _, interlace = header
    if depth != 8 or color != 6 or interlace:
        raise ValueError("expected an 8-bit RGBA PNG")
    raw = zlib.decompress(idat)
    stride = w * 4
    rows, prev = [], bytearray(stride)
    for y in range(h):
        f = raw[y * (stride + 1)]
        line = bytearray(raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
        for i in range(stride):
            a = line[i - 4] if i >= 4 else 0
            b = prev[i]
            c = prev[i - 4] if i >= 4 else 0
            if f == 1:
                line[i] = (line[i] + a) & 255
            elif f == 2:
                line[i] = (line[i] + b) & 255
            elif f == 3:
                line[i] = (line[i] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if pa <= pb and pa <= pc else b if pb <= pc else c
                line[i] = (line[i] + pred) & 255
        rows.append(line)
        prev = line
    return w, h, [[tuple(r[x * 4:x * 4 + 4]) for x in range(w)] for r in rows]


def write_png(w, h, px):
    raw = b"".join(b"\x00" + b"".join(bytes(p) for p in row) for row in px)

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def luma(p):
    return .3 * p[0] + .59 * p[1] + .11 * p[2]


# ---------- Magma atlases ----------

def blend(a, b, w):
    """Cross-fade two cutout atlases, keeping alpha binary so the item stays a cutout render type."""
    out = []
    for ra, rb in zip(a, b):
        row = []
        for pa, pb in zip(ra, rb):
            alpha = (pa[3] * (1 - w) + pb[3] * w) >= 127.5
            if not alpha:
                row.append((0, 0, 0, 0))
            elif pa[3] and pb[3]:
                row.append(tuple(round(pa[i] * (1 - w) + pb[i] * w) for i in range(3)) + (255,))
            else:
                row.append((pa if pa[3] else pb)[:3] + (255,))
        out.append(row)
    return out


def glow_of(px):
    return [[p if p[3] and luma(p) >= GLOW_LUMA else (0, 0, 0, 0) for p in row] for row in px]


def atlas_frames(keys, count=MAGMA_FRAMES):
    """`count` atlases for a loop through all keyframes, ending one step before the first."""
    frames = []
    for f in range(count):
        k, w = divmod(f * len(keys), count)
        frames.append(blend(keys[k % len(keys)], keys[(k + 1) % len(keys)], w / count))
    return frames


def spark_texture():
    """8x8: hot white-yellow core with an orange rim, used by the rising embers."""
    px = [[(0, 0, 0, 0)] * 8 for _ in range(8)]
    for y in range(8):
        for x in range(8):
            d = max(abs(x - 3.5), abs(y - 3.5))
            if d <= 1:
                px[y][x] = (255, 243, 160, 255)
            elif d <= 2:
                px[y][x] = (255, 160, 40, 255)
    return px


# ---------- shared geometry ----------

def clear_model(model, part):
    """Moves a limb's art outward so it stands clear of the second layer. Inner panels stay put."""
    cx, _, _ = LIMBS[part]
    body = part.startswith("body")
    neg = pos = BODY_CLEAR if body else CLEAR
    kind = "leg" if part.endswith("leg") else "arm"
    if not body:
        inner_is_pos = part.startswith("right")
        if inner_is_pos:
            pos = INNER_CLEAR[kind]
        else:
            neg = INNER_CLEAR[kind]
    out = copy.deepcopy(model)
    for el in out["elements"]:
        for axis, c, dn, dp in ((0, cx, neg, pos), (2, 8.0, CLEAR if not body else BODY_CLEAR, CLEAR if not body else BODY_CLEAR)):
            lo, hi = el["from"][axis], el["to"][axis]
            if lo < c < hi:
                lo, hi = lo - dn, hi + dp
            elif hi <= c:
                lo, hi = lo - dn, hi - dn
            else:
                lo, hi = lo + dp, hi + dp
            el["from"][axis], el["to"][axis] = round(lo, 4), round(hi, 4)
        # Faces lying in the limb's end plane z-fought with the arm itself: reach below it.
        if not body and el["from"][1] <= BOTTOM[kind] + .03:
            el["from"][1] = round(el["from"][1] - BOTTOM_EXTRA, 4)
    return out


def with_glow(model, glow_key, expand=.01):
    """Adds a full-bright duplicate of every face, textured with only the hot pixels."""
    out = copy.deepcopy(model)
    extra = []
    for el in model["elements"]:
        faces = {}
        for name, face in el["faces"].items():
            faces[name] = {**face, "texture": "#" + glow_key}
        grown = {"from": [round(v - expand, 4) for v in el["from"]], "to": [round(v + expand, 4) for v in el["to"]],
                 "shade": False, "light_emission": 15, "faces": faces}
        extra.append(grown)
    out["elements"] = out["elements"] + extra
    return out


def sparks(part, frame, count=3, frames=MAGMA_FRAMES):
    """Small embers lifting off the cuff. Seamless: size is zero at both ends of each lifetime."""
    cx, hw, hd = LIMBS[part]
    leg = part.endswith("leg")
    base = -2.5 if leg else -1.0
    out = []
    for i in range(count):
        phase = (frame / frames + i / count) % 1.0
        size = .55 * math.sin(math.pi * phase) ** .8
        if size < .12:
            continue
        ang = math.tau * (i / count) + 1.7 * phase + (.6 if leg else 0)
        px = cx + (hw + .75) * math.copysign(abs(math.cos(ang)) ** .5, math.cos(ang))
        pz = 8 + (hd + .75) * math.copysign(abs(math.sin(ang)) ** .5, math.sin(ang))
        py = base + 7.5 * phase
        h = size / 2
        face = {"uv": [0, 0, 8, 8], "texture": "#spark"}
        out.append({"from": [round(px - h, 4), round(py - h, 4), round(pz - h, 4)],
                    "to": [round(px + h, 4), round(py + h, 4), round(pz + h, 4)],
                    "shade": False, "light_emission": 15,
                    "faces": {n: dict(face) for n in ("north", "south", "east", "west", "up", "down")}})
    return out


# ---------- Wind orbits ----------

N = 8  # superellipse exponent: nearly square corners, so the wisps never cut into the jacket


def _squircle(t, hx, hz):
    c, s = math.cos(t), math.sin(t)
    return hx * math.copysign(abs(c) ** (2 / N), c), hz * math.copysign(abs(s) ** (2 / N), s)


def _tangent(t, hx, hz):
    e = 1e-3
    x0, z0 = _squircle(t - e, hx, hz)
    x1, z1 = _squircle(t + e, hx, hz)
    return math.atan2(z1 - z0, x1 - x0)


# Vertical span the Wind spiral climbs, in item space: the whole arm / leg, the lower torso.
WIND_SPAN = {"arm": (-1.6, 9.6), "leg": (-3.6, 7.6), "body": (0.0, 9.0)}


def _extent(part):
    return WIND_SPAN["body" if part.startswith("body") else "leg" if part.endswith("leg") else "arm"]


def _wind_el(x, y, z, length, h, thick, yaw):
    el = {"from": [round(x - length / 2, 4), round(y - h / 2, 4), round(z - thick / 2, 4)],
          "to": [round(x + length / 2, 4), round(y + h / 2, 4), round(z + thick / 2, 4)], "shade": False,
          "faces": {n: {"uv": [0, 0, 8, 8], "texture": "#gust"} for n in ("north", "south", "east", "west", "up", "down")}}
    if abs(yaw) > 1e-6:
        el["rotation"] = {"origin": [round(x, 4), round(y, 4), round(z, 4)], "x": 0, "y": round(yaw, 3), "z": 0}
    return el


def orbit(model, part, frame, copies=WIND_COPIES):
    """A slow spiral of pale streaks winds up the limb like a vanilla wind charge, with soft puffs drifting up.

    Always outside the second layer. Every strand repeats after 1/copies of a turn, so WIND_FRAMES loops.
    """
    cx, hw, hd = LIMBS[part]
    body = part.startswith("body")
    pad = JACKET + (BODY_CLEAR if body else CLEAR) + .35
    hx, hz = hw + pad, hd + pad
    lo, hi = _extent(part)
    turn = math.tau * frame / (WIND_TURN_TICKS * WIND_SAMPLES)
    loop = frame / WIND_FRAMES
    per = 11 if not body else 14
    out = []
    for strand in range(copies):
        for k in range(per):
            p = k / (per - 1)
            # thin out at both ends so the strand fades instead of ending in a stub
            env = math.sin(math.pi * p) ** .6
            if env < .25:
                continue
            t = turn + math.tau * strand / copies + p * 3.1
            ox, oz = _squircle(t, hx, hz)
            yaw = -_tangent(t, hx, hz)
            y = lo + (hi - lo) * p + .25 * math.sin(math.tau * (loop + p))
            out.append(_wind_el(cx + ox, y, 8.0 + oz, 2.6 * env + .6, .5, .35, math.degrees(yaw)))
    # four soft puffs rise and fade on their own phase
    for i in range(4):
        ph = (loop + i / 4) % 1.0
        size = .8 * math.sin(math.pi * ph) ** .9
        if size < .15:
            continue
        t = i * math.tau / 4 + 1.0 + .5 * math.sin(math.tau * loop)
        ox, oz = _squircle(t, hx + .2, hz + .2)
        out.append(_wind_el(cx + ox, lo + (hi - lo) * ph, 8.0 + oz, size, size, size, 0))
    return out


# ---------- Footprints ----------
TREAD_TICKS = 36     # 1.8 s on the ground
TREAD_FRAMES = 36    # one baked frame per tick, the renderer picks by age + partial tick
_HEAT = ((255, 246, 190), (255, 190, 60), (230, 100, 25), (150, 45, 20), (80, 32, 24), (46, 32, 30))
_BAYER = ((0, 8, 2, 10), (12, 4, 14, 6), (3, 11, 1, 9), (15, 7, 13, 5))


def _ramp(x):
    """0 = molten white-yellow, 1 = cold basalt."""
    x = min(max(x, 0.0), 1.0) * (len(_HEAT) - 1)
    i = min(int(x), len(_HEAT) - 2)
    w = x - i
    return tuple(round(_HEAT[i][c] * (1 - w) + _HEAT[i + 1][c] * w) for c in range(3))


def _noise(x, y, seed=0):
    n = (x * 374761393 + y * 668265263 + seed * 1274126177) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 255) / 255.0


def _foot_mask():
    """16x16, +v (rows) = toe direction. Returns {(x, y)}: sole outline."""
    cells = set()
    for y in range(16):
        for x in range(16):
            ball = ((x - 7.5) / 4.1) ** 2 + ((y - 10.6) / 4.6) ** 2 <= 1
            arch = 5 <= x <= 9.5 and 5.5 <= y <= 8
            heel = ((x - 7.6) / 3.0) ** 2 + ((y - 3.2) / 3.0) ** 2 <= 1
            toe = ((x - 5.0) / 1.3) ** 2 + ((y - 14.6) / 1.2) ** 2 <= 1 or ((x - 8.2) / 1.5) ** 2 + ((y - 14.9) / 1.2) ** 2 <= 1 \
                or ((x - 11.0) / 1.2) ** 2 + ((y - 13.8) / 1.1) ** 2 <= 1
            if ball or arch or heel or toe:
                cells.add((x, y))
    return cells


_FOOT = _foot_mask()
_CRACKS = {c for c in _FOOT if _noise(c[0], c[1], 3) > .72 or (c[0] + c[1] * 2) % 7 == 0 and _noise(c[0], c[1], 9) > .3}


def magma_print(frame):
    """16x16 RGBA of a scorched footprint that cools over TREAD_FRAMES (cutout: alpha 0 or 255)."""
    t = frame / (TREAD_FRAMES - 1)
    out = [[(0, 0, 0, 0)] * 16 for _ in range(16)]
    for (x, y) in _FOOT:
        edge = any((x + dx, y + dy) not in _FOOT for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        rock = 26 + int(22 * _noise(x, y, 1))
        base = (rock + 10, rock, rock - 4)
        if (x, y) in _CRACKS or edge:
            heat = t * 1.15 + (.12 if edge and (x, y) not in _CRACKS else 0) + .1 * _noise(x, y, 5)
            col = _ramp(heat)
        else:
            glow = max(0.0, 1.0 - t * 2.2) * .35
            col = tuple(round(base[i] + (_ramp(.25)[i] - base[i]) * glow) for i in range(3))
        # fade out over the last quarter with an ordered dither, alpha stays binary
        fade = max(0.0, (t - .72) / .28)
        if fade and _BAYER[y % 4][x % 4] / 16.0 < fade:
            continue
        out[y][x] = col + (255,)
    return out


def magma_step(frame):
    t = frame / (TREAD_FRAMES - 1)
    face = {"up": {"uv": [0, 0, 16, 16], "texture": "#print"}}
    elements = [{"from": [4, 8.02, 4], "to": [12, 8.07, 12], "shade": False, "faces": face}]
    # a glowing copy for the hot phase
    if t < .6:
        elements.append({"from": [4, 8.03, 4], "to": [12, 8.08, 12], "shade": False, "light_emission": 15,
                         "faces": {"up": {"uv": [0, 0, 16, 16], "texture": "#hot"}}})
    # shock ring in the first moments
    if frame < 8:
        r = 1.5 + frame * .75
        size = .7 * (1 - frame / 8)
        for k in range(12):
            a = math.tau * k / 12
            x, z = 8 + r * math.cos(a), 8 + r * math.sin(a)
            elements.append(_cube(x, 8.15 + .1 * frame, z, size, "spark"))
    # embers thrown up and out
    for k in range(7):
        start = k * 2
        age = frame - start
        if age < 0 or age > 18:
            continue
        a = math.tau * (k * .382 + .1)
        speed = .22 + .1 * _noise(k, 4, 2)
        r = 1.0 + speed * age * 2.2
        x, z = 8 + r * math.cos(a), 8 + r * math.sin(a)
        y = 8.2 + .55 * age - .016 * age * age
        elements.append(_cube(x, y, z, .55 * (1 - age / 18) ** .8, "spark"))
    return {"textures": {"print": None, "hot": None, "spark": None, "particle": "#print"}, "elements": [e for e in elements if e]}


def _cube(x, y, z, size, tex):
    if size < .1:
        return None
    h = size / 2
    face = {"uv": [0, 0, 8, 8], "texture": "#" + tex}
    return {"from": [round(x - h, 4), round(y - h, 4), round(z - h, 4)], "to": [round(x + h, 4), round(y + h, 4), round(z + h, 4)],
            "shade": False, "light_emission": 15, "faces": {n: dict(face) for n in ("north", "south", "east", "west", "up", "down")}}


def gust_texture():
    """8x8 pale gust tile like the vanilla wind charge: near-white streaks over a soft grey-blue base."""
    px = []
    for y in range(8):
        row = []
        for x in range(8):
            streak = (x + 2 * y) % 8 in (0, 1, 2)
            base = (236, 244, 250) if streak else (196, 214, 232)
            if y == 0:
                base = (255, 255, 255)
            row.append(base + (255,))
        px.append(row)
    return px


def wind_step(frame):
    t = frame / (TREAD_FRAMES - 1)
    fade = (1 - t) ** .6
    elements = []
    # three expanding, rising rings of slabs, each turning its own way
    for ring, (r0, lift, spin, count) in enumerate(((.7, 1.4, 1, 6), (1.1, 2.4, -1, 7), (1.5, 3.4, 1, 8))):
        r = r0 * (1 + .9 * t)
        y = 8.25 + lift * t * (1 + ring * .25)
        for k in range(count):
            a = math.tau * k / count + spin * 2.4 * t + ring
            x, z = 8 + r * math.cos(a), 8 + r * math.sin(a)
            length, thick = (math.tau * r / count) * .7, .3 * fade
            if thick < .1:
                continue
            h = .35 * fade
            yaw = -math.degrees(a + math.pi / 2)
            el = {"from": [round(x - length / 2, 4), round(y - h / 2, 4), round(z - thick / 2, 4)],
                  "to": [round(x + length / 2, 4), round(y + h / 2, 4), round(z + thick / 2, 4)], "shade": False,
                  "rotation": {"origin": [round(x, 4), round(y, 4), round(z, 4)], "x": 0, "y": round(yaw, 3), "z": 0},
                  "faces": {n: {"uv": [0, 0, 8, 8], "texture": "#gust"} for n in ("north", "south", "east", "west", "up", "down")}}
            elements.append(el)
    # a twisting column in the middle
    for k in range(9):
        p = (k / 9 + t * .8) % 1.0
        a = math.tau * (k * .37) + 5 * t
        r = .5 + .8 * p
        size = .5 * (1 - p) * fade
        if size < .12:
            continue
        elements.append(_gust_cube(8 + r * math.cos(a), 8.3 + 4.5 * p, 8 + r * math.sin(a), size))
    elements.append(_gust_cube(8, 8.1, 8, .12))  # never an empty model
    return {"textures": {"gust": None, "particle": "#gust"}, "elements": elements}


def _gust_cube(x, y, z, size):
    h = size / 2
    return {"from": [round(x - h, 4), round(y - h, 4), round(z - h, 4)], "to": [round(x + h, 4), round(y + h, 4), round(z + h, 4)],
            "shade": False, "faces": {n: {"uv": [0, 0, 8, 8], "texture": "#gust"} for n in ("north", "south", "east", "west", "up", "down")}}
