package com.lowdragmc.entitystudio.core.rigvm.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import org.junit.jupiter.api.Test;

/**
 * The number nodes, each called as the method it is. What is expected is worked out here by hand or by the plain
 * arithmetic the node stands for, never read back from the node.
 */
class RigMathUnitsTest {

    private static final float EPS = 1e-6f;

    private static RigArray floats(float... values) {
        RigArray array = new RigArray(RigType.FLOAT);
        for (float value : values) {
            array.addFloat(value);
        }
        return array;
    }

    private static RigArray ints(int... values) {
        RigArray array = new RigArray(RigType.INT);
        for (int value : values) {
            array.addInt(value);
        }
        return array;
    }

    private static RigArray bools(boolean... values) {
        RigArray array = new RigArray(RigType.BOOL);
        for (boolean value : values) {
            array.addInt(value ? 1 : 0);
        }
        return array;
    }

    /** A clock a test sets. */
    private static final class Clock implements RigClock {
        float delta;

        @Override
        public float deltaTime() {
            return delta;
        }

        @Override
        public float absoluteTime() {
            return 0f;
        }
    }

    // ------------------------------------------------------------------------------------------------- floats

    @Test
    void theConstantsAreTheNumbersTheyAreNamedFor() {
        assertEquals(3.1415927f, RigMathUnits.pi(), EPS);
        assertEquals(1.5707964f, RigMathUnits.halfPi(), EPS);
        assertEquals(6.2831855f, RigMathUnits.twoPi(), EPS);
        assertEquals(2.7182817f, RigMathUnits.e(), EPS);
    }

    @Test
    void arithmeticOnNumbers() {
        assertEquals(5f, RigMathUnits.add(2f, 3f), EPS);
        assertEquals(-1f, RigMathUnits.subtract(2f, 3f), EPS);
        assertEquals(6f, RigMathUnits.multiply(2f, 3f), EPS);
        assertEquals(2.5f, RigMathUnits.divide(5f, 2f), EPS);
        assertEquals(0f, RigMathUnits.divide(5f, 0f), "nothing, not an infinity");
        assertEquals(1f, RigMathUnits.modulo(7f, 3f), EPS);
        assertEquals(-1f, RigMathUnits.modulo(-7f, 3f), EPS, "the sign is the first number's");
        assertEquals(0f, RigMathUnits.modulo(7f, 0f));
        assertEquals(0f, RigMathUnits.modulo(7f, -3f), "nothing unless the second number is above nothing");
        assertEquals(2f, RigMathUnits.min(2f, 3f));
        assertEquals(3f, RigMathUnits.max(2f, 3f));
        assertEquals(8f, RigMathUnits.pow(2f, 3f), EPS);
        assertEquals(3f, RigMathUnits.sqrt(9f), EPS);
        assertEquals(0f, RigMathUnits.sqrt(-9f), "nothing, not a not-a-number");
        assertEquals(-2f, RigMathUnits.negate(2f));
        assertEquals(2f, RigMathUnits.abs(-2f));
        assertEquals(0.75f, RigMathUnits.oneMinus(0.25f), EPS);
        assertEquals(7.389056f, RigMathUnits.exponential(2f), 1e-5f);
    }

    @Test
    void aNumberMadeWholeIsGivenBothAsANumberAndAsAWholeOne() {
        IntRef whole = new IntRef();
        assertEquals(-3f, RigMathUnits.floor(-2.5f, whole));
        assertEquals(-3, whole.value);
        assertEquals(-2f, RigMathUnits.ceil(-2.5f, whole));
        assertEquals(-2, whole.value);
        assertEquals(3f, RigMathUnits.round(2.5f, whole), "halfway goes up");
        assertEquals(3, whole.value);
        assertEquals(-2f, RigMathUnits.round(-2.5f, whole), "and up is towards the larger number");
        assertEquals(-2, whole.value);
        assertEquals(2f, RigMathUnits.round(2.4f, whole));
        assertEquals(-3, RigMathUnits.toInt(-2.5f), "the whole number at or below");
        assertEquals(2, RigMathUnits.toInt(2.9f));
    }

    @Test
    void theSignOfNothingCountsAsAbove() {
        assertEquals(-1f, RigMathUnits.sign(-0.5f));
        assertEquals(1f, RigMathUnits.sign(0.5f));
        assertEquals(1f, RigMathUnits.sign(0f));
    }

