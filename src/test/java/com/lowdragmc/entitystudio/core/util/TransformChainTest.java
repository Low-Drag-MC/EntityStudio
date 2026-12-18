package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link TransformChain}: links that compose back to the matrix, and a blend that goes round a joint. */
class TransformChainTest {

    private static Matrix4f arm(float shoulder, float elbow, Matrix4f[] joints) {
        joints[0] = new Matrix4f().translation(3f, 1f, -2f).rotateY(0.7f).scale(1.5f);
        joints[1] = new Matrix4f(joints[0]).translate(0f, 1.4f, 0f).rotateX(shoulder);
        joints[2] =
                new Matrix4f(joints[1]).translate(0f, 0f, -1f).rotateX(elbow).scale(1f, 0.5f, 2f);
        joints[3] = new Matrix4f(joints[2]).translate(0f, 0f, -0.9f);
        return joints[3];
    }

    private static TransformChain chainOf(Matrix4f[] joints) {
        TransformChain chain = new TransformChain();
        for (int i = 0; i < joints.length; i++) {
            chain.push(joints[i], i);
        }
        return chain;
    }

    @Test
    void theEndsOfABlendAreTheTwoMatricesExactly() {
        Matrix4f[] a = new Matrix4f[4];
        Matrix4f[] b = new Matrix4f[4];
        Matrix4f endA = arm(0.1f, 0.2f, a);
        Matrix4f endB = arm(1.9f, -0.4f, b);
        TransformChain from = chainOf(a);
        TransformChain to = chainOf(b);
        assertEquals(4, from.size());
        assertEquals(endA, from.blend(to, 0f, new Matrix4f()));
        assertEquals(endB, from.blend(to, 1f, new Matrix4f()));
        assertEquals(endA, from.matrix(new Matrix4f()));
    }

    @Test
    void theLinksComposeBackToTheMatrix() {
        Matrix4f[] a = new Matrix4f[4];
        Matrix4f end = arm(0.8f, 1.1f, a);
        TransformChain chain = chainOf(a);
        // a blend with itself part way composes every link again
        Matrix4f composed = chain.blend(chain, 0.37f, new Matrix4f());
        assertTrue(composed.equals(end, 1e-5f), composed + " vs " + end);
    }

    /** Halfway between two frames, each joint is halfway round, so the hand is on the circle its arm sweeps. */
    @Test
    void halfwayIsHalfwayRoundEachJoint() {
        Matrix4f[] a = new Matrix4f[4];
        Matrix4f[] b = new Matrix4f[4];
        Matrix4f[] truth = new Matrix4f[4];
        arm(0.2f, 0.3f, a);
        arm(1.6f, 0.9f, b);
        Matrix4f half = arm(0.9f, 0.6f, truth);
        Matrix4f blended = chainOf(a).blend(chainOf(b), 0.5f, new Matrix4f());
        Vector3f at = blended.getTranslation(new Vector3f());
        Vector3f expected = half.getTranslation(new Vector3f());
        assertTrue(at.distance(expected) < 1e-4f, at + " vs " + expected);
        Vector3f chord = a[3].getTranslation(new Vector3f()).lerp(b[3].getTranslation(new Vector3f()), 0.5f);
        assertTrue(chord.distance(expected) > 0.3f, "the line between the two cuts well inside the arc");
    }

    /** Two chains not built through the same links blend their whole matrices: still the ends exactly, never NaN. */
    @Test
    void chainsOfDifferentLinksBlendWhole() {
        Matrix4f[] a = new Matrix4f[4];
        Matrix4f[] b = new Matrix4f[4];
        Matrix4f endA = arm(0.2f, 0.3f, a);
        Matrix4f endB = arm(1.6f, 0.9f, b);
        TransformChain from = chainOf(a);
        TransformChain other = new TransformChain();
        other.push(b[0], 0).push(b[3], 99);
        assertNotEquals(from.key(), other.key());
        Matrix4f half = from.blend(other, 0.5f, new Matrix4f());
        assertTrue(half.isFinite());
        Vector3f expected = endA.getTranslation(new Vector3f()).lerp(endB.getTranslation(new Vector3f()), 0.5f);
        assertTrue(half.getTranslation(new Vector3f()).distance(expected) < 1e-4f);
        assertEquals(endB, from.blend(other, 1f, new Matrix4f()));
    }

    /**
     * A bone scaled to nothing (an animation hiding a part) has no inverse to take the next step from: the chain starts
     * again below it as one link, finite, and still ends where the matrix is.
     */
    @Test
    void belowABoneScaledToNothingTheChainStartsAgain() {
        Matrix4f hidden = new Matrix4f().translation(1f, 2f, 3f).scale(0f);
        Matrix4f below = new Matrix4f(hidden).translate(0f, 0f, -1f);
        TransformChain chain = new TransformChain()
                .push(new Matrix4f().translation(1f, 2f, 3f), 1)
                .push(hidden, 2)
                .push(below, 3);
        assertEquals(1, chain.size());
        TransformChain whole = new TransformChain().push(new Matrix4f().translation(1f, 2f, 3f), 1);
        assertNotEquals(whole.key(), chain.key(), "not the chain built in full through the same links");
        Matrix4f blended = chain.blend(chain, 0.5f, new Matrix4f());
        assertTrue(blended.isFinite());
        assertTrue(blended.equals(below, 1e-6f));
    }

    @Test
    void pastTheLongestChainItStartsAgainFromWhatItHas() {
        TransformChain chain = new TransformChain();
        Matrix4f m = new Matrix4f();
        for (int i = 0; i < TransformChain.MAX_LINKS + 5; i++) {
            m.translate(0f, 0.1f, 0f).rotate(new Quaternionf().rotationZ(0.01f));
            chain.push(m, i);
        }
        assertEquals(5, chain.size());
        assertEquals(m, chain.matrix(new Matrix4f()));
        assertTrue(chain.blend(chain, 0.5f, new Matrix4f()).equals(m, 1e-4f));
    }

    @Test
    void anEmptyChainIsIdentity() {
        TransformChain chain = new TransformChain();
        assertEquals(new Matrix4f(), chain.matrix(new Matrix4f()));
        chain.push(new Matrix4f().translation(1f, 0f, 0f), 5).clear();
        assertEquals(0, chain.size());
        assertEquals(0L, chain.key());
        assertEquals(new Matrix4f(), chain.matrix(new Matrix4f()));
    }
}
