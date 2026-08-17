package com.lowdragmc.entitystudio.core.movement;

/**
 * One tick of movement: decide, execute, and switch modes if the mode says so.
 *
 * <p><b>{@link #step} is a pure function of its arguments.</b> No clock, no world, no RNG, no static
 * mutable state — the only way out is the {@link MoveExecutor}, and the only way in is
 * {@link MoveEnv}. That is not an aesthetic preference: client prediction is "restore an old state
 * and replay the inputs since", and every one of those exclusions is a way a replay could produce a
 * different answer than the original run. Getting this right now is what keeps prediction an
 * addition later rather than a rewrite.
 *
 * <p>The mode loop mirrors Unreal's {@code StartNewPhysics}: a mode that decides mid-tick it is the
 * wrong mode hands the remaining time to its successor, so walking off a ledge falls for the rest of
 * the tick instead of hanging in the air until the next one.
 */
public final class MoveSolver {

    /**
     * Cap on mode changes within one tick.
     *
     * <p>Two modes can each conclude the other should be running — walking finds no floor and asks
     * for falling, falling finds a floor and asks for walking, on a surface that is marginal for
     * both. Without a cap that is an infinite loop inside a tick, which presents as the server
     * hanging rather than as anything about movement. Unreal caps the same loop for the same reason.
     */
    public static final int MAX_MODE_CHANGES = 8;

    private MoveSolver() {
    }

    /**
     * Advances {@code state} by one input.
     *
     * @param scratch reusable buffers, so a thousand movers do not allocate a thousand times
     */
    public static void step(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                            ModeTable modes, MoveExecutor executor, Scratch scratch) {
        float remaining = input.dt;
        int changes = 0;
        // whether this tick is a fresh press is decided once, before any mode runs: a mode change
        // mid-tick must not make the same press look fresh twice
        boolean jumpPressed = input.has(MoveFlags.JUMP) && !state.jumpWasHeld;

        while (remaining > 1e-6f && changes <= MAX_MODE_CHANGES) {
            int jumpsBefore = state.jumpCount;
            MovementMode mode = modes.get(state.modeId);
            if (mode == null) {
                // an id nothing registered: stay put rather than throw. A prefab referring to a mode
                // this installation does not have should be inert, not fatal to the entity's tick.
                state.jumpWasHeld = input.has(MoveFlags.JUMP);
                return;
            }

            scratch.input.copyFrom(input);
            scratch.input.dt = remaining;
            scratch.proposed.reset();

            // the edge, re-stated per slice: consumed by whichever mode acts on it
            scratch.input.set(MoveFlags.JUMP, jumpPressed);
            mode.generateMove(state, scratch.input, env, settings, scratch.proposed);
            mode.simulate(state, scratch.input, env, settings, scratch.proposed, executor,
                    scratch.sweep);
            if (state.jumpCount > jumpsBefore) {
                jumpPressed = false;   // one press, one jump
            }

            String next = scratch.proposed.requestedMode;
            if (next == null || next.equals(state.modeId)) {
                state.jumpWasHeld = input.has(MoveFlags.JUMP);
                return;   // the mode consumed the whole slice
            }
            if (!modes.has(next)) {
                state.jumpWasHeld = input.has(MoveFlags.JUMP);
                return;   // asked for something this mover does not have; stay as we are
            }
            float consumed = remaining - scratch.proposed.remainingDt;
            remaining = Math.max(0f, scratch.proposed.remainingDt);
            changes++;
            switchMode(state, modes, next);
            if (consumed <= 0f && remaining >= input.dt) {
                // a mode that switched without consuming any time — allowed once, but if the next
                // one does the same we would spin. The change counter is what stops it.
                remaining = Math.max(0f, remaining - 1e-6f);
            }
        }
        state.jumpWasHeld = input.has(MoveFlags.JUMP);
    }

    private static void switchMode(MoveState state, ModeTable modes, String next) {
        MovementMode from = modes.get(state.modeId);
        MovementMode to = modes.get(next);
        if (from != null) {
            from.onExit(state, next);
        }
        String previous = state.modeId;
        state.modeId = next;
        if (to != null) {
            to.onEnter(state, previous);
        }
    }

    /** Per-mover reusable buffers. One of these lives beside the state, not on the stack. */
    public static final class Scratch {
        public final MoveInput input = new MoveInput();
        public final ProposedMove proposed = new ProposedMove();
        public final MoveExecutor.SweepResult sweep = new MoveExecutor.SweepResult();
    }
}
