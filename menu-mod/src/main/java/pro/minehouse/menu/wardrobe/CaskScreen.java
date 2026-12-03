package pro.minehouse.menu.wardrobe;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;

import pro.minehouse.menu.Tr;

/**
 * The window of a cask for the client mod: a wine cellar. An oak barrel lies in a stone alcove with a lantern; its belly has a brass-framed
 * glass front with a shelf of bottles (the slots of the chest, so they work as the game's own); under it a wooden counter holds the
 * player's bag. A brass plaque names the cask and a chip says how fast it ages (under the open sky half as fast). It is all
 * flat fills, drawn the way the stirring pot is; the slots are those of the usual chest window, so only the background is ours.
 */
public final class CaskScreen extends AbstractContainerScreen<ChestMenu> {
	private final int rows;
	private final boolean sky;

	public CaskScreen(ChestMenu menu, Inventory inventory, Component title, boolean sky) {
		super(menu, inventory, title, 176, 114 + menu.getRowCount() * 18);
		this.rows = menu.getRowCount();
		this.sky = sky;
	}

	private static int rgb(int c) {
		return 0xFF000000 | c;
	}

	private static int mix(int a, int b, double t) {
		int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
		int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
		int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
		return (r << 16) | (g << 8) | bl;
	}

	private static int shade(int c, double k) {
		int r = Math.max(0, Math.min(255, (int) (((c >> 16) & 255) * k)));
		int g = Math.max(0, Math.min(255, (int) (((c >> 8) & 255) * k)));
		int b = Math.max(0, Math.min(255, (int) ((c & 255) * k)));
		return (r << 16) | (g << 8) | b;
	}

	private static final int[] WOOD = {0xC98A45, 0xD99A52, 0xB97A3A, 0xE0A65C, 0xC28040};

	/** The window's own top left corner (all the drawing is relative to it). */
	private int ox, oy;
	private GuiGraphicsExtractor g;

	private void fill(int x0, int y0, int x1, int y1, int c) {
		this.g.fill(this.ox + x0, this.oy + y0, this.ox + x1, this.oy + y1, rgb(c));
	}

	private void fillA(int x0, int y0, int x1, int y1, int c, int alpha) {
		this.g.fill(this.ox + x0, this.oy + y0, this.ox + x1, this.oy + y1, (alpha << 24) | c);
	}

	private void disc(int cx, int cy, int r, int c, int alpha) {
		for (int y = -r; y <= r; y += 1) {
			int w = (int) Math.sqrt(Math.max(0, r * r - y * y));
			fillA(cx - w, cy + y, cx + w + 1, cy + y + 1, c, alpha);
		}
	}

