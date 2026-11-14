package com.lowdragmc.entitystudio.runtime.script;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The Interp To family in {@link MathLibrary} — Unreal's {@code FMath} bodies ({@code FInterpTo}, {@code VInterpTo},
 * {@code Vector2DInterpTo}, {@code RInterpTo} and their {@code ConstantTo} forms), each pinned where a port is easy to
 * get subtly wrong: where it gives up and jumps, which way round an angle goes, and what a constant rate does with the
 * last step.
 */
class MathLibraryInterpTest {

    private static final float EPS = 1e-5f;

    private static void assertVector(Vector3f expected, Vector3f actual) {
        assertEquals(expected.x, actual.x, EPS, "x of " + actual);
        assertEquals(expected.y, actual.y, EPS, "y of " + actual);
        assertEquals(expected.z, actual.z, EPS, "z of " + actual);
    }

    @Test
    void fInterpToGoesAPartOfWhatIsLeftAndJumpsWithNoSpeedOrNoGap() {
        assertEquals(5f, MathLibrary.fInterpTo(0f, 10f, 0.05f, 10f), EPS, "half the way at speed × dt = 0.5");
        assertEquals(10f, MathLibrary.fInterpTo(0f, 10f, 1f, 10f), EPS, "never past the target");
        assertEquals(10f, MathLibrary.fInterpTo(0f, 10f, 0.05f, 0f), "a speed of nothing jumps");
        assertEquals(0f, MathLibrary.fInterpTo(0f, 10f, -1f, 10f), "time running backwards moves nothing");
        assertEquals(10f, MathLibrary.fInterpTo(9.99999f, 10f, 0.05f, 1f), "a gap under SMALL_NUMBER squared is there");
    }

    @Test
    void fInterpToConstantStepsAtTheSpeedAndLandsOnTheTarget() {
        assertEquals(1f, MathLibrary.fInterpToConstant(0f, 10f, 0.05f, 20f), EPS);
        assertEquals(9f, MathLibrary.fInterpToConstant(10f, 0f, 0.05f, 20f), EPS, "down as well as up");
        assertEquals(10f, MathLibrary.fInterpToConstant(9.5f, 10f, 0.05f, 20f), EPS, "the last step is the rest");
    }

    @Test
    void vInterpToGoesAPartOfWhatIsLeftAndCallsAKindaSmallGapThere() {
        assertVector(
                new Vector3f(5f, 0f, 0f), MathLibrary.vInterpTo(new Vector3f(), new Vector3f(10f, 0f, 0f), 0.05f, 10f));
        // 0.005² is 2.5e-5: under KINDA_SMALL_NUMBER (1e-4), where FInterpTo's SMALL_NUMBER would still ease it
        assertVector(
                new Vector3f(0.005f, 0f, 0f),
                MathLibrary.vInterpTo(new Vector3f(), new Vector3f(0.005f, 0f, 0f), 0.05f, 1f));
        assertVector(
                new Vector3f(1f, 2f, 3f), MathLibrary.vInterpTo(new Vector3f(), new Vector3f(1f, 2f, 3f), 0.05f, 0f));
    }

    @Test
    void vInterpToConstantMovesAlongTheLineAndStaysPutWithNoSpeed() {
        assertVector(
                new Vector3f(0.6f, 0.8f, 0f),
                MathLibrary.vInterpToConstant(new Vector3f(), new Vector3f(3f, 4f, 0f), 0.1f, 10f));
        assertVector(new Vector3f(), MathLibrary.vInterpToConstant(new Vector3f(), new Vector3f(3f, 4f, 0f), 0.1f, 0f));
        assertVector(
                new Vector3f(3f, 4f, 0f),
                MathLibrary.vInterpToConstant(new Vector3f(2.5f, 4f, 0f), new Vector3f(3f, 4f, 0f), 0.1f, 10f));
    }

    @Test
    void theVector2DOnesAreTheVectorOnesInTwoAxes() {
        Vector2f eased = MathLibrary.vector2DInterpTo(new Vector2f(), new Vector2f(10f, 4f), 0.05f, 10f);
        assertEquals(5f, eased.x, EPS);
        assertEquals(2f, eased.y, EPS);
        Vector2f stepped = MathLibrary.vector2DInterpToConstant(new Vector2f(), new Vector2f(3f, 4f), 0.1f, 10f);
        assertEquals(0.6f, stepped.x, EPS);
        assertEquals(0.8f, stepped.y, EPS);
    }

    /** Each axis the short way round, and the answer folded back into (-180, 180]. */
    @Test
    void rInterpToTurnsTheShortWayAndFoldsTheResult() {
        // 170 to -150 is 40 degrees on, not 320 back: half of it lands on 190, which is -170
        assertVector(
                new Vector3f(0f, -170f, 0f),
                MathLibrary.rInterpTo(new Vector3f(0f, 170f, 0f), new Vector3f(0f, -150f, 0f), 0.05f, 10f));
        assertVector(
                new Vector3f(-5f, 0f, 10f),
                MathLibrary.rInterpTo(new Vector3f(0f, 0f, 20f), new Vector3f(-10f, 0f, 0f), 0.05f, 10f));
    }

    @Test
    void rInterpToHoldsWithNoTimeEvenAtNoSpeed() {
        // the zero-time test comes before the speed's: no time, no move, whatever the speed says
        assertVector(
                new Vector3f(0f, 30f, 0f),
                MathLibrary.rInterpTo(new Vector3f(0f, 30f, 0f), new Vector3f(0f, 90f, 0f), 0f, 0f));
        assertVector(
                new Vector3f(0f, 90f, 0f),
                MathLibrary.rInterpTo(new Vector3f(0f, 30f, 0f), new Vector3f(0f, 90f, 0f), 0.05f, 0f));
        // a full turn apart is no turn at all: the target as given, not the current
        assertVector(
                new Vector3f(0f, 370f, 0f),
                MathLibrary.rInterpTo(new Vector3f(0f, 10f, 0f), new Vector3f(0f, 370f, 0f), 0.05f, 10f));
    }

    @Test
    void rInterpToConstantStepsEachAxisAtMostTheSpeed() {
        assertVector(
                new Vector3f(25f, 175f, 0f),
                MathLibrary.rInterpToConstant(new Vector3f(30f, 170f, 0f), new Vector3f(0f, -150f, 0f), 0.05f, 100f));
        assertVector(
                new Vector3f(0f, -177f, 0f),
                MathLibrary.rInterpToConstant(new Vector3f(0f, 178f, 0f), new Vector3f(0f, -150f, 0f), 0.05f, 100f));
        assertVector(
                new Vector3f(0f, 5f, 0f),
                MathLibrary.rInterpToConstant(new Vector3f(0f, 2f, 0f), new Vector3f(0f, 5f, 0f), 0.05f, 100f));
    }
}
