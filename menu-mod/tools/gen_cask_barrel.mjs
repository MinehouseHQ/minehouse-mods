// Paints the cask window (CaskScreen): the head of a barrel seen from the front, Minecraft pixel art (1 pixel to a unit).
//     node tools/gen_cask_barrel.mjs [preview.png]        (from menu-mod/, needs only Node)
// The places of the slots here must be the ones CaskScreen.place() gives them.
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const OUT = path.join(import.meta.dirname, '..', 'src', 'main', 'resources', 'assets', 'minehouse-menu', 'textures', 'cask');
const W = 176, CX = 88;
// the picture is wider than the window: this much of the cellar shows on each side of it
const SIDE = 40, PW = W + 2 * SIDE;
const hex = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16));

function png(file, w, h, data) {
	const raw = Buffer.alloc((w * 4 + 1) * h);
	for (let y = 0; y < h; y++) data.copy(raw, y * (w * 4 + 1) + 1, y * w * 4, (y + 1) * w * 4);
	const chunk = (type, body) => {
		const b = Buffer.concat([Buffer.from(type), body]);
		const out = Buffer.alloc(b.length + 8);
		out.writeUInt32BE(body.length, 0);
		b.copy(out, 4);
		out.writeUInt32BE(zlib.crc32(b), b.length + 4);
		return out;
	};
	const head = Buffer.alloc(13);
	head.writeUInt32BE(w, 0);
	head.writeUInt32BE(h, 4);
	head[8] = 8;
	head[9] = 6;
	fs.writeFileSync(file, Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', head), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]));
}

function readPng(file) {
	const b = fs.readFileSync(file);
	let o = 8, w, h, depth, type, plte, trns;
	const idat = [];
	while (o < b.length) {
		const n = b.readUInt32BE(o), t = b.toString('latin1', o + 4, o + 8), d = b.subarray(o + 8, o + 8 + n);
		if (t === 'IHDR') [w, h, depth, type] = [d.readUInt32BE(0), d.readUInt32BE(4), d[8], d[9]];
		if (t === 'PLTE') plte = d;
		if (t === 'tRNS') trns = d;
		if (t === 'IDAT') idat.push(d);
		o += n + 12;
	}
	const channels = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 }[type];
	const line = Math.ceil(w * channels * depth / 8), step = Math.max(1, channels * depth / 8);
	const raw = zlib.inflateSync(Buffer.concat(idat));
	const rows = Buffer.alloc(line * h);
	for (let y = 0; y < h; y++) {
		const filter = raw[y * (line + 1)];
		for (let x = 0; x < line; x++) {
			const A = x >= step ? rows[y * line + x - step] : 0, B = y ? rows[(y - 1) * line + x] : 0, C = x >= step && y ? rows[(y - 1) * line + x - step] : 0;
			const p = A + B - C, pa = Math.abs(p - A), pb = Math.abs(p - B), pc = Math.abs(p - C);
			const add = [0, A, B, (A + B) >> 1, pa <= pb && pa <= pc ? A : pb <= pc ? B : C][filter];
			rows[y * line + x] = (raw[y * (line + 1) + 1 + x] + add) & 255;
		}
	}
	return (x, y) => {
		const at = y * line;
		if (type === 3 || type === 0) {
			const v = (rows[at + Math.floor(x * depth / 8)] >> (8 - depth - (x * depth) % 8)) & ((1 << depth) - 1);
			if (type === 0) { const g = Math.round(v * 255 / ((1 << depth) - 1)); return [g, g, g, 255]; }
			return [plte[v * 3], plte[v * 3 + 1], plte[v * 3 + 2], trns && v < trns.length ? trns[v] : 255];
		}
		const p = rows.subarray(at + x * channels, at + x * channels + channels);
		return type === 6 ? [...p] : type === 4 ? [p[0], p[0], p[0], p[1]] : [...p, 255];
	};
}

function canvas(w, h) {
	const data = Buffer.alloc(w * h * 4);
	const put = (x, y, c) => {
		if (x >= 0 && y >= 0 && x < w && y < h) data.set([...(typeof c === 'string' ? hex(c) : c), 255], (y * w + x) * 4);
	};
	const rect = (x, y, rw, rh, c) => {
		for (let j = y; j < y + rh; j++) for (let i = x; i < x + rw; i++) put(i, j, c);
	};
	return { w, h, data, put, rect };
}

