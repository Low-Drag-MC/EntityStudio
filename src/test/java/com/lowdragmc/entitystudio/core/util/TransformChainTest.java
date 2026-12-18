package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    /** A body, a joint turned about x and mirrored along its own x, and a point off the joint's axis. */
    private static TransformChain mirrored(float turn, Matrix4f[] end) {
        Matrix4f body = new Matrix4f().translation(0f, 1f, 0f);
        Matrix4f joint = new Matrix4f(body).rotateX(turn).scale(-1f, 1f, 1f);
        end[0] = new Matrix4f(joint).translate(0.3f, 0f, -2f);
        return new TransformChain().push(body, 1).push(joint, 2).push(end[0], 3);
    }

    /**
     * A mirrored link turning right round: halfway between two frames it is halfway round, as an unmirrored one is. Its
     * turn is taken with the mirror set aside; taken straight, the turn of a mirrored matrix jumps about with the angle.
     */
    @Test
    void aMirroredLinkTurnsLikeAnyOther() {
        float worst = 0f;
        Matrix4f[] a = new Matrix4f[1];
        Matrix4f[] b = new Matrix4f[1];
        Matrix4f[] half = new Matrix4f[1];
        for (int degrees = 0; degrees < 360; degrees += 5) {
            float from = (float) Math.toRadians(degrees);
            float to = (float) Math.toRadians(degrees + 20);
            mirrored((from + to) / 2, half);
            Matrix4f blended = mirrored(from, a).blend(mirrored(to, b), 0.5f, new Matrix4f());
            assertNotNull(blended, "a turn of 20 degrees at " + degrees);
            worst = Math.max(
                    worst, blended.getTranslation(new Vector3f()).distance(half[0].getTranslation(new Vector3f())));
        }
        System.out.printf(
                "[TransformChain] a mirrored link turning right round, halfway: off by at most %.6f%n", worst);
        assertTrue(worst < 1e-4f, "halfway round, every angle: " + worst);
    }

    /** One link of the arm turned by {@code degrees} between two frames, the rest still. */
    private static TransformChain[] turnedBy(float degrees) {
        Matrix4f[] a = new Matrix4f[4];
        Matrix4f[] b = new Matrix4f[4];
        arm(0.2f, 0.3f, a);
        arm(0.2f + (float) Math.toRadians(degrees), 0.3f, b);
        return new TransformChain[] {chainOf(a), chainOf(b)};
    }

    /**
     * A link turning further than 120 degrees between two frames (a prop spinning fast, a frame that took long) cannot
     * be told from one turning the other way round: a slerp takes the short way, which past half a turn is backwards.
     * Not answered, so the trail draws its own line; below that, on the arc as ever. Past 240 the two frames look like a
     * small turn the other way, which nothing that sees only the frames can tell from one.
     */
    @Test
    void aLinkTurningTooFarBetweenTwoFramesIsNotGuessed() {
        Matrix4f[] truth = new Matrix4f[4];
        TransformChain[] hundred = turnedBy(100f);
        Matrix4f half = hundred[0].blend(hundred[1], 0.5f, new Matrix4f());
        assertNotNull(half, "100 degrees is answered");
        Vector3f expected = arm(0.2f + (float) Math.toRadians(50), 0.3f, truth).getTranslation(new Vector3f());
        assertTrue(half.getTranslation(new Vector3f()).distance(expected) < 1e-4f, "and on the arc");
        // 300 one way is 60 the other: two frames are all there is, and they cannot tell those apart
        for (float degrees : new float[] {130f, 200f, 230f}) {
            TransformChain[] turned = turnedBy(degrees);
            assertNull(turned[0].blend(turned[1], 0.5f, new Matrix4f()), degrees + " degrees is not");
            assertNotNull(turned[0].blend(turned[1], 0f, new Matrix4f()), "a frame's own still is");
            assertNotNull(turned[0].blend(turned[1], 1f, new Matrix4f()));
        }
        // nor two chains of different links whose whole matrices turned that far
        Matrix4f[] b = new Matrix4f[4];
        arm(0.2f + (float) Math.toRadians(200), 0.3f, b);
        TransformChain other = new TransformChain().push(b[0], 0).push(b[3], 99);
        assertNull(turnedBy(0f)[0].blend(other, 0.5f, new Matrix4f()));
    }

    /**
     * Two frames of a body a million blocks out, each measured from where the body was then: blended in the first
     * one's terms, where the second's origin is a small step away, so nothing is lost to the distance.
     */
    @Test
    void chainsMeasuredFromDifferentOriginsBlendInTheFirstOnesTerms() {
        double out = 1_000_000.3;
        TransformChain from = new TransformChain();
        from.clear(out, 64.0, -out);
        from.push(new Matrix4f(), 1).push(new Matrix4f().rotateY(0f).translate(0.5f, 0f, 0f), 2);
        TransformChain to = new TransformChain();
        to.clear(out + 0.75, 64.0, -out);
        to.push(new Matrix4f().rotateY(1f), 1).push(new Matrix4f().rotateY(1f).translate(0.5f, 0f, 0f), 2);
        Matrix4f half = from.blend(to, 0.5f, new Matrix4f());
        assertNotNull(half);
        Vector3f expected = new Vector3f(0.375f, 0f, 0f).add(new Vector3f(0.5f, 0f, 0f).rotateY(0.5f));
        assertTrue(
                half.getTranslation(new Vector3f()).distance(expected) < 1e-5f,
                half.getTranslation(new Vector3f()) + " vs " + expected);
        Vector3f whole = from.blend(to, 1f, new Matrix4f()).getTranslation(new Vector3f());
        Vector3f toWhole = new Vector3f(0.75f, 0f, 0f).add(new Vector3f(0.5f, 0f, 0f).rotateY(1f));
        assertTrue(whole.distance(toWhole) < 1e-6f, "the second frame exactly, in the first one's terms");
        assertEquals(out, from.originX());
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
