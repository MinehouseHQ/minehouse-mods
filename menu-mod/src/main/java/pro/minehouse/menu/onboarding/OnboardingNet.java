package pro.minehouse.menu.onboarding;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The name tag choice, a copy of the server's (minehouse-server {@code mods/tweaks-mod},
 * {@code pro.minehouse.tweaks.NametagsNet}): change both together. Having the {@link State}
 * channel tells the server to skip its vanilla dialog: this client asks in {@link OnboardingScreen}.
 *
 * <ul>
 * <li>server → {@link State} on join and after every change: 0 = not chosen yet, 1 = shown, 2 = hidden;</li>
 * <li>client → {@link Choose}: 1 = show, 2 = hide.</li>
 * </ul>
 */
final class OnboardingNet {
	static final int UNSET = 0;
	static final int SHOW = 1;
	static final int HIDE = 2;

	private OnboardingNet() {
	}

	record State(int state) implements CustomPacketPayload {
		static final Type<State> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse", "nametags_state"));
		static final StreamCodec<FriendlyByteBuf, State> CODEC = CustomPacketPayload.codec(
				(p, buf) -> buf.writeByte(p.state), buf -> new State(buf.readByte()));

		@Override
		public Type<State> type() {
			return TYPE;
		}
	}

	record Choose(int choice) implements CustomPacketPayload {
		static final Type<Choose> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse", "nametags_choose"));
		static final StreamCodec<FriendlyByteBuf, Choose> CODEC = CustomPacketPayload.codec(
				(p, buf) -> buf.writeByte(p.choice), buf -> new Choose(buf.readByte()));

		@Override
		public Type<Choose> type() {
			return TYPE;
		}
	}

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Choose.TYPE, Choose.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(State.TYPE, (p, ctx) -> Onboarding.nametagsState(p.state()));
	}

	static boolean canChoose() {
		return ClientPlayNetworking.canSend(Choose.TYPE);
	}

	static void choose(boolean hide) {
		if (canChoose()) {
			ClientPlayNetworking.send(new Choose(hide ? HIDE : SHOW));
		}
	}
}