// the same speckle every run
const rnd = (x, y, s = 0) => {
	let n = (x * 374761393 + y * 668265263 + s * 1442695041) | 0;
	n = Math.imul(n ^ (n >>> 13), 1274126177);
	return ((n ^ (n >>> 16)) >>> 0) / 4294967296;
};
const pick = (list, x, y, s) => list[Math.floor(rnd(x, y, s) * list.length)];

export const LAYOUT = {
	small: { r: 56, cy: 62, rows: [3, 3, 3], pitchY: 20 },
	big: { r: 72, cy: 78, rows: [5, 6, 5, 6, 5], pitchY: 18 },
};


const OUTLINE = '#1c140a';

function cellar(c, H) {
	// stone bricks, darker toward the edges, warm round the lanterns
	for (let y = 0; y < H; y++) {
		for (let x = -SIDE; x < W + SIDE; x++) {
			const row = Math.floor(y / 10), bx = x + SIDE + (row % 2) * 10, id = Math.floor(bx / 20);
			let col = pick(['#5b5b60', '#55555a', '#626267', '#505055'], x >> 1, y >> 1, id * 7 + row);
			if (y % 10 === 9 || bx % 20 === 19) col = '#2e2e33';
			else if (y % 10 === 0 || bx % 20 === 0) col = '#75757b';
			if (rnd(id, row, 11) < 0.14 && y % 10 > 5 && rnd(x, y, 12) < 0.55) col = pick(['#4d6b34', '#5d7d3c'], x, y, 13);
			const lamp = Math.max(0, 1 - Math.min(Math.hypot(x + 24, y - 52), Math.hypot(x - 200, y - 52)) / 62);
			const dark = 0.5 + 0.28 * (1 - Math.abs(x - CX) / 130) - 0.12 * (1 - y / H);
			const [r, g, b] = hex(col);
			c.put(x, y, [Math.min(255, r * (dark + lamp * 0.75)), Math.min(255, g * (dark + lamp * 0.5)), Math.min(255, b * (dark + lamp * 0.2))].map(Math.round));
		}
	}
	// oak log posts and the beam over them, a plank floor
	const log = (x0, y0, w, h, upright) => {
		c.rect(x0, y0, w, h, OUTLINE);
		for (let y = y0 + 1; y < y0 + h - 1; y++) {
			for (let x = x0 + 1; x < x0 + w - 1; x++) {
				const across = upright ? x - x0 : y - y0;
				let col = pick(['#6b5030', '#5d4529', '#755935'], upright ? x : x >> 3, upright ? y >> 3 : y, 21);
				if (across === 1) col = '#8a6b40';
				if (across === (upright ? w : h) - 2) col = '#3f2e1a';
				c.put(x, y, col);
			}
		}
	};
	log(-SIDE, 0, 9, H, true);
	log(W + SIDE - 9, 0, 9, H, true);
	log(-SIDE, 0, PW, 8, false);
	for (let y = H - 7; y < H; y++) {
		for (let x = -SIDE; x < W + SIDE; x++) {
			let col = pick(['#5a4426', '#4c3920', '#654d2c'], x >> 3, y, 31);
			if (y === H - 7) col = '#8a6b40';
			if ((x + SIDE) % 24 === 0) col = '#2b1f10';
			c.put(x, y, col);
		}
	}
	// cobwebs in the corners
	for (const [x0, dir] of [[-SIDE + 9, 1], [W + SIDE - 10, -1]]) {
		for (let i = 0; i < 18; i++) {
			c.put(x0 + dir * i, 8 + i, '#b9bcc2');
			if (i < 14) c.put(x0 + dir * i, 8, '#9a9da4');
			if (i < 14) c.put(x0, 8 + i, '#9a9da4');
		}
		for (const r of [7, 12]) for (let i = 0; i <= r; i++) c.put(x0 + dir * i, 8 + r - Math.round(i * 0.4) - Math.round((r - i) * 0), i % 2 ? '#8b8e95' : '#a9acb3');
	}
}

