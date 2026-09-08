package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterClimbableTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>Four rules can hold at once, so the order they are declared in has to be an order of
 * priority.</b>
 *
 * <p>One rule survived without this being true. With four — you can be in water, on a ladder, with
 * an elytra open, in creative mode — the failure is not a tie-break that goes the wrong way once; it
 * is a mode that flips every tick, because a rule that is <i>satisfied</i> and names the mode
 * already running used to fall through and let the next rule have a go.
 *
 * <p>The order is vanilla's, and vanilla states it in four unrelated places: {@code travel} branches
 * water → lava → elytra → everything-else-including-ladders, and {@code Player} switches flight in
 * above all of them by turning off {@code isAffectedByFluids}, refusing to set swimming, and
 * clearing the fall-flying flag.
 */
class ModePriorityTest {

    private static MoveEnv world(boolean flying, boolean water, boolean gliding, boolean ladder) {
        MoveEnv env = new MoveEnv();
        env.mayFly = flying;
        env.fluidHeight = water ? 1.5f : 0f;
        env.gliding = gliding;
        env.climbable = ladder;
        return env;
    }

    /**
     * ⚠️ The flying body has to <b>have decided to</b>, as well as be allowed to: the permission and
     * the decision are two different owners now (vanilla's game mode, and this mover's own state).
     * The {@code flying} argument above stands for both, because every case here is about priority
     * between modes rather than about how flight is switched on.
     */
    private static String settleIn(String start, MoveEnv env, int ticks) {
        MoveState state = Worlds.in(start);
        state.block(CharacterMoveBlock.TYPE).flying = env.mayFly;
        Worlds.run(state, new MoveInput().set(MoveFlags.LOOK, true), env, Worlds.characterTable(),
                Worlds.NOWHERE, ticks);
        return state.modeId;
    }

    /**
     * <b>The regression test for the whole mechanism.</b> Twenty ticks, not one.
     *
     * <p>One tick passes even with the bug: the flight rule fires and switches. It is the
     * <i>second</i> tick that breaks — the flight rule names the mode already running, and before
     * {@code MoveSolver.transitionTo} learned that a satisfied rule ends the scan, the water rule
     * below it got asked next and put a creative-mode player into a swimming stroke. The result is a
     * mode that alternates twenty times a second, which no single-tick test can see.
     */
    @Test
    void flightKeepsBeatingWaterOnEveryTickNotJustTheFirst() {
        assertEquals(MovementModes.FLYING,
                settleIn(MovementModes.WALKING, world(true, true, true, true), 20));
    }

    /** Water beats an open wing: vanilla's {@code travel} tests the fluid branches first. */
    @Test
    void waterBeatsAnOpenWing() {
        assertEquals(MovementModes.SWIMMING,
                settleIn(MovementModes.GLIDING, world(false, true, true, false), 20));
    }

    /** And an open wing beats a ladder, because the climbable clamp is in the branch below it. */
    @Test
    void anOpenWingBeatsALadder() {
        assertEquals(MovementModes.GLIDING,
                settleIn(MovementModes.WALKING, world(false, false, true, true), 20));
    }

    /** With nothing else true, a ladder wins — it is last, not ignored. */
    @Test
    void aLadderWinsWhenNothingAboveItHolds() {
        assertEquals(MovementModes.CLIMBING,
                settleIn(MovementModes.FALLING, world(false, false, false, true), 20));
    }

    /**
     * A rule naming a mode this mover does not have is <b>skipped</b>, not obeyed and not silencing.
     *
     * <p>The asymmetry with the case above is deliberate and it is what lets one rule be shared by
     * movers with different tables: a landlocked mover carrying "deep water means swim" has to fall
     * through to the ladder it does know how to climb, rather than being pinned by a rule it can
     * never act on. Treating an unavailable mode as a satisfied rule would have made every such
     * mover inert the moment it stepped in a puddle.
     */
    @Test
    void aRuleForAModeThisMoverLacksFallsThroughToTheNextOne() {
        ModeTable landlocked = new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .put(new ClimbingMode())
                .transition(new EnterFluidTransition())
                .transition(new EnterClimbableTransition())
                .starting(MovementModes.FALLING);

        MoveState state = Worlds.in(MovementModes.FALLING);
        Worlds.run(state, new MoveInput(), world(false, true, false, true), landlocked,
                Worlds.NOWHERE, 20);

        assertEquals(MovementModes.CLIMBING, state.modeId);
    }

    /**
     * And when every rule goes quiet, the mode that is running gets to notice for itself.
     *
     * <p>Getting <i>out</i> is deliberately not a transition — see {@code SwimmingMode} — so this is
     * also the check that the priority change did not turn "no rule fired" into "stay put".
     */
    @Test
    void nothingHoldingMeansTheModeDecidesForItself() {
        assertEquals(MovementModes.FALLING,
                settleIn(MovementModes.FLYING, world(false, false, false, false), 2),
                "with no floor under it and no permission left, flight hands over to a fall");
    }
}
