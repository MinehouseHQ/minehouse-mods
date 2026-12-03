package pro.minehouse.menu.wardrobe;

import java.util.List;
import java.util.Optional;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

import pro.minehouse.menu.mixin.SlotPlaceAccess;

/**
 * The window of a cask for the client mod: the head of a barrel seen from the front, in the game's own pixel art. The slots of the
 * chest are square hollows in its planks (the small cask three by three, the large one in rows of five and six), the player's bag is
 * the game's grey window under the barrel. The name is on a plank on top; a little sign beside it shows how fast the cask ages (a
 * sun: under the open sky, half as fast; a moon: as usual).
 *
 * The picture is painted by {@code tools/gen_cask_barrel.mjs}. The slots are the real ones of the chest menu, only moved on the
 * client, so taking and putting bottles is the game's own. Round it is the cellar.
 * Moving: the flames and light of two lanterns, a candle, swirls over the potions
 * (the game's own items), a spider, a glint on the hoop, dust, a mouse now and then, and a drop at the tap while there
 * is anything inside.
 */
public final class CaskScreen extends AbstractContainerScreen<ChestMenu> {
	private static final int CX = 88;
	/** The picture of the cellar is wider than the window by this much on each side. */
	private static final int SIDE = 40;
	/** Where the lanterns hang (the middle of their flames), as painted. */
	private static final int[] LANTERNS = { -24, 200 };
	/** The bag under the barrel: three rows, the hotbar and the border. */
	private static final int BAG = 86;

	/** The potions on the shelves: x, the y of the shelf, the kind (0 drinking, 1 splash, 2 lingering), the colour. The last four only in the large cask. */
	private static final int[][] POTIONS = {
			{ -33, 82, 0, 0xB0356F }, { -24, 82, 1, 0x4AA86A }, { -15, 82, 0, 0xE08A1F },
			{ 179, 76, 0, 0xD83A4A }, { 188, 76, 2, 0xE0C030 }, { 197, 76, 0, 0x3F76E4 },
			{ -31, 112, 1, 0x8A4BE0 }, { -19, 112, 0, 0x35C4C0 }, { 181, 106, 0, 0xF070B0 }, { 193, 106, 1, 0x9BE04A },
	};
	private static final int SMALL_POTIONS = 6;

	private final ItemStack[] potions = new ItemStack[POTIONS.length];
	private final boolean big;
	private final boolean sky;
	private final Identifier scene;
	/** The height of the picture of the barrel; the bag begins under it. */
	private final int top;