function lantern(c, x) {
	for (let y = 8; y < 42; y++) c.put(x + (y % 4 < 2 ? 0 : 1), y, y % 2 ? '#2a2d33' : '#6a6f7a');
	c.rect(x - 2, 42, 6, 3, '#23262b');
	c.rect(x - 5, 45, 12, 16, '#23262b');
	c.rect(x - 4, 46, 10, 1, '#7b818d');
	c.rect(x - 3, 48, 8, 10, '#ffb43a');
	c.rect(x - 2, 50, 6, 7, '#ffd86a');
	c.rect(x - 1, 52, 4, 4, '#fff3b8');
	c.rect(x - 3, 48, 1, 10, '#c9791f');
	c.rect(x + 4, 48, 1, 10, '#c9791f');
	c.rect(x - 4, 59, 10, 1, '#4b505a');
}

// The potions on the shelves are the game's own items, drawn by CaskScreen: [x, y of the shelf, item, colour].
// The same list is in CaskScreen.POTIONS; here it only serves the preview.
const POTIONS = [
	[-33, 82, 'potion', '#b0356f'], [-24, 82, 'splash_potion', '#4aa86a'], [-15, 82, 'potion', '#e08a1f'],
	[179, 76, 'potion', '#d83a4a'], [188, 76, 'lingering_potion', '#e0c030'], [197, 76, 'potion', '#3f76e4'],
];
// only the large cask is tall enough for a second row
const MORE_POTIONS = [
	[-31, 112, 'splash_potion', '#8a4be0'], [-19, 112, 'potion', '#35c4c0'],
	[181, 106, 'potion', '#f070b0'], [193, 106, 'splash_potion', '#9be04a'],
];

// a bunch hung from the beam to dry: leaves or cones on a string
function bunch(c, x, colours, seed) {
	for (let y = 8; y < 15; y++) c.put(x, y, '#c9b27a');
	c.rect(x - 2, 14, 5, 2, '#6b3f1f');
	const half = [2, 3, 4, 5, 5, 6, 5, 6, 5, 4, 3, 2];
	half.forEach((h, j) => {
		for (let i = -h; i <= h; i++) {
			if (Math.abs(i) === h && rnd(i, j, seed) < 0.5) continue;
			c.put(x + i, 16 + j, Math.abs(i) === h || j === half.length - 1 ? OUTLINE : pick(colours, x + i, j, seed));
		}
	});
}

function crate(c, x, y) {
	c.rect(x, y, 18, 14, OUTLINE);
	c.rect(x + 1, y + 1, 16, 12, '#8a6b40');
	for (const j of [4, 8]) c.rect(x + 1, y + j, 16, 1, '#4a3620');
	for (const i of [1, 15]) c.rect(x + i, y + 1, 2, 12, '#a28250');
	for (const i of [2, 7, 12]) {
		c.rect(x + i, y - 4, 4, 4, '#b3262b');
		c.rect(x + i + 1, y - 3, 1, 1, '#ff8a7a');
		c.put(x + i + 2, y - 5, '#4d6b34');
	}
}

function sheaf(c, x, y) {
	for (let i = 0; i < 7; i++) {
		const lean = i - 3;
		for (let j = 0; j < 22; j++) c.put(x + 6 + Math.round(lean * Math.abs(j - 11) / 7), y + 4 + j, j % 3 ? '#d9b44a' : '#a8842c');
		const hx = x + 6 + Math.round(lean * 11 / 7);
		for (let j = 0; j < 6; j++) c.rect(hx - (j % 2), y + j - Math.abs(lean) % 2, 2, 1, j % 2 ? '#f0d070' : '#c89c30');
	}
	c.rect(x + 3, y + 14, 7, 3, '#7a2e22');
}

function mug(c, x, y) {
	c.rect(x, y, 10, 12, OUTLINE);
	c.rect(x + 1, y + 1, 8, 10, '#9f7a45');
	for (const j of [3, 8]) c.rect(x + 1, y + j, 8, 1, '#b8b8b8');
	c.rect(x + 10, y + 3, 3, 7, OUTLINE);
	c.rect(x + 10, y + 5, 1, 3, '#9f7a45');
	for (const [dx, dy, w] of [[0, -2, 10], [1, -4, 4], [6, -3, 3], [7, 0, 2]]) c.rect(x + dx, y + dy, w, 2, '#fff6dc');
}

