package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Creative flight, against the speeds a creative player already has in their hands.
 *
 * <p>The physics {@code Player.travel} used to do and that cancelling {@code travel} took away. The toggle is tested
 * in {@link FlightToggleTest}.
 */
class FlyingModeTest {

    /** Permitted to fly, and having decided to — the two halves are separate now. */
    private static MoveEnv flying() {
        MoveEnv env = new MoveEnv();
        env.mayFly = true;
        return env;
    }

    /** A state already flying, which is what every physics test below starts from. */
    private static MoveState flyingIn() {
        MoveState state = Worlds.in(MovementModes.FLYING);
        state.block(CharacterMoveBlock.TYPE).flying = true;
        return state;
    }

    private static MoveInput forward() {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        return input;
    }

    /**
     * Gravity is off. The first thing anybody notices about creative flight, and the thing
     * that stopped working when {@code travel} was cancelled.
     */
    @Test
    void aFlyingBodyHoldsItsHeight() {
        MoveState state = flyingIn();

        Vector3f moved = Worlds.run(state, new MoveInput(), flying(), Worlds.characterTable(), Worlds.NOWHERE, 100);

        assertEquals(0f, moved.y, 0.05f, "five seconds of hovering should go nowhere, got " + moved.y);
    }

    /** 10.9 blocks a second, and 21.8 sprinting — vanilla's, to within a tenth. */
    @Test
    void levelFlightReachesVanillasSpeed() {
        MoveState cruise = flyingIn();
        Worlds.run(cruise, forward(), flying(), Worlds.characterTable(), Worlds.NOWHERE, 200);

        MoveState sprint = flyingIn();
        MoveInput fast = forward().set(MoveFlags.SPRINT, true);
        Worlds.run(sprint, fast, flying(), Worlds.characterTable(), Worlds.NOWHERE, 200);

        assertEquals(10.9f, cruise.horizontalSpeed(), 0.1f);
        assertEquals(21.8f, sprint.horizontalSpeed(), 0.2f);
    }

    /**
     * The ceiling an animation divides its play rate by is the stance's, as walking's is: the sprint's speed only while
     * sprinting. It was the sprint's always, and a plain flight played at half its pace.
     */
    @Test
    void theMaxSpeedIsTheStancesOwn() {
        MoveState cruise = flyingIn();
        Worlds.run(cruise, forward(), flying(), Worlds.characterTable(), Worlds.NOWHERE, 200);
        MoveState sprint = flyingIn();
        Worlds.run(
                sprint, forward().set(MoveFlags.SPRINT, true), flying(), Worlds.characterTable(), Worlds.NOWHERE, 200);

        MovementMode flight = Worlds.characterTable().get(MovementModes.FLYING);
        SharedSettings settings = SharedSettings.defaults();
        assertEquals(cruise.horizontalSpeed(), flight.maxSpeed(cruise, settings), 0.1f, "a plain flight's");
        assertEquals(sprint.horizontalSpeed(), flight.maxSpeed(sprint, settings), 0.2f, "and a sprint's");
    }

    /**
     * Jump climbs and shift dives, at 7.5 blocks a second.
     *
     * <p>{@code DESCEND} and not {@code SNEAK}: they come off the same key and they are two
     * different requests, and vanilla agrees — {@code Player.updatePlayerPose} refuses to crouch a
     * flying player at all, while {@code LocalPlayer.aiStep} counts the same key as −1 on the
     * flight axis.
     */
    @Test
    void jumpAndDescendAreUpAndDown() {
        MoveState up = flyingIn();
        Worlds.run(
                up, new MoveInput().set(MoveFlags.JUMP, true), flying(), Worlds.characterTable(), Worlds.NOWHERE, 60);

        MoveState down = flyingIn();
        Worlds.run(
                down,
                new MoveInput().set(MoveFlags.DESCEND, true),
                flying(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                60);

        assertEquals(7.5f, up.velocity.y, 0.1f);
        assertEquals(-7.5f, down.velocity.y, 0.1f);
    }

    /**
     * Turning it off drops the body — into walking if it was resting, into a fall if it was not.
     *
     * <p>Both branches, because routing every exit through one of them is how a body ends up
     * standing on thin air for a tick or falling through the floor it was resting on.
     */
    @Test
    void losingThePermissionHandsBackToTheRightMode() {
        MoveState airborne = flyingIn();
        Worlds.run(airborne, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertEquals(MovementModes.FALLING, airborne.modeId);

        MoveState resting = flyingIn();
        Worlds.run(resting, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 1);
        assertEquals(MovementModes.WALKING, resting.modeId);
    }

    /**
     * Flight tells the world to forget the fall.
     *
     * <p>{@code Player.travel} calls {@code resetFallDistance()} every tick it flies. Without it,
     * flying up two hundred blocks and switching flight off at the top is a fall that has already
     * been counted twice — once on the way up, which is nonsense, and once on the way down.
     */
    @Test
    void flightClearsTheFallAccumulator() {
        assertTrue(Worlds.characterTable().get(MovementModes.FLYING).clearsFallDistance(new MoveState()));
    }

    /** Taking off ends the time spent falling — nothing counts a fall through a flight. */
    @Test
    void takingOffEndsTheTimeSpentFalling() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.block(CharacterMoveBlock.TYPE).airTicks = 30;
        state.block(CharacterMoveBlock.TYPE).flying = true; // the toggle was flipped mid-air

        Worlds.run(state, new MoveInput(), flying(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertEquals(MovementModes.FLYING, state.modeId);
        assertEquals(0, state.block(CharacterMoveBlock.TYPE).airTicks);
    }
}