	private void glow(int cx, int cy, int r, int c, int alpha) {
		for (int k = 0; k < 5; k++) {
			disc(cx, cy, (int) (r * (1 - k / 5.0)), c, alpha);
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractBackground(graphics, mouseX, mouseY, partialTick);
		this.g = graphics;
		this.ox = this.leftPos;
		this.oy = this.topPos;
		double t = (System.currentTimeMillis() % 100000) / 1000.0;
		int rows = this.rows;
		int h = this.imageHeight;
		int w = this.imageWidth;
		int sx = 7, sy = 17, sw = 162, sh = 18 * rows;
		double cx = 88.0;
		int y0 = sy - 26;
		int y1 = sy + sh + 6;
		int bulge = rows == 3 ? 16 : 12;
		double hw = 118.0;
		int floor = y1 + 4;
		int ax0 = -44, ax1 = 220, top = -40;

		// --- the alcove: stone arch and a dark blue wall
		for (int x = ax0; x < ax1; x += 2) {
			int yt = arch(x, cx, top);
			fill(x, yt - 9, x + 2, yt, 0x7D8696);
			fill(x, yt - 9, x + 2, yt - 8, 0xAAB3C2);
			fill(x, yt - 1, x + 2, yt, 0x4D5565);
			fill(x, yt, x + 2, -6, 0x34415C);
		}
		int wallTop = -6;
		int bands = 6;
		for (int b = 0; b < bands; b++) {
			int ya = wallTop + (floor - wallTop) * b / bands;
			int yb = wallTop + (floor - wallTop) * (b + 1) / bands;
			fill(ax0, ya, ax1, yb, mix(0x34415C, 0x1A2030, (b + 0.5) / bands));
		}
		for (int ry = -34; ry < floor; ry += 8) {
			fillA(ax0, ry, ax1, ry + 1, 0x0E121E, 70);
			int off = ((ry + 34) / 8) % 2 == 0 ? 0 : 9;
			for (int bx = ax0 + off; bx < ax1; bx += 18) {
				if (arch(bx, cx, top) < ry) {
					fillA(bx, ry, bx + 1, ry + 8, 0x0E121E, 70);
				}
			}
		}
		for (int x = ax0; x < ax1; x += 12) {
			fill(x, arch(x, cx, top) - 9, x + 1, arch(x, cx, top), 0x4D5565);
		}
		fill(ax0, arch(ax0, cx, top) - 9, ax0 + 2, floor + 4, 0x7D8696);
		fill(ax1 - 2, arch(ax1 - 2, cx, top) - 9, ax1, floor + 4, 0x7D8696);
		// the light of the lantern
		double fl = 0.85 + 0.15 * Math.sin(t * 7);
		glow(-22, 8, (int) (64 * fl), 0xFFB347, (int) (22 * fl));
		glow(-22, 8, (int) (30 * fl), 0xFFD27A, (int) (26 * fl));
		// the floor and the shadow of the barrel
		fill(ax0, floor, ax1, floor + 6, 0x3A2C22);
		fill(ax0, floor, ax1, floor + 1, 0x6A5240);
		for (int y = 0; y < 8; y++) {
			int sw2 = (int) (112 * Math.sqrt(1 - (y / 8.0) * (y / 8.0)));
			fillA((int) cx - sw2, floor - 2 + y / 2, (int) cx + sw2, floor + y / 2, 0x000000, 40);
		}

		// --- the barrel
		int bx0 = -30, bx1 = 206;
		for (int fx : new int[] {6, 128}) {
			fill(fx, y1 - 2, fx + 42, floor, 0x4A2D16);
			fill(fx, y1 - 2, fx + 42, y1 - 1, 0x7A4D26);
			fill(fx, floor - 2, fx + 42, floor, 0x2C1A0C);
		}
		for (int x = bx0; x < bx1; x++) {
			int e = edge(x, cx, hw, bulge);
			fill(x, y0 + e - 1, x + 1, y0 + e, 0x26140A);
			fill(x, y1 - e, x + 1, y1 - e + 1, 0x26140A);
		}
		fill(bx0 - 1, y0 + edge(bx0, cx, hw, bulge), bx0, y1 - edge(bx0, cx, hw, bulge), 0x26140A);
		fill(bx1, y0 + edge(bx1 - 1, cx, hw, bulge), bx1 + 1, y1 - edge(bx1 - 1, cx, hw, bulge), 0x26140A);
		int bh = y1 - y0;
		for (int x = bx0; x < bx1; x += 2) {
			int tp = y0 + edge(x, cx, hw, bulge);
			int bt = y1 - edge(x, cx, hw, bulge);
			int st = (x - bx0) / 14;
			int base = WOOD[(st * 3 + 1) % 5];
			double lx = (x - (cx - 40)) / hw;
			for (int y = tp; y < bt; y += 6) {
				int yy = Math.min(bt, y + 6);
				double v = ((y + yy) / 2.0 - (y0 + y1) / 2.0) / (bh / 2.0);
				double k = 1.12 - 0.42 * v * v - 0.10 * lx * lx;
				if (v < -0.45) {
					k += 0.10;
				}
				int c = shade(base, k);
				c = x < 40 ? mix(c, 0xFFB060, Math.max(0, 0.18 - 0.08 * Math.abs(x + 22) / 40.0)) : mix(c, 0x50607A, 0.10 * (x - 40) / 200.0);
				fill(x, y, x + 2, yy, c);
			}
			if ((x - bx0) % 14 == 0) {
				fill(x, tp, x + 1, bt, shade(base, 0.5));
			}
			if ((x * 7 + st * 3) % 9 == 0) {
				fillA(x, tp + 4, x + 1, bt - 4, shade(base, 0.8), 90);
			}
		}
		for (int x = bx0; x < bx1; x += 2) {
			int e = edge(x, cx, hw, bulge);
			fillA(x, y0 + e, x + 2, y0 + e + 2, 0xFFD9A0, 150);
			fillA(x, y1 - e - 3, x + 2, y1 - e, 0x2A160A, 160);
		}
		for (int hx : new int[] {-24, -8, 178, 194}) {
			int tp = y0 + edge(hx + 4, cx, hw, bulge);
			int bt = y1 - edge(hx + 4, cx, hw, bulge);
			fill(hx - 1, tp, hx + 9, bt, 0x1C2230);
			fill(hx, tp, hx + 8, bt, 0x5B6B86);
			fill(hx, tp, hx + 2, bt, 0xB9C8E0);
			fill(hx + 6, tp, hx + 8, bt, 0x303A4E);
			for (int ry : new int[] {tp + 5, (tp + bt) / 2, bt - 7}) {
				fill(hx + 3, ry, hx + 5, ry + 2, 0xE6EEFC);
			}
		}

		// --- the brass-framed window with the bottles
		fill(sx - 5, sy - 5, sx + sw + 5, sy + sh + 5, 0x2A1A08);
		fill(sx - 4, sy - 4, sx + sw + 4, sy + sh + 4, 0xE0B040);
		fill(sx - 4, sy - 4, sx + sw + 4, sy - 3, 0xFFF0A8);
		fill(sx - 4, sy + sh + 3, sx + sw + 4, sy + sh + 4, 0x8A6416);
		fill(sx - 3, sy - 3, sx + sw + 3, sy + sh + 3, 0x6B4310);
		for (int r = 0; r < rows; r++) {
			for (int i = 0; i < 9; i++) {
				int x = sx + 18 * i;
				int y = sy + 18 * r;
				double f = (r * 18 + 9.0) / sh;
				fill(x, y, x + 18, y + 18, mix(0x5A3312, 0x2E1809, f));
				fill(x + 1, y + 1, x + 17, y + 17, mix(0x7A4A1A, 0x3A200C, f));
				fillA(x + 2, y + 3, x + 16, y + 15, 0xFFCF70, 14);
				fillA(x + 5, y + 5, x + 13, y + 13, 0xFFCF70, 14);
				fill(x, y + 17, x + 18, y + 18, 0x2A1608);
				fill(x, y + 16, x + 18, y + 17, 0xA8742C);
			}
		}
		// the tap, and a drop now and then (while there is anything in the cask)
		boolean any = false;
		for (int i = 0; i < rows * 9 && i < this.menu.slots.size(); i++) {
			any |= this.menu.slots.get(i).hasItem();
		}
		int tx = (int) cx + 34;
		fill(tx - 1, y1 - 1, tx + 9, y1 + 5, 0x26140A);
		fill(tx, y1, tx + 8, y1 + 4, 0xE0B040);
		fill(tx, y1, tx + 8, y1 + 1, 0xFFF0A8);
		fill(tx + 2, y1 + 4, tx + 6, y1 + 9, 0x9A7420);
		double ph = (t % 1.6) / 1.6;
		if (any && ph > 0.35) {
			int dy = (int) ((ph - 0.35) / 0.65 * 12);
			fill(tx + 3, y1 + 10 + dy, tx + 5, y1 + 12 + dy, 0xFFCF4A);
		}

		// --- the plaque with the name and the chip with the speed
		int tw = Math.max(70, this.font.width(this.title) + 16);
		int px = (int) cx - tw / 2;
		fill(px - 1, -14, px + tw + 1, 5, 0x2A1608);
		fill(px, -13, px + tw, 4, 0xC9962C);
		fill(px, -13, px + tw, -11, 0xFBE08A);
		fill(px, 3, px + tw, 4, 0x7A5612);
		for (int rx : new int[] {px + 3, px + tw - 5}) {
			fill(rx, -9, rx + 2, -7, 0xFFF6C8);
			fill(rx, -1, rx + 2, 1, 0xFFF6C8);
		}
		Component chip = Component.literal(this.sky ? Tr.s("Небо ×½", "Sky ×½") : Tr.s("Обычно ×1", "Normal ×1"));
		int cw = this.font.width(chip) + 22;
		int cxp = px + tw + 6;
		int col = this.sky ? 0xFFD54A : 0x6EE79A;
		fill(cxp - 1, -14, cxp + cw + 1, 5, 0x2A1608);
		fill(cxp, -13, cxp + cw, 4, 0x3A2412);
		fill(cxp, -13, cxp + cw, -12, mix(col, 0x000000, 0.4));
		if (this.sky) {
			disc(cxp + 8, -5, 4, col, 255);
			for (int a = 0; a < 8; a++) {
				int ax = cxp + 8 + (int) Math.round(7 * Math.cos(a * Math.PI / 4));
				int ay = -5 + (int) Math.round(7 * Math.sin(a * Math.PI / 4));
				fill(ax, ay, ax + 1, ay + 1, col);
			}
		} else {
			fill(cxp + 4, -9, cxp + 12, -1, col);
			fill(cxp + 5, -10, cxp + 11, -9, col);
		}
		// the lantern
		fill(-23, -40, -22, -14, 0x8A8F98);
		fill(-28, -14, -16, -12, 0x2A1608);
		fill(-27, -12, -17, 2, 0xD9A43A);
		fill(-26, -11, -18, 1, mix(0xFFE8A0, 0xFFB347, 1 - fl));
		fill(-28, 2, -16, 4, 0x2A1608);

		// --- the counter with the player's bag
		int topC = y1 + 6;
		fill(-4, topC - 1, w + 4, h + 8, 0x1A0F08);
		fill(-3, topC, w + 3, h + 7, 0x5B3A1E);
		fill(-3, topC, w + 3, topC + 2, 0xD3A14F);
		fill(-3, topC + 2, w + 3, topC + 3, 0x2A1608);
		for (int yy = topC + 8; yy < h + 6; yy += 10) {
			fillA(-3, yy, w + 3, yy + 1, 0x000000, 50);
		}
		for (Slot slot : this.menu.slots) {
			if (slot.index < rows * 9) {
				continue;
			}
			boolean hotbar = slot.index >= this.menu.slots.size() - 9;
			fill(slot.x - 1, slot.y - 1, slot.x + 17, slot.y + 17, 0x24150A);
			fill(slot.x, slot.y, slot.x + 16, slot.y + 16, hotbar ? 0x4A2F18 : 0x3D2612);
			fill(slot.x, slot.y + 15, slot.x + 16, slot.y + 16, hotbar ? 0x5E3F21 : 0x4E331A);
		}
		// the name (on the plaque)
		this.g.text(this.font, this.title, this.ox + px + (tw - this.font.width(this.title)) / 2, this.oy - 8, rgb(0x3A2412), false);
		this.g.text(this.font, chip, this.ox + cxp + 18, this.oy - 8, rgb(col), false);
	}

	private static int arch(int x, double cx, int top) {
		double u = (x + 0.5 - cx) / 132.0;
		return top + (int) Math.round(34 * (1 - Math.sqrt(Math.max(0.0, 1 - u * u))));
	}

	private static int edge(int x, double cx, double hw, int bulge) {
		double u = (x + 0.5 - cx) / hw;
		return (int) Math.round(bulge * u * u);
	}

	/** The labels of the grey window are not wanted: the name is on the plaque. */
	@Override
	protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
	}
}
