package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>{@code requestedMove} is a stick deflection, so it is at most one.</b>
 *
 * <p>That is what the pin promises a graph ("its magnitude, 0 to 1 — multiply a walk speed by it"), and
 * it is <i>not</i> what the field behind it holds: {@code MoveInput.intent} is an accumulator whose
 * forward and strafe are clamped to ±1 independently, so W+D alone is already √2 long, and world pushes
 * are added on top. The solver clamps into its own output and never back into the field.
 *
 * <p>Why it is worth a test rather than a comment: the failure is silent and it is <i>animation</i>. A
 * blend space driven at 1.41 × the walk speed blends a quarter of the way into a run pose while the
 * body walks diagonally at walking pace — reading as "the run animation plays when I strafe", with
 * nothing in the movement code to look at. And a clamp is exactly the kind of line a later refactor
 * lifts out as redundant, because the field's own name suggests it cannot be needed.
 */
class RequestedMoveTest {

    private static final class Mover extends MovementComponent {
        @Override
        public String type() {
            return "test_requested_move";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table;
        }

        void asked(float x, float y, float z) {
            pending.intent.set(x, y, z);
        }
    }

    @Test
    void theRequestIsClampedToOneWithoutBeingNormalised() {
        Mover mover = new Mover();
        Vector3f dest = new Vector3f();

        // ⚠️ W+D: the two axes are clamped separately, so this is what actually reaches the field
        mover.asked(1f, 0f, 1f);
        assertEquals(
                1f,
                mover.requestedMove(dest).length(),
                1e-5f,
                "holding two directions asks for more than a full stick");
        // and the direction survives the clamp
        assertEquals(dest.x, dest.z, 1e-5f, "clamping must not favour an axis");
        assertTrue(dest.x > 0f);

        // ⚠️ Clamped, NOT normalised: half a stick still means half speed, or every input would be a
        // sprint and the walk start would have no ramp at all
        mover.asked(0f, 0f, 0.5f);
        assertEquals(0.5f, mover.requestedMove(dest).length(), 1e-5f, "a half deflection stays half");

        mover.asked(0f, 0f, 0f);
        assertEquals(0f, mover.requestedMove(dest).length(), 1e-5f, "and nothing asked for is zero");

        // ⚠️ The read does not consume or rewrite what the solver will run on
        mover.asked(1f, 0f, 1f);
        mover.requestedMove(dest);
        assertEquals(
                (float) Math.sqrt(2),
                mover.consumedInput().intent.length(),
                1e-5f,
                "reading the request must not clamp the input the simulation runs on");
    }
}
