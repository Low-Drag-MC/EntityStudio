package com.lowdragmc.entitystudio.core.skeleton;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Golden-data tests for {@link LocalPose#blendWith}/{@link LocalPose#blendPerJoint} and {@link PosePool}. */
public class PoseBlendTest {

    private static final float EPS = 1e-5f;

    private static LocalPose pose(int size) {
        return new LocalPose(size);
    }

    @Test
    void blendEndpointsKeepAndCopy() {
        LocalPose a = pose(1);
        a.setTranslation(0, 1, 2, 3);
        a.setScale(0, 2, 2, 2);
        LocalPose b = pose(1);
        b.setTranslation(0, 5, 6, 7);
        b.setScale(0, 4, 4, 4);

        LocalPose dest = pose(1);
        dest.copyFrom(a);
        dest.blendWith(b, 0f);
        assertEquals(1f, dest.tx(0), EPS);
        assertEquals(2f, dest.sx(0), EPS);

        dest.copyFrom(a);
        dest.blendWith(b, 1f);
        assertEquals(5f, dest.tx(0), EPS);
        assertEquals(7f, dest.tz(0), EPS);
        assertEquals(4f, dest.sy(0), EPS);
    }

    @Test
    void translationAndScaleLerpMidpoint() {
        LocalPose a = pose(1);
        a.setTranslation(0, 0, 0, 0);
        a.setScale(0, 1, 1, 1);
        LocalPose b = pose(1);
        b.setTranslation(0, 2, 4, -6);
        b.setScale(0, 3, 5, 7);

        a.blendWith(b, 0.5f);
        assertEquals(1f, a.tx(0), EPS);
        assertEquals(2f, a.ty(0), EPS);
        assertEquals(-3f, a.tz(0), EPS);
        assertEquals(2f, a.sx(0), EPS);
        assertEquals(3f, a.sy(0), EPS);
        assertEquals(4f, a.sz(0), EPS);
    }

    @Test
    void rotationNlerpMidpointIsNormalized() {
        // identity → 90° about Z; nlerp midpoint normalized == 45° about Z (chord midpoint is exact here)
        LocalPose a = pose(1); // identity rotation
        LocalPose b = pose(1);
        float h = (float) Math.sqrt(0.5); // sin/cos 45° → quat of 90° about Z
        b.setRotation(0, 0, 0, h, h);

        a.blendWith(b, 0.5f);
        assertEquals(0f, a.rx(0), EPS);
        assertEquals(0f, a.ry(0), EPS);
        assertEquals(0.3826834f, a.rz(0), EPS); // sin(22.5°)
        assertEquals(0.9238795f, a.rw(0), EPS); // cos(22.5°)
        float len = a.rx(0) * a.rx(0) + a.ry(0) * a.ry(0) + a.rz(0) * a.rz(0) + a.rw(0) * a.rw(0);
        assertEquals(1f, len, EPS);
    }

    @Test
    void rotationHemisphereCorrection() {
        // -q represents the same rotation; blending must negate it and land on the same result
        LocalPose a = pose(1);
        LocalPose b = pose(1);
        float h = (float) Math.sqrt(0.5);
        b.setRotation(0, 0, 0, -h, -h);

        a.blendWith(b, 0.5f);
        assertEquals(0.3826834f, a.rz(0), EPS);
        assertEquals(0.9238795f, a.rw(0), EPS);
    }

    @Test
    void blendPerJointUsesIndependentWeights() {
        LocalPose a = pose(3);
        LocalPose b = pose(3);
        for (int i = 0; i < 3; i++) {
            b.setTranslation(i, 10, 0, 0);
        }

        a.blendPerJoint(b, new float[] {1f, 0f, 0.5f});
        assertEquals(10f, a.tx(0), EPS);
        assertEquals(0f, a.tx(1), EPS);
        assertEquals(5f, a.tx(2), EPS);
    }

    @Test
    void sizeMismatchRejected() {
        LocalPose a = pose(2);
        LocalPose b = pose(3);
        assertThrows(IllegalArgumentException.class, () -> a.blendWith(b, 0.5f));
        assertThrows(IllegalArgumentException.class, () -> a.blendPerJoint(pose(2), new float[3]));
    }

    @Test
    void posePoolReusesAndTracksBalance() {
        PosePool pool = new PosePool(4);
        LocalPose p1 = pool.borrow();
        LocalPose p2 = pool.borrow();
        assertNotSame(p1, p2);
        assertEquals(2, pool.outstanding());

        pool.release(p2);
        assertEquals(1, pool.outstanding());
        assertSame(p2, pool.borrow()); // LIFO reuse, no allocation
        pool.release(p2);
        pool.release(p1);
        assertEquals(0, pool.outstanding());
    }

    @Test
    void posePoolRejectsImbalanceAndWrongSize() {
        PosePool pool = new PosePool(4);
        LocalPose p = pool.borrow();
        assertThrows(IllegalStateException.class, () -> pool.release(pose(5)));
        pool.release(p);
        assertThrows(IllegalStateException.class, () -> pool.release(p));
    }
}
