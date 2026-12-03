"""Paints the background of the cask window (CaskScreen): a wine cellar with an oak barrel.

    python3 tools/gen_cask_scene.py            # from menu-mod/, needs Pillow and numpy

Writes textures/cask/scene_{big,small}_{sky,normal}.png and glow.png. A picture covers the window from
(-48, -44) to (224, H+12) in the window's own units and is drawn 3 pixels to a unit, painted at 6 and
shrunk, so edges are smooth. The slots of the chest sit where the game puts them: the cask's rows at
x=8+18*i, y=18+18*r, the bag under them.
"""
import math, os, random, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'assets', 'minehouse-menu', 'textures', 'cask')
F = 6          # painting scale (pixels per unit)
K = 3          # final scale
OX, OY = -48, -44
W = 272
cx = 88.0

def hexc(h): h = h.lstrip('#'); return np.array([int(h[i:i+2], 16) for i in (0, 2, 4)], float)

def noise(h, w, scale, seed, octaves=3):
    """Smooth value noise in 0..1 (h x w)."""
    rng = np.random.default_rng(seed)
    out = np.zeros((h, w)); amp = 1.0; tot = 0
    for o in range(octaves):
        gh, gw = max(2, int(h / scale) + 2), max(2, int(w / scale) + 2)
        g = rng.random((gh, gw))
        im = Image.fromarray((g * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)
        out += np.asarray(im, float) / 255 * amp; tot += amp; amp *= 0.5; scale /= 2
    return out / tot

def paint(rows, sky):
    H = 114 + 18 * rows
    HT = (17 + 18 * rows + 6) + 7 - OY
    pw, ph = W * F, HT * F
    img = np.zeros((ph, pw, 4), float)               # rgba 0..255
    ys, xs = np.mgrid[0:ph, 0:pw]
    X = xs / F + OX + 0.5 / F                         # unit coordinates of every pixel
    Y = ys / F + OY + 0.5 / F
    sy, sh = 17, 18 * rows
    y0 = sy - 26; y1 = sy + sh + 6
    floor = y1 + 4
    bulge = 16 if rows == 3 else 12
    hw = 118.0

    def over(mask, rgb, alpha=1.0):
        a = (mask * alpha)[..., None]
        img[..., :3] = img[..., :3] * (1 - a) + np.asarray(rgb, float) * a
        img[..., 3] = np.maximum(img[..., 3], (mask * alpha) * 255)

    # ---------- the alcove ----------
    top = -40
    u = (X - cx) / 132.0
    archy = top + 34 * (1 - np.sqrt(np.clip(1 - u * u, 0, 1)))
    inside = (np.abs(X - cx) <= 132) & (Y >= archy) & (Y <= y1 + 7)
    ring = (np.abs(X - cx) <= 132) & (Y >= archy - 11) & (Y < archy) | ((np.abs(np.abs(X - cx) - 130) <= 2) & (Y >= -6) & (Y <= y1 + 7))
    # wall: bricks
    bw, bh = 20.0, 9.0
    row = np.floor((Y + 40) / bh)
    off = np.where(row % 2 == 0, 0, bw / 2)
    col = np.floor((X + off) / bw)
    seed = (row * 131 + col * 31) % 997
    tint = 0.80 + 0.35 * ((seed * 7919) % 100) / 100
    fx = ((X + off) / bw) % 1; fy = ((Y + 40) / bh) % 1
    mortar = (fx < 0.045) | (fy < 0.10)
    bev = np.clip(1 - np.minimum(fx - 0.045, 0.2) / 0.2, 0, 1) * 0.0
    brick = np.stack([hexc('#42506b')[i] * tint for i in range(3)], -1)
    n1 = noise(ph, pw, 14, 1)[..., None]
    brick = brick * (0.86 + 0.28 * n1)
    brick = np.where((fy > 0.10)[..., None] & (fy < 0.22)[..., None], brick * 1.18, brick)      # lit top edge
    brick = np.where((fy > 0.86)[..., None], brick * 0.82, brick)
    wall = np.where(mortar[..., None], hexc('#161b28'), brick)
    # vignette and the lantern light
    vig = 1 - 0.55 * np.clip((np.abs(X - cx) / 132) ** 3 + ((Y - 20) / 110) ** 4, 0, 1)
    d2 = (X + 22) ** 2 + (Y - 8) ** 2
    lamp = np.exp(-d2 / (2 * 46 ** 2))
    wall = wall * vig[..., None] * (0.55 + 0.75 * lamp[..., None]) + np.array([255, 150, 60]) * (0.34 * lamp)[..., None]
    over(inside.astype(float), wall)
    # arch stones
    sc = np.floor((X - cx) / 15)
    sfx = ((X - cx) / 15) % 1
    st = 0.85 + 0.22 * ((sc * 7919) % 100) / 100
    stone = np.stack([hexc('#8e98a8')[i] * st for i in range(3)], -1) * (0.9 + 0.2 * n1)
    rr = (archy - Y + 11) / 11.0
    stone = np.where((rr > 0.82)[..., None], stone * 1.2, stone)
    stone = np.where((rr < 0.12)[..., None], stone * 0.62, stone)
    stone = np.where((sfx < 0.06)[..., None], stone * 0.5, stone)
    stone = stone * (0.55 + 0.9 * lamp[..., None] * 0.6 + 0.4)
    over(ring.astype(float), stone)
    # floor
    fl = (Y >= floor) & (Y < y1 + 7) & (np.abs(X - cx) <= 132)
    fcol = hexc('#4a3a2e') * (0.8 + 0.3 * noise(ph, pw, 10, 2)[..., None])
    fcol = np.where((((X + 3) % 22) < 0.7)[..., None], fcol * 0.55, fcol)
    fcol = np.where(((Y - floor) < 1)[..., None], fcol * 1.5, fcol)
    over(fl.astype(float), fcol * (0.6 + 0.6 * lamp[..., None]))
    # shadow of the barrel on the wall and floor
    sh_img = Image.new('L', (pw, ph), 0)
    sd = ImageDraw.Draw(sh_img)
    sd.ellipse([(cx - 118 - OX) * F, (floor - 5 - OY) * F, (cx + 118 - OX) * F, (floor + 6 - OY) * F], fill=170)
    sd.rectangle([(cx - 108 - OX) * F, (y0 + 12 - OY) * F, (cx + 108 - OX) * F, (floor - OY) * F], fill=70)
    sh_img = sh_img.filter(ImageFilter.GaussianBlur(5 * F))
    sh_a = np.asarray(sh_img, float) / 255 * (inside | fl)
    over(sh_a, (4, 4, 10), 0.7)

    # ---------- the cradle ----------
    for fx0 in (4, 130):
        m = (X >= fx0) & (X <= fx0 + 44) & (Y >= y1 - 4 + (np.abs(X - (fx0 + 22)) / 22) * 0) & (Y <= floor + 1)
        g = noise(ph, pw, 3, 5)[..., None]
        wood = hexc('#5a3a1e') * (0.8 + 0.4 * g) * (1.0 + 0.25 * ((floor - Y) / 10)[..., None])
        wood = np.where(((X - fx0) < 1.5)[..., None], wood * 1.35, wood)
        wood = np.where((((Y - y1) % 4) < 0.5)[..., None], wood * 0.7, wood)
        over(m.astype(float), wood)

    # ---------- the barrel (lies on its side: staves run along it, hoops stand across) ----------
    cy = (y0 + y1) / 2
    uu = (X - cx) / hw
    Hh = (y1 - y0) / 2 - bulge * uu * uu
    cap = np.clip((np.abs(X - cx) - (hw - 9)) / 9, 0, 1)
    Hh = Hh * np.sqrt(np.clip(1 - cap * cap, 0, 1))
    v = (Y - cy) / np.maximum(Hh, 1e-3)
    body = (np.abs(X - cx) <= hw) & (np.abs(v) <= 1) & (Hh > 1.5)
    theta = np.arcsin(np.clip(v, -1, 1))
    nz = np.sqrt(np.clip(1 - v * v, 0, 1))
    # lighting: lantern left, soft fill from above
    L = np.array([-0.45, -0.55, 0.70]); L = L / np.linalg.norm(L)
    nx = np.clip((X - cx) / hw, -1, 1) * 0.30
    ndl = np.clip(nx * L[0] + v * L[1] + nz * L[2], 0, 1)
    amb = 0.30
    # staves: equal steps of the angle
    nst = 11
    si = np.floor((theta + math.pi / 2) / (math.pi / nst))
    sfrac = ((theta + math.pi / 2) / (math.pi / nst)) % 1
    srng = (si * 2654435761) % 1000 / 1000
    base = np.stack([hexc('#c88a45')[i] * (0.86 + 0.28 * srng) for i in range(3)], -1)
    base[..., 0] *= 1.0; base[..., 2] *= 0.92
    # grain: long streaks along the barrel, a few knots
    gr = noise(ph, pw, 3.0 * F, 9, 2)
    streak = noise(ph, pw, 1.2 * F, 11, 1)
    gimg = Image.fromarray((streak * 255).astype(np.uint8)).resize((max(1, pw // 14), ph), Image.BILINEAR).resize((pw, ph), Image.BICUBIC)
    streak = np.asarray(gimg, float) / 255
    grain = 0.78 + 0.40 * streak + 0.10 * gr
    wood = base * grain[..., None]
    wood = np.where((sfrac < 0.07)[..., None] | (sfrac > 0.95)[..., None], wood * 0.42, wood)   # gaps between staves
    wood = np.where(((sfrac >= 0.07) & (sfrac < 0.16))[..., None], wood * 1.12, wood)
    light = amb + 0.95 * ndl
    # lantern on the left side warms it
    wl = np.exp(-((X + 22) ** 2 + (Y - 8) ** 2) / (2 * 55 ** 2))
    col = wood * light[..., None] * (0.90 + 0.30 * wl[..., None])
    col = col + np.array([255, 170, 80]) * (0.08 * wl)[..., None] * ndl[..., None]
    # varnish highlight
    Hv = L + np.array([0, 0, 1.0]); Hv = Hv / np.linalg.norm(Hv)
    spec = np.clip(nx * Hv[0] + v * Hv[1] + nz * Hv[2], 0, 1) ** 28
    col = col + np.array([255, 235, 190]) * (0.34 * spec)[..., None] * (grain[..., None] ** 2)
    # shade near the rim
    edge = np.clip(1 - np.abs(v) ** 6, 0, 1)
    col = col * (0.55 + 0.45 * edge)[..., None]
    over(body.astype(float), col)
    # outline
    outl = Image.fromarray((body * 255).astype(np.uint8))
    ol = (np.asarray(outl.filter(ImageFilter.MaxFilter(2 * F // 3 * 2 + 1)), float) / 255 - body)
    over(np.clip(ol, 0, 1), (30, 17, 8), 0.95)
    # hoops
    def hoop(hx, wd):
        m = (np.abs(X - cx) <= hw + 1.5) & (X >= hx) & (X <= hx + wd) & (np.abs(v) <= 1.06) & (Hh > 1.5)
        # steel: strong highlight
        hxn = (X - hx) / wd
        tube = np.sin(np.clip(hxn, 0, 1) * math.pi)
        lt = 0.30 + 0.75 * np.clip(1 - np.abs(hxn - 0.35) * 2.2, 0, 1) + 0.25 * np.clip(ndl, 0, 1)
        steel = hexc('#6f7f9c')[None, None, :] * (lt * (0.55 + 0.45 * tube))[..., None]
        steel = steel + 255 * (0.55 * np.clip(1 - np.abs(hxn - 0.30) * 7, 0, 1))[..., None] * (0.5 + 0.5 * nz)[..., None]
        steel = steel * (0.7 + 0.3 * edge)[..., None]
        over(m.astype(float), steel)
        over((m & ((hxn < 0.06) | (hxn > 0.94))).astype(float), (18, 22, 32), 0.9)
        for ry in (-0.72, -0.30, 0.30, 0.72):
            ryy = cy + ry * (y1 - y0) / 2 * 0.0
        # rivets
        for fr in (-0.78, -0.35, 0.35, 0.78):
            yy = cy + fr * Hh_at(hx + wd / 2)
            r = 1.5
            rm = ((X - (hx + wd / 2)) ** 2 + (Y - yy) ** 2 <= r * r)
            over(rm.astype(float), (210, 220, 240))
            rm2 = ((X - (hx + wd / 2 - 0.5)) ** 2 + (Y - (yy - 0.5)) ** 2 <= 0.7)
            over(rm2.astype(float), (255, 255, 255))
    def Hh_at(x):
        uu_ = (x - cx) / hw
        h_ = (y1 - y0) / 2 - bulge * uu_ * uu_
        c_ = max(0, (abs(x - cx) - (hw - 9)) / 9)
        return h_ * math.sqrt(max(0, 1 - c_ * c_))
    for hx in (-26, -10, 178, 194):
        hoop(hx, 9)

    # ---------- the display window ----------
    sx, sw = 7, 162
    fx0, fy0, fx1, fy1 = sx - 6, sy - 6, sx + sw + 6, sy + sh + 6
    def rrect(x0, y0_, x1, y1_, r):
        mx = (X >= x0) & (X <= x1) & (Y >= y0_) & (Y <= y1_)
        cxm = np.clip(X, x0 + r, x1 - r); cym = np.clip(Y, y0_ + r, y1_ - r)
        return (mx & ((X - cxm) ** 2 + (Y - cym) ** 2 <= r * r)).astype(float)
    # drop shadow
    sm = Image.fromarray((rrect(fx0 - 1, fy0 + 2, fx1 + 1, fy1 + 4, 3) * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(2.5 * F))
    over(np.asarray(sm, float) / 255, (6, 3, 1), 0.65)
    # brass frame with bevel
    fr = rrect(fx0, fy0, fx1, fy1, 3.5)
    t = np.clip((Y - fy0) / (fy1 - fy0), 0, 1)
    brass = hexc('#d9a840')[None, None, :] * (1.15 - 0.55 * t)[..., None]
    brass = brass * (0.88 + 0.22 * noise(ph, pw, 6, 13)[..., None])
    over(fr, brass)
    over(rrect(fx0, fy0, fx1, fy0 + 1.2, 1.2), (255, 244, 190), 0.9)
    over(rrect(fx0 + 0.8, fy0 + 0.8, fx0 + 1.8, fy1 - 0.8, 0.8), (255, 230, 150), 0.5)
    over(rrect(fx0, fy1 - 1.3, fx1, fy1, 1.2), (96, 66, 14), 0.9)
    over(rrect(fx0 + 2.4, fy0 + 2.4, fx1 - 2.4, fy1 - 2.4, 2.2), (60, 38, 10))   # groove
    ix0, iy0, ix1, iy1 = sx - 3, sy - 3, sx + sw + 3, sy + sh + 3
    inner = rrect(ix0, iy0, ix1, iy1, 1.5)
    # the inside of the barrel: warm planks, lit from below by the lantern, dark at the top
    pl = noise(ph, pw, 5, 21)[..., None]
    tt = np.clip((Y - iy0) / (iy1 - iy0), 0, 1)
    ins = hexc('#7a4a20')[None, None, :] * (0.55 + 0.75 * tt)[..., None] * (0.85 + 0.3 * pl)
    ins = np.where((((Y - iy0) % 9) < 0.5)[..., None], ins * 0.6, ins)
    over(inner, ins)
    # soft inner shadow at the edges
    isd = Image.fromarray(((1 - rrect(ix0 + 1, iy0 + 1, ix1 - 1, iy1 - 1, 1.5)) * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(2 * F))
    over(np.asarray(isd, float) / 255 * inner, (8, 4, 1), 0.7)
    # shelves and wells
    for r in range(rows):
        shelf_y = sy + 18 * r + 16
        sm_ = (X >= ix0) & (X <= ix1) & (Y >= shelf_y) & (Y <= shelf_y + 2.4)
        sg = (Y - shelf_y) / 2.4
        sc_ = hexc('#a8742c')[None, None, :] * (1.2 - 0.6 * sg)[..., None] * (0.85 + 0.3 * noise(ph, pw, 4, 30 + r)[..., None])
        over(sm_.astype(float), sc_)
        over(((Y >= shelf_y + 2.4) & (Y <= shelf_y + 5) & (X >= ix0) & (X <= ix1)).astype(float) * (1 - (Y - shelf_y - 2.4) / 2.6).clip(0, 1), (0, 0, 0), 0.45)
        for i in range(9):
            wx = sx + 18 * i + 9
            ell = (((X - wx) / 6.4) ** 2 + ((Y - (shelf_y + 0.9)) / 1.5) ** 2 <= 1)
            over(ell.astype(float), (50, 28, 10), 0.55)
            wellglow = np.exp(-(((X - wx) / 9) ** 2 + ((Y - (sy + 18 * r + 9)) / 10) ** 2))
            over(wellglow * inner, (255, 190, 90), 0.10)
        if r:
            pass
    # glass: two soft diagonal sheens
    for (a0, wd, al) in ((0.18, 0.05, 0.10), (0.30, 0.025, 0.07), (0.72, 0.04, 0.06)):
        dd = ((X - ix0) / (ix1 - ix0) * 0.55 + (Y - iy0) / (iy1 - iy0) * 0.45) - a0
        over((np.clip(1 - np.abs(dd) / wd, 0, 1) * inner), (255, 255, 255), al * 2)
    over(inner * np.clip(1 - (Y - iy0) / 6, 0, 1) * 0.5, (255, 255, 255), 0.07)
    # corner screws
    for (px_, py_) in ((fx0 + 3.2, fy0 + 3.2), (fx1 - 3.2, fy0 + 3.2), (fx0 + 3.2, fy1 - 3.2), (fx1 - 3.2, fy1 - 3.2)):
        over((((X - px_) ** 2 + (Y - py_) ** 2) <= 1.7 ** 2).astype(float), (120, 84, 20))
        over((((X - px_ + 0.3) ** 2 + (Y - py_ + 0.3) ** 2) <= 1.0).astype(float), (255, 236, 160))

    # ---------- the tap ----------
    tx = cx + 34
    over(rrect(tx, y1 - 1, tx + 9, y1 + 5, 1.2), hexc('#d9a840') * 0.85)
    over(rrect(tx, y1 - 1, tx + 9, y1 + 0.8, 0.8), (255, 240, 170), 0.9)
    over(rrect(tx + 2, y1 + 4, tx + 7, y1 + 10, 1.2), hexc('#a8801f'))
    over(rrect(tx + 2, y1 + 4, tx + 3.2, y1 + 10, 0.5), (255, 230, 140), 0.7)
    over(rrect(tx + 0.8, y1 + 2, tx + 8.2, y1 + 3.2, 0.6), (40, 24, 6), 0.7)

    # ---------- the plaque ----------
    pw_, pl_ = 112, int(cx - 56)
    over(rrect(pl_ - 1.5, -15.5, pl_ + pw_ + 1.5, 8.5, 3.2), (14, 8, 2), 0.9)
    pm = rrect(pl_, -14, pl_ + pw_, 7, 2.8)
    tt = np.clip((Y + 14) / 21, 0, 1)
    pb = hexc('#e2b24a')[None, None, :] * (1.12 - 0.5 * tt)[..., None] * (0.9 + 0.2 * noise(ph, pw, 5, 40)[..., None])
    over(pm, pb)
    over(rrect(pl_, -14, pl_ + pw_, -12.6, 1.2), (255, 246, 196), 0.85)
    over(rrect(pl_ + 2.2, -11.8, pl_ + pw_ - 2.2, 4.8, 1.6), (120, 82, 18), 0.5)
    over(rrect(pl_ + 3, -10.8, pl_ + pw_ - 3, 3.8, 1.2), hexc('#d6a43e') * 0.97)
    for (rx, ry) in ((pl_ + 5, -6), (pl_ + pw_ - 5, -6)):
        over((((X - rx) ** 2 + (Y - ry) ** 2) <= 1.9 ** 2).astype(float), (110, 76, 18))
        over((((X - rx + 0.4) ** 2 + (Y - ry + 0.4) ** 2) <= 1.1).astype(float), (255, 244, 190))

    # ---------- the chip: how fast it ages ----------
    cl = pl_ + pw_ + 6; cw = 70
    over(rrect(cl - 1.5, -15.5, cl + cw + 1.5, 8.5, 3.2), (14, 8, 2), 0.9)
    over(rrect(cl, -14, cl + cw, 7, 2.8), hexc('#e2b24a') * 0.85)
    over(rrect(cl + 1.4, -12.6, cl + cw - 1.4, 5.6, 2.0), (30, 20, 12))
    tint_ = np.array([255, 213, 74]) if sky else np.array([110, 231, 154])
    over(rrect(cl + 1.4, -12.6, cl + cw - 1.4, -11.4, 1.0), tint_, 0.55)
    ic = (cl + 9, -3.5)
    if sky:
        gl = np.exp(-(((X - ic[0]) ** 2 + (Y - ic[1]) ** 2) / 22))
        over(gl, (255, 200, 60), 0.55)
        over((((X - ic[0]) ** 2 + (Y - ic[1]) ** 2) <= 3.6 ** 2).astype(float), (255, 224, 110))
        over((((X - ic[0] + 0.8) ** 2 + (Y - ic[1] + 0.8) ** 2) <= 2.2 ** 2).astype(float), (255, 246, 190))
        for a in range(8):
            ax = ic[0] + 6.0 * math.cos(a * math.pi / 4); ay = ic[1] + 6.0 * math.sin(a * math.pi / 4)
            over((((X - ax) ** 2 + (Y - ay) ** 2) <= 0.8 ** 2).astype(float), (255, 214, 90))
    else:
        # a little cellar: arch of stone and a green drop of cool
        arc = ((X - ic[0]) ** 2 / 4.2 ** 2 + (Y - (ic[1] + 1)) ** 2 / 5.2 ** 2 <= 1) & (Y <= ic[1] + 5)
        over(arc.astype(float), (110, 231, 154), 0.9)
        inn = ((X - ic[0]) ** 2 / 2.4 ** 2 + (Y - (ic[1] + 2)) ** 2 / 3.2 ** 2 <= 1) & (Y <= ic[1] + 5)
        over(inn.astype(float), (22, 60, 40))
        over((((X - ic[0] + 1.2) ** 2 + (Y - ic[1] + 1.8) ** 2) <= 0.9).astype(float), (230, 255, 240), 0.8)

    # ---------- the lantern ----------
    lx, ly = -22, 8
    over(((np.abs(X - lx) <= 0.45) & (Y >= -44) & (Y <= ly - 14)).astype(float), (120, 126, 138))
    lbody = rrect(lx - 7, ly - 14, lx + 7, ly + 11, 1.5)
    over(lbody, (36, 22, 8))
    gl = rrect(lx - 5.2, ly - 11.5, lx + 5.2, ly + 8.5, 1.2)
    gg = np.clip(1 - np.sqrt(((X - lx) / 6) ** 2 + ((Y - (ly - 1)) / 11) ** 2), 0, 1)
    flame = np.stack([255 * np.ones_like(gg), 190 + 60 * gg, 80 + 150 * gg ** 2], -1)
    over(gl, flame)
    over(rrect(lx - 1.6, ly - 5, lx + 1.6, ly + 4, 1.2), (255, 245, 200), 0.95)
    for bx in (-5.2, 0, 5.2):
        over(rrect(lx + bx - 0.5, ly - 11.5, lx + bx + 0.5, ly + 8.5, 0.3), (36, 22, 8))
    over(rrect(lx - 8.5, ly - 17, lx + 8.5, ly - 13, 1.2), (60, 40, 14))
    over(rrect(lx - 8.5, ly + 10, lx + 8.5, ly + 14, 1.2), (60, 40, 14))
    over(rrect(lx - 3, ly - 20, lx + 3, ly - 16, 1.5), (60, 40, 14))

    # ---------- finish: gentle grain, to final size ----------
    img[..., :3] = np.clip(img[..., :3], 0, 255)
    im = Image.fromarray(img.astype(np.uint8), 'RGBA')
    # premultiplied-safe downscale
    im = im.resize((W * K, HT * K), Image.LANCZOS)
    return im

def glow_png(path):
    n = 192
    ys, xs = np.mgrid[0:n, 0:n]
    d = np.sqrt((xs - n / 2) ** 2 + (ys - n / 2) ** 2) / (n / 2)
    a = np.clip(1 - d, 0, 1) ** 2.2
    arr = np.zeros((n, n, 4), np.uint8)
    arr[..., 0] = 255; arr[..., 1] = 188; arr[..., 2] = 92
    arr[..., 3] = (a * 255).astype(np.uint8)
    Image.fromarray(arr, 'RGBA').save(path)

def main():
    os.makedirs(OUT, exist_ok=True)
    only = sys.argv[1] if len(sys.argv) > 1 else None
    for rows, name in ((3, 'big'), (1, 'small')):
        for sky in (True, False):
            tag = 'sky' if sky else 'normal'
            if only and only != f'{name}_{tag}':
                continue
            paint(rows, sky).save(os.path.join(OUT, f'scene_{name}_{tag}.png'), optimize=True)
            print('wrote', name, tag)
    glow_png(os.path.join(OUT, 'glow.png'))

main()
