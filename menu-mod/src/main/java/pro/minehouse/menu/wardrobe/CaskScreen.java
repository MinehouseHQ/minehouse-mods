package pro.minehouse.menu.wardrobe;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;

import pro.minehouse.menu.Tr;

/**
 * The window of a cask for the client mod: a wine cellar. An oak barrel lies in a stone alcove lit by a lantern; its belly has a
 * brass-framed glass front with a shelf of bottles (the slots of the chest, so they work as the game's own); under it a walnut counter
 * holds the player's bag. A brass plaque names the cask and a chip says how fast it ages (under the open sky half as fast).
 *
 * The scene is a picture painted by {@code tools/gen_cask_scene.py} (3 pixels to a unit, lit and shaded); the slots of the chest are
 * where the game puts them and the picture has their wells and shelves. Moving: the glow of the lantern, a drop at the tap. The texts
 * are the game's.
 */
public final class CaskScreen extends AbstractContainerScreen<ChestMenu> {
	/** The picture starts this far left of and above the window, and is this wide, in units. */
	private static final int PX = -48, PY = -44, PW = 272;
	private static final int PIC = 3;
	private static final Identifier GLOW = Identifier.fromNamespaceAndPath("minehouse-menu", "textures/cask/glow.png");

	private final int rows;
	private final boolean sky;
	private final Identifier scene;
	private final int picH;

	public CaskScreen(ChestMenu menu, Inventory inventory, Component title, boolean sky) {
		super(menu, inventory, title, 176, 114 + menu.getRowCount() * 18);
		this.rows = menu.getRowCount();
		this.sky = sky;
		this.picH = this.barrelBottom() + 7 - PY;
		this.scene = Identifier.fromNamespaceAndPath("minehouse-menu",
				"textures/cask/scene_" + (this.rows == 3 ? "big" : "small") + "_" + (sky ? "sky" : "normal") + ".png");
	}

	/** Where the barrel stands on the floor; under it begins the bag, the game's own grey one. */
	private int barrelBottom() {
		return 17 + 18 * this.rows + 6;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractBackground(g, mouseX, mouseY, partialTick);
		int ox = this.leftPos;
		int oy = this.topPos;
		double t = (System.currentTimeMillis() % 100000) / 1000.0;
		g.blit(RenderPipelines.GUI_TEXTURED, this.scene, ox + PX, oy + PY, 0.0F, 0.0F, PW, this.picH, PW * PIC, this.picH * PIC, PW * PIC, this.picH * PIC,
				0xFFFFFFFF);
		// the lantern breathes
		double fl = 0.5 + 0.5 * Math.sin(t * 7) * Math.sin(t * 2.3 + 1);
		int alpha = (int) (60 + 70 * fl);
		g.blit(RenderPipelines.GUI_TEXTURED, GLOW, ox - 22 - 48, oy + 8 - 48, 0.0F, 0.0F, 96, 96, 192, 192, 192, 192, (alpha << 24) | 0xFFFFFF);
		// a drop at the tap, now and then, while there is anything in the cask
		boolean any = false;
		for (int i = 0; i < this.rows * 9 && i < this.menu.slots.size(); i++) {
			any |= this.menu.slots.get(i).hasItem();
		}
		double ph = (t % 1.6) / 1.6;
		if (any && ph > 0.35) {
			int y1 = 17 + 18 * this.rows + 6;
			int dy = (int) ((ph - 0.35) / 0.65 * 12);
			int x = ox + 88 + 34 + 4;
			int y = oy + y1 + 10 + dy;
			g.fill(x, y, x + 2, y + 3, 0xFFFFCF4A);
			g.fill(x, y, x + 1, y + 1, 0xFFFFF2B0);
		}
		// the bag under the barrel: the usual grey window of the game
		int top = this.barrelBottom() + 7;
		int w = this.imageWidth;
		g.fill(ox, oy + top, ox + w, oy + this.imageHeight, 0xFF000000);
		g.fill(ox + 1, oy + top + 1, ox + w - 1, oy + this.imageHeight - 1, 0xFFFFFFFF);
		g.fill(ox + 2, oy + top + 2, ox + w - 1, oy + this.imageHeight - 1, 0xFF555555);
		g.fill(ox + 2, oy + top + 2, ox + w - 2, oy + this.imageHeight - 2, 0xFFC6C6C6);
		for (net.minecraft.world.inventory.Slot slot : this.menu.slots) {
			if (slot.index < this.rows * 9) {
				continue;
			}
			int x = ox + slot.x - 1;
			int y = oy + slot.y - 1;
			g.fill(x, y, x + 18, y + 18, 0xFFFFFFFF);
			g.fill(x, y, x + 17, y + 17, 0xFF373737);
			g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
		}
	}

	/** Drawn from the window's corner, over the slots: the name on the plaque ("Малая бочка" / "Большая бочка") and the speed in the chip. */
	@Override
	protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		Component name = this.title.copy().withStyle(net.minecraft.ChatFormatting.BOLD);
		graphics.text(this.font, name, 88 - this.font.width(name) / 2, -8, 0xFF3A2412, false);
		Component chip = Component.literal(this.sky ? Tr.s("Небо ×½", "Sky ×½") : Tr.s("Обычно ×1", "Normal ×1"));
		graphics.text(this.font, chip, 150 + 19, -8, this.sky ? 0xFFFFD54A : 0xFF6EE79A, false);
	}
}
