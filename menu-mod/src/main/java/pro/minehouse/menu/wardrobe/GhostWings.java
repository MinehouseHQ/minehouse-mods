package pro.minehouse.menu.wardrobe;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.model.EquipmentClientInfo.LayerType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * "Hide armor" keeps the elytra but makes it a ghost: 10% opacity. Observers learn it from a
 * custom_data flag the server puts on the projected chest stack (Cosmetics 0.48.0); for the local
 * player it comes from the wardrobe state (see WardrobeSelf.extract).
 */
public final class GhostWings {
	/** Same key as the server's ArmorVisibility.GHOST_WINGS. */
	static final String FLAG = "minehouse_ghost_wings";
	/** 10% of 255. */
	static final int ALPHA = 26;

	private GhostWings() {}

	public static boolean applies(LayerType type, Object state, ItemStack stack) {
		if (type != LayerType.WINGS) return false;
		if (state instanceof AvatarRenderState avatar && WardrobeSelf.ghostWings(avatar)) return true;
		return flagged(stack);
	}

	static boolean flagged(ItemStack stack) {
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data != null && data.copyTag().getBooleanOr(FLAG, false);
	}

	public static int tint(int color) {
		return (ALPHA << 24) | (color & 0xFFFFFF);
	}
}
