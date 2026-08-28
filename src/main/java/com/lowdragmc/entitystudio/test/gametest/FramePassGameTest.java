package com.lowdragmc.entitystudio.test.gametest;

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

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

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

    private FramePassGameTest() {
    }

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
        ESComponents.register(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType
                .of(TYPE, FrameCounter::new)
                .frameVisibility(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType
                        .FrameVisibility.ALWAYS));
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
        ESComponents.register(com.lowdragmc.entitystudio.runtime.prefab.ESComponentType
                .of("es_test_frame_when_drawn", WhenDrawn::new));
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
        assertEq(helper, "the frame it comes into view is full", 1,
                handle.updateRate().evaluationRate());

        handle.noteDrawn(0.01f);
        handle.updateFrame(2, 0.016f, true);
        assertEq(helper, "a distant subject evaluates one frame in three", 3,
                handle.updateRate().evaluationRate());

        handle.noteDrawn(0.9f);
        handle.updateFrame(3, 0.016f, true);
        assertEq(helper, "and one filling the screen, every frame", 1,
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
        assertTrue(helper, "the largest of the three",
                Math.abs(handle.takeScreenRadiusSquared() - 0.4f) < 1e-6f);
        assertTrue(helper, "and nothing is left behind for the next frame",
                handle.takeScreenRadiusSquared() == 0f);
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

        assertTrue(helper, "the tree reads the entity's rate, not one of its own",
                tree != null && tree.updateRate() == handle.updateRate());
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
