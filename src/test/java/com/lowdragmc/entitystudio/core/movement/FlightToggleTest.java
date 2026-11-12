package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * <b>Creative flight is switched on by a request now, not by vanilla's double tap</b> — doc 28 §4.
 *
 * <p>None of this was reachable before. The toggle lived in {@code LocalPlayer.aiStep}, behind a
 * keyboard and a client, so the only thing a test could do was set {@code Abilities.flying} and
 * watch the physics; whether a body <i>may decide</i> to fly, and what happens when it lands, were
 * vanilla's and untested here. They are the simulation's now, which means they are a pure function
 * of a state and a request.
 *
 * <p>The point of the move is the first test: a mover whose prefab binds nothing to the toggle has
 * no creative flight at all, however creative the player is.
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
     * <b>The whole reason this moved.</b> A prefab that never asks does not fly, and nothing about
     * the player says otherwise — this is what "an empty mover does nothing" has to mean for a
     * body that happens to be a creative-mode player.
     */
    @Test
    void aMoverThatNeverAsksNeverFliesHoweverCreativeThePlayerIs() {
        MoveState state = Worlds.in(MovementModes.WALKING);

        Worlds.run(state, new MoveInput(), creative(), Worlds.characterTable(), Worlds.FLOOR, 20);

        assertFalse(legs(state).flying, "nothing asked for flight");
        assertEquals(MovementModes.WALKING, state.modeId, "and the flight rule must not fire on the permission alone");
    }

    /**
     * One tap takes off, the next one comes back down — with a tick of nothing between them,
     * because that is what "the next one" means.
     *
     * <p>⚠️ Two asks with no gap are <b>one</b> hold and flip once; that is
     * {@link #holdingTheRequestFlipsItOnceNotEveryTick}, and writing this test without the release
     * is how I first convinced myself the toggle was broken.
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
     * ⚠️ <b>Held, not tapped.</b> An author may wire the request to a key rather than to a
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
     * <b>Permission is still vanilla's.</b> A survival player asking gets nothing — the request is
     * remembered, because it is the author's, but the rule that puts a body into flight asks the
     * game mode too.
     */
    @Test
    void askingWithoutPermissionDoesNotFly() {
        MoveState state = Worlds.in(MovementModes.WALKING);

        Worlds.run(state, toggle(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 5);

        assertEquals(MovementModes.WALKING, state.modeId, "no permission, no flight");
    }

    /**
     * Losing the permission mid-flight puts the body down and <b>forgets the decision</b>.
     *
     * <p>The second half matters: leaving the flag set would mean that switching back to creative
     * later resumed flight out of nowhere, which is not what the last thing the player did said.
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
     * <b>Touching down ends it</b>, as vanilla's does — and it is the simulation that says so, so a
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
