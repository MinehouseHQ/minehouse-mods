package pro.minehouse.menu.voicechat;

import org.joml.Vector3f;
import org.joml.Vector3fc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * The speaking icon above the name of a player who talks (Timur 01.12, as in Plasmo Voice and
 * Simple Voice Chat): a small billboard over the head, facing the camera, while their voice plays.
 */
final class VoiceHeads {
	private static final Identifier SPEAKING = Identifier.fromNamespaceAndPath("minehouse-menu", "textures/gui/voice/speaking.png");
	/** Half the icon's side, blocks. */
	private static final float HALF = 0.11f;

	private VoiceHeads() {
	}

	static void init() {
		LevelRenderEvents.COLLECT_SUBMITS.register(VoiceHeads::submit);
	}

	private static void submit(LevelRenderContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null || !VoiceClient.active()) {
			return;
		}

		Camera camera = mc.gameRenderer.mainCamera();
		Vec3 cam = camera.position();
		Vector3fc left = camera.leftVector();
		Vector3fc up = camera.upVector();
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		PoseStack pose = ctx.poseStack();

		for (VoicePayloads.Entry e : VoiceClient.players.values()) {
			if (VoiceClient.isMusic(e) || !VoiceClient.speaking(e.id())) {
				continue;
			}
			Player player = mc.level.getPlayerByUUID(e.uuid());
			if (player == null || player == mc.player && mc.options.getCameraType().isFirstPerson() || player.isInvisibleTo(mc.player)) {
				continue;
			}
			// Above the name tag: the tag sits about half a block over the head.
			Vec3 at = player.getPosition(partial).add(0, player.getBbHeight() + (player.isDiscrete() ? 0.55 : 0.82), 0);
			Vector3f c = new Vector3f((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z));
			Vector3f ax = new Vector3f(left).mul(-HALF);
			Vector3f ay = new Vector3f(up).mul(HALF);
			ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityTranslucentEmissive(SPEAKING), (p, vc) -> quad(p, vc, c, ax, ay));
		}
	}

	private static void quad(PoseStack.Pose p, VertexConsumer vc, Vector3f c, Vector3f ax, Vector3f ay) {
		float[][] corners = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};
		Vector3f n = new Vector3f(ax).cross(ay).normalize();
		for (int pass = 0; pass < 2; pass++) {
			for (int j = 0; j < 4; j++) {
				float[] q = corners[pass == 0 ? j : 3 - j];
				vc.addVertex(p, c.x + ax.x * q[0] + ay.x * q[1], c.y + ax.y * q[0] + ay.y * q[1], c.z + ax.z * q[0] + ay.z * q[1])
						.setColor(0xFFFFFFFF).setUv(q[2], q[3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT)
						.setNormal(p, n.x, n.y, n.z);
			}
		}
	}
}