function candle(c, x, y) {
	c.rect(x - 4, y - 2, 10, 2, '#3a3a3a');
	c.rect(x - 1, y - 8, 4, 6, '#e8dcb8');
	c.rect(x + 2, y - 8, 1, 6, '#b8a880');
	c.rect(x - 1, y - 5, 1, 3, '#fff6dc');
	c.put(x, y - 9, '#2b1f10');
}

function shelf(c, x, y) {
	c.rect(x, y, 26, 5, OUTLINE);
	c.rect(x + 1, y + 1, 24, 2, '#a28250');
	c.rect(x + 1, y + 3, 24, 1, '#6b5030');
	for (const bx of [x + 3, x + 21]) c.rect(bx, y + 5, 2, 4, '#3a3a3a');
}

function keg(c, x, y) {
	c.rect(x, y, 22, 24, OUTLINE);
	for (let i = 1; i < 21; i++) {
		const col = i % 5 === 0 ? '#4a3620' : i < 7 ? '#9f7a45' : i < 15 ? '#876638' : '#6b5030';
		c.rect(x + i, y + 1, 1, 22, col);
	}
	for (const hy of [4, 17]) {
		c.rect(x, y + hy, 22, 3, '#6e6e6e');
		c.rect(x + 1, y + hy, 20, 1, '#c8c8c8');
	}
	c.rect(x + 2, y, 18, 1, '#b8945f');
}

function sack(c, x, y) {
	const rows = [[7, 6], [8, 4], [6, 8], [3, 14], [2, 16], [1, 18], [0, 20], [0, 20], [0, 20], [0, 20], [1, 18], [2, 16]];
	rows.forEach(([dx, w], j) => {
		c.rect(x + dx, y + j * 2, w, 2, OUTLINE);
		for (let i = 1; i < w - 1; i++) for (let k = 0; k < 2; k++) c.put(x + dx + i, y + j * 2 + k, pick(['#b59a6a', '#a68b5c', '#c2a878'], x + i, y + j * 2 + k, 41));
	});
	c.rect(x + 6, y + 4, 8, 1, '#6b3f1f');
	for (const [dx, dy] of [[-3, 22], [22, 23], [24, 22], [-6, 23]]) c.rect(x + dx, y + dy, 2, 1, '#e0c060');
}

export function slots({ cy, rows, pitchY }) {
	return rows.flatMap((n, r) => Array.from({ length: n }, (_, i) => [CX - n * 10 + i * 20 + 2, cy + (r - (rows.length - 1) / 2) * pitchY - 8]));
}

const OAK = ['#b8945f', '#af8f58', '#a28250', '#b8945f', '#9f844d'];
const SPRUCE = ['#735431', '#6b4e2e', '#7a5a34', '#664a2b'];
const IRON = ['#a8a8a8', '#9a9a9a', '#b4b4b4'];

