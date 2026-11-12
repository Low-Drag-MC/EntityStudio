package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The modifier channel on a real mover</b> — that {@code solve} actually runs the tick under
 * the derived settings.
 *
 * <p>⚠️⚠️ {@code MovementModifierTest} drives the group directly and proves every rule about
 * queuing, expiry, handles, tags and the wire. None of it touches {@code MovementComponent.solve},
 * so all of it would still pass if the solver never asked for the derived settings at all — which
 * is exactly the shape of "green but testing nothing" this suite keeps finding. These are the
 * tests that fail if the wiring is missing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementModifierGameTest {

    private MovementModifierGameTest() {}

    private static StudioEntity body(GameTestHelper helper) {
        return body(helper, 1);
    }

    /**
     * ⚠️⚠️ {@code x} exists because two bodies spawned on the same block <b>push each other
     * apart</b>, and the first version of the A/B below did exactly that: the two runs measured
     * how hard two colliding entities shove, and reported the slowed one travelling six times
     * further than the free one.
     *
     * <p>⚠️⚠️ Three, not further. GameTest sizes its barrier box to the structure and {@code empty}
     * is one block, so a body spawned at four is <b>outside this test's area</b> and wanders into
     * the neighbouring test — which is how this turned an unrelated sweep test red, reporting
     * three hits where it expected two. {@code MovementGameTest.differentSettingsMoveDifferently}
     * puts its pair at one and three for the same reason.
     */
    private static StudioEntity body(GameTestHelper helper, int x) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 3, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static void tick(Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    /**
     * ⭐⭐⭐ <b>A slow really slows the body.</b>
     *
     * <p>Measured as distance covered rather than as a setting being read back, because reading
     * the setting back would only re-check the arithmetic the unit tests already cover. What is
     * in question here is whether the solver uses it.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aSlowIsFeltByTheSolver(GameTestHelper helper) {
        StudioEntity free = body(helper, 1);
        StudioEntity slowed = body(helper, 3);
        assertTrue(
                helper,
                "the slow was queued",
                slowed.movement()
                                .queueModifier(
                                        ScaledSpeedModifier.of(0.25f, -1f).tagged(GameplayTag.of("test")))
                        != MovementModifier.NO_HANDLE);

        // ⚠️ Driven by INTENT, not by writing the velocity. Writing it and then ticking measures
        // the body braking, because a walking mode with nothing asked of it brings the body to a
        // halt — the first version did that and read 0.13 blocks for a body that was supposed to
        // be running. `addInputVector` is the seam every other movement test uses.
        //
        // ⚠️⚠️ And for TEN ticks, which is {@code MovementGameTest.TICKS_BEFORE_THE_WALL}: the
        // `empty` template is one block, GameTest sizes its barrier box to the structure, and a
        // body at walking pace reaches that wall in about a second. Run for sixty and the free
        // body reads 0.0 — stopped dead against the barrier — while the slowed one, being four
        // times slower, is still going. The comparison inverts and the reason is nothing to do
        // with movers. Acceleration is complete in three ticks, so ten is past steady state and
        // well short of the wall.
        for (int i = 0; i < 10; i++) {
            free.movement().addInputVector(0f, 0f, 1f);
            slowed.movement().addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(free);
            ESGameTestHelpers.tick(slowed);
        }

        float freeSpeed = free.movement().horizontalSpeed();
        float slowedSpeed = slowed.movement().horizontalSpeed();
        EntityStudio.LOGGER.info("[es] free {} against slowed {}", freeSpeed, slowedSpeed);
        // a quarter, with room for the wall being nearer than the arithmetic thinks
        assertTrue(
                helper,
                "the slowed body should be around a quarter the speed: free " + freeSpeed + " against slowed "
                        + slowedSpeed,
                slowedSpeed < freeSpeed * 0.35f && slowedSpeed > 0f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>And it is felt in the water too.</b>
     *
     * <p>The defect the settings collection was built to fix, end to end. The swim speed was a
     * field on {@code SwimmingMode}; a modifier derives <i>settings</i>; so every movement debuff
     * in the game silently stopped applying the moment a body stepped into a pond, and started
     * again when it climbed out. Nothing threw, nothing logged, and the only way to notice was to
     * race a slowed player across a lake.
     *
     * <p>⚠️ <b>One body, measured twice</b>, rather than a free one beside a slowed one. The
     * A/B-in-one-template pattern the test above uses needs a second body three blocks away, and
     * three blocks is the edge of a one-block template's barrier box — a swimmer, unlike a walker,
     * is pushed about by the water and wanders out of it, which turns an unrelated sweep test red
     * with an extra entity in its area. The same body before and after is a tighter comparison
     * anyway: everything else about it is identical by construction.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aSlowIsFeltInTheWaterToo(GameTestHelper helper) {
        StudioEntity entity = swimmer(helper);
        MovementComponent mover = entity.movement();
        double fromX = entity.getX();
        double fromY = entity.getY();
        double fromZ = entity.getZ();

        swim(entity, 10);
        assertEq(helper, "it really is swimming", MovementModes.SWIMMING, mover.state().modeId);
        float freeSpeed = mover.horizontalSpeed();

        // ⚠️ Put back where it started, keeping its velocity: the pool is a few blocks long and a
        // second run of the same length would swim out of the far end of it — which reads as the
        // slow working, because a walking body out of water is a different measurement entirely.
        entity.setPos(fromX, fromY, fromZ);
        assertTrue(
                helper,
                "the slow was queued",
                mover.queueModifier(ScaledSpeedModifier.of(0.25f, -1f).tagged(GameplayTag.of("test")))
                        != MovementModifier.NO_HANDLE);
        // ⚠️⚠️ Longer than the free run, because water is an APPROACH to a target speed: its time
        // constant is 1/waterDrag = a quarter of a second, so ten ticks is only two of them and the
        // body would still be carrying a third of its old speed. Fifteen is three, and lands.
        swim(entity, 15);

        assertEq(helper, "and still is", MovementModes.SWIMMING, mover.state().modeId);
        float slowedSpeed = mover.horizontalSpeed();
        EntityStudio.LOGGER.info("[es] swimming free {} against slowed {}", freeSpeed, slowedSpeed);
        assertTrue(
                helper,
                "a slowed swimmer should be well under half the speed: free " + freeSpeed + " against slowed "
                        + slowedSpeed,
                slowedSpeed < freeSpeed * 0.5f && slowedSpeed > 0f);
        helper.succeed();
    }

    private static void swim(StudioEntity entity, int ticks) {
        for (int i = 0; i < ticks; i++) {
            entity.movement().addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
    }

    /** A body in water deep enough for the fluid rule to put it into swimming. */
    private static StudioEntity swimmer(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // ⚠️ Two blocks of it: the fluid rule measures overlap with the body's own box, and one
        // block under a 1.8-block body is under the 0.6 the default threshold asks for.
        // ⚠️⚠️ And a pool rather than a column: the body is driven along +Z and a one-block puddle
        // is left behind on the second tick.
        for (int z = 0; z <= 5; z++) {
            helper.setBlock(new BlockPos(1, 2, z), net.minecraft.world.level.block.Blocks.WATER);
            helper.setBlock(new BlockPos(1, 3, z), net.minecraft.world.level.block.Blocks.WATER);
        }
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        tick(entity, 4); // settle, and let the fluid rule notice
        return entity;
    }

    /**
     * ⚠️ And it stops being felt the moment it expires, with nothing put back anywhere — the
     * derived-settings claim, end to end.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anExpiredSlowLeavesNothingBehind(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        float authored = mover.settings().characterMovement().maxSpeed;
        tick(entity, 4);

        mover.queueModifier(ScaledSpeedModifier.of(0.25f, 0.25f).tagged(GameplayTag.of("test")));
        tick(entity, 2);
        assertEq(helper, "it is running", 1, mover.state().modifiers.activeCount());
        assertEq(
                helper,
                "and the author's own settings are untouched while it runs",
                authored,
                mover.settings().characterMovement().maxSpeed,
                1e-4f);

        tick(entity, 10); // well past a quarter of a second
        assertEq(helper, "it expired", 0, mover.state().modifiers.activeCount());
        assertEq(
                helper,
                "and the settings were never written, so there was nothing to restore",
                authored,
                mover.settings().characterMovement().maxSpeed,
                1e-4f);
        helper.succeed();
    }

    /** A handle from the mover cancels the modifier it named. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aHandleFromTheMoverCancelsIt(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        int handle = mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged(GameplayTag.of("test")));
        tick(entity, 2);
        assertEq(helper, "running", 1, mover.state().modifiers.activeCount());

        assertTrue(helper, "cancelled", mover.cancelModifier(handle));
        tick(entity, 2);
        assertEq(helper, "gone", 0, mover.state().modifiers.activeCount());
        assertTrue(helper, "and a second cancel is not an error", !mover.cancelModifier(handle));
        helper.succeed();
    }

    /**
     * ⭐ <b>A correction starts the modifier it brought in and ends the one it took away</b> —
     * Unreal's {@code RollbackModifiers} ({@code MovementModeStateMachine.cpp:981-1030}), through a
     * real correction on a predicting copy. {@code MovementModifierTest} holds the rules; this fails
     * if the correction never asks for them.
     *
     * <p>The server's word has a stun on the body where this copy has a slow: the copy cancelled the
     * stun and queued the slow after the moment the word describes.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCorrectionStartsWhatItBroughtInAndEndsWhatItTookAway(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);
        tick(entity, 3); // frames 0..2
        Lifetime.EVENTS.clear();
        int stun = mover.queueModifier(new Lifetime().tagged(GameplayTag.of("stun")));
        tick(entity, 1); // frame 3, where it starts
        var word = com.lowdragmc.entitystudio.runtime.movement.MoveCorrection.of(3, mover);

        mover.cancelModifier(stun);
        mover.queueModifier(new Lifetime().tagged(GameplayTag.of("slow")));
        tick(entity, 1); // frame 4
        assertEq(
                helper,
                "as this copy lived it",
                java.util.List.of("start stun", "end stun", "start slow"),
                Lifetime.EVENTS);

        mover.receiveCorrection(word);
        tick(entity, 1);
        assertEq(helper, "the correction was taken", 1, mover.correctionsApplied());
        assertEq(
                helper,
                "and the stun it brought back started, the slow it took away ended",
                java.util.List.of("start stun", "end stun", "start slow", "start stun", "end slow"),
                Lifetime.EVENTS);
        helper.succeed();
    }

    /**
     * Says when it starts and ends, by tag. ⚠️ Into a static list, because the one a correction puts
     * back was read off the wire — made by this type's factory, not by the test.
     */
    private static final class Lifetime extends MovementModifier {
        static final java.util.List<String> EVENTS = new java.util.ArrayList<>();
        static final com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType<Lifetime> TYPE =
                com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers.register(
                        "es:test/lifetime", Lifetime::new);

        Lifetime() {
            this.duration = -1f;
        }

        @Override
        public com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(
                com.lowdragmc.entitystudio.core.movement.SharedSettings settings,
                com.lowdragmc.entitystudio.core.movement.MoveState state) {}

        @Override
        public void onStart(Context context) {
            EVENTS.add("start " + gameplayTags.write());
        }

        @Override
        public void onEnd(Context context) {
            EVENTS.add("end " + gameplayTags.write());
        }

        @Override
        public void write(com.lowdragmc.entitystudio.core.state.ESStateOut out) {}

        @Override
        public void read(com.lowdragmc.entitystudio.core.state.ESStateIn in) {}

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new Lifetime());
        }
    }
}
