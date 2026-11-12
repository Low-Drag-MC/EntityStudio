package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.Consumer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A body put in a mode it may not be in moves, that tick, as if it had never been put there.</b>
 *
 * <p>How a body gets there is a request's suggested mode (Unreal's {@code SuggestedMovementMode}),
 * which the server simulates from and which a client fills in. Unreal queues it unchecked, and every
 * mode used to find out it should not be running only after it had moved the body: suggesting
 * flying every tick was a tick of flight every tick. Each mode now brings a rule that asks before it
 * moves, so the tick is the air mode's from its first slice — measured here against a body that
 * was in the air mode all along.
 */
class LeaveRulesTest {

    private static MoveInput holding(int flag) {
        MoveInput input = new MoveInput();
        input.set(flag, true);
        return input;
    }

    private static MoveInput pressingForward() {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        return input;
    }

    /**
     * One tick of {@code forcedInto}, against the same tick of the air mode, from the same place at
     * the same speed.
     */
    private static void movesAsTheAirMode(
            String forcedInto, MoveInput input, MoveEnv env, MoveExecutor world, String why) {
        movesAsTheAirMode(forcedInto, state -> {}, input, env, world, why);
    }

    private static void movesAsTheAirMode(
            String forcedInto,
            Consumer<MoveState> prepare,
            MoveInput input,
            MoveEnv env,
            MoveExecutor world,
            String why) {
        MoveState forced = Worlds.in(forcedInto);
        MoveState falling = Worlds.in(MovementModes.FALLING);
        for (MoveState state : new MoveState[] {forced, falling}) {
            state.velocity.set(1f, -2f, 0.5f);
            prepare.accept(state);
        }

        Worlds.run(forced, input, env, Worlds.characterTable(), world, 1);
        Worlds.run(falling, input, env, Worlds.characterTable(), world, 1);

        assertEquals(MovementModes.FALLING, forced.modeId, why);
        assertEquals(falling.locationY(), forced.locationY(), 1e-6, why + " — the height");
        assertEquals(falling.locationX(), forced.locationX(), 1e-6, why + " — the travel");
        assertEquals(falling.velocity.y, forced.velocity.y, 1e-6f, why + " — the fall");
    }

    /** Walking is standing on something: in mid-air it is not a slow fall at walking speed. */
    @Test
    void walkingInTheAirFalls() {
        movesAsTheAirMode(
                MovementModes.WALKING,
                state -> state.block(CharacterMoveBlock.TYPE).grounded = false,
                pressingForward(),
                new MoveEnv(),
                Worlds.NOWHERE,
                "a walker with nothing under it");
    }

    /** A floor {@code below} blocks under the body, which it can sink to and be asked about. */
    private static final class Ledge implements MoveExecutor {
        float below;

        Ledge(float below) {
            this.below = below;
        }

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            float dy = Math.max(delta.y, -below);
            out.moved.set(delta.x, dy, delta.z);
            below += dy;
            out.verticalCollision = dy > delta.y;
            out.onGround = out.verticalCollision && delta.y < 0f;
        }

