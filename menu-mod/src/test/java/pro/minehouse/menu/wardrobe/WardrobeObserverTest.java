package pro.minehouse.menu.wardrobe;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.reflect.ReflectionFactory;

class WardrobeObserverTest {
	private static ClientLevel level;
	private static RemotePlayer wearer;

	@BeforeAll
	static void bootstrap() throws ReflectiveOperationException {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
				.forEach(DataComponentInitializers.PendingComponents::apply);
		// Display needs a client level to tick and an avatar to ride, but neither needs a client window.
		level = withoutConstructor(ClientLevel.class);
		var clientSide = Level.class.getDeclaredField("isClientSide");
		clientSide.setAccessible(true);
		clientSide.setBoolean(level, true);
		wearer = withoutConstructor(RemotePlayer.class);
	}

	@Test
	void flightOnlyMetadataSelectsTheSameFixedFrameForOwnerAndObserverWithoutWardrobeState() throws Exception {
		var source = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		var context = Display.ItemDisplay.class.getDeclaredMethod("setItemTransform", ItemDisplayContext.class);
		context.setAccessible(true);
		context.invoke(source, ItemDisplayContext.FIXED);
		var incoming = stack("minehouse-pet-flight:end_creeper", 73, "pet"); // FlyingPetServerTest's mounted sample
		source.getSlot(0).set(incoming);
		var metadata = source.getEntityData().packDirty();
		for (Avatar owner : List.of(withoutConstructor(LocalPlayer.class), wearer)) {
			var rider = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level) {
				@Override public Entity getVehicle() { return owner; }
			};
			rider.setId(42);
			var passengers = Entity.class.getDeclaredField("passengers");
			passengers.setAccessible(true);
			passengers.set(owner, com.google.common.collect.ImmutableList.of(rider));
			rider.getEntityData().assignValues(metadata);
			var state = new State();
			state.isFallFlying = true;
			var resolver = new ItemModelResolver(null) {
				@Override public void updateForNonLiving(ItemStackRenderState out, ItemStack item, ItemDisplayContext display, Entity entity) {
					assertEquals(ItemDisplayContext.FIXED, display);
					assertSame(rider, entity);
					state.bake(out, item);
				}
			};
			FlightPetLayer.extract(owner, state, false, resolver);
			var mounted = state.getData(FlightPetLayer.MOUNT);
			assertNotNull(mounted, "a mounted FIXED passenger must be usable before the first display tick");
			var baked = state.stacks.get(mounted.model());
			assertEquals(Identifier.parse("minehouse-pet-flight:end_creeper"), baked.get(DataComponents.ITEM_MODEL));
			assertEquals(73, FrameBlend.frame(baked));
			assertFalse(WardrobeSelf.isCosmeticDisplay(rider), "do not restore the native nametag over the replacement");
			rider.tick(); // establish the vanilla cache before testing subsequent updates

			var next = stack("minehouse-pet-flight:end_creeper", 74, "pet");
			receiveItemData(source, rider, next);
			assertEquals(73, FrameBlend.frame(rider.itemRenderState().itemStack()), "native cache has not ticked");
			FlightPetLayer.extract(owner, state, false, resolver);
			assertEquals(74, FrameBlend.frame(state.stacks.get(state.getData(FlightPetLayer.MOUNT).model())));

			FlightPetLayer.extract(owner, state, true, resolver);
			assertNull(state.getData(FlightPetLayer.MOUNT), "never use the active rider in a fitting preview");
			FlightPetLayer.extract(owner, state, false, resolver);
			assertNotNull(state.getData(FlightPetLayer.MOUNT));
			passengers.set(owner, com.google.common.collect.ImmutableList.of());
			FlightPetLayer.extract(owner, state, false, resolver);
			assertNull(state.getData(FlightPetLayer.MOUNT), "the layer never draws after passenger detach, even in a stale state");
			source.getSlot(0).set(incoming); // Restore the sender for the second recipient.
			source.getEntityData().packDirty();
		}
	}

	@ParameterizedTest
	@CsvSource({"demon_wings, 134", "angel_wings, 123"})
	void replacementWingPassengerAttachesToTheTorsoInActualGlide(String id, int glideFrame) {
		var source = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		var wings = passenger();
		var other = passenger();
		var frame = stack("minehouse-cosmetics-display:" + id, glideFrame, "backpack");
		receiveItemData(source, wings, frame);
		receiveItemData(source, other, stack("minehouse-cosmetics:basic_backpack", 0, "backpack"));
		var state = new State();
		state.pose = Pose.FALL_FLYING;
		state.isFallFlying = true;
		WardrobeSelf.extractObserved(ItemStack.EMPTY, List.of(other, wings), state, 0, state::bake, limb -> fail());
		assertTrue(WardrobeSelf.isCosmeticDisplay(wings), "updated clients must not also render the fallback display");
		var attached = state.stack(WardrobeSelf.BACKPACK);
		assertNotNull(attached, "first received glide frame attaches to the torso");
		assertEquals(frame.get(DataComponents.ITEM_MODEL), attached.get(DataComponents.ITEM_MODEL));
		assertEquals(glideFrame, FrameBlend.frame(attached));
		assertNull(state.getData(WardrobeSelf.EXTRA_BACKPACKS), "unrelated cosmetics keep their old flight gate");
		var unrelatedAlias = passenger();
		receiveItemData(source, unrelatedAlias, stack("minehouse-cosmetics-display:basic_backpack", 0, "backpack"));
		assertFalse(WardrobeSelf.isCosmeticDisplay(unrelatedAlias), "do not capture the entire fallback namespace");
	}

	@ParameterizedTest
	@CsvSource({"demon_wings, angel_wings", "angel_wings, demon_wings"})
	void localReplacementRequiresTheExactWornSelector(String id, String other) {
		var alias = Identifier.parse("minehouse-cosmetics-display:items/" + id + ".json");
		var canonical = Identifier.parse("minehouse-cosmetics:items/" + id + ".json");
		assertTrue(WardrobeSelf.hasElytraWingSelector(id, alias::equals));
		assertFalse(WardrobeSelf.hasElytraWingSelector(id, canonical::equals), "an older pack is not a replacement pack");
		assertFalse(WardrobeSelf.hasElytraWingSelector(other, alias::equals), "other variant's selector does not enable this one");
		assertFalse(WardrobeSelf.hasElytraWingSelector("basic_backpack", key -> fail("not allowlisted")));
	}

	@ParameterizedTest
	@CsvSource({"demon_wings, 134", "angel_wings, 123"})
	void localReplacementOnlyClearsRenderStateAfterBakingTheWings(String id, int glideFrame) {
		var elytra = new ItemStack(Items.ELYTRA);
		elytra.setDamageValue(33);
		var frame = stack("minehouse-cosmetics:" + id, glideFrame, "backpack");
		for (Pose pose : List.of(Pose.STANDING, Pose.CROUCHING, Pose.FALL_FLYING)) {
			var state = new State();
			state.pose = pose;
			state.isFallFlying = pose == Pose.FALL_FLYING;
			state.chestEquipment = elytra;
			state.showCape = true;
			WardrobeSelf.extractElytraWings(state, frame, (out, item) -> {});
			assertSame(elytra, state.chestEquipment, "missing geometry must not hide native elytra");
			assertTrue(state.showCape);
			WardrobeSelf.extractElytraWings(state, frame, state::bake);
			assertSame(frame, state.stack(WardrobeSelf.BACKPACK));
			assertTrue(state.chestEquipment.isEmpty());
			assertFalse(state.showCape);
			assertTrue(elytra.has(DataComponents.GLIDER));
			assertEquals(33, elytra.getDamageValue());
		}
		var state = new State();
		state.pose = Pose.FALL_FLYING;
		state.chestEquipment = elytra;
		WardrobeSelf.extractElytraWings(state, frame, (out, item) -> fail("pose alone is not flight"));
		assertSame(elytra, state.chestEquipment);
		state.pose = Pose.STANDING;
		state.chestEquipment = new ItemStack(Items.IRON_CHESTPLATE);
		WardrobeSelf.extractElytraWings(state, frame, state::bake);
		assertTrue(state.chestEquipment.is(Items.IRON_CHESTPLATE));
	}

	@Test
	void mantisUsesLiveMarkerForTheArmPairWithoutARigidBeltFallback() {
		var marker = passenger();
		var source = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		var stack = stack("minehouse-cosmetics:afterlife_mantis", 0, "belt");
		receiveItemData(source, marker, stack);
		var state = new State();
		state.skin = PlayerSkin.insecure(null, null, null, PlayerModelType.WIDE);
		var ids = new ArrayList<Identifier>();
		var head = new ItemStack(Items.IRON_HELMET);
		state.headEquipment = head;
		var pack = passenger();
		var packStack = stack("minehouse-cosmetics:pack", 1, "backpack");
		pack.getSlot(0).set(packStack);
		Function<Identifier, ItemStackRenderState> bakeLimb = id -> {
			ids.add(id);
			var out = new ItemStackRenderState();
			out.newLayer();
			return out;
		};

		WardrobeSelf.extractObserved(head, List.of(marker, pack), state, 23, state::bake, bakeLimb);
		assertTrue(ids.isEmpty(), "an unmarked belt stack must not activate limbs");
		assertNull(state.stack(WardrobeSelf.BELT), "not a rigid belt even without the marker tag");
		stack = stack.copy();
		stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(),
				List.of("f0", "belt", "limbs"), List.of()));
		receiveItemData(source, marker, stack);
		assertNull(marker.itemRenderState());
		assertTrue(WardrobeSelf.isCosmeticDisplay(marker));
		WardrobeSelf.extractObserved(head, List.of(pack, marker), state, 95, state::bake, bakeLimb);
		assertEquals(List.of(Identifier.parse("minehouse-menu:elemental/mantis/right_arm_wide/f0"),
				Identifier.parse("minehouse-menu:elemental/mantis/left_arm_wide/f0")), ids);
		assertEquals(2, state.getData(ElementalLimbLayer.MODELS).size());
		assertNull(state.stack(WardrobeSelf.BELT));
		assertFalse(WardrobeSelf.hidesLegs(state));
		assertSame(head, state.headEquipment);
		assertSame(packStack, state.stack(WardrobeSelf.BACKPACK));

		var missing = new State();
		missing.skin = state.skin;
		WardrobeSelf.extractObserved(head, List.of(marker), missing, 96, (out, item) -> fail("no rigid fallback"), id -> null);
		assertNull(missing.getData(ElementalLimbLayer.MODELS));
		receiveItemData(source, marker, ItemStack.EMPTY);
		var removed = new State();
		removed.skin = state.skin;
		WardrobeSelf.extractObserved(head, List.of(marker), removed, 97, removed::bake, id -> fail("removed marker"));
		assertNull(removed.getData(ElementalLimbLayer.MODELS));
	}

	@ParameterizedTest
	@CsvSource({"magma, 4", "wind, 5"})
	void nativeElementalMarkerSubmitsBothLegsOnTheSamePhase(String kind, int size) {
		var marker = passenger();
		var source = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		var stack = stack("minehouse-cosmetics:elemental_" + kind, 0, "belt");
		stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(),
				List.of("f0", "belt", "limbs"), List.of()));
		receiveItemData(source, marker, stack);
		assertNull(marker.itemRenderState());
		var state = new State();
		state.skin = PlayerSkin.insecure(null, null, null, PlayerModelType.SLIM);
		var ids = new ArrayList<Identifier>();
		WardrobeSelf.extractObserved(ItemStack.EMPTY, List.of(marker), state, 15,
				(out, item) -> fail("unexpected rigid fallback"), id -> {
					ids.add(id);
					var out = new ItemStackRenderState();
					out.newLayer();
					return out;
				});
		String prefix = "minehouse-menu:elemental/" + kind + "/";
		assertTrue(ids.contains(Identifier.parse(prefix + "right_leg/f" + (kind.equals("wind") ? 45 : 30) + "")));
		assertTrue(ids.contains(Identifier.parse(prefix + "left_leg/f" + (kind.equals("wind") ? 45 : 30) + "")));
		assertEquals(size, state.getData(ElementalLimbLayer.MODELS).size());
		assertNull(state.stack(WardrobeSelf.BELT));
		assertFalse(WardrobeSelf.hidesLegs(state));
	}

	@Test
	void usesUpdatedTrackedFrameBeforeDisplayTick() {
		var display = passenger();
		var source = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		receiveItemData(source, display, stack("minehouse-cosmetics:pack", 8, "backpack"));
		display.tick();
		receiveItemData(source, display, stack("minehouse-cosmetics:pack", 17, "backpack"));
		assertEquals(8, FrameBlend.frame(display.itemRenderState().itemStack()));
		assertEquals(17, FrameBlend.frame(extract(ItemStack.EMPTY, display).stack(WardrobeSelf.BACKPACK)));
		display.tick();
		assertEquals(17, FrameBlend.frame(extract(ItemStack.EMPTY, display).stack(WardrobeSelf.BACKPACK)));
	}

	@Test
	void drawsFirstShoulderMetadataBeforeCacheExists() {
		var display = passenger();
		var incoming = stack("minehouse-cosmetics-display:karat", 800, "hat");
		display.getSlot(0).set(incoming);
		assertNull(display.itemRenderState());
		assertAll(
				() -> assertSame(incoming, extract(ItemStack.EMPTY, display).stack(WardrobeSelf.SHOULDER)),
				() -> assertTrue(WardrobeSelf.isCosmeticDisplay(display), "suppress vanilla duplicate"));
	}

	@Test
	void clearsRemovedBeltBeforeTickButSuppressesTheCachedCopy() {
		var display = passenger();
		var source = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
		receiveItemData(source, display, stack("minehouse-cosmetics:belt", 0, "belt"));
		display.tick();
		assertTrue(WardrobeSelf.hidesLegs(extract(ItemStack.EMPTY, display)));
		receiveItemData(source, display, ItemStack.EMPTY);
		var render = extract(ItemStack.EMPTY, display);
		assertAll(
				() -> assertNull(render.stack(WardrobeSelf.BELT)),
				() -> assertFalse(WardrobeSelf.hidesLegs(render)),
				() -> assertTrue(WardrobeSelf.isCosmeticDisplay(display), "suppress stale vanilla copy"));
		display.tick();
		assertFalse(WardrobeSelf.isCosmeticDisplay(display));
	}

	@Test
	void equipmentWinsAnOverlappingPerchChangeWithoutHidingTheBackpack() {
		var shoulder = passenger();
		var perched = stack("minehouse-cosmetics-display:karat", 800, "hat");
		shoulder.getSlot(0).set(perched);
		var backpack = passenger();
		var pack = stack("minehouse-cosmetics:pack", 8, "backpack");
		backpack.getSlot(0).set(pack);

		var helmet = new ItemStack(Items.IRON_HELMET);
		var wornOnShoulder = extract(helmet, shoulder, backpack);
		assertSame(helmet, wornOnShoulder.headEquipment);
		assertSame(perched, wornOnShoulder.stack(WardrobeSelf.SHOULDER));
		assertSame(pack, wornOnShoulder.stack(WardrobeSelf.BACKPACK));

		var crown = stack("minehouse-cosmetics:karat", 450, "hat");
		var overlap = extract(crown, backpack, shoulder);
		assertSame(crown, overlap.stacks.get(overlap.headItem));
		assertNull(overlap.stack(WardrobeSelf.SHOULDER));
		assertSame(pack, overlap.stack(WardrobeSelf.BACKPACK));
	}

	@Test
	void movesOlderServerShoulderEquipmentAndIgnoresNonWardrobeDisplays() {
		var other = passenger();
		other.getSlot(0).set(stack("minehouse-cosmetics-display:unrelated", 8, "backpack"));
		other.tick();
		var head = stack("minehouse-cosmetics:karat", 800, "hat");
		var render = extract(head, other);
		assertTrue(render.headItem.isEmpty());
		assertSame(head, render.stack(WardrobeSelf.SHOULDER));
		assertNull(render.stack(WardrobeSelf.BACKPACK));
		assertFalse(WardrobeSelf.isCosmeticDisplay(other));
	}

	@Test
	void holdsConfirmedFramesUntilAnotherEquipmentOrMetadataUpdate() throws InterruptedException {
		var previous = WardrobeNet.state;
		var idle = new WardrobeNet.Clip(0, 10, true);
		var walk = new WardrobeNet.Clip(10, 20, true);
		var catalogue = List.of(animated("fixture_hat", "hat", idle, walk),
				animated("fixture_pack", "backpack", idle, walk), animated("fixture_belt", "belt", idle, walk));
		WardrobeNet.state = new WardrobeNet.State(0, "", catalogue, Map.of(), ArmorVisibility.VISIBLE);
		try {
			var hat = stack("minehouse-cosmetics:fixture_hat", 9, "hat");
			var backpack = passenger();
			backpack.getSlot(0).set(stack("minehouse-cosmetics:fixture_pack", 9, "backpack"));
			var belt = passenger();
			belt.getSlot(0).set(stack("minehouse-cosmetics:fixture_belt", 9, "belt"));
			extract(hat, backpack, belt); // The first samples start the old observer clock.
			Thread.sleep(100); // Two 20 fps frame periods, with no new equipment or metadata.
			var held = extract(hat, backpack, belt);
			assertAll("f0 (the next idle frame) was never sent",
					() -> assertEquals(9, FrameBlend.frame(held.stacks.get(held.headItem))),
					() -> assertEquals(9, FrameBlend.frame(held.stack(WardrobeSelf.BACKPACK))),
					() -> assertEquals(9, FrameBlend.frame(held.stack(WardrobeSelf.BELT))));

			// The next samples can jump to another clip rather than advance the old loop.
			backpack.getSlot(0).set(stack("minehouse-cosmetics:fixture_pack", 17, "backpack"));
			var updated = extract(stack("minehouse-cosmetics:fixture_hat", 12, "hat"), belt, backpack);
			assertEquals(12, FrameBlend.frame(updated.stacks.get(updated.headItem)));
			assertEquals(17, FrameBlend.frame(updated.stack(WardrobeSelf.BACKPACK)));
			assertEquals(9, FrameBlend.frame(updated.stack(WardrobeSelf.BELT)));
		} finally {
			WardrobeNet.state = previous;
		}
	}

	private static WardrobeNet.Item animated(String id, String slot, WardrobeNet.Clip idle, WardrobeNet.Clip walk) {
		return new WardrobeNet.Item(id, slot, id, 0, true, null, null, 30, 20, null,
				Map.of("idle", idle, "walk", walk), false, false);
	}

	private static Display.ItemDisplay passenger() {
		return new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level) {
			@Override public Entity getVehicle() { return wearer; }
		};
	}

	private static void receiveItemData(Display.ItemDisplay source, Display.ItemDisplay display, ItemStack stack) {
		source.getSlot(0).set(stack);
		// Same application path as ClientPacketListener.handleSetEntityData.
		display.getEntityData().assignValues(source.getEntityData().packDirty());
	}

	private static <T> T withoutConstructor(Class<T> type) throws ReflectiveOperationException {
		var factory = ReflectionFactory.getReflectionFactory();
		return type.cast(factory.newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
	}

	private static ItemStack stack(String model, int frame, String slot) {
		var stack = new ItemStack(Items.PAPER);
		stack.set(DataComponents.ITEM_MODEL, Identifier.parse(model));
		stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of("belt".equals(slot)),
				List.of("f" + frame, slot), List.of()));
		return stack;
	}

	private static State extract(ItemStack head, Entity... passengers) {
		var state = new State();
		state.pose = Pose.STANDING;
		if (head.is(Items.IRON_HELMET)) {
			state.headEquipment = head;
		} else if (!head.isEmpty()) {
			state.bake(state.headItem, head);
		}
		WardrobeSelf.extractObserved(head, List.of(passengers), state, 0, state::bake, id -> fail("unexpected limb model"));
		return state;
	}

	// Plain JUnit does not install Fabric's render-state mixin or load baked item models.
	private static class State extends AvatarRenderState {
		private final Map<RenderStateDataKey<?>, Object> data = new HashMap<>();
		private final Map<ItemStackRenderState, ItemStack> stacks = new IdentityHashMap<>();

		@Override public <T> void setData(RenderStateDataKey<T> key, T value) { data.put(key, value); }
		@Override @SuppressWarnings("unchecked")
		public <T> T getData(RenderStateDataKey<T> key) { return (T) data.get(key); }

		void bake(ItemStackRenderState out, ItemStack stack) {
			out.clear();
			out.newLayer();
			stacks.put(out, stack);
		}

		ItemStack stack(RenderStateDataKey<ItemStackRenderState> key) {
			return stacks.get(getData(key));
		}
	}
}