    @Test
    void keepingANumberInARange() {
        assertEquals(1f, RigMathUnits.clamp(5f, 0f, 1f));
        assertEquals(0f, RigMathUnits.clamp(-5f, 0f, 1f));
        assertEquals(0.5f, RigMathUnits.clamp(0.5f, 0f, 1f));
        // going round: 1.5 past a range of -1 to 1 comes in half a unit above its start
        assertEquals(-0.5f, RigMathUnits.wrap(1.5f, -1f, 1f), EPS);
        assertEquals(0.5f, RigMathUnits.wrap(-1.5f, -1f, 1f), EPS);
        assertEquals(0.25f, RigMathUnits.wrap(0.25f, -1f, 1f), EPS);
        assertEquals(1f, RigMathUnits.wrap(1f, -1f, 1f), EPS, "the end of the range stays the end");
        assertEquals(350f, RigMathUnits.wrap(-370f, 0f, 360f), 1e-3f);
        assertEquals(10f, RigMathUnits.wrap(730f, 0f, 360f), 1e-3f);
        assertEquals(2f, RigMathUnits.wrap(7f, 2f, 2f), "a range with no width is its end");
    }

    @Test
    void aNumberBetweenTwoAndANumberFromOneRangeInAnother() {
        assertEquals(2.5f, RigMathUnits.lerp(2f, 4f, 0.25f), EPS);
        assertEquals(6f, RigMathUnits.lerp(2f, 4f, 2f), EPS, "not limited to between them");
        // 5 is a quarter of the way from 0 to 20; a quarter of the way from 100 to 200 is 125
        assertEquals(125f, RigMathUnits.remap(5f, 0f, 20f, 100f, 200f, false), EPS);
        assertEquals(250f, RigMathUnits.remap(30f, 0f, 20f, 100f, 200f, false), EPS);
        assertEquals(200f, RigMathUnits.remap(30f, 0f, 20f, 100f, 200f, true), EPS);
        assertEquals(100f, RigMathUnits.remap(5f, 3f, 3f, 100f, 200f, false), EPS, "a source with no width");
    }

    @Test
    void comparingNumbers() {
        assertTrue(RigMathUnits.greater(3f, 2f));
        assertFalse(RigMathUnits.greater(2f, 2f));
        assertTrue(RigMathUnits.less(2f, 3f));
        assertFalse(RigMathUnits.less(2f, 2f));
        assertTrue(RigMathUnits.greaterEqual(2f, 2f));
        assertFalse(RigMathUnits.greaterEqual(1f, 2f));
        assertTrue(RigMathUnits.lessEqual(2f, 2f));
        assertFalse(RigMathUnits.lessEqual(3f, 2f));
        assertTrue(RigMathUnits.isNearlyZero(0.001f, 0.01f));
        assertFalse(RigMathUnits.isNearlyZero(0.001f, 0f), "with no tolerance given, next to none");
        assertTrue(RigMathUnits.isNearlyZero(0f, 0f));
        assertTrue(RigMathUnits.isNearlyEqual(1f, 1.05f, 0.1f));
        assertFalse(RigMathUnits.isNearlyEqual(1f, 1.05f, 0.01f));
    }

    @Test
    void anglesAreInRadians() {
        assertEquals(180f, RigMathUnits.degrees((float) Math.PI), 1e-4f);
        assertEquals((float) Math.PI, RigMathUnits.radians(180f), EPS);
        assertEquals(1f, RigMathUnits.sin((float) (Math.PI / 2)), EPS);
        assertEquals(0.5f, RigMathUnits.cos((float) (Math.PI / 3)), EPS);
        assertEquals(1f, RigMathUnits.tan((float) (Math.PI / 4)), EPS);
        assertEquals((float) (Math.PI / 6), RigMathUnits.asin(0.5f), EPS);
        assertEquals((float) (Math.PI / 3), RigMathUnits.acos(0.5f), EPS);
        assertEquals(0f, RigMathUnits.asin(1.5f), "no sine is 1.5");
        assertEquals(0f, RigMathUnits.acos(-1.5f));
        assertEquals((float) (Math.PI / 4), RigMathUnits.atan(1f), EPS);
        // the first number is how far up, the second how far along: straight up is a quarter turn
        assertEquals((float) (Math.PI / 2), RigMathUnits.atan2(1f, 0f), EPS);
        assertEquals((float) Math.PI, RigMathUnits.atan2(0f, -1f), EPS);
    }

