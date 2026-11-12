package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * <b>Runs the movement forward without moving anything</b> — Unreal's
 * {@code UMoverComponent::GetPredictedTrajectory}.
 *
 * <h2>⭐ There is almost nothing here, and that is the point</h2>
 *
 * <p>{@link MoveSolver#step} is already a pure function of a state, an input, an environment and
 * some settings, whose only way out is a {@link MoveExecutor}. So predicting is not a second
 * simulation to write and keep in step with the first — it is <b>the real one</b>, handed a copy of
 * the state and an executor that does not touch the world. Every mode, every layered move, every
 * transition rule and every modifier is honoured, because they are the same objects.
 *
 * <p>That is the dividend of the purity contract, and it is worth naming: a project whose movement
 * read the clock or the world from inside the step would have to write a parallel predictor here
 * and would then own two answers that drift apart.
 *
 * <h2>⚠️⚠️ What a prediction does not know</h2>
 *
 * <ul>
 *   <li><b>Collision.</b> The executor reports that every step was taken in full, so a predicted
 *       path walks through walls. Unreal's has the same option for the same reason — a swept
 *       prediction costs a collision query per sample per body per frame. What it is for is "where
 *       is this body heading", which is a question about intent.</li>
 *   <li><b>The world changing.</b> {@link MoveEnv} is sampled once, for now, and reused for every
 *       step — so a prediction walks out of water still swimming, and does not notice the ground
 *       ahead. Unreal freezes its environment the same way.</li>
 *   <li><b>New input.</b> The same {@link MoveInput} is replayed for every step, which is exactly
 *       the question worth asking: <i>if nothing changes</i>, where does this end up?</li>
 *   <li><b>Modifiers ending.</b> The terms are derived once, from the modifiers running now, and a
 *       slow with a tenth of a second left is predicted as lasting the whole way. ⚠️ Advancing them
 *       would mean flushing the group, and a flush fires {@code onStart}/{@code onEnd} — so a
 *       prediction drawn every frame would play the sound of a buff starting, sixty times a second,
 *       for a buff that has not started. Not worth the accuracy.</li>
 * </ul>
 *
 * <p>⚠️ So a prediction is a projection of the present, not a promise. Treat a sample the way you
 * would treat a dead-reckoned position.
 */
public final class MovePredictor {

    private MovePredictor() {}

    /**
     * Fills {@code out} with where {@code state} is heading.
     *
     * <p>⚠️ {@code state} is <b>not</b> touched: the work happens on {@code scratch.state}, which is
     * why the caller supplies one rather than this allocating a {@link MoveState} — and a
     * {@code MoveState} is not a small object.
     *
     * @param settings the <b>authored</b> settings. The modifiers running now are derived on top of
     *                 them here, so a prediction runs under the same terms the tick would
     * @param dt      seconds per predicted step. The tick length is the natural choice; a coarser
     *                one reaches further for the same cost and will disagree with the real run,
     *                because acceleration and mode changes are decided per step
     * @param samples how many steps to ask for; {@code out} stops taking them when it is full, and
     *                what it keeps is the first ones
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
        // ⚠️ Derived, exactly as a real tick does it — a body under a slow is heading somewhere
        // slower, and predicting it at the author's speed would be a trajectory for a body that is
        // not this one. Derived once; see the class note about why it is not re-derived per step.
        scratch.state.modifiers.deriveSettings(settings, scratch.derived, scratch.state);
        // ⚠️ The modifiers' hooks run in a prediction too, on the copy — and are told it is not a
        // lived tick, or one that plays a sound would play it once per predicted step
        scratch.solver.modifierContext = scratch.predicting;
        // ⚠️ An environment of its own, so the prediction's modes write their floor results and the
        // like into a blackboard of their own — the live mover's must not learn about a floor it has
        // only been predicted to stand on. Empty, as a mode just entered finds it: Unreal's walking
        // tests the floor itself on entry for the same reason.
        scratch.env.copyFrom(env);
        scratch.env.blackboard.invalidateAll();
        // ⚠️ The platform's travel and turn are one TICK's, and a step here lasts `dt`: every step
        // was carried a whole tick's worth, so a trajectory stepped at twice the tick left the rider
        // half as far along the deck as it would be
        float perTick = input.dt > 1e-6f ? dt / input.dt : 1f;
        scratch.env.baseCarry.mul(perTick);
        scratch.env.baseCarryYaw *= perTick;

        // ⚠️ The ROLLBACK board, by contrast, is the live one — shared by copyFrom — and is told a
        // prediction is running, so the predicted steps read the live values and write into its
        // prediction slots, which endPrediction throws away. Unreal's prediction wrapper over the
        // same board (MoverComponent.cpp:2349, 2415, 2475).
        RollbackBlackboard board = scratch.env.rollbackBlackboard;
        try {
            // ⚠️ NOT capped against the trajectory's capacity here. It was, and that made the
            // capacity check inside `add` unreachable — a guard no test could kill, and two copies of
            // one rule that could disagree. The loop stops when the trajectory says it is full,
            // which is the only place that knows.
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
     * An executor that answers "you moved exactly what you asked" and remembers the total.
     *
     * <p>⚠️ It reports <b>no ground contact</b>, and that is not laziness: it has no world to ask.
     * A walking mode that finds no floor asks to fall, so a predicted walk drifts into falling after
     * a step or two — which is the honest answer for a prediction that cannot see the ground, and is
     * why {@link MoveTrajectory#modeAt} is worth reading rather than assuming.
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

    /**
     * The buffers one predicting caller keeps. Held rather than allocated because anything that
     * draws a trajectory asks for one every frame.
     */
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
        public void simulateWith(
                MovementMixer mixer, @org.jetbrains.annotations.Nullable ProcessGeneratedMovement process) {
            solver.mixer = mixer;
            solver.processGeneratedMovement = process;
        }

        /** The copy being stepped, and never a lived tick. */
        final com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier.Context predicting =
                new com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier.Context() {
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
