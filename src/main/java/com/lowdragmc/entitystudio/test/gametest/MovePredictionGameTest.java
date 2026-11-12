package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveTrajectory;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>A prediction against the world it is predicting</b>.
 *
 * <p>{@code MovePredictorTest} proves the predictor agrees with the solver, which is the property
 * that matters and is asserted on the same floats. What only a world can add is that the thing
 * being predicted is <b>this body</b> — that the mover's own state, settings, modes and modifiers
 * are the ones run forward, rather than a fresh set that happens to look similar.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovePredictionGameTest {

    private MovePredictionGameTest() {}

    private static final float DT = 1f / 20f;

    /**
     * ⭐⭐⭐ <b>A script asks where the fall ends</b> — Predict Movement, the mover's script function: the answer Java
     * gets from the same state, read at the end of the look ahead, and a mode that is not on the ground.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aScriptAsksWhereTheFallEnds(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 14, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(entity);
        }
        var model = new EsScriptGraph().graphModel;
        var begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        var predict =
                GraphAuthoring.addFunction(model, MovementComponent.class, "predictMovement", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(predict, "seconds", 0.3f);
        GraphAuthoring.setInputConstant(predict, "samples", 6);
        GraphAuthoring.wire(model, begin, "next", predict, "trigger");
        GraphAuthoring.wire(
                model,
                predict,
                "next",
                ESGameTestHelpers.setFrom(model, "predicted", predict, MemberNodes.RESULT, 600, 0),
                "trigger");
        EsScriptRunner runner = EsScriptRunner.of(model.serializeNBT(Platform.getFrozenRegistry()));
        runner.execute(
                ScriptContext.of(mover.owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));

        if (!(runner.variable("predicted") instanceof MovementComponent.PredictedMovement predicted)) {
            helper.fail("the script read no prediction: " + runner.variable("predicted"));
            return;
        }
        Vector3f expected = mover.predictTrajectory(0.05f, 6).offsetAt(0.3f, new Vector3f());
        assertEq(helper, "⭐ where Java's prediction from the same state ends", expected, predicted.offset());
        assertTrue(helper, "a fall, going down", predicted.offset().y < 0f && predicted.velocity().y < 0f);
        assertEq(helper, "in the air mode", MovementModes.FALLING, predicted.mode());
        assertTrue(helper, "which is not on the ground", !predicted.grounded());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A predicted fall is where the body actually falls to.</b>
     *
     * <p>Falling is the case a collision-free prediction can be held to: there is nothing in the
     * way, so "every step was taken in full" is what really happens. A walking body would diverge
     * within a step or two, and correctly — the prediction has no floor to find and says so on its
     * mode, which the next test is about.
     *
     * <p>⚠️ Spawned high and dropped, so the whole comparison happens in the air.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPredictedFallIsWhereTheBodyFallsTo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 14, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        assertTrue(helper, "the body has a mover", mover != null);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(entity); // let it be properly falling
        }
        assertEq(helper, "it is falling", MovementModes.FALLING, mover.state().modeId);

        int steps = 6;
        MoveTrajectory predicted = mover.predictTrajectory(DT, steps);
        assertEq(helper, "it predicted every step asked for", steps, predicted.count());
        Vector3f expected = new Vector3f(predicted.offsetAt(steps - 1));

        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        for (int i = 0; i < steps; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double dy = entity.getY() - y;
        EntityStudio.LOGGER.info(
                "[es] predicted {} actually {},{},{}", expected, entity.getX() - x, dy, entity.getZ() - z);

        assertTrue(
                helper,
                "the predicted drop is the real one: " + expected.y + " against " + dy,
                Math.abs(expected.y - dy) < 0.02);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A prediction has no ground, and says so.</b>
     *
     * <p>This is the limitation that would otherwise be found by an author whose AI walked off a
     * cliff it had been told it was standing on. A walking body predicted forward finds no floor —
     * there is no world in a prediction to find one in — so it is falling within a step or two, and
     * {@code modeAt} is where that is visible.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPredictionHasNoGroundAndSaysSo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        // ⚠️ Landed and left standing, not driven. Walked for half a second it leaves the floor
        // this helper builds and is genuinely falling — which fails this test for a reason that has
        // nothing to do with prediction.
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "the real body is walking", MovementModes.WALKING, mover.state().modeId);

        MoveTrajectory predicted = mover.predictTrajectory(DT, 8);
        EntityStudio.LOGGER.info(
                "[es] predicted modes: {} .. {}", predicted.modeAt(0), predicted.modeAt(predicted.count() - 1));
        assertEq(
                helper,
                "and the prediction, having no floor, has it falling",
                MovementModes.FALLING,
                predicted.modeAt(predicted.count() - 1));
        assertTrue(
                helper,
                "which is a mode this mover knows is not grounded",
                !mover.isGroundedMode(predicted.modeAt(predicted.count() - 1)));
        assertTrue(
                helper,
                "and the real body is still standing where it was, not predicted into a fall",
                mover.isGroundedMode(mover.state().modeId));
        helper.succeed();
    }

    /**
     * ⚠️ <b>Asking for more than last time gets more than last time.</b>
     *
     * <p>The trajectory is built on first use and kept, so a mover that predicted four samples once
     * holds a four-sample buffer for ever. Without growing it, every later ask is silently truncated
     * to whatever the first caller happened to want — and the caller reads a short path with no
     * indication that it asked for a long one.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void askingForMoreSamplesThanLastTimeGrowsTheTrajectory(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 14, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        ESGameTestHelpers.tick(entity);

        assertEq(
                helper,
                "a small ask is answered small",
                4,
                mover.predictTrajectory(DT, 4).count());
        assertEq(
                helper,
                "and a bigger one afterwards is answered in full",
                16,
                mover.predictTrajectory(DT, 16).count());
        assertEq(
                helper,
                "and a smaller one after that is still answered exactly",
                6,
                mover.predictTrajectory(DT, 6).count());
        helper.succeed();
    }

    /** Asking costs the body nothing: it is still where it was, in the mode it was in. */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void askingDoesNotMoveTheBody(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MovementComponent mover = MoverPrefabs.give(entity);
        for (int i = 0; i < 5; i++) {
            ESGameTestHelpers.tick(entity);
        }
        double x = entity.getX();
        double y = entity.getY();
        String mode = mover.state().modeId;
        float speed = mover.horizontalSpeed();

        for (int i = 0; i < 5; i++) {
            mover.predictTrajectory(DT, 16);
        }

        assertEq(helper, "the body did not move", x, entity.getX(), 1e-9);
        assertEq(helper, "nor fall", y, entity.getY(), 1e-9);
        assertEq(helper, "nor change mode", mode, mover.state().modeId);
        assertEq(helper, "nor speed", speed, mover.horizontalSpeed(), 1e-6f);
        helper.succeed();
    }
}
