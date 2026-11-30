package pro.minehouse.menu.wardrobe;

import java.util.ArrayDeque;
import java.util.Deque;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import pro.minehouse.menu.Tr;

/**
 * A cosmetic you have just bought or put into the wardrobe spins in front of your face, like a
 * totem (MineHouse Cosmetics {@code CosmeticReveal}, Тимур 29.11). Vanilla's spin
 * ({@link LocalPlayer#displayItemActivation}) with the thing's own model, but without the totem's
 * sound and green particles: chimes, sparks bursting from it, and its name under it.
 *
 * <p>It is drawn under screens, so it waits until the window you bought it in is closed; several
 * (a bundle) play one after another. Without this mod the server shows vanilla's totem instead.
 */
public final class CosmeticReveal {
	public record Payload(String json) implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WardrobeNet.NS, "reveal"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = ByteBufCodecs.stringUtf8(4096).map(Payload::new, Payload::json).cast();

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	record Reveal(String id, boolean bought, String name, String hint) {
		static Reveal parse(String json) {
			JsonObject o = JsonParser.parseString(json).getAsJsonObject();
			String id = o.get("id").getAsString();
			String name = o.has("name") ? o.get("name").getAsString() : id;
			String hint = o.has("hint") ? o.get("hint").getAsString() : null;
			return new Reveal(id, "buy".equals(o.has("kind") ? o.get("kind").getAsString() : ""), name, hint);
		}

		ItemStack stack() {
			ItemStack stack = new ItemStack(Items.KNOWLEDGE_BOOK);
			Identifier model = Identifier.tryBuild(WardrobeNet.NS, id);
			if (model != null) stack.set(DataComponents.ITEM_MODEL, model);
			return stack;
		}
	}

	/** Ticks one reveal is on screen; vanilla's spin itself is 40. */
	static final int LENGTH = 56;
	/** When the thing is at the front of its spin: the sparks burst and the name shows. */
	private static final int BURST = 9;
	private static final int FADE = 10;
	private static final int MAX_QUEUED = 8;
	private static final int GOLD = 0xFFD36A, PURPLE = 0xD59BFF;

	private static final Deque<Reveal> queue = new ArrayDeque<>();
	private static Reveal active;
	private static int age;

