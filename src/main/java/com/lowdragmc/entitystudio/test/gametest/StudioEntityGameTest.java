package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESStateReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The server half of the in-world runtime (design doc 16 §4), on a real server, the only place the central claim can be
 * checked: the server carries animation references and nothing else — no skeleton, no clip, no graph, no evaluation.
 * Everything here would pass on a dedicated server that has never seen an EntityStudio asset.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StudioEntityGameTest {

    private StudioEntityGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void entityTypeIsRegistered(GameTestHelper helper) {
        var id = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "studio_entity");
        assertTrue(helper, "studio_entity is in the entity registry", BuiltInRegistries.ENTITY_TYPE.containsKey(id));
        assertEq(helper, "and it is our type", ESEntities.STUDIO_ENTITY.get(), BuiltInRegistries.ENTITY_TYPE.get(id));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void assetReferencesReplicateAsStrings(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setPrefabRef(ResourceLocation.parse("estest:prefab_ref"));
        entity.setBlueprintOverride("abp-ref");

        assertEq(helper, "prefab reference survived", ResourceLocation.parse("estest:prefab_ref"), entity.prefabRef());
        assertEq(helper, "blueprint override survived", "abp-ref", entity.blueprintOverride());
        helper.succeed();
    }

    /**
     * Doc 16 §4.1: the server never resolves what those strings name. The prefab resolves — structure is entity data
     * and the server holds the tree — but nothing inside it does: no mesh, no skeleton, no blueprint. The entity still
     * spawns, ticks and moves, because movement is the server's job and animation is not. If the server were quietly
     * loading skeletons or compiling graphs, this is the test that would start failing.
     *
     * <p>The prefab here is real so that a real mover moves it: an earlier version used a garbage prefab reference, and
     * the motion it asserted came from a cruder movement implementation that is gone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void serverNeedsNoAssetsAtAll(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        entity.setBlueprintOverride("no/such/blueprint.es_abp");
        MoverPrefabs.walk(entity, 4f);

        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "the entity survived a second of ticking with unresolvable assets", entity.isAlive());
        assertTrue(
                helper,
                "and it moved, because movement is the server's job and animation is not",
                entity.getDeltaMovement().horizontalDistanceSqr() > 1e-6);
        helper.succeed();
    }

    /**
     * What is saved is what is replicated: the components' state, through the same schema (in its named form). It used
     * to be two {@code CompoundTag}s whose shape only the entity class knew, so a new kind of component state meant
     * editing an entity class.
     *
     * <p>Restored on a tick rather than on load: the trees are built by the entity tick, and state applied before there
     * is anything to apply it to would address slots that do not exist.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void componentStateSurvivesSaveAndLoad(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(entity, "Charge", "IsRolling");
        blueprint.animContext().setFloat("Charge", 3.5f).setBool("IsRolling", true);
        ESGameTestHelpers.tick(entity);

        CompoundTag saved = new CompoundTag();
        entity.saveWithoutId(saved);
        assertTrue(
                helper,
                "something was written",
                !ESGameTestHelpers.savedState(saved).isEmpty());

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(loaded, "Charge", "IsRolling");
        ESGameTestHelpers.tick(loaded);

        assertEq(helper, "the float came back", 3.5f, restored.animContext().getFloat("Charge", -1f), 1e-6f);
        assertTrue(helper, "and so did the bool", restored.animContext().getBool("IsRolling", false));
        helper.succeed();
    }

    /**
     * Any body wearing a prefab saves its components' state, not only ours (doc 65 §10.19): a pig's was never written,
     * so its blueprint's values were lost on every reload.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVanillaBodysComponentStateSurvivesSaveAndLoad(GameTestHelper helper) {
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        pig.setNoAi(true);
        ESGameTestHelpers.giveBlueprintReading(pig, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(pig);
        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        assertTrue(
                helper,
                "written, under its mount",
                ESGameTestHelpers.savedState(saved).contains(MoverPrefabs.MOUNT));

        Pig loaded = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 1));
        loaded.setNoAi(true);
        loaded.load(saved);
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(loaded, "Charge");
        ESGameTestHelpers.tick(loaded);
        assertEq(helper, "on its tree", 3.5f, restored.animContext().getFloat("Charge", -1f), 1e-6f);
        restored.animContext().setFloat("Charge", 7f);
        ESGameTestHelpers.tick(loaded);
        CompoundTag again = loaded.saveWithoutId(new CompoundTag());
        again.remove(Entity.UUID_TAG);

        Pig third = helper.spawn(EntityType.PIG, new BlockPos(3, 2, 1));
        third.setNoAi(true);
        third.load(again);
        AnimationBlueprintComponent last = ESGameTestHelpers.giveBlueprintReading(third, "Charge");
        ESGameTestHelpers.tick(third);
        assertEq(
                helper,
                "what the tree held is what was saved",
                7f,
                last.animContext().getFloat("Charge", -1f),
                1e-6f);
        helper.succeed();
    }

    /**
     * A body whose trees go before it is saved or copied keeps what they held: a stopping server saves loaded entities
     * once more after their level's trees are gone, and a player is copied onto their respawn after theirs are.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodysStateIsHeldWhenItsTreesGoFirst(GameTestHelper helper) {
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        pig.setNoAi(true);
        ESGameTestHelpers.giveBlueprintReading(pig, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(pig);
        pig.discard();
        assertTrue(helper, "its trees gone with it", ESEntityRuntime.of(pig) == null);
        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        assertTrue(
                helper,
                "saved all the same, under its mount",
                ESGameTestHelpers.savedState(saved).contains(MoverPrefabs.MOUNT));

        Pig loaded = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 1));
        loaded.setNoAi(true);
        loaded.load(saved);
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(loaded, "Charge");
        ESGameTestHelpers.tick(loaded);
        assertEq(helper, "and on its tree again", 3.5f, restored.animContext().getFloat("Charge", -1f), 1e-6f);
        helper.succeed();
    }

    /**
     * What was read for a mount is dropped once its parts change (components or objects added or taken off for a
     * scene): it is numbered by slots it no longer has. Values set leave it be.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountsStateReadGoesWhenItsPartsChange(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        ESMount mount = IESEntity.of(loaded).esMount(MoverPrefabs.MOUNT);
        CompoundTag before = new CompoundTag();
        before.putFloat("speed", 1f);
        CompoundTag after = new CompoundTag();
        after.putFloat("speed", 2f);
        IESEntity.of(loaded)
                .updateESMount(mount.withOverrides(MountOverrides.NONE.taking(
                        UUID.randomUUID(), UUID.randomUUID(), before, after, List.of(List.of("speed")))));
        assertTrue(
                helper,
                "a value set: what was read kept",
                ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag()))
                        .contains(MoverPrefabs.MOUNT));
        IESEntity.of(loaded)
                .updateESMount(mount.withOverrides(
                        MountOverrides.NONE.removingComponent(UUID.randomUUID(), UUID.randomUUID())));
        assertTrue(
                helper,
                "a component taken off: what was read gone",
                !ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag()))
                        .contains(MoverPrefabs.MOUNT));
        helper.succeed();
    }

    /**
     * What was read for a mount is dropped once the mount takes another prefab (worn over it, changed to it, or taken
     * off and the other put on): numbered by the first prefab's slots, it would be saved as the second's and put into
     * its components where their kinds line up. Worn as it was saved, it comes back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountsStateReadGoesWhenItsPrefabChanges(GameTestHelper helper) {
        MountOverridesGameTest.installPlayingLamps();
        String mount = MountOverridesGameTest.MOUNT;
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(entity).addESMount(new ESMount(mount, MountOverridesGameTest.PLAYING_LAMP, ESMountFlags.REPLACE));
        ESGameTestHelpers.tick(entity);
        AnimationBlueprintComponent played = MountOverridesGameTest.blueprintOf(entity);
        assertTrue(helper, "a tree built", played != null);
        String chosen = "estest:remount_chosen";
        played.setBlueprintRef(chosen);
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        assertTrue(
                helper,
                "saved, under its mount",
                ESGameTestHelpers.savedState(saved).contains(mount));

        StudioEntity same = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        same.load(saved);
        // built, then a tick on: when what was read is put on it
        ESGameTestHelpers.tick(same);
        ESGameTestHelpers.tick(same);
        assertEq(
                helper,
                "worn as it was saved: on its tree again",
                chosen,
                MountOverridesGameTest.blueprintOf(same).blueprintRef());

        ESMount lantern = new ESMount(mount, MountOverridesGameTest.PLAYING_LANTERN, ESMountFlags.REPLACE);
        readAndPutOnAnother(helper, saved, 3, "worn over it", body -> body.addESMount(lantern));
        readAndPutOnAnother(helper, saved, 4, "changed to it", body -> body.updateESMount(lantern));
        readAndPutOnAnother(helper, saved, 5, "taken off and put on", body -> {
            body.removeESMount(mount);
            body.addESMount(lantern);
        });
        helper.succeed();
    }

    /** A body read from {@code saved}, its mount put on the lantern {@code way}: nothing read is the lantern's. */
    private static void readAndPutOnAnother(
            GameTestHelper helper, CompoundTag saved, int x, String way, Consumer<IESEntity> putOn) {
        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 2, 1));
        loaded.load(saved);
        putOn.accept(IESEntity.of(loaded));
        assertTrue(
                helper,
                "another prefab " + way + ": what was read not saved as its",
                !ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag()))
                        .contains(MountOverridesGameTest.MOUNT));
        ESGameTestHelpers.tick(loaded);
        ESGameTestHelpers.tick(loaded);
        AnimationBlueprintComponent lit = MountOverridesGameTest.blueprintOf(loaded);
        assertTrue(helper, "its tree built, " + way, lit != null);
        assertEq(
                helper,
                "nor put into its components, " + way,
                MountOverridesGameTest.LANTERN_BLUEPRINT,
                lit.blueprintRef());
    }

    /**
     * A body saved before its state is on its trees saves it as it was read (doc 65 §10.17). One never ticked, in a
     * frozen world (a scene's edit level) or a loaded chunk not ticking, otherwise saves its prefab's defaults or
     * nothing, and the state is gone for good.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stateNotYetOnItsTreeIsSavedAsItWasRead(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        CompoundTag state = ESGameTestHelpers.savedState(saved);
        assertTrue(helper, "something was written, under its mount", state.contains(MoverPrefabs.MOUNT));

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        assertEq(
                helper,
                "saved before a tick: as read",
                state,
                ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag())));
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(loaded, "Charge");
        assertEq(
                helper,
                "its tree there, nothing on it yet",
                -1f,
                restored.animContext().getFloat("Charge", -1f),
                1e-6f);
        assertEq(
                helper,
                "saved now: still as read, not the tree's defaults",
                state,
                ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag())));

        ESGameTestHelpers.tick(loaded);
        assertEq(helper, "on its tree", 3.5f, restored.animContext().getFloat("Charge", -1f), 1e-6f);
        restored.animContext().setFloat("Charge", 7f);
        ESGameTestHelpers.tick(loaded);
        CompoundTag again = loaded.saveWithoutId(new CompoundTag());
        again.remove(Entity.UUID_TAG);

        StudioEntity third = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        third.load(again);
        AnimationBlueprintComponent last = ESGameTestHelpers.giveBlueprintReading(third, "Charge");
        ESGameTestHelpers.tick(third);
        assertEq(
                helper,
                "once on it, what the tree holds is saved",
                7f,
                last.animContext().getFloat("Charge", -1f),
                1e-6f);
        helper.succeed();
    }

    /**
     * Saved state goes on once. A part fitting no component (the prefab re-authored since) must not be retried every
     * tick: that put back the part that did fit over whatever the game had set since.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void savedStateGoesOnOnceThoughPartOfItFitsNothing(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        CompoundTag stranger = new CompoundTag();
        stranger.putString("t", "no_such_component");
        ESGameTestHelpers.savedState(saved).getCompound(MoverPrefabs.MOUNT).put("7", stranger);

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(loaded, "Charge");
        ESGameTestHelpers.tick(loaded);
        assertEq(helper, "what fits is on", 3.5f, restored.animContext().getFloat("Charge", -1f), 1e-6f);

        restored.animContext().setFloat("Charge", 9f);
        ESGameTestHelpers.tick(loaded);
        ESGameTestHelpers.tick(loaded);
        assertEq(
                helper,
                "what the game set since stays",
                9f,
                restored.animContext().getFloat("Charge", -1f),
                1e-6f);
        CompoundTag again = ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag()));
        assertTrue(
                helper,
                "what fit nothing is not saved again",
                !again.getCompound(MoverPrefabs.MOUNT).contains("7"));
        helper.succeed();
    }

    /**
     * Each mount's saved state waits for its own tree: one whose prefab is missing holds back only its part, saved as
     * read till it is back, and the others go on. Slots are numbered per mount, so a missing one shifts nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountsSavedStateWaitsForItsOwnTree(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge").animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        CompoundTag missingsOwn = new CompoundTag();
        CompoundTag slot = new CompoundTag();
        slot.putString("t", AnimationBlueprintComponent.TYPE);
        slot.putFloat("speed", 2f);
        missingsOwn.put("0", slot);
        ESGameTestHelpers.savedState(saved).put("wings", missingsOwn);

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        IESEntity.of(loaded)
                .addESMount(ESMount.of("wings", ResourceLocation.fromNamespaceAndPath("estest", "not_there")));
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(loaded, "Charge");
        ESGameTestHelpers.tick(loaded);
        ESGameTestHelpers.tick(loaded);
        assertTrue(helper, "the missing one has no tree", ESEntityRuntime.instance(loaded, "wings") == null);
        assertEq(helper, "the other's state is on", 3.5f, restored.animContext().getFloat("Charge", -1f), 1e-6f);
        assertEq(
                helper,
                "the missing one's saved as read",
                missingsOwn,
                ESGameTestHelpers.savedState(loaded.saveWithoutId(new CompoundTag()))
                        .get("wings"));
        helper.succeed();
    }

    /**
     * Changing one value sends one value — a claim only the bytes can show: a test of the far end would pass against a
     * channel that re-sent the entity every time, which is what this replaced (a movement mode change used to carry the
     * blueprint reference, the playback speed, the overlay list and the whole variable table).
     *
     * <p>Asserted three ways, because each fails differently: nothing queued when nothing moved is the dirty flag; one
     * slot in the message is the per-component filter; one field in the mask is the per-field one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void changingOneValueSendsOneValue(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        // a second replicating component, so there is something for a lazy channel to sweep up.
        // Added to the tree that is already there rather than by mounting a second prefab: the
        // fixtures install their prefab into a process-wide resolver, and GameTests in one batch run
        // concurrently — a test that swaps it is a test that can hand another test the wrong prefab
        var extra = new ESObject("extra");
        extra.addComponent(new AnimationBlueprintComponent());
        blueprint.owner().addChild(extra);
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);

        int slots = ESEntityRuntime.of(entity).replicating().size();
        assertTrue(helper, "there is more than one component to confuse, got " + slots, slots >= 2);

        // let it settle: whatever was new on the first ticks has been published by now
        for (int i = 0; i < 4 && ESStateSync.queued(entity) != null; i++) {
            ESStateSync.flush(entity.level());
            ESGameTestHelpers.tick(entity);
        }
        ESStateSync.flush(entity.level());
        ESGameTestHelpers.tick(entity);
        assertEq(helper, "a settled entity sends nothing at all", null, ESStateSync.queued(entity));

        blueprint.animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);

        byte[] message = ESStateSync.queued(entity);
        assertTrue(helper, "one variable moved, so something is queued", message != null);
        var in = ESStateBytes.reading(message);
        assertEq(helper, "addressed to this entity", entity.getId(), in.varInt());
        assertEq(
                helper,
                "and stamped with the tree its slot numbers mean something against",
                (int) ESEntityRuntime.of(entity).shapeHash(),
                (int) (short) in.i16());
        int header = in.varInt();
        assertEq(helper, "exactly one component is in the message", 1, header >>> 1);
        assertEq(helper, "and it is sent as a difference, not a snapshot", 0, header & 1);
        in.varInt(); // slot index
        in.varInt(); // body length
        long mask = in.varLong();
        assertEq(helper, "carrying one field of it", 1, Long.bitCount(mask));
        assertEq(
                helper,
                "and that field is the variable table",
                "vars",
                blueprint.stateSchema().field(Long.numberOfTrailingZeros(mask)).name());
        assertTrue(
                helper,
                "which is a handful of bytes, not the whole component, got " + message.length,
                message.length < 40);
        helper.succeed();
    }

    /**
     * A player who arrives after everything was decided is told everything. Nothing has changed recently, so nothing is
     * being sent, and a client that has just loaded the chunk would see the prefab's defaults for as long as the state
     * stays decided — a boss drawn in the wrong pose for the whole fight. Answered by the full snapshot on
     * {@code PlayerEvent.StartTracking}.
     *
     * <p>Asserted on the message, because a {@code GameTestServer} has no client; what the client does with it is the
     * same decode as a first spawn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLateArrivalIsSentTheWholeState(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        blueprint.animContext().setFloat("Charge", 3.5f);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
            ESStateSync.flush(entity.level());
        }
        assertEq(helper, "nothing is being sent any more", null, ESStateSync.queued(entity));

        byte[] message = ESStateSync.fullMessage(entity);
        assertTrue(helper, "but a new watcher is still told the lot", message != null);

        var in = ESStateBytes.reading(message);
        assertTrue(
                helper,
                "true at this frame, as every message is",
                in.varLong() == entity.level().getGameTime());
        assertEq(helper, "one entity", 1, in.varInt());
        assertEq(helper, "this one", entity.getId(), in.varInt());
        int bodyAt = in.readerIndex();
        assertEq(
                helper,
                "stamped with the tree",
                (int) ESEntityRuntime.of(entity).shapeHash(),
                (int) (short) in.i16());
        int header = in.varInt();
        assertEq(
                helper,
                "carrying every replicating component",
                ESEntityRuntime.of(entity).replicating().size(),
                header >>> 1);
        assertTrue(helper, "and marked as a snapshot, so it carries its shape fingerprints too", (header & 1) != 0);

        // and it really is the state, not an empty frame
        StudioEntity fresh = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        AnimationBlueprintComponent copy = ESGameTestHelpers.giveBlueprintReading(fresh, "Charge");
        ESGameTestHelpers.tick(fresh);
        var handle = ESLevelRuntime.forIncomingState(fresh);
        handle.receive(Arrays.copyOfRange(message, bodyAt, message.length));
        assertTrue(helper, "the snapshot applied", !ESStateReceiver.drain(handle));
        assertEq(
                helper,
                "and the value that was decided long ago arrived",
                3.5f,
                copy.animContext().getFloat("Charge", -1f),
                1e-6f);
        helper.succeed();
    }

    /** Where the one entity's part of a whole message starts: after its frame, its count and its id. */
    private static int bodyOf(byte[] message) {
        var in = ESStateBytes.reading(message);
        in.varLong();
        in.varInt();
        in.varInt();
        return in.readerIndex();
    }

    /**
     * A message numbered against a different tree is held, not decoded. A slot is a position and the two sides can
     * legitimately disagree for a tick — a mount arrives, a nested prefab expands — when the server's slot 0 and this
     * side's can be different components, and applying the message would read one component's field mask against
     * another's schema. The frame length keeps that from the slots after it; only the shape every message carries keeps
     * it from this one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMessageForADifferentTreeIsHeldRatherThanDecoded(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        blueprint.animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);

        byte[] message = ESStateSync.fullMessage(entity);
        byte[] body = Arrays.copyOfRange(message, bodyOf(message), message.length);

        StudioEntity other = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        AnimationBlueprintComponent copy = ESGameTestHelpers.giveBlueprintReading(other, "Charge");
        ESGameTestHelpers.tick(other);
        var handle = ESLevelRuntime.forIncomingState(other);

        byte[] wrongShape = body.clone();
        wrongShape[0] = (byte) (wrongShape[0] + 1);
        handle.receive(wrongShape);
        assertTrue(helper, "it says it is stuck rather than pretending", ESStateReceiver.drain(handle));
        assertEq(helper, "and nothing was written", -1f, copy.animContext().getFloat("Charge", -1f), 1e-6f);

        // the same message with the right stamp does apply, so the guard is the stamp and not luck
        handle.receive(body);
        assertTrue(helper, "the correctly stamped one applies", !ESStateReceiver.drain(handle));
        assertEq(helper, "carrying the value", 3.5f, copy.animContext().getFloat("Charge", -1f), 1e-6f);
        helper.succeed();
    }

    /**
     * A change nobody declared is still found, on an entity that declares one every tick — and only against what was
     * published before. The dirty flag makes the per-tick cost one boolean instead of four microseconds, and forgetting
     * one is silent; the audit is the net under it. It used to run only for entities that had declared nothing, and a
     * mover declares something every tick, so on anything that moves it never looked at the other components. A
     * component it meets with nothing to compare against — never published, or its shadow made new when a mover block
     * registered late — is sent whole: reporting that named every field of every component on the entity.
     *
     * <p>Waited for, not timed: the audit comes round when {@code (entityId + gameTime) % 64 == 0}, and the id depends on
     * what the rest of the suite spawned first.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aChangeNobodyDeclaredIsFoundAnyway(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        assertTrue(
                helper,
                "the entity declares a change every tick, which is the hard case",
                MoverPrefabs.give(entity) != null);
        var tree = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT);
        var probe = new PrefabInstanceGameTest.StateProbe();
        probe.value = "first";
        var extra = new ESObject("probe");
        extra.addComponent(probe);
        tree.root().addChild(extra);
        // as a test checking the flag does: the audit is the first to look at it
        probe.clearStateDirty();
        var log = new ClothGameTest.LogWatch();
        String report = "state_probe on entity " + entity.getId() + " changed";
        int[] ticks = {0};
        boolean[] changed = {false};
        Object[] changedUnder = {null};
        helper.onEachTick(() -> {
            if (ticks[0] < 0) {
                return;
            }
            String failure = null;
            var schema = probe.stateSchema();
            if (ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT) != tree) {
                failure = "the probe's tree was rebuilt under it";
            } else if (!changed[0] && probe.hasStateShadow(schema)) {
                if (log.errors(report) != 0) {
                    failure = "the first look, with nothing to compare against, was reported";
                } else {
                    changed[0] = true;
                }
            } else if (changed[0] && changedUnder[0] != schema) {
                // now one with something to compare against: still reported. Made again if a block registering
                // beside this test remade the shadow, which then took the change as a first look
                probe.value = probe.value + "+";
                probe.clearStateDirty();
                changedUnder[0] = schema;
            } else if (changed[0] && log.errors(report) > 0) {
                ticks[0] = -1;
                log.close();
                helper.succeed();
                return;
            } else if (++ticks[0] > 560) {
                failure =
                        changed[0] ? "an undeclared change was never reported" : "the audit never looked at the probe";
            }
            if (failure != null) {
                ticks[0] = -1;
                log.close();
                helper.fail(failure);
            }
        });
    }

    /**
     * A switched-off mover is not reported for where something else took the body: nothing declares that move, the
     * location going out when the audit comes round, which is that path working rather than a missing call. Held over
     * two audits that compare against a published location, each tick the body somewhere new.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffMoverIsNotReportedForWhereTheBodyWent(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(entity);
        assertTrue(helper, "the mover is attached", mover != null);
        mover.setEnabled(false);
        var tree = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT);
        var log = new ClothGameTest.LogWatch();
        String report = mover.type() + " on entity " + entity.getId() + " changed";
        Vec3 start = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        int[] ticks = {0};
        int[] comparedFor = {-1};
        Object[] shadowUnder = {null};
        helper.onEachTick(() -> {
            if (ticks[0] < 0) {
                return;
            }
            entity.setPos(start.x + 0.005 * ++ticks[0], start.y, start.z);
            var schema = mover.stateSchema();
            if (!mover.hasStateShadow(schema)) {
                comparedFor[0] = -1;
            } else if (shadowUnder[0] != schema) {
                // a schema remade by a block registering beside this test starts a new shadow, a first look again
                shadowUnder[0] = schema;
                comparedFor[0] = 0;
            } else {
                comparedFor[0]++;
            }
            String failure = null;
            if (ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT) != tree || mover.isActive()) {
                failure = "the mover was rebuilt or switched back on";
            } else if (log.errors(report) != 0) {
                failure = "where the body went was reported as a missing markStateDirty()";
            } else if (comparedFor[0] > 2 * 64 + 8) {
                ticks[0] = -1;
                log.close();
                helper.succeed();
                return;
            } else if (ticks[0] > 560) {
                failure = "the audit never held a published location long enough";
            }
            if (failure != null) {
                ticks[0] = -1;
                log.close();
                helper.fail(failure);
            }
        });
    }

    /**
     * A player is told about the prefab on their own body. Nobody tracks themselves —
     * {@code ChunkMap.TrackedEntity.updatePlayer} opens with {@code if (player != this.entity)} and
     * {@code ServerEntity} is built with {@code this::broadcast} rather than {@code broadcastAndSend}. Right for
     * vanilla, whose per-entity channel carries a position the player already owns; wrong for this one, which carries
     * what the server decided. Without it a prefab mounted on a player was told to everybody but them, their client
     * alone drawing the default.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayerIsToldAboutTheirOwnPrefab(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(
                    helper,
                    "nobody tracks themselves, which is the trap",
                    !helper.getLevel()
                            .getChunkSource()
                            .chunkMap
                            .getPlayersWatching(player)
                            .contains(player));
            assertTrue(
                    helper,
                    "but they are told about their own prefab anyway",
                    ESStateSync.isTold(helper.getLevel(), player, player));

            StudioEntity other = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
            assertTrue(
                    helper,
                    "and a player is not told about somebody else they cannot see",
                    !ESStateSync.isTold(helper.getLevel(), other, player)
                            || helper.getLevel()
                                    .getChunkSource()
                                    .chunkMap
                                    .getPlayersWatching(other)
                                    .contains(player));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A copy that cannot apply what it was sent asks once per shape, not once per tick. A missed difference stays wrong
     * until its value moves again, so a copy that finds a slot it does not have asks for everything — and must not ask
     * for ever: an entity whose prefab this side does not have can never use the reply.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStaleCopyAsksOncePerShapeRatherThanForEver(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        ESGameTestHelpers.tick(entity);

        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        assertTrue(helper, "the first failure asks", handle.requestResync());
        assertTrue(helper, "the next one does not — the reply is still in flight", !handle.requestResync());
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "and it still does not, because the tree has not changed since", !handle.requestResync());
        helper.succeed();
    }

    /**
     * More state than is held, all of it before the body's first tick here: a client whose frame took half a second as
     * the body came. What is dropped is the full state, and every difference after it applies cleanly, so nothing but
     * the dropping itself says that anything is missing. It goes on wanting it past the cooldown, and though it asked
     * before with the same trees.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopyThatWasSentMoreThanItHoldsAsksForItAll(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        ESGameTestHelpers.tick(entity);
        byte[] message = ESStateSync.fullMessage(entity);
        byte[] body = Arrays.copyOfRange(message, bodyOf(message), message.length);

        StudioEntity other = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(other, "Charge");
        ESEntityRuntime handle = ESLevelRuntime.forIncomingState(other);
        for (int i = 0; i < 8; i++) {
            handle.receive(body);
        }
        ESGameTestHelpers.tick(other);
        assertTrue(helper, "all held, all applied", !ESStateReceiver.drain(handle));
        assertTrue(helper, "and nothing missed", !handle.wantsResync());

        assertTrue(helper, "asked once already", handle.requestResync());
        for (int i = 0; i < 9; i++) {
            handle.receive(body);
        }
        assertTrue(helper, "what is left applies", !ESStateReceiver.drain(handle));
        assertTrue(helper, "⭐ one was dropped", handle.wantsResync());
        assertTrue(helper, "not while the last request may still be answered", !handle.requestResync());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(other);
        }
        assertTrue(helper, "⭐ still wanted", handle.wantsResync());
        assertTrue(helper, "⭐ and asked for, with the same trees", handle.requestResync());
        assertTrue(helper, "once", !handle.wantsResync());
        helper.succeed();
    }

    /**
     * State that comes while a reload waits for the body's tick is the new trees': they are of the same shape as the old
     * ones, which would take it with them, and it is said once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stateThatComesBeforeAReloadIsDoneIsTheNewTrees(GameTestHelper helper) {
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESComponents.register("state_probe", PrefabInstanceGameTest.StateProbe::new);
        MoverPrefabs.giveBody(body, () -> {
            var probe = new PrefabInstanceGameTest.StateProbe();
            probe.value = "prefab";
            ESObject root = new ESObject("probed");
            root.addComponent(probe);
            return root;
        });
        ESEntityRuntime handle = ESEntityRuntime.of(body);
        var before = ESEntityRuntime.find(body, PrefabInstanceGameTest.StateProbe.class);
        assertTrue(helper, "a tree that replicates", before != null);
        before.value = "told";
        byte[] state = ESStateSync.wholeState(handle);
        before.value = "old";

        handle.reloadAtNextTick();
        assertTrue(
                helper,
                "⭐ the old tree does not take it",
                !ESStateReceiver.applyWhole(handle, state, ProxyTimeline.NONE) && before.value.equals("old"));
        handle.receive(state);
        ESGameTestHelpers.tick(body);
        var after = ESEntityRuntime.find(body, PrefabInstanceGameTest.StateProbe.class);
        assertTrue(
                helper, "built anew from its prefab", after != null && after != before && after.value.equals("prefab"));
        assertTrue(helper, "what waited applies", !ESStateReceiver.drain(handle));
        assertEq(helper, "⭐ to the new tree", "told", after.value);
        helper.succeed();
    }

    /**
     * What a copy could not apply it goes on wanting past the cooldown of its last request, and asks for once its trees
     * are others — as many of them as before, or not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopyWhoseTreesChangeAsksForWhatItCouldNotApply(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        // something it wears throughout: with nothing on, all this is forgotten
        MoverPrefabs.observe(entity);
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        ESGameTestHelpers.tick(entity);
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        int slots = handle.replicating().size();
        assertEq(helper, "the wings' mover and the blueprint", 2, slots);
        assertTrue(helper, "asks with the trees it has", handle.requestResync());
        handle.couldNotApply();
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "not again with the same", !handle.requestResync());
        assertTrue(helper, "⭐ but it still wants it", handle.wantsResync());

        // gone and back inside a tick it would be the tree it has: the two mounts say the same
        IESEntity.of(entity).removeESMount(MoverPrefabs.MOUNT);
        ESGameTestHelpers.tick(entity);
        assertTrue(helper, "a mover in the blueprint's place", MoverPrefabs.give(entity) != null);
        ESGameTestHelpers.tick(entity);
        assertEq(
                helper,
                "as many components as before",
                slots,
                handle.replicating().size());
        assertTrue(helper, "⭐ others: worth asking with", handle.requestResync());
        assertTrue(helper, "and that is all", !handle.wantsResync());
        helper.succeed();
    }

    /**
     * A replicating component inside a nested prefab gets a slot too, from the first tick. A mover or a blueprint
     * inside a sword with no slot would replicate nothing, silently. The slot list is derived when the set of trees
     * changes, so it sees the nested mover only if it is already there: a nested prefab is placed with its prefab (doc
     * 42 §7.3), where it used to be expanded on a tick after the list was built.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNestedPrefabsComponentGetsASlot(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.giveNesting(entity);

        var handle = ESEntityRuntime.of(entity);
        assertTrue(helper, "the tree exists", handle != null);
        ESGameTestHelpers.tick(entity);

        // two: the outer prefab's mover, and the one inside the prefab it nests
        assertEq(
                helper,
                "the nested prefab's mover has a slot of its own",
                2,
                handle.replicating().size());
        helper.succeed();
    }

    /**
     * An authored slot reaches the graph a prefab is playing, through the whole path: set on the entity, carried by the
     * tick into the body's animation context, written into the graph's parameter block by the animator. An earlier
     * version called {@code mergeAuthoredInto} on a context of its own, a method nothing outside a test called, while
     * {@code /es authored} replicated a value that reached no blueprint — unnoticed because the derived half kept
     * writing plausible {@code Speed} and {@code Grounded} into the context every frame.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void authoredSlotsReachTheGraph(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(entity, "Charge", "IsRolling");
        assertTrue(helper, "the subject is playing a graph", blueprint.instance() != null);

        assertTrue(helper, "the subject has variables to set", entity.setAnimVar(ctx -> ctx.setFloat("Charge", 0.75f)
                .setBool("IsRolling", true)));

        ESGameTestHelpers.tick(entity); // the entity hands its tree what the server said
        blueprint.advance(1f / 20f); // and the animator writes the context into the graph

        var instance = blueprint.instance();
        assertEq(
                helper,
                "the authored float reached the graph's own parameter",
                0.75f,
                instance.getParam(instance.paramIndex("Charge")),
                1e-6f);
        assertEq(helper, "and so did the bool", 1f, instance.getParam(instance.paramIndex("IsRolling")), 1e-6f);
        helper.succeed();
    }

    /** Stopping means stopping: asking for zero must not leave residual motion. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void clearingWalkSpeedStopsTheEntity(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        MoverPrefabs.walk(entity, 4f);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "it was actually walking before we stopped it",
                entity.getDeltaMovement().horizontalDistanceSqr() > 1e-4);

        MoverPrefabs.walk(entity, 0f);
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(
                helper,
                "horizontal motion stopped, got " + entity.getDeltaMovement().horizontalDistanceSqr(),
                entity.getDeltaMovement().horizontalDistanceSqr() < 1e-4);
        helper.succeed();
    }
}
