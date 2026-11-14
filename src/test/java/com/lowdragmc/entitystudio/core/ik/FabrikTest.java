package com.lowdragmc.entitystudio.core.ik;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * FABRIK, against the algorithm Unreal ships ({@code AnimationCore::SolveFabrik}).
 *
 * <p>What a chain solver must get right is not "the tip ends up near the goal" (almost any wrong implementation
 * manages that) but that the bones keep their lengths while it happens. A stretching solver reaches a step by growing
 * a shin and passes every distance-to-goal assertion, so the tests here check the lengths too.
 */
class FabrikTest {

    private static final float EPS = 1e-3f;

    /** A straight chain along +X: {@code count} links, each {@code bone} apart, root at the origin. */
    private static Fabrik.Chain straight(int count, float bone) {
        Fabrik.Chain chain = new Fabrik.Chain();
        chain.add(new Vector3f(0f, 0f, 0f), 0f);
        for (int i = 1; i < count; i++) {
            chain.add(new Vector3f(bone * i, 0f, 0f), bone);
        }
        return chain;
    }

    private static void assertLengthsKept(Fabrik.Chain chain, float bone) {
        for (int i = 1; i < chain.count(); i++) {
            assertEquals(bone, chain.position(i).distance(chain.position(i - 1)), EPS, "bone " + i + " changed length");
        }
    }

    /** The ordinary case: a goal the chain can reach is reached, and no bone stretches. */
    @Test
    void aGoalWithinReachIsReached() {
        Fabrik.Chain chain = straight(5, 1f);
        Vector3f goal = new Vector3f(2f, 2f, 0f);

        assertTrue(Fabrik.solve(chain, goal, 0.01f, 30));

        assertEquals(0f, chain.position(4).distance(goal), 0.05f, "the tip should be on the goal");
        assertLengthsKept(chain, 1f);
        assertEquals(0f, chain.position(0).length(), EPS, "the root must not move");
    }

    /**
     * Out of reach lays the chain in a straight line and does not iterate. Unreal branches before the loop for this,
     * and it matters: iterating converges to the same line only after burning every iteration, the node's whole budget
     * on the frame a character lunges past its reach.
     */
    @Test
    void aGoalOutOfReachStraightensTheChain() {
        Fabrik.Chain chain = straight(4, 1f); // reach 3
        Vector3f goal = new Vector3f(0f, 10f, 0f);

        assertTrue(Fabrik.solve(chain, goal, 0.01f, 10));

        assertLengthsKept(chain, 1f);
        // every link on the line from the root to the goal, which here is +Y
        for (int i = 1; i < chain.count(); i++) {
            assertEquals(0f, chain.position(i).x, EPS);
            assertEquals(i, chain.position(i).y, EPS);
            assertEquals(0f, chain.position(i).z, EPS);
        }
    }

    /** A tip already on its goal is left alone — and says so, so the node can skip its own work. */
    @Test
    void aTipAlreadyOnTheGoalDoesNothing() {
        Fabrik.Chain chain = straight(4, 1f);
        assertFalse(Fabrik.solve(chain, new Vector3f(3f, 0f, 0f), 0.01f, 10));
        assertEquals(3f, chain.position(3).x, EPS);
    }

    /**
     * The convergence test is on the tip's parent, not the tip. The tip is pinned on the goal for the whole loop, so
     * its distance is zero by construction and a solver testing it exits after one iteration. This folds the chain
     * through 180°, which needs several.
     *
     * <p>The distance assertion catches it, not the length one: the backward pass restores every interior length and
     * the trailing fix-up puts the tip one bone from its parent, so a one-iteration solve still has perfect lengths.
     */
    @Test
    void theChainKeepsItsLengthsThroughAHardFold() {
        Fabrik.Chain chain = straight(6, 1f);
        Vector3f goal = new Vector3f(-1f, 1f, 0f); // behind the root

        assertTrue(Fabrik.solve(chain, goal, 0.001f, 40));

        assertLengthsKept(chain, 1f);
        assertEquals(0f, chain.position(5).distance(goal), 0.1f);
    }

