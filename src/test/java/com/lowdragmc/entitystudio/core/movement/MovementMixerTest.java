package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>The mixer is the mover's, and so is the last say over a proposal</b> — Unreal's replaceable
 * {@code UMovementMixer} and its {@code ProcessGeneratedMovement}.
 *
 * <p>The mixing rules themselves are pinned in {@code LayeredMoveMixingTest} and
 * {@code MergeRulesTest}; this is about the seams: that a mixer handed to the solver is the one it
 * mixes with, that a move may change how it is mixed for a tick, that the vertical rule follows
 * whichever way up is, and when the processing hook runs.
 */
class MovementMixerTest {

    private static final float DT = 0.05f;

    private static MoveInput walkingForward() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        input.intent.set(0f, 0f, 1f);
        return input;
    }

    /** A push sideways, added to whatever the mode proposes. */
    private static LinearVelocityMove sideways() {
        return LinearVelocityMove.push(new Vector3f(6f, 0f, 0f), 10f, MoveMixMode.ADDITIVE_VELOCITY);
    }

    // ---- the mixer is replaceable ----

    /**
     * ⭐ The solver mixes with the mixer it is handed. This one refuses every additive layer, so a
     * body walking forward with a sideways push goes straight on — with the default it drifts.
     */
    @Test
    void theSolverMixesWithTheMixerItIsHanded() {
        MovementMixer ignoresPushes = new MovementMixer() {
            @Override
            public void mixLayeredMove(LayeredMove activeMove, ProposedMove moveStep, ProposedMove cumulative) {
                if (moveStep.mixMode != MoveMixMode.ADDITIVE_VELOCITY) {
                    super.mixLayeredMove(activeMove, moveStep, cumulative);
                }
            }
        };

        MoveState plain = Worlds.in(MovementModes.WALKING);
        plain.layered.add(sideways());
        MoveState custom = Worlds.in(MovementModes.WALKING);
        custom.layered.add(sideways());

        Vector3f drifted = run(plain, new MovementMixer(), null, 5);
        Vector3f straight = run(custom, ignoresPushes, null, 5);

        assertTrue(drifted.x > 0.5f, "the default mixer adds the push: " + drifted);
        assertEquals(0f, straight.x, 1e-6f, "this one did not: " + straight);
        assertTrue(straight.z > 0.3f, "and the walk itself went on");
    }

    /**
     * A move may change how it is mixed for one tick — Unreal hands {@code GenerateMove} a proposal
     * whose {@code MixMode} starts as the move's own. This one declares itself additive and
     * overrides: the mode's walk is replaced, not added to.
     */
    @Test
    void aMoveMayChangeItsMixModeForATick() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.layered.add(new SaysAdditiveMixesOverride());
        Vector3f went = run(state, new MovementMixer(), null, 3);

        assertEquals(0f, went.z, 1e-6f, "the walk was overridden, not added to: " + went);
        assertEquals(6f * DT * 3, went.x, 1e-4f);
    }

    /**
     * The vertical an {@code OVERRIDE_EXCEPT_VERTICAL} leaves alone is along <b>up</b>, not along Y
     * — Unreal projects onto its {@code UpDirection}. With up along X, it is X that is kept.
     */
    @Test
    void theVerticalKeptIsAlongWhicheverWayIsUp() {
        ProposedMove mode = new ProposedMove();
        mode.velocity.set(-4f, 2f, 1f);
        ProposedMove layers = new ProposedMove();
        layers.velocity.set(9f, 7f, 3f);
        layers.mixMode = MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY;

        new MovementMixer().mixProposedMoves(layers, new Vector3f(1f, 0f, 0f), DT, SharedSettings.defaults(), mode);

        assertEquals(-4f, mode.velocity.x, 1e-6f, "the mode's own 'vertical', along up");
        assertEquals(7f, mode.velocity.y, 1e-6f, "the rest is the layer's");
        assertEquals(3f, mode.velocity.z, 1e-6f);
    }

    /**
     * ⚠️ The mixer lives as long as the mover and keeps the round's highest priority, so it has to
     * be reset every round — Unreal calls {@code ResetMixerState} before each. Otherwise a
     * high-priority override that has ended still outranks the low-priority one that follows it, and
     * the later one is silently not applied.
     */
    @Test
    void theMixerForgetsLastRoundsWinner() {
        LinearVelocityMove loud = LinearVelocityMove.push(new Vector3f(0f, 0f, 9f), DT, MoveMixMode.OVERRIDE_VELOCITY);
        loud.priority = 5;
        LinearVelocityMove quiet =
                LinearVelocityMove.push(new Vector3f(3f, 0f, 0f), 10f, MoveMixMode.OVERRIDE_VELOCITY);
        quiet.priority = 1;

        MoveState state = Worlds.in(MovementModes.FALLING);
        MoveSolver.Scratch scratch = new MoveSolver.Scratch(); // one mixer for every tick
        state.layered.add(loud);
        step(state, scratch); // the loud one wins its only tick
        state.layered.add(quiet);
        step(state, scratch); // the loud one has ended; the quiet one is all there is

        assertEquals(3f, state.velocity.x, 1e-4f, "the quiet override applied: " + state.velocity);
    }

    private static void step(MoveState state, MoveSolver.Scratch scratch) {
        MoveSolver.step(
                state,
                walkingForward(),
                new MoveEnv(),
                SharedSettings.defaults(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                scratch);
    }

    // ---- ProcessGeneratedMovement ----

    /** ⭐ The last say: whatever it does to the proposal is what is executed. */
    @Test
    void processingHasTheLastSayOverWhatIsExecuted() {
        ProcessGeneratedMovement noSideways = (state, slice, proposed) -> {
            proposed.velocity.x = 0f;
            proposed.delta.x = 0f;
        };
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.layered.add(sideways());

        Vector3f went = run(state, new MovementMixer(), noSideways, 5);

        assertEquals(0f, went.x, 1e-6f, "the push was taken back out: " + went);
        assertEquals(0f, state.velocity.x, 1e-6f, "from the velocity as well as the step");
        assertTrue(went.z > 0.3f);
    }

    /**
     * It sees the proposal <b>after</b> a finished move's finish velocity — Unreal applies the
     * residual first and processes the result — so it can have the last say over that too.
     */
    @Test
    void processingSeesTheFinishVelocity() {
        LinearVelocityMove dash = LinearVelocityMove.push(new Vector3f(0f, 0f, 20f), DT, MoveMixMode.OVERRIDE_VELOCITY);
        dash.finish.settleAt(0f, 0f, 3f);
        List<Float> seen = new ArrayList<>();
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.layered.add(dash);

        run(state, new MovementMixer(), (s, slice, proposed) -> seen.add(proposed.velocity.z), 2);

        assertEquals(20f, seen.get(0), 1e-4f, "the dash");
        assertEquals(3f, seen.get(1), 1e-4f, "then what it left behind, already applied");
    }

    /** Once per slice: a mode that hands half the tick on is processed twice. */
    @Test
    void processingRunsForEverySlice() {
        List<Float> slices = new ArrayList<>();
        MovementMode handsOn = new MovementMode() {
            @Override
            public String id() {
                return "a";
            }

            @Override
            public void generateMove(
                    MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

            @Override
            public void simulate(
                    MoveState state,
                    MoveInput input,
                    MoveEnv env,
                    SharedSettings settings,
                    ProposedMove proposed,
                    MoveExecutor executor,
                    MoveExecutor.SweepResult scratch) {
                proposed.requestMode(MovementModes.FALLING, input.dt / 2f);
            }
        };
        ModeTable table = Worlds.characterTable().put(handsOn);
        MoveState state = Worlds.in("a");
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        scratch.processGeneratedMovement = (s, slice, proposed) -> slices.add(slice.dt);
        MoveSolver.step(
                state, walkingForward(), new MoveEnv(), SharedSettings.defaults(), table, Worlds.NOWHERE, scratch);

        assertEquals(List.of(DT, DT / 2f), slices);
    }

    /** Declared additive; asks to be mixed as an override every tick it generates. */
    private static final class SaysAdditiveMixesOverride extends LayeredMove {
        static final com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType<SaysAdditiveMixesOverride> TYPE =
                com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves.register(
                        "es:test/says_additive_mixes_override", SaysAdditiveMixesOverride::new);

        SaysAdditiveMixesOverride() {
            this.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
            this.duration = 10f;
        }

        @Override
        public com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType<?> type() {
            return TYPE;
        }

        @Override
        public boolean generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(6f, 0f, 0f);
            out.mixMode = MoveMixMode.OVERRIDE_VELOCITY;
            return true;
        }

        @Override
        public void write(com.lowdragmc.entitystudio.core.state.ESStateOut out) {
            writeBase(out);
        }

        @Override
        public void read(com.lowdragmc.entitystudio.core.state.ESStateIn in) {
            readBase(in);
        }

        @Override
        public LayeredMove copy() {
            return copyBase(new SaysAdditiveMixesOverride());
        }
    }

    /** One layer's step: {@code mix}, asking for {@code mode} or nothing. */
    private static ProposedMove step(MoveMixMode mix, String mode) {
        ProposedMove step = new ProposedMove();
        step.mixMode = mix;
        step.velocity.set(0f, 0f, 1f);
        if (mode != null) {
            step.requestMode(mode, 0f);
        }
        return step;
    }

    /**
     * ⚠️ The two whole-proposal overrides take a move's preferred mode as Unreal's copy of its step
     * does — the move's, or none ({@code MovementMixer.cpp:66, 79}). Kept when the override had none,
     * an additive jump's air mode outlived the dash that overrode everything it proposed. Override
     * Velocity keeps an earlier one unless it has its own, and does not take its own over an
     * Override All's (:44-47).
     */
    @Test
    void aWholeOverrideTakesTheMovesModeRequestOrNone() {
        LayeredMove any = sideways();
        for (MoveMixMode whole :
                new MoveMixMode[] {MoveMixMode.OVERRIDE_ALL, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY}) {
            MovementMixer mixer = new MovementMixer();
            ProposedMove cumulative = new ProposedMove();
            mixer.mixLayeredMove(any, step(MoveMixMode.ADDITIVE_VELOCITY, "air"), cumulative);
            mixer.mixLayeredMove(any, step(whole, null), cumulative);
            assertEquals(null, cumulative.requestedMode, whole + " takes the move's none");
        }

        MovementMixer mixer = new MovementMixer();
        ProposedMove cumulative = new ProposedMove();
        mixer.mixLayeredMove(any, step(MoveMixMode.ADDITIVE_VELOCITY, "air"), cumulative);
        mixer.mixLayeredMove(any, step(MoveMixMode.OVERRIDE_VELOCITY, null), cumulative);
        assertEquals("air", cumulative.requestedMode, "an Override Velocity with none keeps the earlier one");

        // outranking it, so the step is mixed at all and only the mode is held back
        LayeredMove higher = sideways();
        higher.priority = 1;
        mixer = new MovementMixer();
        cumulative = new ProposedMove();
        mixer.mixLayeredMove(any, step(MoveMixMode.OVERRIDE_ALL, "dash"), cumulative);
        mixer.mixLayeredMove(higher, step(MoveMixMode.OVERRIDE_VELOCITY, "air"), cumulative);
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, cumulative.mixMode, "the override went in");
        assertEquals("dash", cumulative.requestedMode, "and did not take its own over an Override All's");
    }

    private static Vector3f run(MoveState state, MovementMixer mixer, ProcessGeneratedMovement process, int ticks) {
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        scratch.mixer = mixer;
        scratch.processGeneratedMovement = process;
        Vector3f travelled = new Vector3f();
        MoveExecutor recording = (delta, out) -> {
            Worlds.FLOOR.sweep(delta, out);
            travelled.add(out.moved);
        };
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(
                    state,
                    walkingForward(),
                    new MoveEnv(),
                    SharedSettings.defaults(),
                    Worlds.characterTable(),
                    recording,
                    scratch);
        }
        return travelled;
    }
}
