package com.lowdragmc.entitystudio.core.ik;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The leg chain — Unreal's {@code FIKChain} — link by link. */
class IKChainTest {

    private static final float EPS = 1e-3f;
    private static final Vector3f NO_HINGE = new Vector3f();
    private static final Vector3f HINGE_X = new Vector3f(1f, 0f, 0f);

    /** foot, knee, hip — a leg hanging straight down from (0,1,0), the knee pushed forward by {@code bend}. */
    private static Vector3f[] leg(float bend) {
        return new Vector3f[] {new Vector3f(0f, 0f, 0f), new Vector3f(0f, 0.5f, bend), new Vector3f(0f, 1f, 0f)};
    }

    private static float lengthsOf(IKChain chain) {
        float total = 0f;
        for (int i = 0; i < chain.numLinks() - 1; i++) {
            total += chain.location(i).distance(chain.location(i + 1));
        }
        return total;
    }

    @Test
    void threeLinksReachAGoalWithTheKneeOnTheBentSide() {
        IKChain chain = new IKChain();
        Vector3f[] links = leg(0.05f);
        float upper = links[2].distance(links[1]);
        float lower = links[1].distance(links[0]);
        chain.initialize(links, 3, NO_HINGE, false, 15f);
        // ⚠️ sideways, not forward: a goal in front of the knee's lean puts the reach line in front
        // of the knee, and the knee then bends BACK — which is right, and not what this test is about
        Vector3f goal = new Vector3f(0.3f, 0.2f, 0f);
        chain.reachTarget(goal, 1e-3f, 12, 1f, 1f);
        assertEquals(0f, chain.location(0).distance(goal), EPS, "the foot is on the goal");
        assertEquals(upper, chain.location(1).distance(chain.location(2)), EPS, "hip→knee kept its length");
        assertEquals(lower, chain.location(0).distance(chain.location(1)), EPS, "knee→foot too");
        assertTrue(chain.location(1).z > 0.05f, "the knee bent forward, where it already leaned: " + chain.location(1));
    }

    /**
     * ⭐ The remembered bend: a leg too straight to say which way it bends reuses the direction it
     * last bent in — Unreal's way of keeping the animator's pole vector without asking for one.
     */
    @Test
    void aStraightLegReusesTheBendItRemembers() {
        IKChain chain = new IKChain();
        // a frame with a real bend (the knee leans forward of a straight-down reach), remembered
        chain.initialize(leg(0.1f), 3, HINGE_X, false, 15f);
        chain.reachTarget(new Vector3f(0f, 0.2f, 0f), 1e-3f, 12, 1f, 1f);
        assertTrue(chain.location(1).z > 0f, "the knee bent forward: " + chain.location(1));
        // then a perfectly straight leg asked to shorten: without the memory the knee would stay on the line
        chain.initialize(leg(0f), 3, HINGE_X, false, 15f);
        chain.reachTarget(new Vector3f(0f, 0.2f, 0f), 1e-3f, 12, 1f, 1f);
        assertEquals(0f, chain.location(0).distance(new Vector3f(0f, 0.2f, 0f)), EPS);
        assertTrue(chain.location(1).z > 0.1f, "the knee went forward, as it did last time: " + chain.location(1));

        // the control: no hinge axis, no memory — the straight leg has nowhere to bend
        IKChain forgetful = new IKChain();
        forgetful.initialize(leg(0.1f), 3, NO_HINGE, false, 15f);
        forgetful.reachTarget(new Vector3f(0f, 0.2f, 0f), 1e-3f, 12, 1f, 1f);
        forgetful.initialize(leg(0f), 3, NO_HINGE, false, 15f);
        forgetful.reachTarget(new Vector3f(0f, 0.2f, 0f), 1e-3f, 12, 1f, 1f);
        assertEquals(
                0f,
                Math.abs(forgetful.location(1).z) + Math.abs(forgetful.location(1).x),
                EPS,
                "the knee stays on the line");
    }

    @Test
    void twoLinksOrAGoalOutOfReachLieStraightTowardsIt() {
        IKChain two = new IKChain();
        two.initialize(new Vector3f[] {new Vector3f(0f, 0f, 0f), new Vector3f(0f, 1f, 0f)}, 2, NO_HINGE, false, 15f);
        two.reachTarget(new Vector3f(1f, 1f, 0f), 1e-3f, 12, 1f, 1f);
        assertVector(1f, 1f, 0f, two.location(0), "two links: the whole length along the goal's direction");

        IKChain far = new IKChain();
        far.initialize(leg(0f), 3, NO_HINGE, false, 15f);
        far.reachTarget(new Vector3f(0f, -2f, 0f), 1e-3f, 12, 1f, 1f);
        assertVector(0f, 0f, 0f, far.location(0), "out of reach: fully extended towards it");
        assertVector(0f, 0.5f, 0f, far.location(1));
    }

