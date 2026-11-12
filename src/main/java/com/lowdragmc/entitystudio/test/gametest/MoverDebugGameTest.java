package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.CharacterMoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugNetwork;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMoverReading;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoverReading;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>The debugger's mover readings</b> — {@link MoverReading}, {@link CharacterMoverReading} and what
 * they carry, taken off the one component an address names.
 *
 * <p>A GameTest for the reason {@code AbilityDebugGameTest} is one: the reading is the server's, and
 * half of what it carries — the input the solver ran on, the environment it sampled, the table's rules
 * — exists nowhere a unit test can reach.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoverDebugGameTest {

    private static final GameplayTag PUSH_TAG = GameplayTag.of("estest.debug_push");
    private static final GameplayTag SLOW_TAG = GameplayTag.of("estest.debug_slow");

    private MoverDebugGameTest() {}

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static void tick(Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    /** Every mover on a body, depth first, every mount. */
    private static List<MovementComponent> movers(Entity entity) {
        List<MovementComponent> found = new ArrayList<>();
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime != null) {
            for (PrefabInstance tree : runtime.all()) {
                tree.root().getComponentsInChildren(MovementComponent.class, found);
            }
        }
        return found;
    }

    /**
     * ⭐ The questions asked first: which mode, is it one this mover has, and what could take it out of
     * it — the table's rules for the mode as well as the mode's own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingNamesTheModeItsTableAndWhatMayEndIt(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 10);

        MoverDebugSnapshot reading = MoverReading.INSTANCE.read(entity.movement());
        assertTrue(helper, "a mover on a body has a reading", reading != null);
        assertEq(
                helper,
                "the mode is the mover's",
                entity.movement().modeId(),
                reading.mode().current());
        assertEq(
                helper,
                "which, stood on the floor, is walking",
                MovementModes.WALKING,
                reading.mode().current());
        assertTrue(
                helper,
                "the table is the character's: " + reading.mode().table(),
                reading.mode().table().containsAll(MovementModes.ids()));
        assertTrue(
                helper,
                "a rule the table put on walking is among the ways out: "
                        + reading.mode().transitions(),
                reading.mode().transitions().contains(EnterFluidTransition.ID));
        assertEq(
                helper,
                "it came down into it",
                MovementModes.FALLING,
                reading.mode().previous());
        assertTrue(helper, "some ticks ago", reading.mode().ticksIn() >= 0);

        assertTrue(helper, "it drives the body", reading.header().driving());
        assertEq(helper, "the server's own copy", "authority", reading.header().role());
        assertEq(
                helper,
                "nothing steers it from outside",
                "simulated here",
                reading.header().driver());
        helper.succeed();
    }

    /**
     * ⭐ What is carrying the body and what is slowing it — the two answers to "why is it going at that
     * speed" that its mode cannot give — each with its clock and its tags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingListsWhatIsCarryingAndSlowingTheBody(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 5);
        CharacterMovementComponent mover = entity.movement();
        mover.queueLayeredMove(LinearVelocityMove.push(new Vector3f(0f, 0f, 1f), 5f, MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(PUSH_TAG));
        int handle = mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(SLOW_TAG));
        tick(entity, 2);

        MoverDebugSnapshot reading = MoverReading.INSTANCE.read(mover);
        MoverDebugSnapshot.Move push = null;
        for (MoverDebugSnapshot.Move move : reading.layered()) {
            if (move.type().equals("es:linear_velocity")) {
                push = move;
            }
        }
        assertTrue(helper, "the push is listed: " + reading.layered(), push != null);
        assertEq(helper, "adding to the mode's velocity", "additive velocity", push.mix());
        assertEq(helper, "for five seconds", 5f, push.duration(), 1e-4f);
        assertTrue(helper, "and it has been running", push.elapsed() > 0f);
        assertTrue(helper, "with its tag", push.tags().contains(PUSH_TAG.name()));

        MoverDebugSnapshot.Modifier slow = null;
        for (MoverDebugSnapshot.Modifier modifier : reading.modifiers()) {
            if (modifier.type().equals("es:scaled_speed")) {
                slow = modifier;
            }
        }
        assertTrue(helper, "the slow is listed: " + reading.modifiers(), slow != null);
        assertEq(helper, "under the handle that cancels it", handle, slow.handle());
        assertTrue(helper, "until cancelled", slow.duration() < 0f);
        assertTrue(helper, "running, not queued", !slow.queued());
        assertTrue(
                helper,
                "and the body holds both tags: " + reading.tags(),
                reading.tags().contains(PUSH_TAG.name()) && reading.tags().contains(SLOW_TAG.name()));
        helper.succeed();
    }

    /**
     * ⚠️ Every state block, <b>by the names its schema gives its fields</b> — the walk that shows a block
     * a mod registers without this reading knowing it exists. Checked against the live block, so the
     * value is the one the mover holds rather than a plausible one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyStateBlockIsReadByItsFieldNames(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 10);

        MoverDebugSnapshot reading = MoverReading.INSTANCE.read(entity.movement());
        MoverDebugSnapshot.Block legs = null;
        for (MoverDebugSnapshot.Block block : reading.state()) {
            if (block.id().equals(CharacterMoveBlock.TYPE.id())) {
                legs = block;
            }
        }
        assertTrue(helper, "the character block is there: " + reading.state(), legs != null);
        CharacterMoveBlock live = entity.movement().state().peek(CharacterMoveBlock.TYPE);
        assertEq(helper, "grounded, as the mover holds it", String.valueOf(live.grounded), legs.value("grounded"));
        assertEq(helper, "and the air ticks", String.valueOf(live.airTicks), legs.value("airTicks"));

        assertEq(
                helper,
                "the world says where it stands",
                "standing",
                reading.world().value("stance"));
        assertTrue(helper, "and where", reading.world().value("at") != null);
        assertTrue(helper, "and what pulls it down", reading.world().value("gravity") != null);
        helper.succeed();
    }

    /**
     * A mover that only <b>watches</b> a body something else moves says so — the answer to "why does
     * nothing I set on it do anything".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObservingMoverSaysItIsOnlyWatching(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        CharacterMovementComponent wings = MoverPrefabs.observe(pig);
        tick(pig, 2);

        MoverDebugSnapshot reading = MoverReading.INSTANCE.read(wings);
        assertTrue(helper, "it has a reading", reading != null);
        assertTrue(
                helper,
                "which says it does not drive the body",
                !reading.header().driving());
        assertTrue(
                helper,
                "and says what it does instead: " + reading.header().driver(),
                reading.header().driver().startsWith("observing"));
        helper.succeed();
    }

    // ---- several movers on one body ---------------------------------------------------------------

    /**
     * ⭐⭐ <b>Two movers on one body are two readings</b> — the thing the old debugger could not do. The
     * outer prefab's mover drives; the one in the prefab nested on its socket only watches. Each address
     * reads its own component, and the two readings disagree exactly where the two movers do.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNestedPrefabsMoverIsReadOnItsOwn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        PrefabInstance tree = MoverPrefabs.giveNesting(entity);
        assertTrue(helper, "the nesting prefab built", tree != null);
        tick(entity, 3);

        List<MovementComponent> movers = movers(entity);
        assertEq(helper, "two movers on the body", 2, movers.size());
        MovementComponent outer = movers.get(0);
        MovementComponent nested = movers.get(1);
        ComponentAddress outerAt = ComponentAddress.of(outer);
        ComponentAddress nestedAt = ComponentAddress.of(nested);
        assertTrue(helper, "both have an address", outerAt != null && nestedAt != null);
        assertTrue(helper, "and they differ: " + outerAt + " / " + nestedAt, !outerAt.equals(nestedAt));
        assertEq(helper, "on one mount", outerAt.mountId(), nestedAt.mountId());

        List<ComponentReport> read = DebugNetwork.read(helper.getLevel(), List.of(outerAt, nestedAt));
        MoverDebugSnapshot first = read.get(0).get(MoverReading.INSTANCE);
        MoverDebugSnapshot second = read.get(1).get(MoverReading.INSTANCE);
        assertTrue(helper, "both were read", first != null && second != null);
        assertEq(
                helper,
                "the first reading is of the outer mover's address",
                outerAt,
                read.get(0).address());
        assertEq(
                helper,
                "the driving one is the outer",
                outer.ownsTarget(),
                first.header().driving());
        assertEq(
                helper,
                "and the nested one is read as what it is",
                nested.ownsTarget(),
                second.header().driving());
        assertTrue(
                helper,
                "one of them drives and the other does not",
                first.header().driving() != second.header().driving());

        // and the debugger can say which prefab the second one came in
        ESObject nestedRoot = nested.owner();
        assertEq(
                helper,
                "the nested mover's object roots the nested prefab",
                MoverPrefabs.NESTED_REF,
                PrefabUtility.nestedPrefabOf(nestedRoot));
        assertTrue(helper, "and the outer root roots none", PrefabUtility.nestedPrefabOf(outer.owner()) == null);
        helper.succeed();
    }

    /**
     * ⭐ <b>One prefab mounted twice</b> — the same object and component ids on both trees, so the mount is
     * what tells them apart. A layered move queued on one shows on its reading and not on the other's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePrefabMountedTwiceIsTwoAddresses(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        // ⚠️ ONE template, as a prefab file is: its ids are written down, and every instance copies
        // them. A library that built the tree afresh on each ask would give the two mounts different
        // ids, and the test would be about two prefabs rather than one prefab twice.
        ESObject[] template = new ESObject[1];
        PrefabInstance body =
                MoverPrefabs.giveBody(pig, com.lowdragmc.entitystudio.runtime.entity.ESMountFlags.CONTROL_ONLY, () -> {
                    if (template[0] == null) {
                        template[0] = new ESObject("Mover");
                        template[0].addComponent(new CharacterMovementComponent());
                    }
                    return template[0];
                });
        com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(pig)
                .addESMount(new com.lowdragmc.entitystudio.runtime.entity.ESMount(
                        "wings", MoverPrefabs.REF, com.lowdragmc.entitystudio.runtime.entity.ESMountFlags.ADDITIVE));
        com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime.tick(pig);
        assertTrue(helper, "the body mount built", body != null);
        List<MovementComponent> movers = movers(pig);
        assertEq(helper, "two movers", 2, movers.size());
        MovementComponent drives = movers.get(0).ownsTarget() ? movers.get(0) : movers.get(1);
        MovementComponent watches = drives == movers.get(0) ? movers.get(1) : movers.get(0);
        drives.queueLayeredMove(LinearVelocityMove.push(new Vector3f(0f, 0f, 1f), 5f, MoveMixMode.ADDITIVE_VELOCITY)
                .tagged(PUSH_TAG));
        tick(pig, 2);

        ComponentAddress a = ComponentAddress.of(drives);
        ComponentAddress b = ComponentAddress.of(watches);
        assertEq(helper, "the same object", a.object(), b.object());
        assertEq(helper, "the same component id", a.component(), b.component());
        assertTrue(helper, "different mounts", !a.mountId().equals(b.mountId()));
        assertTrue(
                helper,
                "each names its own",
                a.resolve(helper.getLevel()) == drives && b.resolve(helper.getLevel()) == watches);

        MoverDebugSnapshot pushed = MoverReading.INSTANCE.read(drives);
        MoverDebugSnapshot quiet = MoverReading.INSTANCE.read(watches);
        assertTrue(
                helper,
                "the push is on the mover it was queued on: " + pushed.layered(),
                !pushed.layered().isEmpty());
        assertTrue(
                helper,
                "and not on the other: " + quiet.layered(),
                quiet.layered().isEmpty());
        helper.succeed();
    }

    // ---- the class chain ------------------------------------------------------------------------

    /**
     * ⭐ A character mover is read by the mover's reading <b>and</b> its own, base class first — the
     * server half of "a subclass shows its parent's section too". A plain mover gets only the base one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCharacterMoverIsReadAsAMoverAndAsACharacter(GameTestHelper helper) {
        List<ComponentReading<?, ?>> character = ComponentReadings.forClass(CharacterMovementComponent.class);
        int base = character.indexOf(MoverReading.INSTANCE);
        int own = character.indexOf(CharacterMoverReading.INSTANCE);
        // ⚠️ relative, not absolute: another test registers a reading on MovementComponent too, and
        // GameTests share one registry in whatever order the batch runs them
        assertTrue(helper, "both readings, base first: " + character, base >= 0 && own > base);
        List<ComponentReading<?, ?>> plain = ComponentReadings.forClass(MovementComponent.class);
        assertTrue(
                helper,
                "a plain mover has only the mover's: " + plain,
                plain.contains(MoverReading.INSTANCE) && !plain.contains(CharacterMoverReading.INSTANCE));

        StudioEntity entity = body(helper);
        tick(entity, 10);
        ComponentAddress address = ComponentAddress.of(entity.movement());
        ComponentReport readings = ComponentReadings.collect(address, entity.movement());
        assertEq(
                helper,
                "in that order",
                List.of(MoverReading.INSTANCE.id(), CharacterMoverReading.INSTANCE.id()),
                new ArrayList<>(readings.readings().keySet()));
        CharacterMoverDebugSnapshot standing = readings.get(CharacterMoverReading.INSTANCE);
        assertTrue(helper, "it stands: " + standing.states(), standing.states().contains("on ground"));
        assertTrue(helper, "and may jump", standing.canJump());
        assertTrue(helper, "handling the jump itself", standing.handlesJump());
        assertEq(helper, "with no multi-jump running", -1, standing.airJumpsLeft());
        assertTrue(
                helper,
                "on a floor facing up: " + standing.groundNormal(),
                standing.groundNormal().y() > 0.9f);
        helper.succeed();
    }

    /**
     * A character mover given a double jump says how many it has left once it is in the air — and that
     * the one it had is spent after the jump in the air.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCharacterReadingCountsTheJumpsLeft(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        MoverPrefabs.give(entity, mover -> mover.setMaximumInAirJumps(1));
        CharacterMovementComponent mover = entity.movement();
        for (int i = 0; i < 10 && !mover.isGrounded(); i++) {
            step(entity);
        }
        assertTrue(helper, "settled first", mover.isGrounded());

        press(entity);
        step(entity);
        CharacterMoverDebugSnapshot up = CharacterMoverReading.INSTANCE.read(mover);
        assertEq(helper, "one jump in the air given", 1, up.airJumps());
        assertTrue(helper, "it is off the ground: " + up.states(), up.states().contains("airborne"));
        assertEq(helper, "and has its one left", 1, up.airJumpsLeft());

        for (int i = 0; i < 3; i++) {
            step(entity);
        }
        press(entity);
        CharacterMoverDebugSnapshot spent = CharacterMoverReading.INSTANCE.read(mover);
        assertEq(helper, "the jump in the air spent it", 0, spent.airJumpsLeft());
        helper.succeed();
    }

    /**
     * One tick the way the level runs one — the clock first — as {@code MovementGameTest} does: a
     * multi-jump jumps once a frame, so on a frozen clock the jump in the air never comes.
     */
    private static void step(StudioEntity entity) {
        entity.tickCount++;
        ESGameTestHelpers.tick(entity);
    }

    /** One press: down for a tick, then up. */
    private static void press(StudioEntity entity) {
        entity.movement().setJumpHeld(true);
        step(entity);
        entity.movement().setJumpHeld(false);
    }

    // ---- addresses ----------------------------------------------------------------------------------

    /**
     * An address nothing is at is answered "not found" — said, not dropped, so a panel can tell it from
     * "waiting" — and the readings around it are unaffected.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAddressNothingIsAtIsAnsweredNotFound(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 2);
        ComponentAddress real = ComponentAddress.of(entity.movement());
        ComponentAddress madeUp =
                new ComponentAddress(real.entityId(), real.mountId(), real.object(), UUID.randomUUID());
        ComponentAddress noMount = new ComponentAddress(real.entityId(), "nowhere", real.object(), real.component());
        ComponentAddress noBody = new ComponentAddress(-12345, real.mountId(), real.object(), real.component());

        List<ComponentReport> read = DebugNetwork.read(helper.getLevel(), List.of(madeUp, real, noMount, noBody));
        assertEq(helper, "one answer per address", 4, read.size());
        assertTrue(helper, "a component id nobody has: not found", !read.get(0).found());
        assertTrue(
                helper,
                "the real one in the middle is read",
                read.get(1).found() && read.get(1).get(MoverReading.INSTANCE) != null);
        assertTrue(
                helper,
                "a mount the body does not have: not found",
                !read.get(2).found());
        assertTrue(helper, "a body that is not there: not found", !read.get(3).found());
        helper.succeed();
    }

    // ---- the wire ---------------------------------------------------------------------------------

    /**
     * ⚠️⚠️ <b>Four of the records are written by hand</b>, because {@code StreamCodec.composite} stops at
     * six fields — and two floats in the wrong order decode into a reading that is plausible rather than
     * one that throws. The whole envelope, both readings, both ways.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingSurvivesTheWire(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 5);
        entity.movement()
                .queueLayeredMove(
                        LinearVelocityMove.push(new Vector3f(1f, 0.5f, -2f), 3f, MoveMixMode.OVERRIDE_VELOCITY)
                                .tagged(PUSH_TAG));
        entity.movement().queueModifier(ScaledSpeedModifier.of(0.5f, 4f).tagged(SLOW_TAG));
        entity.movement().addInputVector(0f, 0f, 1f);
        tick(entity, 2);

        ComponentAddress address = ComponentAddress.of(entity.movement());
        ComponentReport sent = ComponentReadings.collect(address, entity.movement());
        assertTrue(helper, "the mover's reading is in it", sent.get(MoverReading.INSTANCE) != null);
        assertTrue(helper, "and the character's", sent.get(CharacterMoverReading.INSTANCE) != null);
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ComponentReport.STREAM_CODEC.encode(buffer, sent);
        ComponentReport back = ComponentReport.STREAM_CODEC.decode(buffer);

        assertEq(helper, "the whole reading came back", sent, back);
        assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        helper.succeed();
    }

    /**
     * ⚠️ A reading this side never registered is <b>skipped</b>, and the ones after it still decode.
     * Without the length in front of each there would be no way past it, and a payload that fails to
     * decode drops the connection — for a debugging aid.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingThisSideLacksIsSkippedNotFatal(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        tick(entity, 3);
        MoverDebugSnapshot mover = MoverReading.INSTANCE.read(entity.movement());
        ComponentAddress address = ComponentAddress.of(entity.movement());

        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ComponentAddress.STREAM_CODEC.encode(buffer, address);
        buffer.writeBoolean(true);
        buffer.writeVarInt(2);
        buffer.writeUtf("estest:nobody_registered_this");
        buffer.writeVarInt(3);
        buffer.writeBytes(new byte[] {1, 2, 3});
        RegistryFriendlyByteBuf body =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        MoverDebugSnapshot.STREAM_CODEC.encode(body, mover);
        buffer.writeUtf(MoverReading.INSTANCE.id());
        buffer.writeVarInt(body.readableBytes());
        buffer.writeBytes(body);

        ComponentReport back = ComponentReport.STREAM_CODEC.decode(buffer);
        assertEq(helper, "the component is still named", address, back.address());
        assertEq(helper, "the reading after the unknown one decoded", mover, back.get(MoverReading.INSTANCE));
        assertEq(helper, "and the unknown one was stepped over, not read into", 0, buffer.readableBytes());
        helper.succeed();
    }

    /**
     * ⚠️ A reading that throws costs its own entry and nothing else — it runs inside the server tick,
     * and one mod's broken debugger must not take the others' readings, or the tick, with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingThatThrowsCostsOnlyItself(GameTestHelper helper) {
        ComponentReadings.register(THROWS);
        StudioEntity entity = body(helper);
        tick(entity, 2);
        BROKEN.set(entity.movement());
        int thrownBefore = THROWN.get();
        ComponentReport readings;
        try {
            readings = ComponentReadings.collect(ComponentAddress.of(entity.movement()), entity.movement());
        } finally {
            BROKEN.set(null);
        }
        // ⚠️ that it RAN, not only that it is absent: absent is also what a reading that never applied
        // (a stale cache, a wrong target) looks like
        assertTrue(
                helper,
                "the broken reading applies to the mover",
                ComponentReadings.forClass(CharacterMovementComponent.class).contains(THROWS));
        assertTrue(helper, "and was asked, and threw", THROWN.get() > thrownBefore);
        assertTrue(helper, "it is absent", !readings.readings().containsKey(THROWS.id()));
        assertTrue(helper, "and the mover's own is there", readings.get(MoverReading.INSTANCE) != null);
        helper.succeed();
    }

    /**
     * ⚠️ A reading whose <b>codec</b> throws is left out of the message, and the rest of it is whole. Written
     * as it went, the exception escaped the packet encoder — on a remote connection, the operator
     * disconnected.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingThatCannotBeEncodedIsLeftOut(GameTestHelper helper) {
        ComponentReadings.register(UNENCODABLE);
        StudioEntity entity = body(helper);
        tick(entity, 2);
        BROKEN_ON_THE_WIRE.set(entity.movement());
        ComponentReport sent;
        try {
            sent = ComponentReadings.collect(ComponentAddress.of(entity.movement()), entity.movement());
        } finally {
            BROKEN_ON_THE_WIRE.set(null);
        }
        assertTrue(helper, "the unencodable reading was taken", sent.readings().containsKey(UNENCODABLE.id()));
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ComponentReport.STREAM_CODEC.encode(buffer, sent);
        ComponentReport back = ComponentReport.STREAM_CODEC.decode(buffer);
        assertTrue(helper, "it is not in what arrived", !back.readings().containsKey(UNENCODABLE.id()));
        assertEq(
                helper,
                "the mover's own arrived whole",
                sent.get(MoverReading.INSTANCE),
                back.get(MoverReading.INSTANCE));
        assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        helper.succeed();
    }

    private static final java.util.concurrent.atomic.AtomicReference<MovementComponent> BROKEN_ON_THE_WIRE =
            new java.util.concurrent.atomic.AtomicReference<>();
    private static final ComponentReading<MovementComponent, String> UNENCODABLE = ComponentReading.of(
            "estest:unencodable",
            MovementComponent.class,
            net.minecraft.network.codec.StreamCodec.of(
                    (net.minecraft.network.RegistryFriendlyByteBuf buf, String value) -> {
                        throw new IllegalStateException("a codec that cannot write");
                    },
                    buf -> ""),
            mover -> mover == BROKEN_ON_THE_WIRE.get() ? "taken" : null);

    /** Which mover {@link #THROWS} breaks on — every other it has nothing to say about. */
    private static final java.util.concurrent.atomic.AtomicReference<MovementComponent> BROKEN =
            new java.util.concurrent.atomic.AtomicReference<>();

    private static final java.util.concurrent.atomic.AtomicInteger THROWN =
            new java.util.concurrent.atomic.AtomicInteger();
    /**
     * ⚠️ Throws for one mover only: the registry is global and GameTests share it, so a reading that threw
     * for every mover would be in every other mover test's readings — absent only because it throws.
     */
    private static final ComponentReading<MovementComponent, MoverDebugSnapshot> THROWS = ComponentReading.of(
            "estest:throws_on_one_mover", MovementComponent.class, MoverDebugSnapshot.STREAM_CODEC, mover -> {
                if (mover != BROKEN.get()) {
                    return null;
                }
                THROWN.incrementAndGet();
                throw new IllegalStateException("a broken debugger");
            });
}
