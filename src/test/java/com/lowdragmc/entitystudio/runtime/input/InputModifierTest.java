package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.input.modifiers.DeadZoneModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ResponseCurveModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ScalarModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.ScaleByDeltaTimeModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SmoothModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What each built-in modifier does to a value. */
class InputModifierTest {

    @Test
    void negateFlipsTheChosenAxes() {
        NegateModifier negate = new NegateModifier();
        negate.x = true;
        negate.y = false;
        negate.z = false;

        InputValue out = negate.modify(InputValue.of(1f, 1f, 1f), 0.05f);
        assertEquals(-1f, out.x(), 0f);
        assertEquals(1f, out.y(), 0f, "and leaves the others alone");
    }

    @Test
    void swizzleMovesAOneDimensionalKeyOntoY() {
        SwizzleModifier swizzle = new SwizzleModifier();
        swizzle.order = SwizzleModifier.Order.YXZ;

        InputValue out = swizzle.modify(InputValue.of(1f, 0f), 0.05f);
        assertEquals(0f, out.x(), 0f);
        assertEquals(1f, out.y(), 0f);
    }

    /**
     * ⚠️ Radial rather than per-axis, and the diagonal is the reason.
     *
     * <p>Per-axis dead zones chamfer the corners: a stick pushed exactly diagonally has each
     * component reduced, so the total comes out shorter than the same stick pushed along an axis.
     * The character then runs measurably slower diagonally, which reads as a movement bug.
     */
    @Test
    void aRadialDeadZoneKeepsTheDiagonalFullLength() {
        DeadZoneModifier zone = new DeadZoneModifier();
        zone.lower = 0.2f;
        zone.upper = 1f;
        zone.shape = DeadZoneModifier.Shape.RADIAL;

        float diagonal = (float) (1 / Math.sqrt(2));
        InputValue out = zone.modify(InputValue.of(diagonal, diagonal), 0.05f);
        assertEquals(1f, out.magnitude(), 1e-4f, "a full-length diagonal stays full length");

        InputValue axis = zone.modify(InputValue.of(1f, 0f), 0.05f);
        assertEquals(1f, axis.magnitude(), 1e-4f, "and so does a full-length axis push");
    }

    @Test
    void aDeadZoneIgnoresSmallInputAndRescalesTheRest() {
        DeadZoneModifier zone = new DeadZoneModifier();
        zone.lower = 0.25f;
        zone.upper = 1f;
        zone.shape = DeadZoneModifier.Shape.AXIAL;

        assertEquals(0f, zone.modify(InputValue.of(0.2f), 0.05f).x(), 1e-5f, "below the floor");
        assertEquals(0f, zone.modify(InputValue.of(0.25f), 0.05f).x(), 1e-5f, "on the floor");
        // just above the floor is just above zero, not a jump to 0.25
        assertEquals(1f / 3f, zone.modify(InputValue.of(0.5f), 0.05f).x(), 1e-4f);
        assertEquals(1f, zone.modify(InputValue.of(1f), 0.05f).x(), 1e-5f);
        assertEquals(-1f, zone.modify(InputValue.of(-1f), 0.05f).x(), 1e-5f, "sign is kept");
    }

    @Test
    void scalarMultipliesPerAxis() {
        ScalarModifier scalar = new ScalarModifier();
        scalar.x = 2f;
        scalar.y = 0.5f;
        InputValue out = scalar.modify(InputValue.of(1f, 1f), 0.05f);
        assertEquals(2f, out.x(), 0f);
        assertEquals(0.5f, out.y(), 0f);
    }

    @Test
    void scaleByDeltaTimeTurnsARateIntoAStep() {
        InputValue out = new ScaleByDeltaTimeModifier().modify(InputValue.of(90f), 0.05f);
        assertEquals(4.5f, out.x(), 1e-5f);
    }

    /**
     * ⚠️ Smoothing has to be frame-rate independent, and the naive form is not.
     *
     * <p>{@code value += (target - value) * speed * dt} reaches a different place after one 0.1 s
     * step than after two 0.05 s ones, which for an input that both ends of a connection have to
     * agree about is a divergence. The exponential form is identical either way.
     */
    @Test
    void smoothingReachesTheSamePlaceHoweverItIsStepped() {
        SmoothModifier coarse = new SmoothModifier();
        coarse.speed = 8f;
        coarse.modify(InputValue.of(1f), 0.1f);
        float afterOneBigStep = coarse.modify(InputValue.of(1f), 0.1f).x();

        SmoothModifier fine = new SmoothModifier();
        fine.speed = 8f;
        for (int i = 0; i < 3; i++) {
            fine.modify(InputValue.of(1f), 0.05f);
        }
        float afterFourSmallSteps = fine.modify(InputValue.of(1f), 0.05f).x();

        // four 0.05s steps cover 0.2s, as do two 0.1s steps
        assertEquals(afterOneBigStep, afterFourSmallSteps, 1e-4f);
        assertTrue(afterOneBigStep > 0.7f && afterOneBigStep < 1f, "and it is actually easing");
    }

    @Test
    void aResponseCurveBendsTheMagnitudeAndKeepsTheSign() {
        ResponseCurveModifier curve = new ResponseCurveModifier();
        curve.x = 2f;
        assertEquals(0.25f, curve.modify(InputValue.of(0.5f), 0.05f).x(), 1e-5f);
        assertEquals(
                -0.25f,
                curve.modify(InputValue.of(-0.5f), 0.05f).x(),
                1e-5f,
                "a negative raised to a power must not become NaN or flip");
        assertEquals(1f, curve.modify(InputValue.of(1f), 0.05f).x(), 1e-5f, "full stays full");
    }

    /** Every built-in is reachable by id, or an asset cannot be loaded back. */
    @Test
    void everyBuiltInModifierIsRegistered() {
        for (String id : List.of(
                NegateModifier.ID,
                SwizzleModifier.ID,
                DeadZoneModifier.ID,
                ScalarModifier.ID,
                ScaleByDeltaTimeModifier.ID,
                SmoothModifier.ID,
                ResponseCurveModifier.ID)) {
            InputModifier created = InputModifiers.create(id);
            assertNotNull(created, id + " is not in the registry");
            assertEquals(id, created.id());
        }
    }
}
