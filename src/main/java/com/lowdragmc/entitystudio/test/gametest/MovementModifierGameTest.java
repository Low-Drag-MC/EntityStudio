package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierType;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The modifier channel on a real mover: {@code solve} actually runs the tick under the derived settings.
 *
 * <p>{@code MovementModifierTest} drives the group directly and proves the rules about queuing, expiry, handles, tags
 * and the wire, but never touches {@code MovementComponent.solve}, so it would still pass if the solver never asked
 * for the derived settings. These fail if that wiring is missing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementModifierGameTest {

    private MovementModifierGameTest() {}

    private static StudioEntity body(GameTestHelper helper) {
        return body(helper, 1);
    }

    /**
     * {@code x} exists because two bodies spawned on the same block push each other apart, and an A/B measured that
     * way measures the shove (the slowed one once read six times further than the free one).
     *
     * <p>Three, not further: GameTest sizes its barrier box to the structure and {@code empty} is one block, so a body
     * spawned at four is outside this test's area and wanders into a neighbouring test (it once turned an unrelated
     * sweep test red). {@code MovementGameTest.differentSettingsMoveDifferently} puts its pair at one and three for
     * the same reason.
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
     * A slow really slows the body. Measured as speed reached rather than a setting read back, which would only
     * re-check the unit tests' arithmetic; what is in question is whether the solver uses it.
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

        // Driven by intent, not by writing the velocity: written velocity with nothing asked of a walking mode
        // measures the body braking to a halt.
        // Ten ticks, as MovementGameTest.TICKS_BEFORE_THE_WALL: run longer and the free body stops dead against the
        // test's barrier while the four-times-slower one is still going, and the comparison inverts. Acceleration is
        // complete in three ticks, so ten is past steady state and short of the wall.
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
     * And it is felt in the water too: the defect the settings collection was built to fix. The swim speed was a
     * field on {@code SwimmingMode} while a modifier derives settings, so every movement debuff silently stopped
     * applying while a body was in water.
     *
     * <p>One body, measured twice, rather than a free one beside a slowed one: the second body would be three blocks
     * away, at the edge of the barrier box (see {@link #body(GameTestHelper, int)}), and a swimmer is pushed about by
     * the water and wanders out of it. The same body before and after is a tighter comparison anyway.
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

        // Put back where it started, keeping its velocity: the pool is a few blocks long, and a second run would swim
        // out of the far end, measuring a walking body instead.
        entity.setPos(fromX, fromY, fromZ);
        assertTrue(
                helper,
                "the slow was queued",
                mover.queueModifier(ScaledSpeedModifier.of(0.25f, -1f).tagged(GameplayTag.of("test")))
                        != MovementModifier.NO_HANDLE);
        // Longer than the free run, because water approaches a target speed: its time constant is 1/waterDrag, a
        // quarter of a second, so ten ticks is two of them and the body still carries a third of its old speed.
        // Fifteen is three.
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
        // Two blocks deep: the fluid rule measures overlap with the body's own box, and one block under a 1.8-block
        // body is under the default 0.6 threshold. And a pool rather than a column: the body is driven along +Z and
        // would leave a one-block puddle on the second tick.
        for (int z = 0; z <= 5; z++) {
            helper.setBlock(new BlockPos(1, 2, z), Blocks.WATER);
            helper.setBlock(new BlockPos(1, 3, z), Blocks.WATER);
        }
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        tick(entity, 4); // settle, and let the fluid rule notice
        return entity;
    }

    /**
     * And it stops being felt the moment it expires, with nothing put back anywhere — the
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
     * A correction starts the modifier it brought in and ends the one it took away, as Unreal's
     * {@code RollbackModifiers}, through a real correction on a predicting copy. {@code MovementModifierTest} holds the
     * rules; this fails if the correction never asks for them.
     *
     * <p>The server's word has a stun on the body where this copy has a slow: the copy cancelled the
     * stun and queued the slow after the moment the word describes.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCorrectionStartsWhatItBroughtInAndEndsWhatItTookAway(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        mover.assumeRole(MovementRole.AUTONOMOUS);
        tick(entity, 3); // frames 0..2
        Lifetime.EVENTS.clear();
        int stun = mover.queueModifier(new Lifetime().tagged(GameplayTag.of("stun")));
        tick(entity, 1); // frame 3, where it starts
        var word = MoveCorrection.of(3, mover);

        mover.cancelModifier(stun);
        mover.queueModifier(new Lifetime().tagged(GameplayTag.of("slow")));
        tick(entity, 1); // frame 4
        assertEq(helper, "as this copy lived it", List.of("start stun", "end stun", "start slow"), Lifetime.EVENTS);

        mover.receiveCorrection(word);
        tick(entity, 1);
        assertEq(helper, "the correction was taken", 1, mover.correctionsApplied());
        assertEq(
                helper,
                "and the stun it brought back started, the slow it took away ended",
                List.of("start stun", "end stun", "start slow", "start stun", "end slow"),
                Lifetime.EVENTS);
        helper.succeed();
    }

    /**
     * Says when it starts and ends, by tag. Into a static list, because the one a correction puts
     * back was read off the wire — made by this type's factory, not by the test.
     */
    private static final class Lifetime extends MovementModifier {
        static final List<String> EVENTS = new ArrayList<>();
        static final MovementModifierType<Lifetime> TYPE =
                MovementModifiers.register("es:test/lifetime", Lifetime::new);

        Lifetime() {
            this.duration = -1f;
        }

        @Override
        public MovementModifierType<?> type() {
            return TYPE;
        }

        @Override
        public void applyTo(SharedSettings settings, MoveState state) {}

        @Override
        public void onStart(Context context) {
            EVENTS.add("start " + gameplayTags.write());
        }

        @Override
        public void onEnd(Context context) {
            EVENTS.add("end " + gameplayTags.write());
        }

        @Override
        public void write(ESStateOut out) {}

        @Override
        public void read(ESStateIn in) {}

        @Override
        public MovementModifier copy() {
            return copyBaseTo(new Lifetime());
        }
    }
}
