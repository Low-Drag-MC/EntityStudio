package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.layered.MultiJumpMove;
import org.junit.jupiter.api.Test;

/**
 * Opening and keeping the elytra are the simulation's ({@code CharacterMoveBlock.gliding}), vanilla's rules in a state
 * and a request: read off vanilla's flag, the two ends set it at different frames and a queued frame was corrected.
 */
class GlideRulesTest {

    /** The frame each run is numbered as, so a press on one is not "the same frame" as the last. */
    private int frame;

    private static MoveEnv winged() {
        MoveEnv env = new MoveEnv();
        env.mayGlide = true;
        return env;
    }

    private static CharacterMoveBlock legs(MoveState state) {
        return state.block(CharacterMoveBlock.TYPE);
    }

    /** One tick, the jump just pressed or not. */
    private void tick(MoveState state, boolean press, MoveEnv env, MoveExecutor world) {
        MoveInput input = new MoveInput().set(MoveFlags.LOOK, true).set(MoveFlags.JUMP, press);
        input.jumpJustPressed = press;
        input.tick = frame++;
        Worlds.run(state, input, env, Worlds.characterTable(), world, 1);
    }

    @Test
    void aJumpPressedInTheAirWithAWingOpensIt() {
        MoveState state = Worlds.in(MovementModes.FALLING);

        tick(state, true, winged(), Worlds.NOWHERE);

        assertTrue(legs(state).gliding);
        assertEquals(MovementModes.GLIDING, state.modeId, "and the glide runs on the tick of the press");
    }

    /** No wing: the press is a press, as vanilla's {@code canElytraFly} refuses it. */
    @Test
    void withoutAWingThePressDoesNothing() {
        MoveState state = Worlds.in(MovementModes.FALLING);

        tick(state, true, new MoveEnv(), Worlds.NOWHERE);

        assertFalse(legs(state).gliding);
        assertEquals(MovementModes.FALLING, state.modeId);
    }

    /** The jump's edge, vanilla's {@code !flag}: a key held since before is not a fresh press. */
    @Test
    void aHeldJumpDoesNotOpenIt() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        MoveInput held = new MoveInput().set(MoveFlags.JUMP, true);

        Worlds.run(state, held, winged(), Worlds.characterTable(), Worlds.NOWHERE, 5);

