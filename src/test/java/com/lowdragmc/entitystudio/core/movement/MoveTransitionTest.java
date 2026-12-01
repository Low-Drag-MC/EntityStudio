package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import org.junit.jupiter.api.Test;

/**
 * A rule on the table holds whatever mode is running, including modes it has never heard of.
 *
 * <p>The reason {@link MoveTransition} exists apart from a mode calling {@link ProposedMove#requestMode}, and a
 * property no single-mode test can show: the same rule has to fire from walking, from falling, and from a mode
 * written after the rule was.
 */
class MoveTransitionTest {

    /** A world with no floor and no ceiling, so nothing but the modes decides anything. */
    private static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
    };

    /**
     * A world that is floor everywhere.
     *
     * <p>Needed wherever the mover is supposed to stay walking: walking asks for falling the moment a sweep reports no
     * ground under it, so a test of walking against {@link #NOWHERE} asserts the wrong thing.
     */
    private static final MoveExecutor FLOOR = (delta, out) -> {
        out.reset();
        out.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
        out.onGround = true;
        out.verticalCollision = delta.y < 0f;
    };

    private static ModeTable swimmer() {
        return new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .put(new SwimmingMode())
                .transition(new EnterFluidTransition())
                .starting(MovementModes.WALKING);
    }

    private static MoveEnv deepWater() {
        MoveEnv env = new MoveEnv();
        env.fluidHeight = 1.5f;
        return env;
    }

    private static String stepFrom(String startMode, ModeTable modes, MoveEnv env) {
        return stepFrom(startMode, modes, env, NOWHERE);
    }

    private static String stepFrom(String startMode, ModeTable modes, MoveEnv env, MoveExecutor world) {
        MoveState state = new MoveState();
        state.modeId = startMode;
        state.block(CharacterMoveBlock.TYPE).grounded = world == FLOOR;
        MoveSolver.step(state, new MoveInput(), env, SharedSettings.defaults(), modes, world, new MoveSolver.Scratch());
        return state.modeId;
    }

    /**
     * The point of the whole mechanism. One rule, three source modes, and none of the three mentions water.
     *
     * <p>{@code CUSTOM} is the one that matters: written here, long after the rule was — what "a mode added later gets
     * the behaviour for free" means. Written into each mode instead, this mode would walk along the bottom of the
     * ocean and nothing would say so.
     */
    @Test
    void oneRuleFiresFromEveryMode() {
        ModeTable modes = swimmer().put(CUSTOM);
        MoveEnv water = deepWater();

        assertEquals(MovementModes.SWIMMING, stepFrom(MovementModes.WALKING, modes, water));
        assertEquals(MovementModes.SWIMMING, stepFrom(MovementModes.FALLING, modes, water));
        assertEquals(
                MovementModes.SWIMMING,
                stepFrom(CUSTOM.id(), modes, water),
                "a mode written after the rule must still obey it");
    }

    /** Dry land leaves the decision alone — a rule that always fires is not a rule. */
    @Test
    void theRuleIsSilentOnDryLand() {
        ModeTable modes = swimmer();
        assertEquals(MovementModes.WALKING, stepFrom(MovementModes.WALKING, modes, new MoveEnv(), FLOOR));
        assertEquals(MovementModes.FALLING, stepFrom(MovementModes.FALLING, modes, new MoveEnv()));
    }

    /**
     * A rule naming a mode this mover does not have is ignored, not fatal.
     *
     * <p>One rule is meant to be shared by movers with different tables — a lift and a character can
     * both carry "deep water means swim" while only one of them knows how. The alternative is either
     * a crash inside the tick or a mover pointing at a mode that does not exist, which the solver
     * treats as "stay put": permanently still, silently.
     */
    @Test
    void aRulePointingAtAMissingModeDoesNothing() {
        ModeTable landlocked = new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .transition(new EnterFluidTransition())
                .starting(MovementModes.WALKING);

        assertEquals(MovementModes.WALKING, stepFrom(MovementModes.WALKING, landlocked, deepWater(), FLOOR));
    }

    /**
     * The rule is evaluated before the mode moves anything.
     *
     * <p>Otherwise entering water costs a tick of walking physics first — the mover accelerates to a land speed it
     * cannot have, and the frame that gets drawn is of a creature sprinting under water. Shown by the velocity after
     * one tick: walking would have accelerated hard toward {@code maxSpeed}, swimming accelerates gently toward its own
     * much lower {@code swimSpeed}.
     */
    @Test
    void theRuleWinsBeforeTheModeSpendsTheTick() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);

        MoveSolver.step(
                state, input, deepWater(), SharedSettings.defaults(), swimmer(), NOWHERE, new MoveSolver.Scratch());

        assertEquals(MovementModes.SWIMMING, state.modeId);
        assertTrue(
                state.velocity.z < 1.0f,
                "walking's acceleration should never have been applied, got " + state.velocity.z);
    }

    /** Leaving the fluid is swimming's own business, and it still happens. */
    @Test
    void swimmingHandsBackToFallingWhenTheFluidEnds() {
        assertEquals(MovementModes.FALLING, stepFrom(MovementModes.SWIMMING, swimmer(), new MoveEnv()));
    }

    /**
     * Bobbing out of the water, the feet within the stop depth (half a block by default) of the surface under them,
     * it is still swimming; further up, or standing on something there, it is not.
     */
    @Test
    void aSwimmerBobbingJustOutOfTheWaterStaysOne() {
        MoveEnv bob = new MoveEnv();
        bob.fluidBelow = 0.2f;
        assertEquals(MovementModes.SWIMMING, stepFrom(MovementModes.SWIMMING, swimmer(), bob));

        MoveEnv clear = new MoveEnv();
        clear.fluidBelow = 0.7f;
        assertEquals(MovementModes.FALLING, stepFrom(MovementModes.SWIMMING, swimmer(), clear));

        assertNotEquals(MovementModes.SWIMMING, stepFrom(MovementModes.SWIMMING, swimmer(), bob, FLOOR));
    }

    /**
     * Entering water ends the time in the air.
     *
     * <p>Through {@code onEnter} on the mode, which the solver runs on a transition-driven switch
     * exactly as it does on a mode-driven one. A switch that skipped the callbacks would leave a
     * swimmer counting a fall it is no longer in.
     */
    @Test
    void aTransitionDrivenSwitchStillRunsTheModesCallbacks() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        state.block(CharacterMoveBlock.TYPE).airTicks = 30;

        MoveSolver.step(
                state,
                new MoveInput(),
                deepWater(),
                SharedSettings.defaults(),
                swimmer(),
                NOWHERE,
                new MoveSolver.Scratch());

        assertEquals(MovementModes.SWIMMING, state.modeId);
        assertEquals(0, state.block(CharacterMoveBlock.TYPE).airTicks);
    }

    /** Water is thicker than air: the same intent must not produce the same speed. */
    @Test
    void swimmingIsSlowerThanWalking() {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);

        MoveState swimmer = new MoveState();
        swimmer.modeId = MovementModes.SWIMMING;
        MoveState walker = new MoveState();
        walker.modeId = MovementModes.WALKING;
        walker.block(CharacterMoveBlock.TYPE).grounded = true;

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(
                    swimmer,
                    input,
                    deepWater(),
                    SharedSettings.defaults(),
                    swimmer(),
                    NOWHERE,
                    new MoveSolver.Scratch());
            MoveSolver.step(
                    walker,
                    input,
                    new MoveEnv(),
                    SharedSettings.defaults(),
                    swimmer(),
                    FLOOR,
                    new MoveSolver.Scratch());
        }

        assertEquals(MovementModes.SWIMMING, swimmer.modeId, "should still be in the water");
        assertEquals(MovementModes.WALKING, walker.modeId, "and the other should still be on land");
        assertNotEquals(0f, swimmer.horizontalSpeed(), "and should be going somewhere");
        assertTrue(
                swimmer.horizontalSpeed() < walker.horizontalSpeed(),
                "swimming " + swimmer.horizontalSpeed() + " vs walking " + walker.horizontalSpeed());
    }

    /** A mover with no intent sinks rather than hanging, and does so slowly. */
    @Test
    void anIdleSwimmerSinksSlowly() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.SWIMMING;

        for (int i = 0; i < 60; i++) {
            MoveSolver.step(
                    state,
                    new MoveInput(),
                    deepWater(),
                    SharedSettings.defaults(),
                    swimmer(),
                    NOWHERE,
                    new MoveSolver.Scratch());
        }

        assertTrue(state.velocity.y < 0f, "should be sinking, got " + state.velocity.y);
        assertTrue(state.velocity.y > -2f, "and nowhere near terminal velocity, got " + state.velocity.y);
    }

    /** Holding jump in water rises — the same flag that jumps on land. */
    @Test
    void askingToRiseRises() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.SWIMMING;
        MoveInput up = new MoveInput().set(MoveFlags.JUMP, true);

        for (int i = 0; i < 20; i++) {
            MoveSolver.step(
                    state, up, deepWater(), SharedSettings.defaults(), swimmer(), NOWHERE, new MoveSolver.Scratch());
        }

        assertTrue(state.velocity.y > 0f, "should be rising, got " + state.velocity.y);
    }

    /** A mode written for this test, after the rule it has to obey. */
    private static final MovementMode CUSTOM = new MovementMode() {
        @Override
        public String id() {
            return "test:custom";
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(0f, 0f, 1f);
            out.delta.set(out.velocity).mul(input.dt);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }

        @Override
        public String toString() {
            return id();
        }
    };
}
