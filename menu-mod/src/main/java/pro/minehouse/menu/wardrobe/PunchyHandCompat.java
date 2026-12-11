package pro.minehouse.menu.wardrobe;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelType;
import pro.minehouse.menu.MinehouseMenu;

/** Optional first-person integration with Punchy. */
public final class PunchyHandCompat {
	private static final String API = "punchy.api.PunchyApi";
	private static final String ID = "minehouse-client";
	private static LegacyArms legacyArms;
	private static boolean punchyPresent;
	private static int framesWithoutDraw;
	private static boolean silenceReported;
	private static volatile boolean drawFailed;
	private static volatile boolean seenDraw;

	private PunchyHandCompat() {}

	static void init() {
		var mod = FabricLoader.getInstance().getModContainer("punchy").orElse(null);
		if (mod == null) return;
		punchyPresent = true;
		String version = mod.getMetadata().getVersion().getFriendlyString();
		MinehouseMenu.LOG.info("Punchy {} found, connecting elemental hand overlays", version);
		try {
			Class<?> api = Class.forName(API);
			if (!Boolean.TRUE.equals(api.getMethod("supports", String.class).invoke(null, "draw_on_arm"))) {
				MinehouseMenu.LOG.warn("Punchy {} has no draw_on_arm support; trying its arm renderer directly", version);
				initLegacy();
				return;
			}
			Class<?> event = Class.forName(API + "$ArmDraw");
			Class<?> handler = Class.forName(API + "$ArmDrawHandler");
			var draw = new DrawAccess(getter(event, "player", Object.class), getter(event, "leftArm", boolean.class),
					getter(event, "slim", boolean.class), getter(event, "armPart", Object.class),
					getter(event, "poseStack", Object.class), getter(event, "sink", Object.class),
					getter(event, "light", int.class), getter(event, "overlay", int.class));
			Object listener = Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[]{handler}, (proxy, method, args) -> {
				return switch (method.getName()) {
					case "draw" -> { draw.submit(args[0]); yield null; }
					case "equals" -> proxy == args[0];
					case "hashCode" -> System.identityHashCode(proxy);
					case "toString" -> "MineHouse elemental hand layer";
					default -> throw new UnsupportedOperationException(method.getName());
				};
			});
			api.getMethod("drawOnArm", String.class, handler).invoke(null, ID, listener);
			MinehouseMenu.LOG.info("Enabled Punchy hand overlays for elemental wardrobe items");
		} catch (ClassNotFoundException e) {
			MinehouseMenu.LOG.warn("Punchy {} has no PunchyApi ({}); trying its arm renderer directly", version, e.getMessage());
			initLegacy();
		} catch (ReflectiveOperationException | LinkageError e) {
			MinehouseMenu.LOG.warn("Could not enable optional Punchy hand overlays", e);
		}
	}

	private static void initLegacy() {
		try {
			Class<?> renderer = Class.forName("punchy.client.render.PunchyArmRenderer", false, PunchyHandCompat.class.getClassLoader());
			var lookup = MethodHandles.privateLookupIn(renderer, MethodHandles.lookup());
			legacyArms = new LegacyArms(lookup.findStaticGetter(renderer, "fpModelDefault", PlayerModel.class),
					lookup.findStaticGetter(renderer, "fpModelSlim", PlayerModel.class));
			MinehouseMenu.LOG.info("Enabled legacy Punchy hand overlays for elemental wardrobe items");
		} catch (ReflectiveOperationException | LinkageError e) {
			MinehouseMenu.LOG.warn("Could not enable legacy Punchy hand overlays", e);
		}
	}

	/** Called once per first-person frame: says so in the log when Punchy is present but never asks us to draw. */
	public static void frame(boolean elementalWorn) {
		if (!punchyPresent || silenceReported || !elementalWorn) return;
		if (seenDraw || legacyArms != null) {
			framesWithoutDraw = 0;
			return;
		}
		if (++framesWithoutDraw == 600) {
			silenceReported = true;
			MinehouseMenu.LOG.warn("Punchy is installed and an elemental belt is worn, but Punchy never asked for an arm overlay "
					+ "in 600 first-person frames (API connected: {}). Send this line with Punchy's version.", !drawFailed);
		}
	}

	/** Observe only the native skin-arm submissions in the legacy first-person pass. */
	public static SubmitNodeCollector observeLegacyArms(Minecraft mc, SubmitNodeCollector nodes) {
		LegacyArms arms = legacyArms;
		LocalPlayer wearer = mc.player;
		if (arms == null || wearer == null || FirstPersonElementals.equipped(WardrobeNet.state) == null) return nodes;
		return (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
				new Class<?>[]{SubmitNodeCollector.class}, (proxy, method, args) -> {
			Object result;
			try {
				result = method.invoke(nodes, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
			// Punchy's base arms use this overload. Its armour and skin effects use other paths.
			if (method.getName().equals("submitModelPart") && args.length == 6) {
				arms.submit(mc, wearer, (ModelPart) args[0], (PoseStack) args[1], nodes, (int) args[3], (int) args[4]);
			}
			return result;
		});
	}

	private record LegacyArms(MethodHandle wide, MethodHandle slim) {
		void submit(Minecraft mc, LocalPlayer wearer, ModelPart part, PoseStack pose,
				SubmitNodeCollector nodes, int light, int overlay) throws Throwable {
			PlayerModelType width = wearer.getSkin().model();
			MethodHandle modelGetter = width == PlayerModelType.SLIM ? slim : wide;
			PlayerModel model = (PlayerModel) modelGetter.invokeExact();
			if (model == null) return;
			HumanoidArm arm = part == model.leftArm ? HumanoidArm.LEFT : part == model.rightArm ? HumanoidArm.RIGHT : null;
			if (arm != null) FirstPersonElementals.draw(mc, wearer, arm, width, part, pose, nodes, light, overlay);
		}
	}

	private static MethodHandle getter(Class<?> event, String name, Class<?> type) throws ReflectiveOperationException {
		return MethodHandles.publicLookup().findVirtual(event, name, MethodType.methodType(type))
				.asType(MethodType.methodType(type, Object.class));
	}

	private record DrawAccess(MethodHandle player, MethodHandle left, MethodHandle slim, MethodHandle part,
			MethodHandle pose, MethodHandle sink, MethodHandle light, MethodHandle overlay) {
		void submit(Object event) throws Throwable {
			if (FirstPersonElementals.equipped(WardrobeNet.state) == null) return;
			if (player.invokeExact(event) instanceof LocalPlayer wearer && part.invokeExact(event) instanceof ModelPart armPart
					&& pose.invokeExact(event) instanceof PoseStack matrices && sink.invokeExact(event) instanceof SubmitNodeCollector collector) {
				FirstPersonElementals.draw(Minecraft.getInstance(), wearer,
						(boolean) left.invokeExact(event) ? HumanoidArm.LEFT : HumanoidArm.RIGHT,
						(boolean) slim.invokeExact(event) ? PlayerModelType.SLIM : PlayerModelType.WIDE,
						armPart, matrices, collector, (int) light.invokeExact(event), (int) overlay.invokeExact(event));
			}
		}
	}
}