	public CaskScreen(ChestMenu menu, Inventory inventory, Component title, boolean sky) {
		super(menu, inventory, title, 176, barrelHeight(menu.getRowCount() == 3) + BAG);
		this.big = menu.getRowCount() == 3;
		this.sky = sky;
		this.top = barrelHeight(this.big);
		this.scene = Identifier.fromNamespaceAndPath("minehouse-menu",
				"textures/cask/barrel_" + (this.big ? "big" : "small") + "_" + (sky ? "sky" : "normal") + ".png");
		this.place();
		for (int i = 0; i < POTIONS.length; i++) {
			Item item = POTIONS[i][2] == 0 ? Items.POTION : POTIONS[i][2] == 1 ? Items.SPLASH_POTION : Items.LINGERING_POTION;
			this.potions[i] = new ItemStack(item);
			this.potions[i].set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.of(POTIONS[i][3]), List.of(), Optional.empty()));
		}
	}

	private static int barrelHeight(boolean big) {
		return big ? 152 : 120;
	}

	/** Puts the slots where the picture has them; the same numbers as in the generator of the picture. */
	private void place() {
		int[] rows = this.big ? new int[] { 5, 6, 5, 6, 5 } : new int[] { 3, 3, 3 };
		int cy = this.big ? 78 : 62;
		int pitch = this.big ? 18 : 20;
		int cask = this.menu.getRowCount() * 9;
		int i = 0;
		for (int r = 0; r < rows.length; r++) {
			for (int c = 0; c < rows[r]; c++) {
				move(this.menu.slots.get(i++), CX - rows[r] * 10 + c * 20 + 2, cy + (2 * r - (rows.length - 1)) * pitch / 2 - 8);
			}
		}
		for (i = cask; i < this.menu.slots.size(); i++) {
			int n = i - cask;
			move(this.menu.slots.get(i), 8 + 18 * (n % 9), this.top + 6 + (n < 27 ? 18 * (n / 9) : 58));
		}
	}

	private static void move(Slot slot, int x, int y) {
		SlotPlaceAccess place = (SlotPlaceAccess) slot;
		place.minehouse$setX(x);
		place.minehouse$setY(y);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractBackground(g, mouseX, mouseY, partialTick);
		int ox = this.leftPos;
		int oy = this.topPos;
		g.blit(RenderPipelines.GUI_TEXTURED, this.scene, ox - SIDE, oy, 0.0F, 0.0F, 176 + 2 * SIDE, this.top, 176 + 2 * SIDE, this.top,
				176 + 2 * SIDE, this.top, 0xFFFFFFFF);
		long now = System.currentTimeMillis();
		this.potions(g, ox, oy, now);
		this.candle(g, ox, oy, now);
		this.spider(g, ox, oy, now);
		this.lanterns(g, ox, oy, now);
		this.glint(g, ox, oy, now);
		this.dust(g, ox, oy, now);
		this.mouse(g, ox, oy, now);
		this.drip(g, ox, oy, now);

		// the bag: the usual grey window of the game
		int t = oy + this.top;
		int w = this.imageWidth;
		int b = oy + this.imageHeight;
		g.fill(ox, t, ox + w, b, 0xFF000000);
		g.fill(ox + 1, t + 1, ox + w - 1, b - 1, 0xFFFFFFFF);
		g.fill(ox + 2, t + 2, ox + w - 1, b - 1, 0xFF555555);
		g.fill(ox + 2, t + 2, ox + w - 2, b - 2, 0xFFC6C6C6);
		for (int i = this.menu.getRowCount() * 9; i < this.menu.slots.size(); i++) {
			Slot slot = this.menu.slots.get(i);
			int x = ox + slot.x - 1;
			int y = oy + slot.y - 1;
			g.fill(x, y, x + 18, y + 18, 0xFFFFFFFF);
			g.fill(x, y, x + 17, y + 17, 0xFF373737);
			g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
		}
	}

	/** The game's own potions on the shelves, with the little swirls of their colour rising now and then. */
	private void potions(GuiGraphicsExtractor g, int ox, int oy, long now) {
		int count = this.big ? POTIONS.length : SMALL_POTIONS;
		for (int i = 0; i < count; i++) {
			int x = ox + POTIONS[i][0];
			int y = oy + POTIONS[i][1] - 15;
			g.item(this.potions[i], x, y);
			double life = (now / 2600.0 + i * 0.43) % 1.0;
			if (life < 0.6) {
				int px = x + 8 + (int) Math.round(Math.sin(life * 14 + i) * 3);
				int py = y + 3 - (int) (life * 16);
				int color = ((int) (220 * (1 - life / 0.6)) << 24) | POTIONS[i][3];
				g.fill(px - 1, py, px + 2, py + 1, color);
				g.fill(px, py - 1, px + 1, py + 2, color);
			}
		}
	}

	/** The candle on the little keg. */
	private void candle(GuiGraphicsExtractor g, int ox, int oy, long now) {
		int x = ox + 194;
		int y = oy + this.top - 38;
		int step = (int) (now / 140 % 4);
		int h = 3 + (step == 1 ? 1 : 0);
		int lean = step == 2 ? 1 : 0;
		g.fill(x - 4, y - 5, x + 6, y + 1, 0x18FFB040);
		g.fill(x - 2, y - 7, x + 4, y + 3, 0x18FFB040);
		g.fill(x, y - h, x + 2, y, 0xFFFF9A24);
		g.fill(x + lean, y - h - 1, x + lean + 1, y - h, 0xFFFF7A10);
		g.fill(x, y - 2, x + 1, y, 0xFFFFF3B8);
	}

	/** A spider lets itself down from the web on the right and climbs back. */
	private void spider(GuiGraphicsExtractor g, int ox, int oy, long now) {
		double swing = 0.5 - 0.5 * Math.cos((now % 9000) / 9000.0 * 2 * Math.PI);
		int x = ox + 208;
		int y = oy + 12 + (int) (swing * 24);
		g.fill(x, oy + 8, x + 1, y, 0x90D0D4DA);
		g.fill(x - 1, y, x + 2, y + 4, 0xFF1A1416);
		int leg = (int) (now / 220 % 2);
		for (int side = -1; side <= 1; side += 2) {
			g.fill(x + side * 2, y + leg, x + side * 2 + 1, y + 1 + leg, 0xFF1A1416);
			g.fill(x + side * 3, y + 1 + leg, x + side * 3 + 1, y + 2 + leg, 0xFF1A1416);
			g.fill(x + side * 2, y + 3 - leg, x + side * 2 + 1, y + 4 - leg, 0xFF1A1416);
		}
		g.fill(x - 1, y + 2, x, y + 3, 0xFFD83A3A);
		g.fill(x + 1, y + 2, x + 2, y + 3, 0xFFD83A3A);
	}

	/** The flames flicker, their light breathes in squares round them. */
	private void lanterns(GuiGraphicsExtractor g, int ox, int oy, long now) {
		for (int n = 0; n < LANTERNS.length; n++) {
			double t = now / 1000.0 + n * 1.7;
			double fl = 0.5 + 0.5 * Math.sin(t * 9) * Math.sin(t * 3.1 + 1);
			int x = ox + LANTERNS[n];
			int y = oy + 53;
			for (int ring = 3; ring >= 1; ring--) {
				int r = 6 + ring * 5 + (int) (fl * 2);
				int color = ((int) (8 + 8 * fl) << 24) | 0xFFB040;
				g.fill(x - r, y - r + 4, x + r, y + r - 4, color);
				g.fill(x - r + 4, y - r, x + r - 4, y + r, color);
			}
			// the tongue of the flame, a new shape eight times a second
			int step = (int) ((now / 125 + n * 3) % 4);
			int h = 3 + (step == 1 ? 2 : step == 3 ? 1 : 0);
			int lean = step == 2 ? -1 : step == 3 ? 1 : 0;
			g.fill(x - 1, y + 3 - h, x + 1, y + 3, 0xFFFFF3B8);
			g.fill(x - 1 + lean, y + 2 - h, x + lean, y + 3 - h, 0xFFFF8A1E);
		}
	}

	/** Every few seconds a light runs round the iron hoop. */
	private void glint(GuiGraphicsExtractor g, int ox, int oy, long now) {
		double ph = (now % 4000) / 1200.0;
		if (ph >= 1) {
			return;
		}
		int radius = this.big ? 72 : 56;
		int cy = this.big ? 78 : 62;
		for (int i = 0; i < 9; i++) {
			// from the lower left, over the top, to the right (the part under the name plank is not drawn)
			double angle = Math.PI * (0.8 + 1.4 * ph) - i * 0.035;
			int x = ox + CX + (int) Math.floor(Math.cos(angle) * (radius - 4.5));
			int y = oy + cy + (int) Math.floor(Math.sin(angle) * (radius - 4.5));
			if (y > oy + 14) {
				g.fill(x - 1, y - 1, x + 1, y + 1, ((220 - i * 24) << 24) | 0xFFFFFF);
			}
		}
	}

	/** Motes of dust drift down through the light. */
	private void dust(GuiGraphicsExtractor g, int ox, int oy, long now) {
		for (int i = 0; i < 14; i++) {
			double life = (now / (7000.0 + i * 370) + i * 0.37) % 1.0;
			int base = LANTERNS[i % 2] - 14 + (i * 11) % 30;
			int x = ox + base + (int) Math.round(Math.sin(life * 9 + i) * 4);
			int y = oy + 30 + (int) (life * (this.top - 40));
			int alpha = (int) (150 * Math.sin(life * Math.PI));
			g.fill(x, y, x + 1, y + 1, (alpha << 24) | 0xFFE2A0);
		}
	}

	/** Now and then a mouse runs along the floor behind the stand, and stops once to look. */
	private void mouse(GuiGraphicsExtractor g, int ox, int oy, long now) {
		double t = (now % 17000) / 1000.0;
		if (t > 6) {
			return;
		}
		// two seconds in, a second and a half of looking, then away
		double way = t < 2.2 ? t / 2.2 * 0.45 : t < 3.7 ? 0.45 : 0.45 + (t - 3.7) / 2.3 * 0.55;
		int x = ox - SIDE + 10 + (int) (way * (176 + 2 * SIDE - 32));
		int y = oy + this.top - 4;
		int bob = t >= 2.2 && t < 3.7 ? 0 : (int) (now / 90 % 2);
		g.fill(x, y - 3 - bob, x + 7, y - bob, 0xFF8A8580);
		g.fill(x + 1, y - 4 - bob, x + 5, y - 3 - bob, 0xFF8A8580);
		g.fill(x + 6, y - 4 - bob, x + 10, y - 1 - bob, 0xFF9C968F);
		g.fill(x + 7, y - 6 - bob, x + 9, y - 4 - bob, 0xFFE0A0A0);
		g.fill(x + 8, y - 3 - bob, x + 9, y - 2 - bob, 0xFF101010);
		g.fill(x + 10, y - 2 - bob, x + 11, y - 1 - bob, 0xFFE0A0A0);
		g.fill(x - 5, y - 1, x, y, 0xFFC98A8A);
		g.fill(x + 1, y - bob, x + 2, y, 0xFF5E5A56);
		g.fill(x + 6, y - bob, x + 7, y, 0xFF5E5A56);
	}

	/** While there is anything inside: a drop swells at the tap, falls and splashes into the puddle. */
	private void drip(GuiGraphicsExtractor g, int ox, int oy, long now) {
		boolean any = false;
		for (int i = 0; i < this.menu.getRowCount() * 9; i++) {
			any |= this.menu.slots.get(i).hasItem();
		}
		if (!any) {
			return;
		}
		double ph = (now % 1800) / 1800.0;
		int x = ox + CX;
		int mouth = oy + (this.big ? 139 : 107);
		int floor = oy + this.top - 5;
		if (ph < 0.4) {
			g.fill(x - 1, mouth, x + 1, mouth + 1 + (int) (ph * 6), 0xFFFFCF4A);
		} else if (ph < 0.75) {
			double fall = (ph - 0.4) / 0.35;
			int y = mouth + (int) (fall * fall * (floor - mouth));
			g.fill(x - 1, y, x + 1, y + 3, 0xFFFFCF4A);
			g.fill(x - 1, y, x, y + 1, 0xFFFFF2B0);
		} else {
			double s = (ph - 0.75) / 0.25;
			int out = 2 + (int) (s * 6);
			int up = (int) (Math.sin(s * Math.PI) * 4);
			int color = ((int) (255 * (1 - s * 0.7)) << 24) | 0xFFCF4A;
			g.fill(x - out - 1, floor - up, x - out, floor - up + 1, color);
			g.fill(x + out, floor - up, x + out + 1, floor - up + 1, color);
		}
	}

	/** Drawn from the window's corner: the name on the plank and the speed under the sign. */
	@Override
	protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		graphics.text(this.font, this.title, CX - this.font.width(this.title) / 2, 3, 0xFF2B1F10, false);
		String speed = this.sky ? "×½" : "×1";
		graphics.text(this.font, speed, 165 - this.font.width(speed) / 2, 39, this.sky ? 0xFFFFD83D : 0xFFFFFFFF, true);
	}
}
