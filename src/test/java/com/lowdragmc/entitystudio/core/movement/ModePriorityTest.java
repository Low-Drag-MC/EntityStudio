package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterClimbableTransition;
import com.lowdragmc.entitystudio.core.movement.transitions.EnterFluidTransition;
import org.junit.jupiter.api.Test;

/**
 * <b>Five rules can hold at once, so something has to say which one wins.</b>
 *
 * <p>With five — you can be in water, on a ladder, with an elytra open, levitating, in creative
 * mode — the failure is not a tie-break that goes the wrong way once; it is a mode that flips every
 * tick, because the rule that wins on one tick is not asked on the next (the body is in its mode
 * now) and a rule below it takes the body somewhere else.
 *
 * <p>The order is vanilla's, and vanilla states it in five unrelated places: {@code travel} branches
 * water → lava → elytra → everything-else-including-ladders, levitation overwrites the ladder's clamp
 * inside that last branch, and {@code Player} switches flight in above all of them by turning off
 * {@code isAffectedByFluids}, refusing to set swimming, and clearing the fall-flying flag.
 *
 * <p>⭐ It is said the way Unreal says it: <b>by which modes each rule is put on</b>
 * ({@code MovementModes.character}). A rule that may not pull a body out of a mode is not on that
 * mode. This used to be one ordered list of global rules with a veto of the solver's own — a rule
 * naming the running mode ended the scan — which Unreal does not have.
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
        Worlds.run(
                state, new MoveInput().set(MoveFlags.LOOK, true), env, Worlds.characterTable(), Worlds.NOWHERE, ticks);
        return state.modeId;
    }

    /**
     * <b>The regression test for the whole mechanism.</b> Twenty ticks, not one.
     *
     * <p>One tick passes even with the bug: the flight rule fires and switches. It is the
     * <i>second</i> tick that breaks — the flight rule names the mode already running, which is not
     * a match, so the rules after it are asked; were the water rule among them, it would put a
     * creative-mode player into a swimming stroke. It is not, because it is not put on flying. The
     * result of getting that wrong is a mode that alternates twenty times a second, which no
     * single-tick test can see.
     */
    @Test
    void flightKeepsBeatingWaterOnEveryTickNotJustTheFirst() {
        assertEquals(MovementModes.FLYING, settleIn(MovementModes.WALKING, world(true, true, true, true), 20));
    }

    /**
     * ⭐⭐ <b>And a flier is never put into the water, a wing or a ladder — not even for no time.</b>
     *
     * <p>Where the body ends up is not enough to see this. Flight as a <i>global</i> rule is asked
     * after the running mode's own (Unreal's order), so a creative flier on its feet in water went
     * walking → swimming → flying inside one tick: it ends up flying, and it entered and left a swim
     * it never swam, with every hook on the way. And a flying mode carrying the water rule flips
     * flying → swimming → flying until the solver's mode-change budget runs out — a tick in which
     * the body does not move at all — and can still end on flying.
     */
    @Test
    void aFlierInWaterIsNeverPutIntoAnythingElseOnTheWay() {
        java.util.List<String> entered = new java.util.ArrayList<>();
        ModeTable table = Worlds.characterTable()
                .put(new com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode() {
                    @Override
                    public void onEnter(MoveState state, String from, MoveEnv env) {
                        entered.add(id());
                        super.onEnter(state, from, env);
                    }
                })
                .put(new com.lowdragmc.entitystudio.core.movement.modes.GlidingMode() {
                    @Override
                    public void onEnter(MoveState state, String from, MoveEnv env) {
                        entered.add(id());
                        super.onEnter(state, from, env);
                    }
                })
                .put(new ClimbingMode() {
                    @Override
                    public void onEnter(MoveState state, String from, MoveEnv env) {
                        entered.add(id());
                        super.onEnter(state, from, env);
                    }
                });
        MoveState state = Worlds.in(MovementModes.WALKING);
        state.block(CharacterMoveBlock.TYPE).flying = true;

        Worlds.run(
                state,
                new MoveInput().set(MoveFlags.LOOK, true),
                world(true, true, true, true),
                table,
                Worlds.NOWHERE,
                20);

        assertEquals(MovementModes.FLYING, state.modeId);
        assertEquals(java.util.List.of(), entered, "walking went straight to flying, and stayed");
    }

    /**
     * And a body already swimming takes off — flight is on swimming too, since a mode it is not on
     * is a mode it cannot pull a body out of.
     */
    @Test
    void aSwimmerTakesOff() {
        assertEquals(MovementModes.FLYING, settleIn(MovementModes.SWIMMING, world(true, true, false, false), 20));
    }

    /** Water beats an open wing: vanilla's {@code travel} tests the fluid branches first. */
    @Test
    void waterBeatsAnOpenWing() {
        assertEquals(MovementModes.SWIMMING, settleIn(MovementModes.GLIDING, world(false, true, true, false), 20));
    }

    /** And an open wing beats a ladder, because the climbable clamp is in the branch below it. */
    @Test
    void anOpenWingBeatsALadder() {
        assertEquals(MovementModes.GLIDING, settleIn(MovementModes.WALKING, world(false, false, true, true), 20));
    }

    /**
     * ⭐ Levitation beats a ladder — pulls a climbing body off it, and keeps it off.
     *
     * <p>The second half is the one that needs the climbable rule's own refusal: levitation sends
     * the body to falling, and falling carries the ladder rule too, so without the refusal a
     * levitating body on a ladder goes climbing → falling → climbing every tick.
     */
    @Test
    void levitationBeatsALadder() {
        MoveEnv env = world(false, false, false, true);
        env.levitating = true;
        assertEquals(MovementModes.FALLING, settleIn(MovementModes.CLIMBING, env, 20));
        assertEquals(
                MovementModes.FALLING,
                settleIn(MovementModes.FALLING, env, 20),
                "and a levitating body falling past one is not caught by it");
    }

    /**
     * And water and an open wing beat levitation: it is not put on either mode, as {@code travel}
     * tests both branches before the one levitation is in.
     *
     * <p>The wing half rarely reaches a world — vanilla's {@code updateFallFlying} closes an elytra
     * on a levitating body, so {@code env.gliding} goes false by itself — but a body something else
     * holds a wing open for is decided here, and here says what {@code travel} says.
     */
    @Test
    void waterAndAnOpenWingBeatLevitation() {
        MoveEnv water = world(false, true, false, false);
        water.levitating = true;
        assertEquals(MovementModes.SWIMMING, settleIn(MovementModes.WALKING, water, 20));

        MoveEnv wing = world(false, false, true, false);
        wing.levitating = true;
        assertEquals(MovementModes.GLIDING, settleIn(MovementModes.WALKING, wing, 20));
    }

    /** With nothing else true, a ladder wins — it is last, not ignored. */
    @Test
    void aLadderWinsWhenNothingAboveItHolds() {
        assertEquals(MovementModes.CLIMBING, settleIn(MovementModes.FALLING, world(false, false, false, true), 20));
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
        MoveEnv env = world(false, true, false, true);
        java.util.List<String> changes = new java.util.ArrayList<>();
        env.modeChanged = (previous, next) -> changes.add(previous + " -> " + next);
        Worlds.run(state, new MoveInput(), env, landlocked, Worlds.NOWHERE, 1);
        // ⚠️ After ONE tick. Obeyed, the fluid rule sends the body into a mode that is not there —
        // a tick the solver skips — and on the next the ladder catches it anyway, so twenty ticks
        // end in the same place whether the rule was skipped or obeyed.
        assertEquals(MovementModes.CLIMBING, state.modeId, "on the very tick, not one later");
        // ⚠️⚠️ And by ONE change. Obeyed, the two rules pass the body back and forth — into the
        // missing mode, back to the ladder — until the change budget runs out, and with an even
        // budget the last hand is the ladder's: the mode above comes out right by parity alone.
        assertEquals(
                java.util.List.of(MovementModes.FALLING + " -> " + MovementModes.CLIMBING),
                changes,
                "straight to the ladder");

        Worlds.run(state, new MoveInput(), world(false, true, false, true), landlocked, Worlds.NOWHERE, 19);
        assertEquals(MovementModes.CLIMBING, state.modeId, "and held");
    }

    /**
     * And when every rule goes quiet, the mode that is running gets to notice for itself.
     *
     * <p>Getting <i>out</i> is deliberately not a transition — see {@code SwimmingMode} — so this is
     * also the check that the priority change did not turn "no rule fired" into "stay put".
     */
    @Test
    void nothingHoldingMeansTheModeDecidesForItself() {
        assertEquals(
                MovementModes.FALLING,
                settleIn(MovementModes.FLYING, world(false, false, false, false), 2),
                "with no floor under it and no permission left, flight hands over to a fall");
    }
}
