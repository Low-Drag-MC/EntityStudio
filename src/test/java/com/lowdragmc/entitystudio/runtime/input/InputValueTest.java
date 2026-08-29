package com.lowdragmc.entitystudio.runtime.input;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The value type's two rules: narrowing, and a magnitude that respects the type. */
class InputValueTest {

    /**
     * ⚠️ Narrowing <b>zeroes</b> the dropped components rather than leaving them.
     *
     * <p>Load-bearing because a modifier may write a component the action's type does not use — a
     * swizzle is exactly that — and the next step in the chain would then work on a number nothing
     * downstream will ever read.
     */
    @Test
    void narrowingClearsWhatTheTypeDoesNotHave() {
        InputValue narrowed = InputValue.of(1f, 2f, 3f).as(InputValueType.AXIS1);
        assertEquals(1f, narrowed.x(), 0f);
        assertEquals(0f, narrowed.y(), 0f);
        assertEquals(0f, narrowed.z(), 0f);
    }

    /**
     * ⚠️ The magnitude counts only the components the type has.
     *
     * <p>A 1D value carrying rubbish in {@code y} must not read as actuated because of it — and
     * rubbish is possible, since the components are only cleared on a conversion.
     */
    @Test
    void magnitudeIgnoresComponentsTheTypeDoesNotHave() {
        InputValue oneD = new InputValue(0f, 5f, 5f, InputValueType.AXIS1);
        assertEquals(0f, oneD.magnitude(), 1e-6f);
        assertFalse(oneD.isNonZero());

        InputValue twoD = new InputValue(3f, 4f, 99f, InputValueType.AXIS2);
        assertEquals(5f, twoD.magnitude(), 1e-5f, "3-4-5, and the third component stays out of it");
    }

    @Test
    void aBooleanIsOneOrZero() {
        assertTrue(InputValue.of(true).isNonZero());
        assertFalse(InputValue.of(false).isNonZero());
        assertEquals(1f, InputValue.of(true).magnitude(), 0f);
    }
}