    /** Bones of different lengths each keep their own. */
    @Test
    void unevenBonesKeepTheirOwnLengths() {
        Fabrik.Chain chain = new Fabrik.Chain();
        chain.add(new Vector3f(0f, 0f, 0f), 0f);
        chain.add(new Vector3f(2f, 0f, 0f), 2f);
        chain.add(new Vector3f(2.5f, 0f, 0f), 0.5f);
        chain.add(new Vector3f(5.5f, 0f, 0f), 3f);

        assertTrue(Fabrik.solve(chain, new Vector3f(1f, 3f, 1f), 0.01f, 30));

        assertEquals(2f, chain.position(1).distance(chain.position(0)), EPS);
        assertEquals(0.5f, chain.position(2).distance(chain.position(1)), EPS);
        assertEquals(3f, chain.position(3).distance(chain.position(2)), EPS);
    }

    /**
     * The shape the chain settles into, not only its lengths and tip. The forward pass puts each link its child's
     * bone length from that child, the backward pass its own length from its parent. Using one length for both is an
     * easy, invisible slip: the backward pass rewrites every position, so lengths and tip still come out right and only
     * the pose in between differs (a third of a block at the elbow with bones of 0.2, 2 and 0.4).
     *
     * <p>The numbers are a measured regression pin, not a derivation, so a change to the passes has to be deliberate.
     */
    @Test
    void unevenBonesSettleIntoTheShapeTheTwoPassesGive() {
        Fabrik.Chain chain = new Fabrik.Chain();
        chain.add(new Vector3f(0f, 0f, 0f), 0f);
        chain.add(new Vector3f(0.2f, 0f, 0f), 0.2f);
        chain.add(new Vector3f(2.2f, 0f, 0f), 2f);
        chain.add(new Vector3f(2.6f, 0f, 0f), 0.4f);

        assertTrue(Fabrik.solve(chain, new Vector3f(0.6f, 1.8f, 0f), 0.001f, 40));

        assertEquals(0.031f, chain.position(1).x, 0.01f, "the first joint");
        assertEquals(-0.198f, chain.position(1).y, 0.01f, "the first joint");
        assertEquals(0.937f, chain.position(2).x, 0.01f, "the elbow");
        assertEquals(1.585f, chain.position(2).y, 0.01f, "the elbow");
        assertEquals(0f, chain.position(3).distance(new Vector3f(0.6f, 1.8f, 0f)), 0.01f);
    }

    /** Nothing comes back NaN, whatever it is asked — the one failure a pose never recovers from. */
    @Test
    void degenerateInputsDoNotProduceNaN() {
        Fabrik.Chain chain = straight(4, 1f);
        // the goal exactly on the root, which makes every direction from it zero
        Fabrik.solve(chain, new Vector3f(0f, 0f, 0f), 0.01f, 20);
        for (int i = 0; i < chain.count(); i++) {
            Vector3f at = chain.position(i);
            assertTrue(Float.isFinite(at.x) && Float.isFinite(at.y) && Float.isFinite(at.z), "link " + i + " is " + at);
        }
    }

    /** A chain of one link has nothing to solve and must not pretend otherwise. */
    @Test
    void aChainTooShortToSolveReportsNothing() {
        Fabrik.Chain chain = new Fabrik.Chain();
        chain.add(new Vector3f(), 0f);
        assertFalse(Fabrik.solve(chain, new Vector3f(1f, 0f, 0f), 0.01f, 10));
    }

    /** {@code clear()} keeps the arrays but forgets the chain, including its reach. */
    @Test
    void clearForgetsTheChainAndItsReach() {
        Fabrik.Chain chain = straight(4, 1f);
        assertEquals(3f, chain.maximumReach(), EPS);
        chain.clear();
        assertEquals(0, chain.count());
        assertEquals(0f, chain.maximumReach(), EPS);
    }
}