        @Override
        public float floorBelow(float maxDistance) {
            return below <= maxDistance ? below : Float.POSITIVE_INFINITY;
        }
    }

    /**
     * ⭐ <b>Walking off a step no deeper than the floor sweep distance walks down it</b> — Unreal's
     * walking puts the body on the floor its check finds within {@code FloorSweepDistance}
     * ({@code WalkingMode.cpp:265-283}); a deeper one is a fall.
     */
    @Test
    void aStepWithinTheFloorSweepIsWalkedDownAndADeeperOneFallen() {
        float sweep = SharedSettings.defaults().characterMovement().floorSweepDistance;
        MoveState shallow = Worlds.in(MovementModes.WALKING);
        Ledge step = new Ledge(sweep * 0.5f);
        Worlds.run(shallow, pressingForward(), new MoveEnv(), Worlds.characterTable(), step, 1);
        assertEquals(MovementModes.WALKING, shallow.modeId, "down a step of half the sweep distance");
        assertEquals(0f, step.below, 1e-3f, "and standing on it");

        MoveState deep = Worlds.in(MovementModes.WALKING);
        Ledge drop = new Ledge(sweep * 2f);
        Worlds.run(deep, pressingForward(), new MoveEnv(), Worlds.characterTable(), drop, 1);
        assertEquals(MovementModes.FALLING, deep.modeId, "off one twice as deep");
    }

    /** Flight is the game mode's to give: without it, holding space is not a climb. */
    @Test
    void flyingWithoutLeaveToFlyFalls() {
        MoveEnv env = new MoveEnv();
        env.mayFly = false;
        movesAsTheAirMode(
                MovementModes.FLYING,
                state -> state.block(CharacterMoveBlock.TYPE).flying = true,
                holding(MoveFlags.JUMP),
                env,
                Worlds.NOWHERE,
                "a flier the game does not let fly");
    }

    /**
     * ...and flight is also the body's own toggle: allowed but never switched on, the suggestion
     * alone does not fly it — which is what vanilla's double tap is for.
     */
    @Test
    void flyingThatWasNeverSwitchedOnFalls() {
        MoveEnv env = new MoveEnv();
        env.mayFly = true;
        movesAsTheAirMode(
                MovementModes.FLYING,
                holding(MoveFlags.JUMP),
                env,
                Worlds.NOWHERE,
                "a flier that never toggled flight");
    }

    /** Losing leave to fly clears the toggle too, so getting it back does not fly the body at once. */
    @Test
    void leavingFlightForWantOfLeaveSwitchesTheToggleOff() {
        MoveEnv env = new MoveEnv();
        env.mayFly = false;
        MoveState state = Worlds.in(MovementModes.FLYING);
        state.block(CharacterMoveBlock.TYPE).flying = true;

        Worlds.run(state, new MoveInput(), env, Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertFalse(state.block(CharacterMoveBlock.TYPE).flying, "vanilla takes abilities.flying away with mayfly");
    }

    /**
     * ⭐ <b>Flight the simulation asked for stays</b> — {@code Queue Next Mode}, a forced mode, a
     * layered move's preferred mode ({@link MoveState#modeRequested}). That is Unreal's flying, a
     * mode with no way out of its own, and what a montage that rises is played in. The leave to fly
     * was only ever about a request's suggestion.
     */
    @Test
    void flightTheSimulationAskedForStaysWithoutLeaveToFly() {
        MoveEnv env = new MoveEnv();
        env.mayFly = false;
        MoveState asked = Worlds.in(MovementModes.FLYING);
        asked.modeRequested = true;
        MoveState suggested = Worlds.in(MovementModes.FLYING);

        Worlds.run(asked, new MoveInput(), env, Worlds.characterTable(), Worlds.NOWHERE, 10);
        Worlds.run(suggested, new MoveInput(), env, Worlds.characterTable(), Worlds.NOWHERE, 10);

        assertEquals(MovementModes.FLYING, asked.modeId, "asked for, it stays until something asks for another");
        assertEquals(0f, asked.velocity.y, 1e-6f, "and holds its height, with no gravity in it");
        assertEquals(MovementModes.FALLING, suggested.modeId, "the control: suggested, it does not");
    }

    /**
     * ⚠️⚠️ And a body the game had put in flight cannot be talked into it again by a client: the
     * question a suggestion is checked with is asked as a body that entered by suggestion — and the
     * body keeps its own answer afterwards.
     */
    @Test
    void aSuggestionIsJudgedAsOneWhateverBroughtTheBodyToWhereItIs() {
        MoveEnv env = new MoveEnv();
        env.mayFly = false;
        MoveState state = Worlds.in(MovementModes.FLYING);
        state.modeRequested = true;

        assertTrue(
                MoveSolver.wouldLeave(
                        MovementModes.FLYING,
                        state,
                        new MoveInput(),
                        env,
                        SharedSettings.defaults(),
                        Worlds.characterTable()),
                "a suggested flight is refused");
        assertTrue(state.modeRequested, "and the flight the game asked for is still the game's");
    }

    /** Gliding is vanilla's fall-flying, which the server grants: without it, no glide. */
    @Test
    void glidingWithoutAWingFalls() {
        movesAsTheAirMode(
                MovementModes.GLIDING,
                pressingForward(),
                new MoveEnv(),
                Worlds.NOWHERE,
                "a glider that is not fall-flying");
    }

    /** Climbing is being in a climbable block: pressed against a bare wall, nothing hauls the body up. */
    @Test
    void climbingOffALadderFalls() {
        movesAsTheAirMode(
                MovementModes.CLIMBING,
                pressingForward(),
                new MoveEnv(),
                Worlds.WALL,
                "a climber against a wall with no ladder");
    }

    /** Swimming is being in fluid: in the air, holding space is not a swim upward. */
    @Test
    void swimmingOutOfTheWaterFalls() {
        movesAsTheAirMode(
                MovementModes.SWIMMING,
                holding(MoveFlags.JUMP),
                new MoveEnv(),
                Worlds.NOWHERE,
                "a swimmer with no water around it");
    }
}
