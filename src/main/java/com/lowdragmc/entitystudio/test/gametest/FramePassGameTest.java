package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The frame pass advances an entity's trees once per frame, however many times it is asked.</b>
 *
 * <p>⚠️ This is the guarantee the old shape did not have and could not have noticed it did not have.
 * Per-frame work was called from inside the renderer, whose hook fires more than once in a frame —
 * the inventory doll is the ordinary case — so a player looking at their own inventory advanced
 * their own playhead <b>twice per frame</b>. Nothing reported it because each component measured
 * "how long since <i>I</i> last ran" with its own {@code nanoTime} baseline, so the second call
 * quietly got about zero. The bug and the thing that hid it were one mechanism.
 *
 * <p>There is a stamp now ({@code ESEntityRuntime.updateFrame(frameId, …)}), which is also what lets
 * the renderer safely ask for a catch-up for something coming into view without risking the same
 * double advance. Both halves are asserted here, and they need a real entity carrying a real tree —
 * which is why this is a GameTest and not beside {@code ComponentFrameTest}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FramePassGameTest {

    private static final String TYPE = "es_test_frame_counter";

    private FramePassGameTest() {}

    /** Counts the frame calls it is given, and takes no part in the tick. */
    public static final class FrameCounter extends ESComponent {
        public int frames;
        public float seconds;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            frames++;
            seconds += deltaSeconds;
        }
    }

    private static FrameCounter give(Pig pig) {
        ESComponents.register(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.of(TYPE, FrameCounter::new)
                .frameVisibility(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.FrameVisibility.ALWAYS));
        var mover = MoverPrefabs.give(pig);
        var owner = mover.owner();
        if (owner == null) {
            throw new IllegalStateException("the fixture prefab has no owner object");
        }
        return owner.addComponent(new FrameCounter());
    }

    /**
     * <b>Asked twice in one frame, it advances once.</b> The second ask is what the renderer does for
     * the entity it is about to draw.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoAsksInOneFrameAdvanceItOnce(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        FrameCounter counter = give(pig);
        ESEntityRuntime handle = ESEntityRuntime.of(pig);
        assertTrue(helper, "the pig carries a tree", handle != null);

        handle.updateFrame(7, 0.25f, true);
        handle.updateFrame(7, 0.25f, true);

        assertEq(helper, "advanced once for frame 7", 1, counter.frames);
        assertTrue(helper, "and by one frame's worth", Math.abs(counter.seconds - 0.25f) < 1e-6f);
        helper.succeed();
    }

    /** And the next frame is a different frame. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thenextFrameAdvancesItAgain(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        FrameCounter counter = give(pig);
        ESEntityRuntime handle = ESEntityRuntime.of(pig);

        handle.updateFrame(1, 0.1f, true);
        handle.updateFrame(2, 0.1f, true);
        handle.updateFrame(3, 0.1f, true);

        assertEq(helper, "three frames, three advances", 3, counter.frames);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The saving that used to be a side effect.</b> An entity nothing has drawn does no frame
     * work unless its kind says otherwise — which is what {@code ESFrameDriver} decides from
     * {@code lastDrawnNanos()}, and what pose evaluation costing 5.98 of a 6.17 ms frame depends on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatNobodyIsLookingAtIsSkippedUnlessItSaysOtherwise(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        FrameCounter always = give(pig);
        ESEntityRuntime handle = ESEntityRuntime.of(pig);

        // the fixture's own component declares ALWAYS, so it runs for something unseen …
        handle.updateFrame(1, 0.1f, false);
        assertEq(helper, "ALWAYS runs unseen", 1, always.frames);

        // … while the default does not. The mover's tree carries one of each by then.
        var owner = always.owner();
        ESComponents.register(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.of(
                "es_test_frame_when_drawn", WhenDrawn::new));
        WhenDrawn shy = owner.addComponent(new WhenDrawn());

        handle.updateFrame(2, 0.1f, false);
        assertEq(helper, "WHEN_DRAWN is skipped while unseen", 0, shy.frames);

        handle.updateFrame(3, 0.1f, true);
        assertEq(helper, "and runs once something draws it", 1, shy.frames);
        helper.succeed();
    }

    // ---- update rate: what the renderer measured decides what the next frame costs ----

    /**
     * <b>How big it was drawn is how often it is evaluated</b> — Unreal's Update Rate Optimization,
     * keyed off the same screen-projection measurement Unreal picks mesh LODs with.
     *
     * <p>Here rather than beside {@code ESUpdateRateTest} because the <i>plumbing</i> is what only an
     * entity has: the renderer writes a size, the frame pass takes it, and the rate is advanced once
     * per frame per entity. The arithmetic itself is unit-tested; this is the wire between the two
     * halves, which is where a measurement that never arrives would look exactly like a policy that
     * decided not to throttle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void howBigItWasDrawnDecidesHowOftenItIsEvaluated(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        give(pig);
        ESEntityRuntime handle = ESEntityRuntime.of(pig);

        // the first frame something is seen on is always a full one, whatever it measured
        handle.noteDrawn(0.01f);
        handle.updateFrame(1, 0.016f, true);
        assertEq(
                helper,
                "the frame it comes into view is full",
                1,
                handle.updateRate().evaluationRate());

        handle.noteDrawn(0.01f);
        handle.updateFrame(2, 0.016f, true);
        assertEq(
                helper,
                "a distant subject evaluates one frame in three",
                3,
                handle.updateRate().evaluationRate());

        handle.noteDrawn(0.9f);
        handle.updateFrame(3, 0.016f, true);
        assertEq(
                helper,
                "and one filling the screen, every frame",
                1,
                handle.updateRate().evaluationRate());
        helper.succeed();
    }

    /**
     * ⚠️ <b>The size is consumed, not remembered.</b> An entity that stopped being drawn would
     * otherwise keep reporting how big it was when it last was — and would keep its full update rate
     * for as long as it existed, which is the saving inverted.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSizeIsTheLargestSinceTheLastFrameAndThenItIsGone(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        give(pig);
        ESEntityRuntime handle = ESEntityRuntime.of(pig);

        // an entity wearing several prefabs is drawn several times; the biggest is the one that counts
        handle.noteDrawn(0.1f);
        handle.noteDrawn(0.4f);
        handle.noteDrawn(0.2f);
        assertTrue(helper, "the largest of the three", Math.abs(handle.takeScreenRadiusSquared() - 0.4f) < 1e-6f);
        assertTrue(helper, "and nothing is left behind for the next frame", handle.takeScreenRadiusSquared() == 0f);
        helper.succeed();
    }

    /**
     * <b>One rate per entity, shared by every mount.</b> Unreal shares its tracker across an Actor's
     * skinned components for the same reason: a character and the cape hanging off it evaluating on
     * different frames is how a cape starts swimming.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyTreeOnOneEntityIsOnTheSameRate(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        give(pig);
        ESEntityRuntime handle = ESEntityRuntime.of(pig);
        var tree = handle.instance(MoverPrefabs.MOUNT);

        assertTrue(
                helper,
                "the tree reads the entity's rate, not one of its own",
                tree != null && tree.updateRate() == handle.updateRate());
        helper.succeed();
    }

    // ---- the author's switches ----

    /**
     * <b>All three default to on, and each of them really turns its own thing off.</b>
     *
     * <p>They exist because nothing can verify that a blueprint an author wired up keeps to the
     * worker-thread contract, or that its animation is only decorative. So the answer is not to guess
     * — it is to make the default the fast one and give the author a way to say no.
     *
     * <p>Asserted through the <i>mechanism</i> each one drives rather than through the field: a
     * switch that is stored and never read is exactly the failure this is guarding against.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachSwitchTurnsOffItsOwnHalf(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var abp = ESGameTestHelpers.giveBlueprintReading(pig, "Speed");
        assertTrue(helper, "the blueprint resolved", abp != null);

        // Unreal's default (SkeletalMeshComponent.cpp:493); a crowd opts in, as this one does below
        assertTrue(helper, "update rate optimization is off by default", !abp.isUpdateRateOptimization());
        abp.setUpdateRateOptimization(true);
        assertTrue(helper, "the pose graph goes to a worker by default", abp.isParallelPoseGraph());
        assertTrue(helper, "so does the Event Graph", abp.isParallelEventGraph());

        // the pose-graph switch drives the base class's per-instance one, which is what the frame
        // pass actually reads when it decides whether to collect this component
        abp.updateFrame(1f / 60f);
        assertTrue(helper, "on: the frame pass may take it away", abp.isParallelFrameEnabled());
        abp.setParallelPoseGraph(false);
        abp.updateFrame(1f / 60f);
        assertTrue(helper, "off: the frame pass must run it inline", !abp.isParallelFrameEnabled());
        abp.setParallelPoseGraph(true);

        // and the rate switch decides whether this component obeys the rate its tree hands it.
        //
        // ⚠️ The tree's rate, not the entity's, and that is not a shortcut: `giveBlueprintReading`
        // re-adopts the root into a second PrefabInstance to give it the clip library, so this
        // component is not on the mounted tree any more and reads a private full-rate object. The
        // entity-level plumbing is covered by howBigItWasDrawnDecidesHowOftenItIsEvaluated; this is
        // about the switch. (Asserting through the entity here silently tested nothing.)
        var rate = abp.owner().tree().updateRate();
        // ⚠️ Five tiers, so a distant subject lands PAST the interpolation cap. With interpolation on
        // a skipped frame still re-poses — it blends towards the last evaluated pose — so counting
        // poses could not tell a throttled component from an unthrottled one, and the first version
        // of this assertion could not fail.
        rate.setThresholds(0.24f, 0.12f, 0.06f, 0.03f);
        for (int frame = 1; frame <= 2; frame++) {
            rate.advance(frame, 0.016f, true, 0.001f);
        }
        assertEq(helper, "the tree is in the slowest tier", 5, rate.evaluationRate());
        assertTrue(helper, "and past the cap, so nothing is interpolated", !rate.interpolating());

        int before = abp.poseVersion();
        for (int frame = 3; frame <= 6; frame++) {
            rate.advance(frame, 0.016f, true, 0.001f);
            abp.updateFrame(0.016f);
            abp.evaluateFrame();
        }
        assertTrue(
                helper,
                "obeying the rate: it did not re-pose on all four frames (got " + (abp.poseVersion() - before) + ")",
                abp.poseVersion() - before < 4);

        abp.setUpdateRateOptimization(false);
        before = abp.poseVersion();
        for (int frame = 7; frame <= 10; frame++) {
            rate.advance(frame, 0.016f, true, 0.001f);
            abp.updateFrame(0.016f);
            abp.evaluateFrame();
        }
        assertEq(helper, "opted out: it re-poses on every frame regardless of the tier", before + 4, abp.poseVersion());
        helper.succeed();
    }

    /** The default visibility, so the two can be compared on one entity. */
    public static final class WhenDrawn extends ESComponent {
        public int frames;

        @Override
        public String type() {
            return "es_test_frame_when_drawn";
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            frames++;
        }
    }
}
