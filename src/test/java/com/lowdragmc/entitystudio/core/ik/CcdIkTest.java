package com.lowdragmc.entitystudio.core.ik;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * CCDIK, against the algorithm Unreal ships ({@code AnimationCore::SolveCCDIK}).
 *
 * <p>The two things worth testing are invisible in a picture of a solved chain: the per-joint limit clamps every
 * step even with limits switched off, and a limited joint stops once its running total is spent. Both are easy to
 * "simplify" away: the result still reaches most goals and only looks wrong on those needing many small steps.
 */
class CcdIkTest {

    private static final float EPS = 1e-3f;

    /** A straight chain along +X: {@code count} links, {@code bone} apart, root at the origin. */
    private static CcdIk.Chain straight(int count, float bone) {
        CcdIk.Chain chain = new CcdIk.Chain();
        Trs cs = new Trs();
        Trs local = new Trs();
        for (int i = 0; i < count; i++) {
            cs.identity();
            cs.translation.set(bone * i, 0f, 0f);
            local.identity();
            local.translation.set(i == 0 ? 0f : bone, 0f, 0f);
            chain.add(cs, local);
        }
        return chain;
    }

    private static void assertLengthsKept(CcdIk.Chain chain, float bone) {
        for (int i = 1; i < chain.count(); i++) {
            assertEquals(
                    bone,
                    chain.transform(i).translation.distance(chain.transform(i - 1).translation),
                    EPS,
                    "bone " + i + " changed length");
        }
    }

    /** With enough iterations the tip reaches, and turning joints cannot change bone lengths. */
    @Test
    void theTipReachesAGoalWithinReach() {
        CcdIk.Chain chain = straight(5, 1f);
        Vector3f goal = new Vector3f(2f, 2f, 0f);

        assertTrue(CcdIk.solve(chain, goal, 0.01f, 60, true, false, null, new CcdIk.Scratch()));

        assertEquals(0f, chain.transform(4).translation.distance(goal), 0.05f);
        assertLengthsKept(chain, 1f);
        assertEquals(0f, chain.transform(0).translation.length(), EPS, "the root never moves");
    }

    /**
     * The limit array clamps the step with limits off. {@code Angle} is clamped to {@code ±RotationLimitPerJoints[i]}
     * before {@code bEnableRotationLimit} is consulted; the flag only decides whether a joint's running total is
     * tracked. So a per-joint limit of zero freezes the chain whatever the flag says, the cheapest proof that the clamp
     * is on that path at all.
     */
    @Test
    void aZeroPerJointLimitFreezesTheChainEvenWithLimitsOff() {
        CcdIk.Chain chain = straight(5, 1f);
        float[] noneMayTurn = {0f, 0f, 0f, 0f, 0f};

        assertFalse(
                CcdIk.solve(chain, new Vector3f(2f, 2f, 0f), 0.01f, 30, true, false, noneMayTurn, new CcdIk.Scratch()));

        assertEquals(4f, chain.transform(4).translation.x, EPS, "the chain is exactly where it started");
    }

    /**
     * The same clamp in its useful form: one iteration turns a joint by at most the limit, the 10° it is allowed
     * rather than the 90° the goal asks for.
     */
    @Test
    void oneIterationTurnsAJointByAtMostItsLimit() {
        CcdIk.Chain chain = straight(3, 1f);
        float[] tenDegrees = {10f, 10f, 10f};

        CcdIk.solve(chain, new Vector3f(0f, 2f, 0f), 0.001f, 1, true, false, tenDegrees, new CcdIk.Scratch());

        // measured on the joint, not the tip: turning a joint by ten degrees swings the tip about that joint, and the
        // tip's angle seen from the root is a different number (five, here)
        assertEquals(
                10f, turnedDegrees(chain, 1), 0.5f, "the middle joint turned by its limit, not by the whole angle");
    }

    /**
     * With limits on, a joint's total is spent and it stops, though the goal is still out there and iterations
     * remain. Unreal accumulates into {@code CurrentAngleDelta} and refuses the joint once the total reaches its limit.
     */
    @Test
    void anEnabledLimitStopsAJointOnceItsTotalIsSpent() {
        CcdIk.Chain chain = straight(3, 1f);
        float[] tenDegrees = {10f, 10f, 10f};

        CcdIk.solve(chain, new Vector3f(0f, 2f, 0f), 0.001f, 50, true, true, tenDegrees, new CcdIk.Scratch());

        assertEquals(Math.toRadians(10f), chain.angleDelta(1), 0.01f, "the joint spent its ten degrees and no more");
        assertEquals(10f, turnedDegrees(chain, 1), 0.5f, "so fifty iterations turn it no further than one did");
    }

