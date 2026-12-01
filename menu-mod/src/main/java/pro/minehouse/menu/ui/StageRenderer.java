package pro.minehouse.menu.ui;

import java.util.List;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.Nullable;

import pro.minehouse.menu.MinehouseMenu;

/**
 * Draws a window's node "stage" ({@link UiStage}): a guide's scene of blocks, items and labels,
 * looked at from the front and above, turned by {@code yaw} and tipped by {@code pitch}.
 */
public final class StageRenderer extends PictureInPictureRenderer<StageRenderer.State> {
	static final int FULL_BRIGHT = 15728880;
	private static boolean warned;

	/**
	 * @param draws  the pieces in cell space
	 * @param width  the model's width and depth in cells (centred in the box)
	 * @param lift   how far below the middle of the box the floor is, in cells
	 */
	public record State(List<UiStage.Draw> draws, int width, int depth, float yaw, float pitch, float lift,
			int x0, int y0, int x1, int y1, float scale, @Nullable ScreenRectangle scissorArea, @Nullable ScreenRectangle bounds)
			implements PictureInPictureRenderState {
		public State(List<UiStage.Draw> draws, int width, int depth, float yaw, float pitch, float lift,
				int x0, int y0, int x1, int y1, float scale, @Nullable ScreenRectangle scissorArea) {
			this(draws, width, depth, yaw, pitch, lift, x0, y0, x1, y1, scale, scissorArea, PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissorArea));
		}
	}

	@Override
	public Class<State> getRenderStateClass() {
		return State.class;
	}

	@Override
	protected void renderToTexture(State state, PoseStack pose, SubmitNodeCollector collector) {
		Minecraft mc = Minecraft.getInstance();
		mc.gameRenderer.lighting().setupFor(Lighting.Entry.ITEMS_3D);
		// Upside down because GUI y goes down; that also mirrors x, so the stage is turned round
		// (a turn, not a mirror: a mirror turns the faces inside out).
		pose.translate(0, state.lift(), 0);
		pose.rotate(Axis.ZP, (float) Math.PI);
		pose.rotateDegrees(Axis.XP, -state.pitch());
		pose.rotateDegrees(Axis.YP, state.yaw() + 180F);
		pose.translate(-state.width() / 2F, 0, -state.depth() / 2F);
		PoseStack.Pose stage = pose.last().copy();
		for (UiStage.Draw d : state.draws()) {
			PoseStack own = new PoseStack();
			own.last().set(stage);
			own.mulPose(d.matrix());
			try {
				draw(mc, d, own, collector);
			} catch (RuntimeException e) {
				if (!warned) {
					warned = true;
					MinehouseMenu.LOG.warn("Guide stage: a piece failed to draw", e);
				}
			}
		}
	}

	private static void draw(Minecraft mc, UiStage.Draw d, PoseStack pose, SubmitNodeCollector collector) {
		UiStage.Piece p = d.piece();
		switch (p.kind) {
			case BLOCK -> {
				p.block.submit(pose, collector, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
				if (d.glow() != 0) {
					collector.submitShapeOutline(pose, Shapes.block(), RenderTypes.lines(), 0xFF000000 | d.glow(), 2F, false);
				}
			}
			case ITEM -> {
				// As an item display entity: turned round.
				pose.rotate(Axis.YP, (float) Math.PI);
				p.item.submit(pose, collector, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
			}
			case TEXT -> {
				// As a text display entity: 1/40 block a pixel, centred, bottom line on the origin.
				pose.scale(0.025F, -0.025F, 0.025F);
				int lines = p.text.size();
				float top = -lines * 10F + 1F;
				for (int i = 0; i < lines; i++) {
					FormattedCharSequence line = p.text.get(i);
					float w = mc.font.width(line);
					collector.submitText(pose, -w / 2F, top + i * 10F, line, false, Font.DisplayMode.POLYGON_OFFSET,
							FULL_BRIGHT, p.color, 0x60000000, 0);
				}
			}
		}
	}

	@Override
	protected float getTranslateY(int height, int guiScale) {
		return height / 2f;
	}

	@Override
	protected String getTextureLabel() {
		return "minehouse guide stage";
	}
}
