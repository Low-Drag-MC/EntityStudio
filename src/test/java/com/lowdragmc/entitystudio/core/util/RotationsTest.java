package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The rotation read off a bone matrix stays finite when an animation scales the bone to nothing. */
class RotationsTest {

    private static final Quaternionf TURN = new Quaternionf().rotationAxis(0.7f, new Vector3f(1, 2, 3).normalize());

    private static void assertSameTurn(Quaternionf expected, Quaternionf actual) {
        assertTrue(Float.isFinite(actual.x) && Float.isFinite(actual.w), "finite: " + actual);
        assertEquals(1, Math.abs(expected.dot(actual)), 1e-5, expected + " vs " + actual);
    }

    @Test
    void aScaledMatrixGivesJomlsTurn() {
        Matrix4f m = new Matrix4f().translation(1, 2, 3).rotate(TURN).scale(2, 0.5f, 3);
        assertSameTurn(m.getUnnormalizedRotation(new Quaternionf()), Rotations.of(m, new Quaternionf()));
        assertSameTurn(TURN, Rotations.of(m, new Quaternionf()));
    }

    @Test
    void scaledToNothingIsNoTurn() {
        // what the snow sword's special leaves on every bone for half a second, where JOML's answer is NaN
        Matrix4f m = new Matrix4f().translation(1, 2, 3).rotate(TURN).scale(0);
        assertTrue(Float.isNaN(m.getUnnormalizedRotation(new Quaternionf()).w));
        assertSameTurn(new Quaternionf(), Rotations.of(m, new Quaternionf()));
        Quaterniond d = Rotations.of(new Matrix4d(m), new Quaterniond());
        assertTrue(Double.isFinite(d.w) && Math.abs(d.w) > 0.99999, d.toString());
        assertSameTurn(new Quaternionf(), Rotations.of(new Matrix4d(m), new Quaternionf()));
    }

    @Test
    void oneAxisScaledAwayKeepsTheTurn() {
        for (int axis = 0; axis < 3; axis++) {
            Matrix4f m =
                    new Matrix4f().rotate(TURN).scale(axis == 0 ? 0 : 1.5f, axis == 1 ? 0 : 0.5f, axis == 2 ? 0 : 2);
            assertSameTurn(TURN, Rotations.of(m, new Quaternionf()));
        }
    }

    @Test
    void oneAxisLeftTurnsOntoIt() {
        Matrix4f m = new Matrix4f().rotate(TURN).scale(0, 2, 0);
        Quaternionf turn = Rotations.of(m, new Quaternionf());
        Vector3f up = turn.transform(new Vector3f(0, 1, 0));
        Vector3f expected = TURN.transform(new Vector3f(0, 1, 0));
        assertEquals(0, up.distance(expected), 1e-5, up + " vs " + expected);
    }
}
