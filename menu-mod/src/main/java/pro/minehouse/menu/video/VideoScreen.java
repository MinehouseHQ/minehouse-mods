package pro.minehouse.menu.video;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import pro.minehouse.menu.Tr;
import pro.minehouse.menu.intro.Intro;
import pro.minehouse.menu.intro.IntroScreen;

/**
 * Black, with the download's progress, until the video is on disk; then the intro player shows it.
 * Only Esc leaves (here and in the player's «Пропустить»): a stray key or click while it loads used
 * to end it unseen. When it was really watched, the server is told ({@link VideoNet#watched}).
 */
final class VideoScreen extends Screen {
	private final VideoCache.Job job;
	/** Offered by the server on its own (not the «Трейлер» button): skipped if already seen here. */
	private final boolean auto;
	private final Runnable back;
	private boolean done;

	VideoScreen(VideoCache.Job job, boolean auto, Runnable back) {
		super(Component.literal("MineHouse"));
		this.job = job;
		this.auto = auto;
		this.back = back;
	}

	@Override
	public void tick() {
		if (this.done) {
			return;
		}
		switch (this.job.state) {
			case READY -> {
				this.done = true;
				Intro.Meta meta = this.job.meta;
				if (this.auto && VideoSeen.has(this.job.id, meta.version())) {
					VideoNet.seen(this.job.id, meta.version()); // the server forgot: remind it, don't replay
					this.back.run();
					return;
				}
				IntroScreen[] player = new IntroScreen[1];
				player[0] = new IntroScreen(() -> {
					// Once it was on screen it counts, even skipped: Esc while it still loads does not.
					if (player[0].shown()) VideoNet.seen(this.job.id, meta.version());
					this.back.run();
				}, meta, this.job.dir, true, true);
				this.minecraft.gui.setScreen(player[0]);
			}
			case FAILED -> this.leave();
			default -> {
			}
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, 0xFF000000);
		float p = this.job.progress();
		String text = p < 0 ? Tr.s("Загружаем трейлер…", "Loading the trailer…")
				: Tr.s("Загружаем трейлер… ", "Loading the trailer… ") + Math.round(p * 100) + "%";
		int cx = this.width / 2;
		int cy = this.height / 2;
		graphics.centeredText(this.font, text, cx, cy - 10, 0xFFD4D4D8);
		int w = Math.min(200, this.width - 40);
		graphics.fill(cx - w / 2, cy + 4, cx + w / 2, cy + 6, 0xFF27272A);
		if (p > 0) {
			graphics.fill(cx - w / 2, cy + 4, cx - w / 2 + Math.round(w * p), cy + 6, 0xFFA78BFA);
		}
		String hint = Tr.s("Esc — пропустить", "Esc to skip");
		graphics.text(this.font, hint, this.width - this.font.width(hint) - 6, this.height - 14, 0x80FFFFFF, true);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape()) this.leave();
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return true;
	}

	@Override
	public void onClose() {
		this.leave();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private void leave() {
		if (this.done) {
			return;
		}
		this.done = true;
		this.back.run(); // the download goes on: next time it plays at once
	}
}