	private CosmeticReveal() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		// Development only: look at what players without this mod see (vanilla's totem).
		if (Boolean.getBoolean("minehouse.reveal.vanilla")) return;
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> receive(payload.json()));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(CosmeticReveal::clear));
		ClientTickEvents.END_CLIENT_TICK.register(CosmeticReveal::tick);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "cosmetic_reveal"), CosmeticReveal::extract);
	}

	static void receive(String json) {
		Reveal r;
		try {
			r = Reveal.parse(json);
		} catch (RuntimeException e) {
			return;
		}
		if (queue.size() < MAX_QUEUED) queue.add(r);
	}

	static void clear() {
		queue.clear();
		active = null;
	}

	/** For the self-test: what is spinning now, and what waits. */
	static Reveal active() {
		return active;
	}

	static int queued() {
		return queue.size();
	}

	static void tick(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null) {
			clear();
			return;
		}
		if (active != null) {
			age++;
			effects(mc, player, active, age);
			if (age >= LENGTH) active = null;
		}
		// Under a screen the spin can't be seen: wait until the shop or preview window is closed.
		if (active == null && !queue.isEmpty() && mc.gui.screen() == null) {
			active = queue.poll();
			age = 0;
			player.displayItemActivation(active.stack());
			effects(mc, player, active, 0);
		}
	}

	private static void effects(Minecraft mc, LocalPlayer player, Reveal r, int t) {
		if (t == 0) {
			sound(mc, SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 0.9f);
			sound(mc, SoundEvents.ILLUSIONER_CAST_SPELL, r.bought() ? 1.6f : 1.3f, 0.35f);
		} else if (t == 5) {
			sound(mc, SoundEvents.AMETHYST_BLOCK_CHIME, 1.5f, 0.8f);
		} else if (t == BURST) {
			if (r.bought()) {
				sound(mc, SoundEvents.PLAYER_LEVELUP, 1.5f, 0.45f);
			} else {
				sound(mc, SoundEvents.END_PORTAL_FRAME_FILL, 1.2f, 0.7f);
				sound(mc, SoundEvents.ENCHANTMENT_TABLE_USE, 1.1f, 0.8f);
			}
			burst(player, r.bought());
		} else if (t == BURST + 4) {
			sound(mc, SoundEvents.AMETHYST_BLOCK_CHIME, 2.0f, 0.6f);
		}
		// Sparks keep drifting up around you while it spins (seen in third person and at the edges).
		if (t > 0 && t < 40 && t % 3 == 0) drift(player, r.bought(), t);
	}

	private static void sound(Minecraft mc, SoundEvent sound, float pitch, float volume) {
		mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
	}

	/** Out of the thing, in front of the face, in every direction. */
	private static void burst(LocalPlayer player, boolean bought) {
		var level = player.level();
		RandomSource random = player.getRandom();
		Vec3 at = player.getEyePosition().add(player.getLookAngle().scale(2.6));
		ParticleOptions second = bought ? ParticleTypes.WAX_ON : ParticleTypes.REVERSE_PORTAL;
		for (int i = 0; i < 24; i++) {
			Vec3 v = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize().scale(0.1 + random.nextDouble() * 0.08);
			if (i % 2 == 0) level.addParticle(ParticleTypes.END_ROD, at.x, at.y, at.z, v.x, v.y, v.z);
			level.addParticle(second, at.x, at.y, at.z, v.x * 2, v.y * 2, v.z * 2);
		}
	}

	/** A slow ring rising around the player. */
	private static void drift(LocalPlayer player, boolean bought, int t) {
		var level = player.level();
		double a = t * 0.55;
		for (int k = 0; k < 2; k++) {
			double ang = a + k * Math.PI;
			double x = player.getX() + Math.cos(ang) * 0.8, z = player.getZ() + Math.sin(ang) * 0.8;
			double y = player.getY() + 0.1 + t * 0.045;
			level.addParticle(bought ? ParticleTypes.WAX_ON : ParticleTypes.PORTAL, x, y, z, 0, 0.02, 0);
			level.addParticle(ParticleTypes.END_ROD, x, y, z, 0, 0.01, 0);
		}
	}

	/** «Куплено» / «В гардеробе», the name larger, a hint under it. */
	private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		Reveal r = active;
		Minecraft mc = Minecraft.getInstance();
		if (r == null || mc.gui.hud.isHidden() || mc.gui.screen() != null) return;
		float t = age + delta.getGameTimeDeltaPartialTick(false);
		if (t < BURST - 3) return;
		float alpha = Math.min(1f, (t - (BURST - 3)) / 5f) * Math.min(1f, (LENGTH - t) / FADE);
		if (alpha <= 0.03f) return;
		int a = Math.max(8, Math.round(alpha * 255)) << 24;
		int cx = g.guiWidth() / 2;
		// Under the spinning thing, above the chat.
		int y = Math.round(g.guiHeight() * 0.58f);
		int accent = r.bought() ? GOLD : PURPLE;

		// A soft dark plate so it reads over snow and sky.
		Component name = Component.literal(r.name()).withStyle(s -> s.withBold(true));
		int half = Math.max(Math.round(mc.font.width(name) * 1.6f), r.hint() == null ? 0 : mc.font.width(r.hint())) / 2 + 10;
		g.fill(cx - half, y - 5, cx + half, y + (r.hint() == null ? 30 : 42), Math.round(alpha * 0x70) << 24);

		String label = r.bought() ? Tr.s("✦ КУПЛЕНО ✦", "✦ BOUGHT ✦") : Tr.s("✦ В ГАРДЕРОБЕ ✦", "✦ IN YOUR WARDROBE ✦");
		g.centeredText(mc.font, Component.literal(label), cx, y, a | accent);

		// The name 1.6× and rising a little into place.
		float rise = Math.max(0f, 1f - (t - (BURST - 3)) / 6f) * 6f;
		g.pose().pushMatrix();
		g.pose().translate(cx, y + 12 + rise);
		g.pose().scale(1.6f, 1.6f);
		g.text(mc.font, name, -mc.font.width(name) / 2, 0, a | 0xFFFFFF, true);
		g.pose().popMatrix();

		if (r.hint() != null) g.centeredText(mc.font, Component.literal(r.hint()), cx, y + 30, a | 0xB8B8C8);
	}
}
