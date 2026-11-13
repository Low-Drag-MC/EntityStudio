package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Runs the movement forward without moving anything — Unreal's {@code UMoverComponent::GetPredictedTrajectory}.
 *
 * <p>Almost nothing is here, on purpose. {@link MoveSolver#step} is a pure function of state, input, environment and
 * settings whose only way out is a {@link MoveExecutor}, so predicting is not a second simulation to keep in step
 * with the first: it is the real one, handed a copy of the state and an executor that does not touch the world.
 * Every mode, layered move, transition rule and modifier is honoured because they are the same objects. Movement
 * that read the clock or the world inside the step would need a parallel predictor, and two answers that drift.
 *
 * <p>What a prediction does not know:
 *
 * <ul>
 *   <li>Collision. The executor reports every step taken in full, so a predicted path walks through walls. Unreal's
 *       has the same option for the same reason: a swept prediction costs a collision query per sample per body per
 *       frame. It answers "where is this body heading", a question about intent.</li>
 *   <li>The world changing. {@link MoveEnv} is sampled once and reused for every step, so a prediction walks out of
 *       water still swimming and does not notice the ground ahead. Unreal freezes its environment the same way.</li>
 *   <li>New input. The same {@link MoveInput} is replayed every step: if nothing changes, where does this end
 *       up?</li>
 *   <li>Modifiers ending. The terms are derived once from the modifiers running now, so a slow with a tenth of a
 *       second left is predicted as lasting the whole way. Advancing them would mean flushing the group, which fires
 *       {@code onStart}/{@code onEnd}: a prediction drawn every frame would play a buff's start sound sixty times a
 *       second for a buff that has not started.</li>
 * </ul>
 *
 * <p>So a prediction is a projection of the present, not a promise; treat a sample as a dead-reckoned position.
 */
public final class MovePredictor {

    private MovePredictor() {}

    /**
     * Fills {@code out} with where {@code state} is heading. {@code state} is not touched: the work happens on
     * {@code scratch.state}, which the caller supplies so this does not allocate a {@link MoveState}, which is not a
     * small object.
     *
     * @param settings the authored settings; the modifiers running now are derived on top of them here, so a
     *     prediction runs under the terms the tick would
     * @param dt seconds per predicted step. The tick length is the natural choice; a coarser one reaches further for
     *     the same cost and disagrees with the real run, since acceleration and mode changes are decided per step
     * @param samples how many steps to ask for; {@code out} stops taking them when full and keeps the first ones
     */
    public static void predict(
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ModeTable modes,
            float dt,
            int samples,
            Scratch scratch,
            MoveTrajectory out) {
        out.reset();
        if (dt <= 1e-6f || samples <= 0 || modes == null) {
            return;
        }
        scratch.state.copyFrom(state);
        scratch.input.copyFrom(input);
        scratch.input.dt = dt;
        scratch.taken.zero();
        scratch.executor.reset();
        // Derived as a real tick does it: a body under a slow is heading somewhere slower. Derived once; see the class
        // note for why not per step.
        scratch.state.modifiers.deriveSettings(settings, scratch.derived, scratch.state);
        // the modifiers' hooks run in a prediction too, on the copy, and are told it is not a lived tick, or one that
        // plays a sound would play it once per predicted step
        scratch.solver.modifierContext = scratch.predicting;
        // An environment of its own, so the prediction's modes write floor results and the like into their own
        // blackboard: the live mover's must not learn of a floor it was only predicted to stand on. Empty, as a mode
        // just entered finds it; Unreal's walking tests the floor itself on entry for the same reason.
        scratch.env.copyFrom(env);
        scratch.env.blackboard.invalidateAll();
        // The platform's travel and turn are one tick's and a step here lasts dt; unscaled, a trajectory stepped at
        // twice the tick left the rider half as far along the deck as it would be
        float perTick = input.dt > 1e-6f ? dt / input.dt : 1f;
        scratch.env.baseCarry.mul(perTick);
        scratch.env.baseCarryYaw *= perTick;

        // The rollback board, by contrast, is the live one (shared by copyFrom) and is told a prediction is running:
        // the predicted steps read the live values and write into its prediction slots, which endPrediction throws
        // away. Unreal wraps its prediction over the same board.
        RollbackBlackboard board = scratch.env.rollbackBlackboard;
        try {
            // Not capped against the trajectory's capacity: the loop stops when the trajectory says it is full, the
            // only place that knows; a second cap here would be a copy of that rule that could disagree.
            for (int i = 0; i < samples; i++) {
                board.beginPredictionFrame();
                MoveSolver.step(
                        scratch.state,
                        scratch.input,
                        scratch.env,
                        scratch.derived,
                        modes,
                        scratch.executor,
                        scratch.solver);
                scratch.taken.add(scratch.executor.moved);
                scratch.executor.moved.zero();
                if (!out.add(
                        dt * (i + 1), scratch.taken, scratch.state.velocity, scratch.state.yaw, scratch.state.modeId)) {
                    return;
                }
            }
        } finally {
            board.endPrediction(); // samples > 0 here, so the loop began one
        }
    }

    /**
     * An executor that answers "you moved exactly what you asked" and remembers the total. It reports no ground
     * contact, having no world to ask: a walking mode that finds no floor asks to fall, so a predicted walk drifts into
     * falling after a step or two. That is the honest answer, and why {@link MoveTrajectory#modeAt} is worth reading
     * rather than assuming.
     */
    static final class NoWorld implements MoveExecutor {

        final Vector3f moved = new Vector3f();

        void reset() {
            moved.zero();
        }

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            moved.add(delta);
        }
    }

    /** The buffers one predicting caller keeps: anything that draws a trajectory asks for one every frame. */
    public static final class Scratch {

        final MoveState state = new MoveState();
        final MoveInput input = new MoveInput();
        final SharedSettings derived = new SharedSettings();
        final MoveSolver.Scratch solver = new MoveSolver.Scratch();
        final NoWorld executor = new NoWorld();
        final Vector3f taken = new Vector3f();
        /** The caller's environment, copied — with a blackboard of its own. */
        final MoveEnv env = new MoveEnv();
        /** Mixes and processes the prediction as the mover's own ticks are. */
        public void simulateWith(MovementMixer mixer, @Nullable ProcessGeneratedMovement process) {
            solver.mixer = mixer;
            solver.processGeneratedMovement = process;
        }

        /** The copy being stepped, and never a lived tick. */
        final MovementModifier.Context predicting = new MovementModifier.Context() {
            @Override
            public MoveState state() {
                return state;
            }

            @Override
            public boolean resimulating() {
                return true;
            }
        };
    }
}