        assertFalse(legs(state).gliding);
    }

    /** {@code Player.tryToStartFallFlying}'s and {@code LocalPlayer.aiStep}'s refusals, one by one. */
    @Test
    void notFromTheGroundALadderWaterLevitationOrFlight() {
        MoveState standing = Worlds.in(MovementModes.WALKING);
        tick(standing, true, winged(), Worlds.FLOOR);
        assertFalse(legs(standing).gliding, "on the ground the press is a jump");

        MoveEnv ladder = winged();
        ladder.climbable = true;
        MoveState climbing = Worlds.in(MovementModes.FALLING);
        tick(climbing, true, ladder, Worlds.NOWHERE);
        assertFalse(legs(climbing).gliding, "not on a ladder");

        MoveEnv water = winged();
        water.fluidHeight = 0.5f;
        MoveState wet = Worlds.in(MovementModes.FALLING);
        tick(wet, true, water, Worlds.NOWHERE);
        assertFalse(legs(wet).gliding, "not in water");

        MoveEnv levitating = winged();
        levitating.levitating = true;
        MoveState floating = Worlds.in(MovementModes.FALLING);
        tick(floating, true, levitating, Worlds.NOWHERE);
        assertFalse(legs(floating).gliding, "not levitating");

        MoveEnv creative = winged();
        creative.mayFly = true;
        MoveState flying = Worlds.in(MovementModes.FLYING);
        legs(flying).flying = true;
        tick(flying, true, creative, Worlds.NOWHERE);
        assertFalse(legs(flying).gliding, "not flying");
    }

    /**
     * The double tap that switches flight off is not also a wing's press — vanilla's {@code !flag9}; the next press is.
     */
    @Test
    void thePressThatEndsFlightDoesNotOpenItTheNextDoes() {
        MoveEnv creative = winged();
        creative.mayFly = true;
        MoveState state = Worlds.in(MovementModes.FLYING);
        legs(state).flying = true;

        MoveInput tap = new MoveInput().set(MoveFlags.TOGGLE_FLY, true).set(MoveFlags.JUMP, true);
        tap.jumpJustPressed = true;
        tap.tick = frame++;
        Worlds.run(state, tap, creative, Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertFalse(legs(state).flying);
        assertFalse(legs(state).gliding, "the tap went to flight");

        tick(state, false, creative, Worlds.NOWHERE);
        tick(state, true, creative, Worlds.NOWHERE);
        assertTrue(legs(state).gliding);
    }

    /** {@code updateFallFlying}: open in the air, closed on the ground, and the body walks. */
    @Test
    void theWingStaysOpenInTheAirAndClosesOnLanding() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        tick(state, true, winged(), Worlds.NOWHERE);
        for (int i = 0; i < 20; i++) {
            tick(state, false, winged(), Worlds.NOWHERE);
        }
        assertTrue(legs(state).gliding, "kept while it flies");
        assertEquals(MovementModes.GLIDING, state.modeId);

        for (int i = 0; i < 3; i++) {
            tick(state, false, winged(), Worlds.FLOOR);
        }
        assertFalse(legs(state).gliding, "closed once it stands");
        assertEquals(MovementModes.WALKING, state.modeId);
    }

    /** And closed by the wing coming off, levitation and flight, as vanilla's are. */
    @Test
    void theWingClosesWhenItGoesLevitationOrFlight() {
        MoveState unworn = Worlds.in(MovementModes.GLIDING);
        tick(unworn, false, new MoveEnv(), Worlds.NOWHERE);
        assertFalse(legs(unworn).gliding, "the wing taken off");
        assertEquals(MovementModes.FALLING, unworn.modeId);

        MoveEnv levitating = winged();
        levitating.levitating = true;
        MoveState lifted = Worlds.in(MovementModes.GLIDING);
        tick(lifted, false, levitating, Worlds.NOWHERE);
        assertFalse(legs(lifted).gliding, "levitation");

        MoveEnv creative = winged();
        creative.mayFly = true;
        MoveState toggled = Worlds.in(MovementModes.GLIDING);
        MoveInput toggle = new MoveInput().set(MoveFlags.TOGGLE_FLY, true);
        Worlds.run(toggled, toggle, creative, Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertFalse(legs(toggled).gliding, "flight takes over, as Player.travel clears the flag");
        assertEquals(MovementModes.FLYING, toggled.modeId);
    }

    /**
     * The user's rule for a body with air jumps: a press in the air is the jump's while any are left, and the press after
     * the last one opens the wing.
     */
    @Test
    void theAirJumpsAreSpentBeforeTheWingOpens() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.layered.add(MultiJumpMove.of(1, 8.4f));
        tick(state, false, winged(), Worlds.NOWHERE);

        tick(state, true, winged(), Worlds.NOWHERE);
        assertFalse(legs(state).gliding, "the first press in the air is the air jump");
        assertTrue(state.velocity.y > 0f, "and it jumped, got " + state.velocity.y);

        tick(state, false, winged(), Worlds.NOWHERE);
        tick(state, true, winged(), Worlds.NOWHERE);
        assertTrue(legs(state).gliding, "out of air jumps, the next press opens the wing");
        assertEquals(MovementModes.GLIDING, state.modeId);
    }

    /** With no wing the air jumps run out and the press after them does nothing more. */
    @Test
    void outOfAirJumpsWithoutAWingThePressDoesNothing() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.layered.add(MultiJumpMove.of(1, 8.4f));
        tick(state, false, new MoveEnv(), Worlds.NOWHERE);
        tick(state, true, new MoveEnv(), Worlds.NOWHERE);
        tick(state, false, new MoveEnv(), Worlds.NOWHERE);
        float before = state.velocity.y;

        tick(state, true, new MoveEnv(), Worlds.NOWHERE);

        assertFalse(legs(state).gliding);
        assertEquals(MovementModes.FALLING, state.modeId);
        assertTrue(state.velocity.y < before, "no jump either: still falling, " + before + " -> " + state.velocity.y);
    }

    /** It is what a rollback restores and a watcher is told. */
    @Test
    void theWingIsState() {
        CharacterMoveBlock source = new CharacterMoveBlock();
        source.gliding = true;

        CharacterMoveBlock copy = new CharacterMoveBlock();
        copy.copyFrom(source);

        assertTrue(copy.gliding);
        assertTrue(source.matches(copy));
        copy.gliding = false;
        assertFalse(source.matches(copy));
    }
}
