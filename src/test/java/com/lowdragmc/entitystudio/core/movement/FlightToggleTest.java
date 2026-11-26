package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Creative flight is switched on by a request, not by vanilla's double tap — doc 28 §4.
 *
 * <p>The toggle used to live in {@code LocalPlayer.aiStep}, behind a keyboard and a client. It is the simulation's
 * now, so whether a body may decide to fly, and what happens when it lands, are a pure function of a state and a
 * request. The point of the move is the first test: a mover whose prefab binds nothing to the toggle has no creative
 * flight at all, however creative the player is.
 */
class FlightToggleTest {

    private static MoveEnv creative() {
        MoveEnv env = new MoveEnv();
        env.mayFly = true;
        return env;
    }

    private static MoveInput toggle() {
        return new MoveInput().set(MoveFlags.TOGGLE_FLY, true);
    }

    private static CharacterMoveBlock legs(MoveState state) {
        return state.block(CharacterMoveBlock.TYPE);
    }

    /**
     * The reason this moved. A prefab that never asks does not fly, and nothing about the player says otherwise —
     * what "an empty mover does nothing" has to mean for a body that happens to be a creative-mode player.
     */
    @Test
    void aMoverThatNeverAsksNeverFliesHoweverCreativeThePlayerIs() {
        MoveState state = Worlds.in(MovementModes.WALKING);

        Worlds.run(state, new MoveInput(), creative(), Worlds.characterTable(), Worlds.FLOOR, 20);

        assertFalse(legs(state).flying, "nothing asked for flight");
        assertEquals(MovementModes.WALKING, state.modeId, "and the flight rule must not fire on the permission alone");
    }

    /**
     * One tap takes off, the next one comes back down — with a tick of nothing between them, because that is what
     * "the next one" means: two asks with no gap are one hold and flip once
     * ({@link #holdingTheRequestFlipsItOnceNotEveryTick}). Without the release this test reads as a broken toggle.
     */
    @Test
    void aTapTakesOffAndTheNextOneComesBackDown() {
        MoveState state = Worlds.in(MovementModes.WALKING);

        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertTrue(legs(state).flying, "the first ask takes off");
        assertEquals(MovementModes.FLYING, state.modeId);

        Worlds.run(state, new MoveInput(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertFalse(legs(state).flying, "the second tap stops flying");
        assertEquals(MovementModes.FALLING, state.modeId, "and mid-air that is a fall");
    }

    /**
     * Held, not tapped. An author may wire the request to a key rather than to a
     * double-tap trigger, and a toggle applied once per tick would flip twenty times a second — the
     * body would flicker in and out of flight and no test that ran a single tick would see it.
     */
    @Test
    void holdingTheRequestFlipsItOnceNotEveryTick() {
        MoveState state = Worlds.in(MovementModes.WALKING);

        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 20);

        assertTrue(legs(state).flying, "twenty ticks of asking is still one flip");
        assertEquals(MovementModes.FLYING, state.modeId);
    }

    /** Let go, ask again: that is a second flip. */
    @Test
    void releasingAndAskingAgainFlipsItBack() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 3);
        assertTrue(legs(state).flying);

        Worlds.run(state, new MoveInput(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertFalse(legs(state).flying, "a fresh press is a fresh flip");
    }

    /**
     * Permission is still vanilla's, and the toggle asks it, as vanilla's double tap asks {@code mayfly}. A survival
     * player asking gets nothing, and nothing is remembered: an odd number of asks in survival left the decision set,
     * and the switch to creative later flew the body off the ground with no ask at all.
     */
    @Test
    void askingWithoutPermissionDoesNotFlyNowOrOnceItIsGiven() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        for (int i = 0; i < 3; i++) {
            Worlds.run(state, toggle(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 1);
            Worlds.run(state, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 1);
        }
        assertEquals(MovementModes.WALKING, state.modeId, "no permission, no flight");
        assertFalse(legs(state).flying, "three asks without leave to fly decided nothing");

        Worlds.run(state, new MoveInput(), creative(), Worlds.characterTable(), Worlds.FLOOR, 5);
        assertFalse(legs(state).flying, "given it later, the body stays on its feet until it asks");
        assertEquals(MovementModes.WALKING, state.modeId);
    }

    /** A decision left over from before the permission went (a saved state) goes with it, in any mode. */
    @Test
    void withoutPermissionTheDecisionIsClearedOnTheGroundToo() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        legs(state).flying = true;
        Worlds.run(state, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 1);
        assertFalse(legs(state).flying);
    }

    /**
     * Losing the permission mid-flight puts the body down and forgets the decision: left set, switching back to
     * creative later would resume flight out of nowhere.
     */
    @Test
    void losingPermissionMidFlightClearsTheDecisionToo() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertTrue(legs(state).flying);

        Worlds.run(state, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertEquals(MovementModes.FALLING, state.modeId);
        assertFalse(legs(state).flying, "the decision goes with the permission");
    }

    /**
     * Touching down ends it, as vanilla's does — and it is the simulation that says so, so a
     * replay lands the same way.
     */
    @Test
    void landingEndsTheFlight() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        Worlds.run(state, toggle(), creative(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertTrue(legs(state).flying);

        // the same body, now over a floor: the flying mode's own sweep finds it
        Worlds.run(
                state,
                new MoveInput().set(MoveFlags.DESCEND, true),
                creative(),
                Worlds.characterTable(),
                Worlds.FLOOR,
                5);

        assertFalse(legs(state).flying, "on the ground, flight is over");
        assertEquals(MovementModes.WALKING, state.modeId);
    }

    /** The state travels: it is what a watcher is told and what a rollback restores. */
    @Test
    void theDecisionIsReplicatedState() {
        CharacterMoveBlock source = new CharacterMoveBlock();
        source.flying = true;
        source.flyToggleWasHeld = true;

        CharacterMoveBlock copy = new CharacterMoveBlock();
        copy.copyFrom(source);

        assertTrue(copy.flying, "a rollback restores it");
        assertTrue(copy.flyToggleWasHeld, "and the edge detector with it, or a replay double-flips");
        assertTrue(source.matches(copy));

        copy.flying = false;
        assertFalse(source.matches(copy), "and a difference in it is a difference in the state");
    }
}
