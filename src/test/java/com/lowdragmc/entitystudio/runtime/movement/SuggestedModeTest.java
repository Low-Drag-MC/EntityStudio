package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>A request's suggested mode is taken only where the mode's own rules would let the body be.</b>
 *
 * <p>A client fills it in (Unreal's {@code SuggestedMovementMode}) and the server simulates from it,
 * so it is a client choosing a mode. Unreal queues it unchecked. Here the mode's rules are asked
 * first, and one they would send straight back is not entered at all — no {@code onEnter}, no change
 * announced — which the body is never allowed to feel: a survival player whose controls suggest
 * flying jumps exactly as high as one whose controls do not.
 *
 * <p>The mover here samples no world, so it may not fly: no entity has told it otherwise.
 */
class SuggestedModeTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** A floor at the body's feet: going down is refused, going up is free. */
    private static final MoveExecutor FLOOR = (delta, out) -> {
        out.reset();
        out.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
        out.onGround = delta.y < 0f;
        out.verticalCollision = delta.y < 0f;
    };

    /** Walking on the floor, one tick in — so walking has been entered and announced already. */
    private static CharacterMovementComponent standing() {
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.modes();
        mover.state().modeId = MovementModes.WALKING;
        mover.state().block(CharacterMoveBlock.TYPE).land(1f);
        mover.solve(tick("", false), FLOOR);
        return mover;
    }

    private static MoveInput tick(String suggested, boolean jump) {
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        input.suggestedMovementMode = suggested;
        input.set(MoveFlags.JUMP, jump);
        return input;
    }

    @Test
    void aSuggestionTheRulesWouldUndoIsNotEntered() {
        CharacterMovementComponent mover = standing();
        List<String> heard = new ArrayList<>();
        mover.addMovementModeChangedListener((m, previous, next) -> heard.add(previous + " -> " + next));

        mover.solve(tick(MovementModes.FLYING, false), FLOOR);

        assertEquals(List.of(), heard, "flight was never entered, so never left either");
        assertEquals(MovementModes.WALKING, mover.state().modeId);
    }

    /**
     * ⚠️ The reason for asking before entering rather than leaving afterwards: flight's
     * {@code onEnter} clears {@code grounded}, and a jump on the same tick then loses its take-off
     * tick — gravity taken off first, a third of a block lower.
     */
    @Test
    void aJumpOnTheTickOfARefusedSuggestionIsTheSameJump() {
        CharacterMovementComponent plain = standing();
        CharacterMovementComponent suggesting = standing();

        plain.solve(tick("", true), FLOOR);
        suggesting.solve(tick(MovementModes.FLYING, true), FLOOR);

        assertTrue(plain.state().velocity.y > 0f, "the jump happened at all");
        assertEquals(
                plain.state().velocity.y,
                suggesting.state().velocity.y,
                1e-6f,
                "the same take-off, suggestion or none");
        assertEquals(plain.state().locationY(), suggesting.state().locationY(), 1e-9);
    }

    /** A suggestion the rules allow is taken, as Unreal takes every one. */
    @Test
    void aSuggestionTheRulesAllowIsTaken() {
        CharacterMovementComponent mover = standing();
        List<String> heard = new ArrayList<>();
        mover.addMovementModeChangedListener((m, previous, next) -> heard.add(previous + " -> " + next));

        mover.solve(tick(MovementModes.FALLING, false), FLOOR);

        assertEquals(MovementModes.WALKING + " -> " + MovementModes.FALLING, heard.get(0));
    }
}