    @Test
    void theAnglesOfATriangleFromItsSides() {
        FloatRef alpha = new FloatRef();
        FloatRef beta = new FloatRef();
        FloatRef gamma = new FloatRef();
        BoolRef valid = new BoolRef();
        // a 3-4-5 triangle: the angle opposite 5 is a right angle
        RigMathUnits.lawOfCosine(3f, 4f, 5f, alpha, beta, gamma, valid);
        assertTrue(valid.value);
        assertEquals((float) Math.atan2(3, 4), alpha.value, 1e-5f, "opposite the side of 3");
        assertEquals((float) Math.atan2(4, 3), beta.value, 1e-5f, "opposite the side of 4");
        assertEquals((float) (Math.PI / 2), gamma.value, 1e-5f);
        RigMathUnits.lawOfCosine(1f, 1f, 5f, alpha, beta, gamma, valid);
        assertFalse(valid.value, "two sides of 1 do not reach across 5");
        assertEquals(0f, alpha.value + beta.value + gamma.value);
        RigMathUnits.lawOfCosine(0f, 1f, 1f, alpha, beta, gamma, valid);
        assertFalse(valid.value);
    }

    @Test
    void theSumAndTheMeanOfAnArrayOfNumbers() {
        assertEquals(7.5f, RigMathUnits.arraySum(floats(1f, 2.5f, 4f)), EPS);
        assertEquals(2.5f, RigMathUnits.arrayAverage(floats(1f, 2.5f, 4f)), EPS);
        assertEquals(0f, RigMathUnits.arraySum(floats()));
        assertEquals(0f, RigMathUnits.arrayAverage(floats()), "nothing, not a not-a-number");
    }

    // --------------------------------------------------------------------------------------------- whole numbers

    @Test
    void arithmeticOnWholeNumbers() {
        assertEquals(5, RigMathUnits.addInt(2, 3));
        assertEquals(-1, RigMathUnits.subtractInt(2, 3));
        assertEquals(6, RigMathUnits.multiplyInt(2, 3));
        assertEquals(3, RigMathUnits.divideInt(7, 2));
        assertEquals(0, RigMathUnits.divideInt(7, 0));
        assertEquals(1, RigMathUnits.moduloInt(7, 3));
        assertEquals(-1, RigMathUnits.moduloInt(-7, 3));
        assertEquals(0, RigMathUnits.moduloInt(7, 0));
        assertEquals(0, RigMathUnits.moduloInt(7, -3));
        assertEquals(2, RigMathUnits.minInt(2, 3));
        assertEquals(3, RigMathUnits.maxInt(2, 3));
        assertEquals(-2, RigMathUnits.negateInt(2));
        assertEquals(2, RigMathUnits.absInt(-2));
        assertEquals(7f, RigMathUnits.toFloat(7));
        assertEquals(-1, RigMathUnits.signInt(-4));
        assertEquals(1, RigMathUnits.signInt(0));
        assertEquals(3, RigMathUnits.clampInt(7, 0, 3));
        assertEquals(0, RigMathUnits.clampInt(-7, 0, 3));
    }

    @Test
    void aWholeNumberToAWholePower() {
        assertEquals(1024, RigMathUnits.powInt(2, 10));
        assertEquals(-27, RigMathUnits.powInt(-3, 3));
        assertEquals(1, RigMathUnits.powInt(5, 0));
        assertEquals(0, RigMathUnits.powInt(2, -1), "a half, which as a whole number is nothing");
        assertEquals(1, RigMathUnits.powInt(1, -5));
        assertEquals(-1, RigMathUnits.powInt(-1, -3), "one over minus one, three times over");
        assertEquals(1, RigMathUnits.powInt(-1, -4));
        assertEquals(Integer.MAX_VALUE, RigMathUnits.powInt(0, -1));
    }

    @Test
    void comparingWholeNumbers() {
        assertTrue(RigMathUnits.greaterInt(3, 2));
        assertFalse(RigMathUnits.greaterInt(2, 2));
        assertTrue(RigMathUnits.lessInt(2, 3));
        assertFalse(RigMathUnits.lessInt(2, 2));
        assertTrue(RigMathUnits.greaterEqualInt(2, 2));
        assertFalse(RigMathUnits.greaterEqualInt(1, 2));
        assertTrue(RigMathUnits.lessEqualInt(2, 2));
        assertFalse(RigMathUnits.lessEqualInt(3, 2));
    }

    @Test
    void theSumAndTheMeanOfAnArrayOfWholeNumbers() {
        assertEquals(8, RigMathUnits.arraySumInt(ints(1, 3, 4)));
        assertEquals(2, RigMathUnits.arrayAverageInt(ints(1, 3, 4)), "eight thirds, as a whole number");
        assertEquals(0, RigMathUnits.arrayAverageInt(ints()));
    }

