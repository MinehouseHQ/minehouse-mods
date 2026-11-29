package pro.minehouse.wardrobe;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Optional Luma poses for the owner. A negative frame means that copy is absent. */
public record LumaFrame(int entityId, int worn, int fitting) implements CustomPacketPayload {
	public static final Type<LumaFrame> TYPE = new Type<>(Identifier.parse("minehouse-cosmetics:luma_frame"));
	public static final StreamCodec<FriendlyByteBuf, LumaFrame> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, LumaFrame::entityId,
			ByteBufCodecs.VAR_INT, LumaFrame::worn,
			ByteBufCodecs.VAR_INT, LumaFrame::fitting,
			LumaFrame::new);

	@Override public Type<LumaFrame> type() { return TYPE; }
}
