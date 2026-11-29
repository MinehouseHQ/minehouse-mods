package pro.minehouse.menu.wardrobe;

import java.util.HashSet;
import java.util.Set;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * A player carrying their pet (pet wheel «Взять на руки», cosmetics-mod {@code PetHold}): the server
 * holds the pet in front of the chest; we put both arms under it. Players without this mod see the
 * pet in front of the player with the arms hanging.
 */
public final class PetCarry {
	public record CarryPayload(int player, boolean carrying) implements CustomPacketPayload {
		static final Type<CarryPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WardrobeNet.NS, "pet_carry"));
		static final StreamCodec<FriendlyByteBuf, CarryPayload> CODEC = CustomPacketPayload.codec(CarryPayload::write, CarryPayload::new);

		CarryPayload(FriendlyByteBuf buf) {
			this(buf.readVarInt(), buf.readBoolean());
		}

		void write(FriendlyByteBuf buf) {
			buf.writeVarInt(player);
			buf.writeBoolean(carrying);
		}

		@Override
		public Type<CarryPayload> type() {
			return TYPE;
		}
	}

	private static final Set<Integer> carrying = new HashSet<>();

	private PetCarry() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(CarryPayload.TYPE, CarryPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(CarryPayload.TYPE, (payload, context) -> {
			if (payload.carrying()) carrying.add(payload.player());
			else carrying.remove(payload.player());
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> carrying.clear());
	}

	/** After vanilla posed the model: both forearms forward and in, under the pet. */
	public static void pose(AvatarRenderState state, HumanoidModel<?> model) {
		if (!carrying.contains(state.id)) {
			return;
		}
		model.rightArm.xRot = -0.95F;
		model.rightArm.yRot = -0.32F;
		model.rightArm.zRot = 0.0F;
		model.leftArm.xRot = -0.95F;
		model.leftArm.yRot = 0.32F;
		model.leftArm.zRot = 0.0F;
	}
}
