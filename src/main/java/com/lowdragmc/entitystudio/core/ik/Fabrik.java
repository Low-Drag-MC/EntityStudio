package com.lowdragmc.entitystudio.core.ik;

import java.util.Arrays;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>FABRIK</b> — Unreal's {@code AnimationCore::SolveFabrik} ({@code AnimationCore/Private/FABRIK.cpp}),
 * the solver under {@code FAnimNode_Fabrik}. Forward And Backward Reaching Inverse Kinematics
 * (Aristidou &amp; Lasenby): a chain of any length pulled onto a goal by alternately dragging it
 * from the tip and pinning it back at the root, position only.
 *
 * <p>⚠️ <b>This is not the FABRIK inside {@link IKChain}.</b> Unreal carries two, and so do we:
 * {@code FIKChain::SolveFABRIK} (Leg IK's) averages a forward and a backward pull and applies
 * minimum-angle constraints, because a leg must not fold through itself; this one is the plain
 * algorithm the FABRIK <i>node</i> exposes. Reaching for one from the other's caller is a change of
 * behaviour, not a refactor.
 *
 * <p><b>Link order is root → tip</b>, the opposite of {@link IKChain}'s. {@code length[i]} is the
 * distance from link {@code i} to its parent {@code i-1}; the root's is 0.
 *
 * <p>Position only: the node rebuilds each bone's rotation afterwards from how the direction to its
 * child changed. Zero-length bones never enter the chain at all — they would contribute a direction
 * of nothing — and ride on their parent.
 */
public final class Fabrik {

    /**
     * A chain being solved, reused across frames.
     *
     * <p>Sized on first use and kept: a frame allocates nothing, which is the rule every solver on
     * this line follows ({@link IKChain} says why — these run on the worker threads, per character,
     * every frame).
     */
    public static final class Chain {
        private Vector3f[] position = new Vector3f[0];
        private float[] length = new float[0];
        private int count;
        private float maximumReach;

        /** Drops the links without dropping the arrays. */
        public void clear() {
            count = 0;
            maximumReach = 0f;
        }

        /**
         * Appends a link.
         *
         * @param lengthToParent distance to the previous link; 0 for the root
         */
        public void add(Vector3fc at, float lengthToParent) {
            if (count == position.length) {
                position = Arrays.copyOf(position, Math.max(4, count * 2));
                length = Arrays.copyOf(length, position.length);
                for (int i = count; i < position.length; i++) {
                    position[i] = new Vector3f();
                }
            }
            position[count].set(at);
            length[count] = lengthToParent;
            maximumReach += lengthToParent;
            count++;
        }

        public int count() {
            return count;
        }

        /** The chain's reach at full extension — the sum of its bone lengths. */
        public float maximumReach() {
            return maximumReach;
        }

        public Vector3f position(int link) {
            return position[link];
        }

        public float length(int link) {
            return length[link];
        }
    }

    private Fabrik() {}

    /**
     * Solves the chain onto {@code target}, in place.
     *
     * <p>Two cases, as Unreal has them:
     * <ul>
     *   <li><b>Out of reach</b> — the goal is further from the root than the chain is long: every
     *       link is laid along the straight line from the root to the goal, and <b>no iteration
     *       runs at all</b>. The chain ends up pointing at the goal, short of it.</li>
     *   <li><b>Within reach</b> — the tip is put on the goal, then forward (from the tip) and
     *       backward (from the root) passes alternate until the chain is consistent again.</li>
     * </ul>
     *
     * <p>⚠️ <b>The convergence test is not the tip's distance to the goal.</b> The tip is pinned on
     * the goal for the whole loop, so that distance is zero by construction; what is measured is
     * how far the <i>parent</i> of the tip is from where the tip's bone length would put it —
     * {@code |tipLength − dist(tip-1, target)|}. Testing the tip instead exits on the first
     * iteration and leaves the chain stretched.
     *
     * @return whether anything moved
     */
    public static boolean solve(Chain chain, Vector3fc target, float precision, int maxIterations) {
        int links = chain.count;
        if (links < 2) {
            return false;
        }
        Vector3f dir = new Vector3f();
        if (chain.position[0].distanceSquared(target) > chain.maximumReach * chain.maximumReach) {
            for (int i = 1; i < links; i++) {
                Vector3f parent = chain.position[i - 1];
                dir.set(target).sub(parent);
                normalizeOrFallback(dir);
                chain.position[i].set(parent).fma(chain.length[i], dir);
            }
            return true;
        }
        int tip = links - 1;
        float slop = chain.position[tip].distance(target);
        if (slop <= precision) {
            return false;
        }
        chain.position[tip].set(target);
        int iteration = 0;
        while (slop > precision && iteration++ < maxIterations) {
            // "forward reaching": from the tip back down, each link put at its child's length away
            for (int i = tip - 1; i > 0; i--) {
                Vector3f child = chain.position[i + 1];
                dir.set(chain.position[i]).sub(child);
                normalizeOrFallback(dir);
                chain.position[i].set(child).fma(chain.length[i + 1], dir);
            }
            // "backward reaching": from the root up, each link put at its own length away
            for (int i = 1; i < tip; i++) {
                Vector3f parent = chain.position[i - 1];
                dir.set(chain.position[i]).sub(parent);
                normalizeOrFallback(dir);
                chain.position[i].set(parent).fma(chain.length[i], dir);
            }
            slop = Math.abs(chain.length[tip] - chain.position[tip - 1].distance(target));
        }
        // and the tip back onto its own bone length from whatever the last pass left its parent at
        Vector3f parent = chain.position[tip - 1];
        dir.set(chain.position[tip]).sub(parent);
        normalizeOrFallback(dir);
        chain.position[tip].set(parent).fma(chain.length[tip], dir);
        return true;
    }

    /**
     * Normalises {@code dir}, falling back to an axis when the two points it spans coincide.
     *
     * <p>⚠️ Unreal uses {@code GetUnsafeNormal} in all four places, which divides by zero and
     * produces NaN. It gets away with it because zero-length bones are filtered out of the chain
     * before the solve — but two links can still land on each other mid-iteration, and a single NaN
     * position poisons the whole pose for as long as the chain lives (this line has paid for that
     * once already). An arbitrary direction puts the link a bone-length away in some direction,
     * which the next pass then corrects; a NaN never recovers.
     */
    private static void normalizeOrFallback(Vector3f dir) {
        if (!IkMath.safeNormalize(dir)) {
            dir.set(1f, 0f, 0f);
        }
    }
}