    /** Without the limit flag the same chain keeps stepping and gets much further. */
    @Test
    void withoutTheLimitFlagTheSameChainKeepsStepping() {
        CcdIk.Chain limited = straight(3, 1f);
        CcdIk.Chain free = straight(3, 1f);
        float[] tenDegrees = {10f, 10f, 10f};
        Vector3f goal = new Vector3f(0f, 2f, 0f);

        CcdIk.solve(limited, goal, 0.001f, 50, true, true, tenDegrees, new CcdIk.Scratch());
        CcdIk.solve(free, goal, 0.001f, 50, true, false, tenDegrees, new CcdIk.Scratch());

        assertTrue(
                free.transform(2).translation.distance(goal)
                        < limited.transform(2).translation.distance(goal),
                "the unlimited chain gets nearer: " + free.transform(2).translation + " against "
                        + limited.transform(2).translation);
    }

    /** {@code bStartFromTail} decides which end does the work — Unreal's default is from the tail. */
    @Test
    void theSweepOrderChangesThePose() {
        CcdIk.Chain fromTail = straight(4, 1f);
        CcdIk.Chain fromRoot = straight(4, 1f);
        Vector3f goal = new Vector3f(1f, 2f, 0f);

        // a wide per-joint limit on purpose: at the default 30° both joints hit the clamp on the first pass and the
        // two orders come out identical, so this would pass on a solver that ignored the switch
        float[] wide = {90f, 90f, 90f, 90f};
        CcdIk.solve(fromTail, goal, 0.01f, 1, true, false, wide, new CcdIk.Scratch());
        CcdIk.solve(fromRoot, goal, 0.01f, 1, false, false, wide, new CcdIk.Scratch());

        // which order ends up nearer depends on the pose, so the assertion is only that they differ
        Vector3f tailFirst = fromTail.transform(3).translation;
        Vector3f rootFirst = fromRoot.transform(3).translation;
        assertTrue(
                tailFirst.distance(rootFirst) > 0.05f,
                "the sweep order changes the pose: " + tailFirst + " against " + rootFirst);
    }

    /** How far a link has been turned from where it started, in degrees. */
    private static float turnedDegrees(CcdIk.Chain chain, int link) {
        Quaternionf rotation = chain.transform(link).rotation;
        return (float) Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(rotation.w))));
    }

    /** A tip already on the goal is left alone, and says so. */
    @Test
    void aTipAlreadyOnTheGoalDoesNothing() {
        CcdIk.Chain chain = straight(4, 1f);
        assertFalse(CcdIk.solve(chain, new Vector3f(3f, 0f, 0f), 0.01f, 10, true, false, null, new CcdIk.Scratch()));
    }

    /** Two links have no joint between root and tip to turn. */
    @Test
    void aChainTooShortToSweepReportsNothing() {
        CcdIk.Chain chain = straight(2, 1f);
        assertFalse(CcdIk.solve(chain, new Vector3f(0f, 1f, 0f), 0.01f, 10, true, false, null, new CcdIk.Scratch()));
    }

    /**
     * Nothing comes back NaN on a goal that makes a joint's own direction degenerate.
     *
     * <p>The solve has to actually run. A goal exactly on a joint makes every candidate rotation degenerate, every
     * {@code turn} returns false and the loop breaks after one pass; with that goal this test passed with
     * {@code turn()} replaced by {@code return false}. The goal here is behind and above the chain, so joints really
     * swing (passing through the antiparallel case on the way).
     */
    @Test
    void degenerateInputsDoNotProduceNaN() {
        CcdIk.Chain chain = straight(4, 1f);
        float[] wide = {180f, 180f, 180f, 180f};

        assertTrue(
                CcdIk.solve(chain, new Vector3f(-0.5f, 0.5f, 0f), 0.001f, 40, true, false, wide, new CcdIk.Scratch()),
                "the solve moved something, so the NaN sweep means something");

        for (int i = 0; i < chain.count(); i++) {
            Vector3f at = chain.transform(i).translation;
            assertTrue(Float.isFinite(at.x) && Float.isFinite(at.y) && Float.isFinite(at.z), "link " + i + " is " + at);
            assertTrue(Float.isFinite(chain.transform(i).rotation.w), "link " + i + " rotation");
        }
        assertLengthsKept(chain, 1f);
    }
}
