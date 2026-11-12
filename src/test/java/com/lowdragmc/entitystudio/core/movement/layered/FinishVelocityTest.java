package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>What a layered move leaves behind on the tick it ends.</b>
 *
 * <p>The one part of a layered move that has an effect <i>after</i> the move is gone, which makes it
 * the one part with a timing question worth testing: it is collected while the finished move is
 * dropped, at the top of the group's generate, and consumed later in the same solver step — on a
 * tick where the group itself usually contributes nothing at all.
 *
 * <p>That is why {@link #aResidualReachesTheStateThroughTheSolver} runs the real solver rather than
 * the group alone. Gating the application on "did the group contribute" would pass every test in
 * this file that only calls {@code generate}, and would make the feature fire only in the rare case
 * where some other move happened to still be running.
 */
class FinishVelocityTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private static final float TICK = 1f / 20f;

    private static final com.lowdragmc.entitystudio.core.movement.MovementMixer MIXER =
            new com.lowdragmc.entitystudio.core.movement.MovementMixer();

    /** One tick of the group, with {@code out} carrying whatever a mode is pretending to propose. */
    private void tick(LayeredMoveGroup group, Vector3f modeProposal) {
        input.dt = TICK;
        out.reset();
        group.generate(state, input, env, settings, MIXER, out);
        out.velocity.set(modeProposal); // stand in for the mode's own generateMove
        group.applyFinishVelocity(out, TICK);
    }

    /** A move that runs for exactly one tick and then ends. */
    private static LinearVelocityMove oneTick(MoveMixMode mixMode, float speed) {
        return LinearVelocityMove.push(new Vector3f(0f, 0f, speed), TICK, mixMode);
    }

    /** The default: the mode's proposal stands, whatever the move was doing. */
    @Test
    void maintainIsTheDefaultAndLeavesTheProposalAlone() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f));

        tick(group, new Vector3f(0f, 0f, 12f));
        tick(group, new Vector3f(0f, 0f, 10f)); // the move is gone; walking is decelerating

        assertTrue(group.isEmpty());
        assertEquals(10f, out.velocity.z, 1e-6f, "nothing asked to change it");
    }

    /** {@code stop()} — what a montage's root motion wants, so the body does not inherit its speed. */
    @Test
    void stopEndsTheMoveAtRest() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove dash = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
        dash.finish.stop();
        group.add(dash);

        tick(group, new Vector3f(0f, 0f, 12f));
        assertEquals(12f, out.velocity.z, 1e-6f, "while it runs, nothing has finished");

        tick(group, new Vector3f(0f, 0f, 10f));
        assertEquals(0f, out.velocity.z, 1e-6f, "and it overrules what the mode proposed");
    }

    /** And only for the one tick — a residual that latched would pin the body for ever. */
    @Test
    void theResidualAppliesOnTheEndingTickAndOnlyThen() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove dash = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
        dash.finish.stop();
        group.add(dash);

        tick(group, new Vector3f(0f, 0f, 12f));
        tick(group, new Vector3f(0f, 0f, 10f));
        assertEquals(0f, out.velocity.z, 1e-6f);

        tick(group, new Vector3f(0f, 0f, 10f));
        assertEquals(10f, out.velocity.z, 1e-6f, "the tick after, the mode is back in charge");
    }

    /** {@code clampTo} keeps the direction and caps the speed — the whole 3D magnitude, as Unreal does. */
    @Test
    void clampCapsTheSpeedAndKeepsTheDirection() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove launch = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 30f);
        launch.finish.clampTo(5f);
        group.add(launch);

        tick(group, new Vector3f(0f, 0f, 30f));
        tick(group, new Vector3f(6f, 0f, 8f)); // 10 blocks/s, pointing 3-4-5

        assertEquals(5f, out.velocity.length(), 1e-5f, "halved to the cap");
        assertEquals(3f, out.velocity.x, 1e-5f, "and the direction is untouched");
        assertEquals(4f, out.velocity.z, 1e-5f);
    }

    /** A clamp above the current speed does nothing, which is what a cap means. */
    @Test
    void aClampAboveTheSpeedIsInert() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove launch = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 30f);
        launch.finish.clampTo(50f);
        group.add(launch);

        tick(group, new Vector3f(0f, 0f, 30f));
        tick(group, new Vector3f(0f, 0f, 8f));

        assertEquals(8f, out.velocity.z, 1e-6f);
    }

    /**
     * An overriding move's parting word beats an additive one's.
     *
     * <p>The same shape as the mixing rule, and for the same reason: a move that decided the velocity
     * while it ran gets to decide what is left, and one that merely nudged it does not.
     */
    @Test
    void anOverridesResidualBeatsAnAdditives() {
        for (boolean overrideFirst : new boolean[] {true, false}) {
            LinearVelocityMove wind = oneTick(MoveMixMode.ADDITIVE_VELOCITY, 2f);
            wind.finish.settleAt(0f, 0f, 99f);
            LinearVelocityMove dash = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
            dash.finish.stop();

            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(overrideFirst ? dash : wind);
            group.add(overrideFirst ? wind : dash);

            tick(group, new Vector3f(0f, 0f, 12f));
            tick(group, new Vector3f(0f, 0f, 10f));

            assertEquals(0f, out.velocity.z, 1e-6f, "override first = " + overrideFirst);
        }
    }

    /** Two additives finishing together add up — Unreal's rule, and the only one that composes. */
    @Test
    void twoAdditiveResidualsAddUp() {
        LinearVelocityMove first = oneTick(MoveMixMode.ADDITIVE_VELOCITY, 1f);
        first.finish.settleAt(0f, 0f, 3f);
        LinearVelocityMove second = oneTick(MoveMixMode.ADDITIVE_VELOCITY, 1f);
        second.finish.settleAt(0f, 0f, 4f);

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(first);
        group.add(second);

        tick(group, new Vector3f(0f, 0f, 2f));
        tick(group, new Vector3f(0f, 0f, 10f));

        assertEquals(7f, out.velocity.z, 1e-6f);
    }

    /** With two clamps there is nothing to add, so the tighter one wins. Unreal says the same. */
    @Test
    void theTighterOfTwoClampsWins() {
        for (boolean looseFirst : new boolean[] {true, false}) {
            LinearVelocityMove loose = oneTick(MoveMixMode.ADDITIVE_VELOCITY, 1f);
            loose.finish.clampTo(9f);
            LinearVelocityMove tight = oneTick(MoveMixMode.ADDITIVE_VELOCITY, 1f);
            tight.finish.clampTo(2f);

            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(looseFirst ? loose : tight);
            group.add(looseFirst ? tight : loose);

            tick(group, new Vector3f(0f, 0f, 2f));
            tick(group, new Vector3f(0f, 0f, 20f));

            assertEquals(2f, out.velocity.z, 1e-5f, "loose first = " + looseFirst);
        }
    }

    /**
     * <b>The whole thing, through the real solver, with a mode that has never heard of it.</b>
     *
     * <p>The tick a move ends on is a tick where the group contributes nothing — the move was
     * dropped before generating — so this is the case an implementation that applied the residual
     * "along with the layered contribution" would silently never reach. Walking is decelerating from
     * the dash speed at its own braking rate, so the two possible answers are far apart: 10 if the
     * residual never arrived, 0 if it did.
     */
    @Test
    void aResidualReachesTheStateThroughTheSolver() {
        ModeTable modes =
                new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
        MoveExecutor floor = (delta, result) -> {
            result.reset();
            result.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
            result.onGround = true;
            result.verticalCollision = delta.y < 0f;
        };
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        MoveState dashing = new MoveState();
        dashing.modeId = MovementModes.WALKING;
        dashing.block(CharacterMoveBlock.TYPE).grounded = true;
        LinearVelocityMove dash = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
        dash.finish.stop();
        dashing.layered.add(dash);

        MoveInput idle = new MoveInput();
        MoveSolver.step(dashing, idle, env, settings, modes, floor, scratch);
        assertEquals(12f, dashing.velocity.z, 1e-4f, "the dash is running");

        MoveSolver.step(dashing, idle, env, settings, modes, floor, scratch);
        assertEquals(
                0f,
                dashing.velocity.z,
                1e-4f,
                "the dash ended and asked the body to stop, and walking never knew it was there");
    }

    /** The control for the one above: the same dash without the parting word decelerates instead. */
    @Test
    void withoutOneTheModeSimplyDeceleratesFromWhereverTheMoveLeftIt() {
        ModeTable modes =
                new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
        MoveExecutor floor = (delta, result) -> {
            result.reset();
            result.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
            result.onGround = true;
            result.verticalCollision = delta.y < 0f;
        };
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        MoveState dashing = new MoveState();
        dashing.modeId = MovementModes.WALKING;
        dashing.block(CharacterMoveBlock.TYPE).grounded = true;
        dashing.layered.add(oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f));

        MoveInput idle = new MoveInput();
        MoveSolver.step(dashing, idle, env, settings, modes, floor, scratch);
        MoveSolver.step(dashing, idle, env, settings, modes, floor, scratch);

        assertEquals(
                12f - settings.characterMovement().deceleration * TICK,
                dashing.velocity.z,
                1e-4f,
                "one tick of braking, not a stop and not a hard cut");
    }

    /** Settings travel, or the two ends disagree about how a dash ends. */
    @Test
    void finishSettingsRoundTripThroughTheWire() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove withSettings = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
        withSettings.finish.settleAt(1f, 2f, 3f);
        LinearVelocityMove plain = oneTick(MoveMixMode.ADDITIVE_VELOCITY, 4f);
        group.add(withSettings);
        group.add(plain);

        ESStateBytes bytes = new ESStateBytes(64);
        group.write(bytes);
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(ESStateBytes.reading(bytes.toByteArray()));

        FinishVelocity back = decoded.moves().getFirst().finish;
        assertEquals(FinishVelocity.Mode.SET, back.mode);
        assertEquals(3f, back.velocity.z, 1e-6f);
        assertTrue(
                decoded.moves().get(1).finish.isDefault(),
                "and a move with none stays with none — the presence bit is not a default");
    }

    /** And survive a rollback, like everything else on a move. */
    @Test
    void finishSettingsAreCarriedByACopy() {
        MoveState original = new MoveState();
        LinearVelocityMove dash = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
        dash.finish.clampTo(6f);
        original.layered.add(dash);

        MoveState snapshot = new MoveState();
        snapshot.copyFrom(original);

        FinishVelocity copied = snapshot.layered.moves().getFirst().finish;
        assertEquals(FinishVelocity.Mode.CLAMP, copied.mode);
        assertEquals(6f, copied.clamp, 1e-6f);
    }

    /**
     * ⚠️ A move cancelled between two ticks has not left yet — it leaves through the next flush,
     * with its finish velocity — and a snapshot taken in between is the one a replay starts from.
     * Dropped from the copy, the replay never applied the velocity the original tick did. Unreal's
     * group copies its pending cancellations the same way.
     */
    @Test
    void aSnapshotTakenMidCancelStillHandsOnTheFinishVelocity() {
        LayeredMoveGroup live = new LayeredMoveGroup();
        LinearVelocityMove dash = LinearVelocityMove.push(new Vector3f(0f, 0f, 12f), 1f, MoveMixMode.OVERRIDE_VELOCITY);
        dash.finish.settleAt(0f, 0f, 3f);
        live.add(dash);
        tick(live, new Vector3f(0f, 0f, 12f));
        live.cancel(dash);

        LayeredMoveGroup snapshot = new LayeredMoveGroup();
        snapshot.copyFrom(live);
        tick(snapshot, new Vector3f(0f, 0f, 10f));

        assertEquals(3f, out.velocity.z, 1e-6f, "the cancelled dash left its velocity from the copy too");
        assertTrue(snapshot.isEmpty(), "and left");
    }

    /** Ending every move at once ends each one properly — its finish velocity included. */
    @Test
    void cancellingEverythingStillHandsOnTheFinishVelocity() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        LinearVelocityMove dash = LinearVelocityMove.push(new Vector3f(0f, 0f, 12f), 1f, MoveMixMode.OVERRIDE_VELOCITY);
        dash.finish.settleAt(0f, 0f, 3f);
        group.add(dash);
        tick(group, new Vector3f(0f, 0f, 12f));

        assertTrue(group.cancelAll());
        tick(group, new Vector3f(0f, 0f, 10f));

        assertEquals(3f, out.velocity.z, 1e-6f, "the dash left its velocity on the way out");
        assertTrue(group.isEmpty());
    }

    /**
     * A snapshot does not carry a pending residual.
     *
     * <p>It cannot legitimately have one — the residual is produced and consumed inside a single
     * solver step — so this is a guard on the claim rather than on a behaviour: if the field ever
     * outlives a step, a rollback would replay a tick with a dead move's parting velocity applied to
     * it, which is precisely the class of bug that layered moves exist to remove.
     */
    @Test
    void aRestoredStateHasNoPendingResidual() {
        LayeredMoveGroup live = new LayeredMoveGroup();
        LinearVelocityMove dash = oneTick(MoveMixMode.OVERRIDE_VELOCITY, 12f);
        dash.finish.settleAt(0f, 0f, 99f);
        live.add(dash);
        input.dt = TICK;
        out.reset();
        live.generate(state, input, env, settings, MIXER, out);
        out.reset();
        live.generate(state, input, env, settings, MIXER, out); // the move finishes; a residual is pending

        live.copyFrom(new LayeredMoveGroup());

        out.reset();
        out.velocity.set(0f, 0f, 7f);
        live.applyFinishVelocity(out, TICK);
        assertEquals(7f, out.velocity.z, 1e-6f, "the restore dropped it");
    }
}
