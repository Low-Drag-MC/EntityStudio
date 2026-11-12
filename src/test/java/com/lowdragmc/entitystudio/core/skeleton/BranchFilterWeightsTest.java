package com.lowdragmc.entitystudio.core.skeleton;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code FAnimationRuntime::CreateMaskWeights} ({@code AnimationRuntime.cpp:2421}),
 * asserted on the numbers its own arithmetic produces:
 *
 * <pre>
 * increasePerDepth = blendDepth != 0 ? 1 / blendDepth : 1
 * weight[bone] = clamp(weight[bone] + increasePerDepth * (depthBelowNamedBone + 1), 0, 1)
 * </pre>
 *
 * <p>⚠️ Two things this pins that the previous implementation got wrong, silently:
 *
 * <ul>
 *   <li><b>{@code BlendDepth} is a falloff length</b>, not a flag. It used to be collapsed to
 *       {@code depth >= 0 ? 1 : 0}, so {@code spine:3} — Unreal's own idiom for a soft shoulder —
 *       produced a hard edge and a compiler warning saying so.</li>
 *   <li><b>Entries accumulate</b> rather than the later one winning. That is what makes a negative
 *       depth an exclusion at all, and it is why a branch filter is not expressible as a
 *       {@link BlendProfile}, whose entries overwrite.</li>
 * </ul>
 */
class BranchFilterWeightsTest {

    private static final float EPS = 1e-4f;

    /**
     * <pre>
     * root ─ spine ─ chest ─┬─ arm_l ─ forearm_l ─ hand_l
     *                       └─ arm_r
     * </pre>
     */
    private static Skeleton rig() {
        String[] names = {"root", "spine", "chest", "arm_l", "forearm_l", "hand_l", "arm_r"};
        int[] parents = {-1, 0, 1, 2, 3, 4, 2};
        Joint[] joints = new Joint[names.length];
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], parents[i]);
        }
        return new Skeleton(joints, new LocalPose(joints.length));
    }

    private static float weight(float[] weights, String bone) {
        return weights[rig().indexOf(bone)];
    }

    private static float[] filter(String[] bones, int[] depths) {
        return BranchFilterWeights.compute(rig(), bones, depths, null);
    }

    @Test
    void depthZeroTakesTheWholeSubtreeAtOnce() {
        float[] w = filter(new String[] {"arm_l"}, new int[] {0});
        assertEquals(1f, weight(w, "arm_l"), EPS);
        assertEquals(1f, weight(w, "forearm_l"), EPS);
        assertEquals(1f, weight(w, "hand_l"), EPS);
        assertEquals(0f, weight(w, "arm_r"), EPS, "the other branch is untouched");
        assertEquals(0f, weight(w, "chest"), EPS, "and so is the parent");
    }

    @Test
    void depthThreeRampsInOverThreeJoints() {
        // ⚠️ The numbers Unreal computes: 1/3 at the named bone, 2/3 one below, 3/3 two below.
        // The old implementation gave 1, 1, 1 — a hard edge where the author asked for a falloff.
        float[] w = filter(new String[] {"arm_l"}, new int[] {3});
        assertEquals(1f / 3f, weight(w, "arm_l"), EPS);
        assertEquals(2f / 3f, weight(w, "forearm_l"), EPS);
        assertEquals(1f, weight(w, "hand_l"), EPS);
    }

    @Test
    void depthTwoIsHalfThenFull() {
        float[] w = filter(new String[] {"arm_l"}, new int[] {2});
        assertEquals(0.5f, weight(w, "arm_l"), EPS);
        assertEquals(1f, weight(w, "forearm_l"), EPS);
        assertEquals(1f, weight(w, "hand_l"), EPS, "clamped, not 1.5");
    }

    @Test
    void depthOneIsTheSameAsZero() {
        // increasePerDepth = 1/1 = 1, so the named bone already reaches 1 — which is why nothing
        // an author wrote before this change could have been affected by it
        float[] one = filter(new String[] {"arm_l"}, new int[] {1});
        float[] zero = filter(new String[] {"arm_l"}, new int[] {0});
        assertEquals(zero[0], one[0], EPS);
        for (int i = 0; i < one.length; i++) {
            assertEquals(zero[i], one[i], EPS, "joint " + i);
        }
    }

    @Test
    void aNegativeDepthTakesTheSubtreeBackOut() {
        float[] w = filter(new String[] {"arm_l", "hand_l"}, new int[] {0, -1});
        assertEquals(1f, weight(w, "arm_l"), EPS);
        assertEquals(1f, weight(w, "forearm_l"), EPS);
        assertEquals(0f, weight(w, "hand_l"), EPS, "the whole arm, except the hand");
    }

    @Test
    void entriesAccumulateRatherThanTheLastOneWinning() {
        // ⚠️ The difference from BlendProfile, and the reason a branch filter is not one. Two
        // entries at depth 2 each contribute 0.5 to the named bone, so it ends at 1 — a
        // later-wins expansion would leave it at 0.5.
        float[] w = filter(new String[] {"arm_l", "arm_l"}, new int[] {2, 2});
        assertEquals(1f, weight(w, "arm_l"), EPS);
    }

    @Test
    void aBoneTheRigDoesNotHaveIsSkippedAndReported() {
        StringBuilder said = new StringBuilder();
        float[] w = BranchFilterWeights.compute(rig(), new String[] {"elbow", "arm_l"}, new int[] {0, 0}, said::append);
        assertEquals(1f, weight(w, "arm_l"), EPS, "the entry that does resolve still applies");
        Assertions.assertTrue(said.toString().contains("elbow"), () -> "diagnostics = " + said);
    }

    @Test
    void anEmptyFilterIsAllZeroes() {
        float[] w = filter(new String[0], new int[0]);
        for (int i = 0; i < w.length; i++) {
            assertEquals(0f, w[i], EPS, "joint " + i);
        }
    }
}