function paint(name, sky) {
	const L = LAYOUT[name];
	const H = L.cy + L.r + 2;
	const full = canvas(PW, H);
	// drawing in the window's own places: x = 0 is the window's left edge
	const c = { put: (x, y, col) => full.put(x + SIDE, y, col), rect: (x, y, w, h, col) => full.rect(x + SIDE, y, w, h, col) };
	const { r: R, cy } = L;
	const dist = (x, y) => Math.hypot(x + 0.5 - CX, y + 0.5 - cy);

	cellar(c, H);
	lantern(c, -25);
	lantern(c, 199);
	bunch(c, -4, ['#5d7d3c', '#76964a', '#4d6b34', '#b48ad0'], 61);
	bunch(c, 182, ['#a8c040', '#8aa832', '#c4d85a'], 62);
	// chalk tallies on the wall: how many casks have been laid down
	for (let g = 0; g < 2; g++) {
		for (let i = 0; i < 4; i++) c.rect(162 + g * 11 + i * 2, 45 + (i % 2), 1, 8, '#c9ccd2');
		if (!g) for (let i = 0; i < 9; i++) c.put(161 + i, 52 - Math.round(i * 0.7), '#e8eaee');
	}
	// iron corners where the posts meet the beam
	for (const x of [-SIDE, W + SIDE - 14]) {
		c.rect(x, 0, 14, 8, '#3a3d44');
		c.rect(x + 1, 1, 12, 1, '#7b818d');
		for (const i of [3, 10]) c.rect(x + i, 3, 2, 2, '#c8ccd4');
	}
	shelf(c, -31, 82);
	shelf(c, 181, 76);
	if (name === 'big') {
		shelf(c, -31, 112);
		shelf(c, 181, 106);
	}
	sheaf(c, 164, H - 33);
	crate(c, -8, H - 21);
	sack(c, -29, H - 28);
	keg(c, 184, H - 29);
	candle(c, 194, H - 29);
	mug(c, 170, H - 19);
	// straw on the floor
	for (let i = 0; i < 60; i++) {
		const x = -SIDE + 9 + Math.floor(rnd(i, 3, 71) * (PW - 22)), y = H - 6 + Math.floor(rnd(i, 4, 72) * 4);
		c.rect(x, y, 2 + (i % 3), 1, i % 2 ? '#d9b44a' : '#a8842c');
	}
	// the barrel's shadow on the wall
	for (let y = 0; y < H - 7; y++) {
		for (let x = -SIDE; x < W + SIDE; x++) {
			const d = Math.hypot(x - 3.5 - CX, y - 3.5 - cy);
			if (d <= R + 2 && Math.hypot(x + 0.5 - CX, y + 0.5 - cy) > R) {
				const o = (y * PW + x + SIDE) * 4;
				for (let k = 0; k < 3; k++) full.data[o + k] *= 0.45;
			}
		}
	}
	// stand: two log feet under the barrel
	for (const x0 of [CX - R + 2, CX + R - 24]) {
		c.rect(x0, H - 14, 22, 14, '#2b1f10');
		for (let y = H - 13; y < H - 1; y++) for (let x = x0 + 1; x < x0 + 21; x++) c.put(x, y, pick(['#4c3920', '#5a4426', '#43321c'], x >> 2, y, 3));
	}
	// the head: outline, dark staves round it, iron hoop, oak planks inside
	for (let y = 0; y < H; y++) {
		for (let x = 0; x < W; x++) {
			const d = dist(x, y);
			if (d > R) continue;
			const light = x + y < CX + cy;
			if (d > R - 1) c.put(x, y, '#2b1f10');
			else if (d > R - 3) c.put(x, y, pick(SPRUCE, x >> 1, y >> 1, 1));
			else if (d > R - 6) c.put(x, y, d > R - 4 ? (light ? '#e0e0e0' : '#6e6e6e') : d > R - 5 ? pick(IRON, x, y, 2) : (light ? '#7c7c7c' : '#565656'));
			else if (d > R - 7) c.put(x, y, '#4a3620');
			else {
				const plank = Math.floor((x - CX + 80) / 16);
				const seam = (x - CX + 80) % 16;
				const base = OAK[((plank % OAK.length) + OAK.length) % OAK.length];
				let col = rnd(x, y >> 3, plank) < 0.28 ? '#967441' : base;
				if (rnd(x, y >> 2, 9) < 0.06) col = '#c29d62';
				if (seam === 0) col = '#675231';
				if (seam === 1) col = '#c29d62';
				if (d > R - 9) col = hex(col).map(v => Math.round(v * 0.72));
				c.put(x, y, col);
			}
		}
	}
	// a second, thin iron band, the wooden pegs by it and the bung
	for (let y = 0; y < H; y++) {
		for (let x = 0; x < W; x++) {
			const d = dist(x, y);
			if (d <= R - 9 && d > R - 10) c.put(x, y, x + y < CX + cy ? '#8c8c8c' : '#4a4a4a');
			else if (d <= R - 10 && d > R - 11) c.put(x, y, '#5a4426');
		}
	}
	for (let a = 0; a < 16; a++) {
		const t = (a + 0.5) * Math.PI / 8;
		const x = Math.round(CX + Math.cos(t) * (R - 7)) - 1, y = Math.round(cy + Math.sin(t) * (R - 7)) - 1;
		c.rect(x, y, 2, 2, '#c29d62');
		c.put(x + 1, y + 1, '#4a3620');
	}
	const bung = [CX + (name === 'big' ? 24 : 34), cy + (name === 'big' ? 54 : 22)];
	c.rect(bung[0] - 2, bung[1] - 3, 5, 7, '#2b1f10');
	c.rect(bung[0] - 3, bung[1] - 2, 7, 5, '#2b1f10');
	c.rect(bung[0] - 1, bung[1] - 1, 3, 3, '#8a6b40');
	c.put(bung[0] - 1, bung[1] - 1, '#d6b274');
	// rivets of the hoop
	for (let a = 0; a < 8; a++) {
		const t = (a + 0.5) * Math.PI / 4;
		const x = Math.round(CX + Math.cos(t) * (R - 4.5)) - 1, y = Math.round(cy + Math.sin(t) * (R - 4.5)) - 1;
		c.rect(x, y, 2, 2, '#3a3a3a');
		c.put(x, y, '#f0f0f0');
	}
	// knots in the planks
	for (let i = 0; i < 14; i++) {
		const x = Math.round(CX + (rnd(i, 1, 51) - 0.5) * (2 * R - 24)), y = Math.round(cy + (rnd(i, 2, 52) - 0.5) * (2 * R - 24));
		if (dist(x, y) > R - 12) continue;
		c.rect(x, y, 3, 4, '#675231');
		c.rect(x + 1, y + 1, 1, 2, '#3f2e1a');
		c.put(x + 1, y - 1, '#c29d62');
	}
	// the brewer's brand burned into the wood: a hop cone between two ears of barley
	const brand = ['.....#.....', '..#.###.#..', '.#.#####.#.', '..##.#.##..', '.#.#####.#.', '..#.#.#.#..', '.#...#...#.'];
	const by = name === 'big' ? 21 : 19;
	brand.forEach((line, j) => [...line].forEach((ch, i) => {
		if (ch !== '#') return;
		c.put(CX - 5 + i, by + j + 1, '#d6b274');
		c.put(CX - 5 + i, by + j, '#4a2a12');
	}));
	// slots: the game's own recessed square, in wood
	for (const [sx, sy] of slots(L)) {
		c.rect(sx - 1, sy - 1, 18, 18, '#e0bd80');
		c.rect(sx - 1, sy - 1, 17, 17, '#2b1f10');
		c.rect(sx, sy, 16, 16, '#5c462a');
		c.put(sx + 16, sy - 1, '#8a6b40');
		c.put(sx - 1, sy + 16, '#8a6b40');
	}
	// the tap
	const ty = cy + (name === 'big' ? 49 : 33);
	c.rect(CX - 5, ty, 10, 8, '#2b1f10');
	c.rect(CX - 4, ty + 1, 8, 6, '#d9a334');
	c.rect(CX - 4, ty + 1, 8, 1, '#ffe27a');
	c.rect(CX - 4, ty + 6, 8, 1, '#8f6416');
	c.rect(CX - 2, ty + 8, 4, 4, '#2b1f10');
	c.rect(CX - 1, ty + 8, 2, 3, '#d9a334');
	c.rect(CX - 1, ty - 3, 2, 3, '#2b1f10');
	c.rect(CX - 4, ty - 4, 8, 2, '#d9a334');
	// signs: the name on top, how fast it ages on the rim below
	const sign = (x, y, w, h) => {
		c.rect(x, y, w, h, '#2b1f10');
		for (let j = y + 1; j < y + h - 1; j++) for (let i = x + 1; i < x + w - 1; i++) c.put(i, j, rnd(i >> 3, j, 5) < 0.3 ? '#a28250' : '#b8945f');
		c.rect(x + 1, y + 1, w - 2, 1, '#d6b274');
		c.rect(x + 1, y + h - 2, w - 2, 1, '#7e6237');
		c.put(x + 3, y + (h >> 1), '#3a3a3a');
		c.put(x + w - 4, y + (h >> 1), '#3a3a3a');
	};
	sign(CX - 58, 0, 116, 14);
	for (const x of [CX - 52, CX + 50]) {
		c.rect(x, 0, 3, 3, '#3a3a3a');
		c.put(x, 0, '#f0f0f0');
	}
	// a puddle under the tap
	const puddle = H - 5;
	c.rect(CX - 8, puddle, 16, 2, '#8f5a12');
	c.rect(CX - 5, puddle - 1, 10, 1, '#c98a1f');
	c.rect(CX - 4, puddle, 4, 1, '#ffcf4a');
	// top right corner, beside the barrel: free on both sizes
	const chip = W - 22;
	sign(chip, 17, 22, 20);
	c.rect(chip + 5, 20, 12, 14, sky ? '#6db3e8' : '#3b3b3b');
	if (sky) {
		c.rect(chip + 8, 23, 6, 6, '#ffd83d');
		c.rect(chip + 9, 24, 3, 3, '#fff6a8');
	} else {
		// a moon of the cellar
		for (const [dy, x0, n] of [[22, 9, 4], [23, 8, 3], [24, 7, 3], [25, 7, 3], [26, 7, 3], [27, 7, 3], [28, 7, 3], [29, 8, 3], [30, 9, 4], [31, 10, 2]]) c.rect(chip + x0, dy, n, 1, '#e8e8c8');
	}
	return full;
}