    @Test
    void softIKStopsShortOfFullExtension() {
        IKChain chain = new IKChain();
        chain.initialize(leg(0.1f), 3, NO_HINGE, false, 15f);
        chain.reachTarget(new Vector3f(0f, 0f, 0f), 1e-3f, 12, 0.9f, 1f); // a goal at exactly full reach
        float reach = chain.location(0).distance(chain.location(2));
        assertTrue(reach < 1f && reach > 0.9f, "the foot stops in the soft zone: " + reach);
        assertTrue(chain.location(1).z > 0.01f, "so the knee keeps a bend: " + chain.location(1));
    }

    @Test
    void fourLinksReachByFabrikAndKeepTheirLengths() {
        Vector3f[] links = {
            new Vector3f(0f, 0f, 0f),
            new Vector3f(0f, 0.3f, 0.02f),
            new Vector3f(0f, 0.6f, 0.04f),
            new Vector3f(0f, 1f, 0f)
        };
        IKChain chain = new IKChain();
        chain.initialize(links, 4, NO_HINGE, false, 15f);
        float lengths = lengthsOf(chain);
        Vector3f goal = new Vector3f(0.2f, 0.3f, 0.2f);
        chain.reachTarget(goal, 1e-3f, 24, 1f, 1f);
        assertEquals(0f, chain.location(0).distance(goal), 5e-3f, "reached: " + chain.location(0));
        assertVector(0f, 1f, 0f, chain.location(3), "the root stayed home");
        assertEquals(lengths, lengthsOf(chain), 1e-3f, "no link changed length");
    }

    /**
     * A goal right under the hip that the chain can only reach by folding: with a limit of 80° it
     * must stay open and fall short; without one it folds and reaches. Both halves, so a limit that
     * does nothing cannot pass — a chain of this shape folds to 30°-ish angles on its own, which is
     * why the minimum here is steep.
     */
    @Test
    void theRotationLimitKeepsAFoldedLegOpen() {
        Vector3f goal = new Vector3f(0f, 0.9f, 0.05f);
        IKChain limited = new IKChain();
        limited.initialize(zigzag(), 4, NO_HINGE, true, 80f);
        limited.reachTarget(goal, 1e-3f, 24, 1f, 1f);
        assertTrue(
                smallestAngle(limited) >= 79f, "every joint stays at least 80° open: " + smallestAngle(limited) + "°");
        assertTrue(limited.location(0).distance(goal) > 0.05f, "and so the foot cannot reach: " + limited.location(0));

        IKChain free = new IKChain();
        free.initialize(zigzag(), 4, NO_HINGE, false, 80f);
        free.reachTarget(goal, 1e-3f, 24, 1f, 1f);
        assertTrue(smallestAngle(free) < 79f, "without the limit the chain folds: " + smallestAngle(free) + "°");
        assertEquals(0f, free.location(0).distance(goal), 5e-3f, "and reaches");
    }

    private static Vector3f[] zigzag() {
        return new Vector3f[] {
            new Vector3f(0f, 0f, 0f),
            new Vector3f(0f, 0.3f, 0.02f),
            new Vector3f(0f, 0.6f, 0.04f),
            new Vector3f(0f, 1f, 0f)
        };
    }

    /** The smallest angle between a link's two neighbours, in degrees: 180 is straight, 0 is folded flat. */
    private static float smallestAngle(IKChain chain) {
        float smallest = 180f;
        for (int i = 1; i < chain.numLinks() - 1; i++) {
            Vector3f toChild =
                    new Vector3f(chain.location(i - 1)).sub(chain.location(i)).normalize();
            Vector3f toParent =
                    new Vector3f(chain.location(i + 1)).sub(chain.location(i)).normalize();
            float angle = (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, toChild.dot(toParent)))));
            smallest = Math.min(smallest, angle);
        }
        return smallest;
    }

    @Test
    void aTwistOffsetTurnsTheMiddleLinksAboutTheFootToHipLine() {
        IKChain chain = new IKChain();
        chain.initialize(leg(0.2f), 3, NO_HINGE, false, 15f);
        chain.applyTwistOffset(90f);
        assertVector(0f, 0f, 0f, chain.location(0), "the foot does not move");
        assertVector(0f, 1f, 0f, chain.location(2), "nor the hip");
        // the knee's forward lean is now sideways
        assertEquals(0.2f, Math.abs(chain.location(1).x), EPS, "the knee turned a quarter: " + chain.location(1));
        assertEquals(0f, chain.location(1).z, EPS);
    }

    private static void assertVector(float x, float y, float z, Vector3f actual) {
        assertVector(x, y, z, actual, "");
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }
}
