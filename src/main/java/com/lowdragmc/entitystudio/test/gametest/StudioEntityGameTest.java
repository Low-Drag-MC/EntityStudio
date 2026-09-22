package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESStateReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;

/**
 * The server half of the in-world runtime (design doc 16 §4).
 *
 * <p>These run on a real server, which is the only place the central claim can be checked: the
 * server carries animation <b>references</b> and nothing else — no skeleton, no clip, no graph,
 * no evaluation. Everything here would still pass on a dedicated server that has never seen an
 * EntityStudio asset in its life, which is exactly the property that makes the design work.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StudioEntityGameTest {

    private StudioEntityGameTest() {
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void entityTypeIsRegistered(GameTestHelper helper) {
        var id = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "studio_entity");
        assertTrue(helper, "studio_entity is in the entity registry",
                BuiltInRegistries.ENTITY_TYPE.containsKey(id));
        assertEq(helper, "and it is our type",
                ESEntities.STUDIO_ENTITY.get(), BuiltInRegistries.ENTITY_TYPE.get(id));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void assetReferencesReplicateAsStrings(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setPrefabRef(ResourceLocation.parse("estest:prefab_ref"));
        entity.setBlueprintOverride("abp-ref");

        assertEq(helper, "prefab reference survived", ResourceLocation.parse("estest:prefab_ref"),
                entity.prefabRef());
        assertEq(helper, "blueprint override survived", "abp-ref", entity.blueprintOverride());
        helper.succeed();
    }

    /**
     * The headline property of doc 16 §4.1: the server never resolves what those strings name.
     *
     * <p>The prefab resolves — structure is entity data and the server holds the tree — but nothing
     * <i>inside</i> it does: no mesh, no skeleton, no blueprint. The entity still spawns, ticks and
     * <b>moves</b>, because movement is the server's job and animation is not. If the server were
     * quietly loading skeletons or compiling graphs, this is the test that would start failing.
     *
     * <p>It used to prove this with an entity whose prefab reference was garbage too, which meant it
     * had no mover at all and the motion it asserted came from a second, cruder movement
     * implementation living on this class. That implementation is gone, and so is the version of
     * this test that depended on it.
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

        assertTrue(helper, "the entity survived a second of ticking with unresolvable assets",
                entity.isAlive());
        assertTrue(helper, "and it moved, because movement is the server's job and animation is not",
                entity.getDeltaMovement().horizontalDistanceSqr() > 1e-6);
        helper.succeed();
    }

    /**
     * <b>What is saved is exactly what is replicated.</b>
     *
     * <p>One representation, and this is the second of its three uses. It used to be two
     * {@code CompoundTag}s whose shape only this class knew, so a new kind of component state meant
     * editing an entity class — which is the thing the component-owned form exists to remove.
     *
     * <p>Restored on a tick rather than on load: the trees are built by the entity tick, and a blob
     * applied before there is anything to apply it to would address slots that do not exist.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void componentStateSurvivesSaveAndLoad(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(
                entity, "Charge", "IsRolling");
        blueprint.animContext().setFloat("Charge", 3.5f).setBool("IsRolling", true);
        ESGameTestHelpers.tick(entity);

        CompoundTag saved = new CompoundTag();
        entity.saveWithoutId(saved);
        assertTrue(helper, "something was written", saved.contains("state"));

        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        AnimationBlueprintComponent restored = ESGameTestHelpers.giveBlueprintReading(
                loaded, "Charge", "IsRolling");
        ESGameTestHelpers.tick(loaded);

        assertEq(helper, "the float came back", 3.5f,
                restored.animContext().getFloat("Charge", -1f), 1e-6f);
        assertTrue(helper, "and so did the bool",
                restored.animContext().getBool("IsRolling", false));
        helper.succeed();
    }

    /**
     * <b>Changing one value sends one value.</b>
     *
     * <p>The claim the whole design rests on, and one that can only be made about the bytes: a test
     * that checked the far end would pass equally against a channel that re-sent the entity every
     * time, which is exactly what this replaced — a movement mode change used to carry the animation
     * blueprint reference, the playback speed, the overlay list and the whole variable table with
     * it.
     *
     * <p>Asserted three ways, because each fails differently. Nothing queued when nothing moved is
     * the dirty flag working; one slot in the message is the per-component filter; one field in the
     * mask is the per-field one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void changingOneValueSendsOneValue(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(
                entity, "Charge");
        // a second replicating component, so there is something for a lazy channel to sweep up.
        // Added to the tree that is already there rather than by mounting a second prefab: the
        // fixtures install their prefab into a process-wide resolver, and GameTests in one batch run
        // concurrently — a test that swaps it is a test that can hand another test the wrong prefab
        var extra = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("extra");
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
        var in = com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(message);
        assertEq(helper, "addressed to this entity", entity.getId(), in.varInt());
        assertEq(helper, "and stamped with the tree its slot numbers mean something against",
                (int) ESEntityRuntime.of(entity).shapeHash(), (int) (short) in.i16());
        int header = in.varInt();
        assertEq(helper, "exactly one component is in the message", 1, header >>> 1);
        assertEq(helper, "and it is sent as a difference, not a snapshot", 0, header & 1);
        in.varInt();                                   // slot index
        in.varInt();                                   // body length
        long mask = in.varLong();
        assertEq(helper, "carrying one field of it", 1, Long.bitCount(mask));
        assertEq(helper, "and that field is the variable table", "vars",
                blueprint.stateSchema().field(Long.numberOfTrailingZeros(mask)).name());
        assertTrue(helper, "which is a handful of bytes, not the whole component, got "
                + message.length, message.length < 40);
        helper.succeed();
    }

    /**
     * <b>A player who arrives after everything was decided is told everything.</b>
     *
     * <p>The half of the lifecycle a change-driven channel cannot demonstrate: nothing has changed
     * recently, so nothing is being sent, and a client that has just loaded the chunk would see the
     * prefab's own defaults for as long as the state stays decided — a boss drawn in the wrong pose
     * for the whole fight. Answered by the full snapshot on {@code PlayerEvent.StartTracking}, which
     * had no test at all until this one.
     *
     * <p>Asserted on the message rather than through a client, because a {@code GameTestServer} has
     * none. What the client then does with it is {@code es_world}'s "left and came back" group.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLateArrivalIsSentTheWholeState(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(
                entity, "Charge");
        blueprint.animContext().setFloat("Charge", 3.5f);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
            ESStateSync.flush(entity.level());
        }
        assertEq(helper, "nothing is being sent any more", null, ESStateSync.queued(entity));

        byte[] message = ESStateSync.fullMessage(entity);
        assertTrue(helper, "but a new watcher is still told the lot", message != null);

        var in = com.lowdragmc.entitystudio.core.state.ESStateBytes.reading(message);
        assertEq(helper, "one entity", 1, in.varInt());
        assertEq(helper, "this one", entity.getId(), in.varInt());
        assertEq(helper, "stamped with the tree", (int) ESEntityRuntime.of(entity).shapeHash(),
                (int) (short) in.i16());
        int header = in.varInt();
        assertEq(helper, "carrying every replicating component",
                ESEntityRuntime.of(entity).replicating().size(), header >>> 1);
        assertTrue(helper, "and marked as a snapshot, so it carries its shape fingerprints too",
                (header & 1) != 0);

        // and it really is the state, not an empty frame
        StudioEntity fresh = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        AnimationBlueprintComponent copy = ESGameTestHelpers.giveBlueprintReading(fresh, "Charge");
        ESGameTestHelpers.tick(fresh);
        var handle = ESLevelRuntime.forIncomingState(fresh);
        handle.receive(java.util.Arrays.copyOfRange(message, 1 + varIntLength(entity.getId()),
                message.length));
        assertTrue(helper, "the snapshot applied", !ESStateReceiver.drain(handle));
        assertEq(helper, "and the value that was decided long ago arrived", 3.5f,
                copy.animContext().getFloat("Charge", -1f), 1e-6f);
        helper.succeed();
    }

    private static int varIntLength(int value) {
        int length = 1;
        for (int remaining = value; (remaining & ~0x7F) != 0; remaining >>>= 7) {
            length++;
        }
        return length;
    }

    /**
     * <b>A message numbered against a different tree is held, not decoded.</b>
     *
     * <p>A slot is a position and the two sides can legitimately disagree for a tick — a mount
     * arrives, a nested prefab expands. During that window the server's slot 0 and this side's slot
     * 0 can be different components, and applying the message anyway would interpret one component's
     * field mask against another's schema. The frame length stops that from reaching the slots
     * <i>after</i> it; nothing stopped it reaching this one, which is why every message carries the
     * shape it was numbered against.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMessageForADifferentTreeIsHeldRatherThanDecoded(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(
                entity, "Charge");
        blueprint.animContext().setFloat("Charge", 3.5f);
        ESGameTestHelpers.tick(entity);

        byte[] message = ESStateSync.fullMessage(entity);
        int bodyAt = 1 + varIntLength(entity.getId());
        byte[] body = java.util.Arrays.copyOfRange(message, bodyAt, message.length);

        StudioEntity other = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        AnimationBlueprintComponent copy = ESGameTestHelpers.giveBlueprintReading(other, "Charge");
        ESGameTestHelpers.tick(other);
        var handle = ESLevelRuntime.forIncomingState(other);

        byte[] wrongShape = body.clone();
        wrongShape[0] = (byte) (wrongShape[0] + 1);
        handle.receive(wrongShape);
        assertTrue(helper, "it says it is stuck rather than pretending", ESStateReceiver.drain(handle));
        assertEq(helper, "and nothing was written", -1f,
                copy.animContext().getFloat("Charge", -1f), 1e-6f);

        // the same message with the right stamp does apply, so the guard is the stamp and not luck
        handle.receive(body);
        assertTrue(helper, "the correctly stamped one applies", !ESStateReceiver.drain(handle));
        assertEq(helper, "carrying the value", 3.5f,
                copy.animContext().getFloat("Charge", -1f), 1e-6f);
        helper.succeed();
    }

    /**
     * <b>A change nobody declared is still found, on an entity that declares one every tick.</b>
     *
     * <p>The dirty flag is what makes the per-tick cost one boolean instead of four microseconds, and
     * the price is that forgetting one is silent. The audit is the net under it — and it very nearly
     * had a hole exactly where it matters: it used to run only for entities that had declared
     * <i>nothing</i>, and a mover declares something every tick, so on anything that moves it would
     * never have looked at the other components at all.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aChangeNobodyDeclaredIsFoundAnyway(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(entity);
        assertTrue(helper, "the entity declares a change every tick, which is the hard case",
                mover != null);
        var probe = new PrefabInstanceGameTest.StateProbe();
        probe.value = "before";
        var extra = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("probe");
        extra.addComponent(probe);
        var tree = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT);
        tree.root().addChild(extra);
        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(entity);
            ESStateSync.flush(entity.level());
        }
        assertTrue(helper, "the probe took a slot",
                ESEntityRuntime.of(entity).replicating().contains(probe));

        // changed behind the framework's back: no markStateDirty, which is the bug being simulated
        probe.value = "after";
        probe.clearStateDirty();

        // ⚠️⚠️⚠️ <b>Waited for, not timed.</b> This was a fixed delay — first 140 ticks, then 400 —
        // and it went red about once every four suite runs, always as "expected 0, got 1". That is
        // not a bug in the audit and it never was: the audit fires on the ticks where
        // `(entityId + gameTime) % 64 == 0`, the entity id depends on how many entities the rest of
        // the suite happened to spawn first, and a fixed delay is therefore a bet on an arithmetic
        // nobody controls. Adding a test anywhere else in the suite re-rolls that bet, which is why
        // this kept coming back after being "fixed" twice by waiting longer.
        //
        // What is being asserted is "the audit finds it EVENTUALLY", which is a waits-for. So wait
        // for it: `succeedWhen` re-runs this every tick until it passes or the test times out, and
        // the timeout is the only number left to get wrong.
        helper.succeedWhen(() -> {
            // capturing reports nothing new only if something already published it — and the one
            // thing that could have is the audit, because nobody declared this change
            var schema = probe.stateSchema();
            long unpublished = schema.capture(probe, schema.netMask(), probe.stateShadow(schema),
                    new com.lowdragmc.entitystudio.core.state.ESStateBytes());
            // ⚠️ First, that there is still something to audit. A tree rebuilt under this test — by a
            // level-wide reload running beside it — leaves the probe behind in the old one, and that
            // read as "expected 0, got 1": a missed audit, which it never was.
            assertTrue(helper, "the probe's tree was not rebuilt under it",
                    ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT) == tree);
            assertEq(helper, "the audit found and published it", 0L, unpublished);
        });
    }

    /**
     * <b>A player is told about the prefab on their own body.</b>
     *
     * <p>Nobody tracks themselves — {@code ChunkMap.TrackedEntity.updatePlayer} opens with
     * {@code if (player != this.entity)} and {@code ServerEntity} is built with {@code this::broadcast}
     * rather than {@code broadcastAndSend}. That is right for vanilla, whose per-entity channel
     * carries a position the player already owns; it is wrong for this one, which carries what the
     * <i>server</i> decided. Without this, mounting a prefab on a player told everybody except the
     * person playing them, and the only symptom would have been that one client drawing the default.
     *
     * <p>Not future work: a prefab can be mounted on a player today.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayerIsToldAboutTheirOwnPrefab(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "nobody tracks themselves, which is the trap",
                    !helper.getLevel().getChunkSource().chunkMap.getPlayersWatching(player)
                            .contains(player));
            assertTrue(helper, "but they are told about their own prefab anyway",
                    ESStateSync.isTold(helper.getLevel(), player, player));

            StudioEntity other = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
            assertTrue(helper, "and a player is not told about somebody else they cannot see",
                    !ESStateSync.isTold(helper.getLevel(), other, player)
                            || helper.getLevel().getChunkSource().chunkMap
                            .getPlayersWatching(other).contains(player));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A copy that cannot apply what it was sent asks once per shape, not once per tick.
     *
     * <p>The price of sending differences instead of whole states: a whole state can simply be tried
     * again, and a difference that is missed is wrong until the value it carried moves again. So a
     * copy that finds a slot it does not have asks for everything — and has to be stopped from
     * asking for ever, because an entity whose prefab this side does not have will never be able to
     * use the reply.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStaleCopyAsksOncePerShapeRatherThanForEver(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        ESGameTestHelpers.giveBlueprintReading(entity, "Charge");
        ESGameTestHelpers.tick(entity);

        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        assertTrue(helper, "the first failure asks", handle.requestResync());
        assertTrue(helper, "the next one does not — the reply is still in flight",
                !handle.requestResync());
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "and it still does not, because the tree has not changed since",
                !handle.requestResync());
        helper.succeed();
    }

    /**
     * <b>A replicating component inside a <i>nested</i> prefab gets a slot too.</b>
     *
     * <p>The case the slot cache is one line away from breaking. A nested prefab is expanded by
     * {@code PrefabInstanceComponent.updateTick} — on a tick, long after the outer tree was
     * instantiated — so a cache built when the tree set last changed would never have seen it, and a
     * mover or a blueprint inside a sword would replicate nothing. Nothing would throw and nothing
     * would log; the component would simply never be sent.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNestedPrefabsComponentGetsASlot(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.giveNesting(entity);

        var handle = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(entity);
        assertTrue(helper, "the tree exists", handle != null);
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity);

        // two: the outer prefab's mover, and the one inside the prefab it nests. The second only
        // exists after PrefabInstanceComponent expanded it on a tick, which is the gap the slot
        // cache has to notice — without that, this reads 1 and nothing else looks wrong.
        assertEq(helper, "the nested prefab's mover has a slot of its own",
                2, handle.replicating().size());
        helper.succeed();
    }

    /**
     * <b>An authored slot reaches the graph a prefab is playing.</b>
     *
     * <p>Through the whole path, deliberately: set on the entity, carried by the tick into the
     * body's animation context, and written into the graph's parameter block by the animator. The
     * previous version of this test called {@code mergeAuthoredInto} on a context of its own — which
     * proved the tag types survive and nothing else, and the thing it did not prove was the one that
     * was broken. <b>Nothing outside a test called that method.</b> {@code /es authored} replicated a
     * value that reached no blueprint at all, and it went unnoticed because something plausible was
     * always in the context: the derived half wrote {@code Speed} and {@code Grounded} every frame.
     * Delete the derived half and the channel is visibly empty.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void authoredSlotsReachTheGraph(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprintReading(
                entity, "Charge", "IsRolling");
        assertTrue(helper, "the subject is playing a graph", blueprint.instance() != null);

        assertTrue(helper, "the subject has variables to set",
                entity.setAnimVar(ctx -> ctx.setFloat("Charge", 0.75f).setBool("IsRolling", true)));

        ESGameTestHelpers.tick(entity);      // the entity hands its tree what the server said
        blueprint.advance(1f / 20f);         // and the animator writes the context into the graph

        var instance = blueprint.instance();
        assertEq(helper, "the authored float reached the graph's own parameter", 0.75f,
                instance.getParam(instance.paramIndex("Charge")), 1e-6f);
        assertEq(helper, "and so did the bool", 1f,
                instance.getParam(instance.paramIndex("IsRolling")), 1e-6f);
        helper.succeed();
    }

    /**
     * <b>The simulation goes where the server says immediately; only the drawing takes its time.</b>
     *
     * <p>The opposite of what vanilla does, and deliberately. {@code Entity.lerpTo} teleports and
     * {@code LivingEntity} eases over three ticks, which is a low-pass filter on a body that has
     * nothing carrying it forward. With a mover there <i>is</i> something carrying it forward, so
     * easing toward the packet is pure lag — worth a measured 0.6 of a tick and no smoothness at all.
     *
     * <p>So the position is taken at once, and the distance the drawn body still owes goes on the
     * visual offset, which decays. That is what Unreal does too, and the detail worth copying is
     * which thing moves: {@code SmoothClientPosition_UpdateVisuals} offsets the mesh and leaves the
     * capsule corrected.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplicatedPositionIsTakenAtOnceAndDrawnLate(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        entity.setNoGravity(true);
        var mover = MoverPrefabs.give(entity);
        mover.assumeRole(MovementRole.SIMULATED);
        double startZ = entity.getZ();

        entity.lerpTo(entity.getX(), entity.getY(), startZ + 1.0, entity.getYRot(), 0f, 3);

        assertEq(helper, "the simulation is where the server said, on the spot",
                (float) (startZ + 1.0), (float) entity.getZ(), 1e-3f);
        assertEq(helper, "and the drawn body still owes the whole distance",
                -1f, (float) mover.visualOffset(1f).z, 1e-3f);

        for (int i = 0; i < 12; i++) {
            mover.decayVisualOffset();
        }
        assertTrue(helper, "which it pays off, got " + mover.visualOffset(1f).z,
                Math.abs(mover.visualOffset(1f).z) < 0.05);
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
        assertTrue(helper, "it was actually walking before we stopped it",
                entity.getDeltaMovement().horizontalDistanceSqr() > 1e-4);

        MoverPrefabs.walk(entity, 0f);
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "horizontal motion stopped, got "
                        + entity.getDeltaMovement().horizontalDistanceSqr(),
                entity.getDeltaMovement().horizontalDistanceSqr() < 1e-4);
        helper.succeed();
    }
}