fs.mkdirSync(OUT, { recursive: true });
for (const name of ['small', 'big']) {
	for (const sky of [false, true]) {
		const c = paint(name, sky);
		png(path.join(OUT, `barrel_${name}_${sky ? 'sky' : 'normal'}.png`), c.w, c.h, c.data);
	}
}

if (process.argv[2]) {
	// both windows as the game shows them, with some bottles and the bag, 4 times bigger
	const sheet = canvas(PW * 2 + 30, 250);
	sheet.rect(0, 0, sheet.w, sheet.h, '#2a2a30');
	['small', 'big'].forEach((name, k) => {
		const art = paint(name, k === 1), px = 10 + k * (PW + 10), ox = px + SIDE, oy = 6;
		for (let y = 0; y < art.h; y++) for (let x = 0; x < PW; x++) {
			const o = (y * PW + x) * 4;
			if (art.data[o + 3]) sheet.put(px + x, oy + y, [...art.data.subarray(o, o + 3)]);
		}
		const icon = (file, x, y, tint) => {
			const px16 = readPng(file);
			for (let j = 0; j < 16; j++) for (let i = 0; i < 16; i++) {
				const p = px16(i, j);
				if (p[3] > 127) sheet.put(x + i, y + j, tint ? p.slice(0, 3).map((v, n) => Math.round(v * hex(tint)[n] / 255)) : p.slice(0, 3));
			}
		};
		const game = process.argv[3];
		for (const [x, y, item, colour] of [...POTIONS, ...(name === 'big' ? MORE_POTIONS : [])]) {
			icon(path.join(game, 'potion_overlay.png'), ox + x, oy + y - 15, colour);
			icon(path.join(game, item + '.png'), ox + x, oy + y - 15);
		}
		const drinks = path.join(import.meta.dirname, '..', '..', 'brewery-mod', 'src', 'main', 'resources', 'assets', 'minehouse-brewery', 'textures', 'item');
		slots(LAYOUT[name]).forEach(([x, y], i) => {
			if (i % 3 === 2) return;
			icon(path.join(drinks, ['ale', 'vodka', 'whisky', 'mead', 'cider', 'rum', 'port'][i % 7] + '.png'), ox + x, oy + y);
		});
		const top = oy + art.h;
		sheet.rect(ox, top, W, 86, '#000000');
		sheet.rect(ox + 1, top + 1, W - 2, 84, '#c6c6c6');
		for (let i = 0; i < 36; i++) {
			const x = ox + 7 + 18 * (i % 9), y = top + (i < 27 ? 5 + 18 * Math.floor(i / 9) : 63);
			sheet.rect(x, y, 18, 18, '#ffffff');
			sheet.rect(x, y, 17, 17, '#373737');
			sheet.rect(x + 1, y + 1, 16, 16, '#8b8b8b');
		}
	});
	const s = 4, big = canvas(sheet.w * s, sheet.h * s);
	for (let y = 0; y < big.h; y++) for (let x = 0; x < big.w; x++) {
		const o = (Math.floor(y / s) * sheet.w + Math.floor(x / s)) * 4;
		big.data.set(sheet.data.subarray(o, o + 4), (y * big.w + x) * 4);
	}
	png(process.argv[2], big.w, big.h, big.data);
}
