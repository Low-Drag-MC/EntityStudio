package com.lowdragmc.entitystudio.core.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Vanilla's double tap to sprint is a person's, not a path follower's</b> (doc 50 §4.10 ⑤,
 * {@link MoveFlags#TAPPED}).
 *
 * <p>The rule is {@code LocalPlayer.aiStep}'s: the forward push rising from nothing twice within seven ticks
 * starts a sprint. A steering producer stops and goes as a matter of course — an AI at a door, a path's corner —
 * and before the flag every such pause was a double tap.
 */
class DoubleTapSprintTest {

    private static MoveInput forward(boolean tapped) {
        MoveInput input = new MoveInput().set(MoveFlags.TAPPED, tapped);
        input.intent.set(0f, 0f, 1f);
        return input;
    }

    private static MoveInput nothing(boolean tapped) {
        return new MoveInput().set(MoveFlags.TAPPED, tapped);
    }

    /** Walk, let go for two ticks, walk again: a double tap if anything is. */
    private static boolean sprintsAfterStopAndGo(boolean tapped) {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = new MoveEnv();
        Worlds.run(state, nothing(tapped), env, Worlds.characterTable(), Worlds.FLOOR, 3);
        Worlds.run(state, forward(tapped), env, Worlds.characterTable(), Worlds.FLOOR, 1);
        Worlds.run(state, nothing(tapped), env, Worlds.characterTable(), Worlds.FLOOR, 2);
        Worlds.run(state, forward(tapped), env, Worlds.characterTable(), Worlds.FLOOR, 3);
        return state.block(CharacterMoveBlock.TYPE).sprinting;
    }

    @Test
    void keysTappedTwiceSprintAsVanillasDo() {
        assertTrue(sprintsAfterStopAndGo(true), "a person's double tap still sprints");
    }

    @Test
    void aSteeredStopAndGoIsNotADoubleTap() {
        assertFalse(sprintsAfterStopAndGo(false), "a producer that steers paused and went on — at a walk");
    }
}
