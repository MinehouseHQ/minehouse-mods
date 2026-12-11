package pro.minehouse.menu.wardrobe;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.menu.mixin.ParticlePositionAccess;

/** A pair of staggered native gusts, drifting slowly like a vanilla wind charge, moving with the Wind wearer even at rest. */
final class WindOrbit {
	private static final int MAX_WEARERS = 16;
	private static final int LIFETIME = 30;
	private static final double RANGE_SQUARED = 20 * 20;
	private final Map<AbstractClientPlayer, Particle[]> active = new IdentityHashMap<>();
	private final Map<AbstractClientPlayer, Boolean> seen = new IdentityHashMap<>();

	void sample(Minecraft mc, AbstractClientPlayer player, Vec3 camera, long tick) {
		var density = mc.options.particles().get();
		if (density == ParticleStatus.MINIMAL || seen.size() >= MAX_WEARERS || player.distanceToSqr(camera) > RANGE_SQUARED
				|| player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) return;
		Pose pose = player.getPose();
		if (pose != Pose.STANDING && pose != Pose.CROUCHING) return;
		seen.put(player, Boolean.TRUE);
		var wisps = active.computeIfAbsent(player, ignored -> new Particle[2]);
		int count = density == ParticleStatus.DECREASED ? 1 : wisps.length;
		for (int i = 0; i < wisps.length; i++) {
			if (i >= count) {
				if (wisps[i] != null) wisps[i].remove();
				wisps[i] = null;
				continue;
			}
			Vec3 at = point(player.position(), player.getBbHeight(), tick, player.getId(), i);
			var wisp = wisps[i];
			// Stagger sprite resets and replace references cleared silently by a particle reload.
			if (Math.floorMod(tick + player.getId(), LIFETIME) == i * (LIFETIME / 2)) {
				if (wisp != null) wisp.remove();
				wisp = mc.particleEngine.createParticle(ParticleTypes.SMALL_GUST, at.x, at.y, at.z, 0, 0, 0);
				wisps[i] = wisp;
				if (wisp == null) continue;
				wisp.setLifetime(LIFETIME);
				mc.particleEngine.add(wisp);
			} else if (wisp != null && wisp.isAlive()) {
				// GustParticle ticks its sprite, but unlike Particle.tick it never updates xo/yo/zo.
				// Use the actual previous center for vanilla's render partial-tick interpolation.
				var prev = wisp.getBoundingBox().getBottomCenter();
				if (prev.distanceToSqr(at) > 1) prev = at; // don't streak across teleports
				var access = (ParticlePositionAccess) wisp;
				access.minehouse$setOldX(prev.x);
				access.minehouse$setOldY(prev.y);
				access.minehouse$setOldZ(prev.z);
				wisp.setPos(at.x, at.y, at.z);
			}
		}
	}

	static Vec3 point(Vec3 wearer, double height, long tick, int entity, int wisp) {
		double angle = Math.floorMod(tick, 150) * (Math.TAU / 150) + entity * .51 + wisp * Math.PI;
		double radius = .66 + wisp * .09;
		return wearer.add(Math.sin(angle) * radius, height * .57 + .17 * Math.sin(angle * 2 + wisp), Math.cos(angle) * radius);
	}

	void end() {
		active.entrySet().removeIf(entry -> {
			if (seen.containsKey(entry.getKey())) return false;
			remove(entry.getValue());
			return true;
		});
		seen.clear();
	}

	void clear() {
		seen.clear();
		end();
	}

	private static void remove(Particle[] wisps) {
		for (Particle wisp : wisps) if (wisp != null) wisp.remove();
	}
}
