package com.lowdragmc.entitystudio.runtime.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.minebox3d.physics.MassData;
import java.util.Arrays;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** <b>UE's inertia conditioning</b>: Chaos's formula, worked by hand on the bodies it is for and the ones it leaves be. */
class InertiaConditioningTest {

    @Test
    void principalAxesOfATurnedTensorAreItsOwn() {
        Matrix3f turn = new Matrix3f().rotation(new Quaternionf().rotateXYZ(0.4f, -1.1f, 0.7f));
        Matrix3f tensor = new Matrix3f(turn).scale(2, 5, 9).mul(new Matrix3f(turn).transpose());
        Matrix3f axes = new Matrix3f();
        Vector3f moments = InertiaConditioning.principal(tensor, axes);

        float[] sorted = {moments.x, moments.y, moments.z};
        Arrays.sort(sorted);
        assertArrayEquals(new float[] {2, 5, 9}, sorted, 1e-4f);
        Matrix3f back =
                new Matrix3f(axes).scale(moments.x, moments.y, moments.z).mul(new Matrix3f(axes).transpose());
        for (int c = 0; c < 3; c++) {
            for (int r = 0; r < 3; r++) {
                assertEquals(tensor.get(c, r), back.get(c, r), 1e-4f, "rebuilt at " + c + ", " + r);
            }
        }
    }

    @Test
    void aBodyAsBigAsUesStableDistanceWithNoJointsOutsideIsLeftAlone() {
        // a 0.5 block cube of 1 kg: the worst arm's ratio is 1.5, under UE's 2.5 (a cube is not conditioned)
        float half = 0.25f, inertia = 1 * (4 * half * half) / 6;
        Vector3f scale = InertiaConditioning.inverseInertiaScale(1, new Vector3f(1 / inertia), new Vector3f(half));
        assertEquals(new Vector3f(1), scale);
        // and a body turning harder than 1 kg·m² about every axis is past UE's tolerance whatever its shape
        assertEquals(new Vector3f(1), InertiaConditioning.inverseInertiaScale(1, new Vector3f(0.5f), new Vector3f(3)));
    }

    @Test
    void aThinLinkHeldFarOutsideItsShapeTurnsMuchHarder() {
        // the belt chain's top link at 40 g: a 7.7 mm capsule 3 cm long along y, its joint 4.5 cm from its centre
        MassData data = new MassData().set(0.04f, 0, 0, 0);
        data.inertia.identity().scale(6.2e-6f, 1.14e-6f, 6.2e-6f);
        Vector3f min = new Vector3f(-0.0077f, -0.023f, -0.0077f), max = new Vector3f(0.0077f, 0.023f, 0.0077f);
        InertiaConditioning.apply(data, min, max, List.of(new Vector3f(0, -0.045f, 0), new Vector3f(0, 0.014f, 0)));

        // by hand: arms (0.0077, 0.045, 0.0077); allowed ratio 2.5 × 0.045 / 0.2 = 0.5625;
        // about x and z the worst is 0.045² × 0.04 / 6.2e-6 = 13.06, about y 0.0077² × 0.04 / 1.14e-6 = 2.08
        float across = 0.045f * 0.045f * 0.04f / 6.2e-6f, along = 0.0077f * 0.0077f * 0.04f / 1.14e-6f;
        float allowed = 2.5f * 0.045f / 0.2f;
        assertEquals(6.2e-6f * across / allowed, data.inertia.m00, 1e-8f, "about x: " + data.inertia.m00);
        assertEquals(1.14e-6f * along / allowed, data.inertia.m11, 1e-9f, "about its length: " + data.inertia.m11);
        assertEquals(data.inertia.m00, data.inertia.m22, 1e-9f);
        assertTrue(data.inertia.m00 > 20 * 6.2e-6f, "over twenty times harder to swing");
        assertEquals(0.04f, data.mass, "its mass left as it was");
    }

    @Test
    void conditioningKeepsTheBodysOwnAxes() {
        // a thin box turned off the body's axes: what is scaled is its principal moments, along its own axes
        Matrix3f turn = new Matrix3f().rotation(new Quaternionf().rotateZ(0.6f));
        MassData data = new MassData().set(0.05f, 0, 0, 0);
        data.inertia.set(new Matrix3f(turn).scale(2e-5f, 1e-6f, 2e-5f).mul(new Matrix3f(turn).transpose()));
        Vector3f along = turn.transform(new Vector3f(0, 1, 0));
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        for (int corner = 0; corner < 8; corner++) {
            Vector3f p = turn.transform(new Vector3f(
                    (corner & 1) == 0 ? -0.01f : 0.01f,
                    (corner & 2) == 0 ? -0.06f : 0.06f,
                    (corner & 4) == 0 ? -0.01f : 0.01f));
            min.min(p);
            max.max(p);
        }
        InertiaConditioning.apply(data, min, max, List.of(along.mul(0.08f, new Vector3f())));

        Matrix3f axes = new Matrix3f();
        Vector3f moments = InertiaConditioning.principal(data.inertia, axes);
        int least = moments.x <= moments.y && moments.x <= moments.z ? 0 : moments.y <= moments.z ? 1 : 2;
        Vector3f axis = axes.getColumn(least, new Vector3f());
        assertEquals(1, Math.abs(axis.dot(along)), 1e-4f, "its easiest axis is still its length: " + axis);
        assertTrue(moments.get(least) > 1e-6f, "and it is harder to turn about it than before: " + moments);
    }
}