    @Test
    void aWholeNumberAsTextWithZeroesInFront() {
        assertEquals("13", RigMathUnits.intToString(13, 0));
        assertEquals("00013", RigMathUnits.intToString(13, 5));
        assertEquals("12345", RigMathUnits.intToString(12345, 3), "never cut short");
        assertEquals("00000013", RigMathUnits.intToString(13, 20), "no more than eight digits are made");
        assertEquals("-13", RigMathUnits.intToString(-13, 5), "a number below nothing is left as it is");
    }

    // ------------------------------------------------------------------------------------------------ yes and no

    @Test
    void theLogicOfYesAndNo() {
        assertTrue(RigMathUnits.constTrue());
        assertFalse(RigMathUnits.constFalse());
        assertFalse(RigMathUnits.not(true));
        assertTrue(RigMathUnits.and(true, true));
        assertFalse(RigMathUnits.and(true, false));
        assertFalse(RigMathUnits.nand(true, true));
        assertTrue(RigMathUnits.nand(true, false));
        assertTrue(RigMathUnits.or(false, true));
        assertFalse(RigMathUnits.or(false, false));
        assertEquals(1f, RigMathUnits.boolToFloat(true));
        assertEquals(0f, RigMathUnits.boolToFloat(false));
        assertEquals(1, RigMathUnits.boolToInt(true));
        assertEquals(0, RigMathUnits.boolToInt(false));
    }

    @Test
    void anyAndAllOfAnArrayOfAnswers() {
        BoolRef empty = new BoolRef();
        assertTrue(RigMathUnits.any(bools(false, true, false), empty));
        assertFalse(empty.value);
        assertFalse(RigMathUnits.any(bools(false, false), empty));
        assertFalse(RigMathUnits.any(bools(), empty));
        assertTrue(empty.value);
        assertTrue(RigMathUnits.all(bools(true, true), empty));
        assertFalse(RigMathUnits.all(bools(true, false), empty));
        assertTrue(RigMathUnits.all(bools(), empty), "every one of none is");
        assertTrue(empty.value);
    }

    @Test
    void toggledIsSoOnlyWhenTheAnswerHasChangedSinceItWasLastAsked() {
        RigMathUnits.ToggledState state = new RigMathUnits.ToggledState();
        assertFalse(RigMathUnits.toggled(true, state), "not the first time, whatever it is given");
        assertFalse(RigMathUnits.toggled(true, state));
        assertTrue(RigMathUnits.toggled(false, state));
        assertFalse(RigMathUnits.toggled(false, state));
        assertTrue(RigMathUnits.toggled(true, state));
    }

    @Test
    void flipFlopTurnsOverEachTimeItsDurationHasGoneBy() {
        RigMathUnits.FlipFlopState state = new RigMathUnits.FlipFlopState();
        Clock clock = new Clock();
        clock.delta = 0.1f;
        // starts as it is told to, and stays so for 0.25 seconds: three calls of 0.1, the third running over
        assertTrue(RigMathUnits.flipFlop(true, 0.25f, state, clock));
        assertTrue(RigMathUnits.flipFlop(true, 0.25f, state, clock));
        assertTrue(RigMathUnits.flipFlop(true, 0.25f, state, clock));
        assertFalse(RigMathUnits.flipFlop(true, 0.25f, state, clock));
        assertFalse(RigMathUnits.flipFlop(true, 0.25f, state, clock));
        assertFalse(RigMathUnits.flipFlop(true, 0.25f, state, clock));
        assertTrue(RigMathUnits.flipFlop(true, 0.25f, state, clock));

        RigMathUnits.FlipFlopState other = new RigMathUnits.FlipFlopState();
        assertFalse(RigMathUnits.flipFlop(false, 1f, other, clock), "and starts the other way when told to");
    }

    @Test
    void onceIsSoForItsDurationFromTheFirstTimeItIsAskedAndNeverAgain() {
        Clock clock = new Clock();
        clock.delta = 0.1f;
        RigMathUnits.OnceState state = new RigMathUnits.OnceState();
        assertTrue(RigMathUnits.once(0f, state, clock), "with no duration, the one time");
        assertFalse(RigMathUnits.once(0f, state, clock));
        assertFalse(RigMathUnits.once(0f, state, clock));

        RigMathUnits.OnceState longer = new RigMathUnits.OnceState();
        // 0.25 seconds at 0.1 a call: so for three calls
        assertTrue(RigMathUnits.once(0.25f, longer, clock));
        assertTrue(RigMathUnits.once(0.25f, longer, clock));
        assertTrue(RigMathUnits.once(0.25f, longer, clock));
        assertFalse(RigMathUnits.once(0.25f, longer, clock));
        assertFalse(RigMathUnits.once(0.25f, longer, clock));
    }
}
