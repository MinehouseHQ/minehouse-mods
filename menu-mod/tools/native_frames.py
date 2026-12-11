"""Expands the 8 imported Magma/Wind keyframes into the smooth 48-frame loop the client plays.

Pure standard library (the CI image has no Pillow). Everything here is deterministic.

Item space: every limb model has its pivot at (8, 8, 8); +Y is up, native limb pixels are 1 unit.
"""
import copy
import math
import struct
import zlib

FRAMES = 48          # 16 ticks x 3 samples
KEYS = 8             # imported keyframes, 6 frames apart
PER_KEY = FRAMES // KEYS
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


def atlas_frames(keys):
    """48 atlases for a loop of len(keys) keyframes."""
    frames = []
    for f in range(FRAMES):
        k, w = divmod(f, PER_KEY)
        frames.append(blend(keys[k % len(keys)], keys[(k + 1) % len(keys)], w / PER_KEY))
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
    if not body:
        inner_is_pos = part.startswith("right")
        if inner_is_pos:
            pos = 0
        else:
            neg = 0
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


def sparks(part, frame, count=3):
    """Small embers lifting off the cuff. Seamless: size is zero at both ends of each lifetime."""
    cx, hw, hd = LIMBS[part]
    leg = part.endswith("leg")
    base = -2.5 if leg else -1.0
    out = []
    for i in range(count):
        phase = (frame / FRAMES + i / count) % 1.0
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


def orbit(model, part, frame, copies):
    """Wisps circle the limb on a rounded rectangle: seamless, always outside the second layer."""
    cx, hw, hd = LIMBS[part]
    hx, hz = hw + JACKET + (BODY_CLEAR if part.startswith("body") else CLEAR) + .05, \
        hd + JACKET + (BODY_CLEAR if part.startswith("body") else CLEAR) + .05
    out = []
    for copy_i in range(copies):
        shift = math.tau * copy_i / copies
        for j, el in enumerate(model["elements"]):
            fx, fy, fz = el["from"]
            tx, ty, tz = el["to"]
            mx, my, mz = (fx + tx) / 2, (fy + ty) / 2, (fz + tz) / 2
            dx, dz = mx - cx, mz - 8.0
            rho = ((abs(dx) / hx) ** N + (abs(dz) / hz) ** N) ** (1 / N) or 1.0
            rho = max(rho, 1.0) + .03 * (j % 4)
            u, v = dx / (rho * hx), dz / (rho * hz)
            t0 = math.atan2(math.copysign(abs(v) ** (N / 2), v), math.copysign(abs(u) ** (N / 2), u))
            t = t0 + shift + math.tau * frame / FRAMES
            ox, oz = _squircle(t, hx * rho, hz * rho)
            bob = .3 * math.sin(math.tau * (frame / FRAMES + (mx * 7 + mz * 3) % 1.0))
            yaw = -(_tangent(t, hx, hz) - _tangent(t0, hx, hz))
            nx, ny, nz = cx + ox, my + bob, 8.0 + oz
            hx2, hy2, hz2 = (tx - fx) / 2, (ty - fy) / 2, (tz - fz) / 2
            new = copy.deepcopy(el)
            new["from"] = [round(nx - hx2, 4), round(ny - hy2, 4), round(nz - hz2, 4)]
            new["to"] = [round(nx + hx2, 4), round(ny + hy2, 4), round(nz + hz2, 4)]
            if abs(yaw) > 1e-6:
                new["rotation"] = {"origin": [round(nx, 4), round(ny, 4), round(nz, 4)],
                                   "x": 0, "y": round(math.degrees(yaw), 3), "z": 0}
            out.append(new)
    return out
