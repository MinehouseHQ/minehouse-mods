package pro.minehouse.spaceclient;

import pro.minehouse.menu.Tr;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * A gravity lift's speed (Timur 30.11: open a menu and slide it): -100% pulls you to the lift at
 * full speed, 0 just holds you floating, +100% pushes you away at full speed. The mouse wheel
 * moves it too.
 */
public final class LiftScreen extends Screen {
	private final BlockPos lift;
	private float speed;
	private Slider slider;

	public LiftScreen(BlockPos lift, float speed) {
		super(Component.literal(Tr.s("Гравитационный лифт", "Gravity lift")));
		this.lift = lift;
		this.speed = speed;
	}

	@Override
	protected void init() {
		int w = Math.min(240, width - 20);
		int left = (width - w) / 2;
		int y = height / 2 - 20;
		slider = addRenderableWidget(new Slider(left, y, w, (speed + 1) / 2));
		addRenderableWidget(Button.builder(Component.literal(Tr.s("Готово", "Done")), b -> onClose()).bounds(left + w / 2 - 50, y + 30, 100, 20).build());
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (scrollY != 0) {
			slider.set(speed + (float) Math.signum(scrollY) * 0.05f);
			return true;
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		g.centeredText(font, title.getString(), width / 2, height / 2 - 48, 0xFFFFFFFF);
		g.centeredText(font, Tr.s("§7Колесо мыши или ползунок. Shift в лифте: в другую сторону", "§7Mouse wheel or the slider. Shift in the lift: the other way"), width / 2, height / 2 + 36 + 20, 0xFFFFFFFF);
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	static String label(float speed) {
		int pct = Math.round(speed * 100);
		String what = pct > 0 ? Tr.s("отталкивает", "pushes away") : pct < 0 ? Tr.s("притягивает", "pulls in") : Tr.s("держит на месте", "holds in place");
		return Tr.s("Скорость: ", "Speed: ") + Math.abs(pct) + "% (" + what + ")";
	}

	private final class Slider extends AbstractSliderButton {
		Slider(int x, int y, int w, double value) {
			super(x, y, w, 20, Component.literal(label(speed)), value);
		}

		void set(float s) {
			setValue((Mth.clamp(s, -1f, 1f) + 1) / 2);
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(label(speed())));
		}

		private float speed() {
			return Math.round(((float) value * 2 - 1) * 20) / 20f;
		}

		@Override
		protected void applyValue() {
			float s = speed();
			if (s != speed) {
				speed = s;
				LiftClient.setSpeed(lift, s);
			}
		}
	}
}
