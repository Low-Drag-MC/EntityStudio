package com.lowdragmc.entitystudio.core.skeleton;

import java.util.function.Consumer;

/**
 * Unreal's <b>branch filter</b>, exactly: {@code FAnimationRuntime::CreateMaskWeights}
 * ({@code AnimationRuntime.cpp:2421}).
 *
 * <p>Each entry names a bone and a {@code BlendDepth}, and contributes to that bone and every bone
 * under it:
 *
 * <pre>
 * increasePerDepth = blendDepth != 0 ? 1 / blendDepth : 1
 * for each bone at depth d below the named one (d = 0 for the bone itself):
 *     weight[bone] = clamp(weight[bone] + increasePerDepth * (d + 1), 0, 1)
 * </pre>
 *
 * <h2>⚠️ What this fixes</h2>
 *
 * <p>{@code BlendDepth} is a <b>falloff length</b>, not a flag. {@code 3} means "ramp in over three
 * joints": the named bone gets 1/3, its child 2/3, its grandchild 1. This project used to collapse
 * the whole thing to {@code depth >= 0 ? 1 : 0}, which is right for the two values an author usually
 * writes and silently wrong for every other one — a filter asking for a soft shoulder got a hard
 * one, and nothing said so.
 *
 * <p>The other half is that Unreal <b>accumulates</b> and clamps rather than overwriting. That is
 * what makes a negative depth an exclusion: {@code -1} contributes {@code -(d+1)}, which drives the
 * subtree to 0 whatever an earlier entry put there. Two positive entries over the same bone add up
 * instead of the later one winning — which is the one place this differs from a
 * {@link BlendProfile}, and the reason a branch filter is no longer expressed as one.
 */
public final class BranchFilterWeights {

    private BranchFilterWeights() {
    }

    /**
     * The per-joint table for one layer's filter.
     *
     * @param bones       one name per entry, in the order they were authored
     * @param depths      {@code BlendDepth} per entry; {@code 0} = the whole subtree at once,
     *                    {@code -1} = take it back out, {@code n > 1} = ramp in over n joints
     * @param diagnostics told about a bone this rig does not have; may be null
     */
    public static float[] compute(Skeleton skeleton, String[] bones, int[] depths,
                                  Consumer<String> diagnostics) {
        float[] weights = new float[skeleton.jointCount()];
        int count = Math.min(bones.length, depths.length);
        for (int entry = 0; entry < count; entry++) {
            int named = skeleton.indexOf(bones[entry]);
            if (named < 0) {
                if (diagnostics != null) {
                    diagnostics.accept("branch filter: joint not in skeleton: " + bones[entry]);
                }
                continue;
            }
            float increasePerDepth = depths[entry] != 0 ? 1f / depths[entry] : 1f;
            // ⚠️ Joints are topologically ordered (parents before children — Skeleton's invariant),
            // so the subtree of `named` is entirely at or after it. Unreal relies on the same thing.
            for (int joint = named; joint < weights.length; joint++) {
                int depth = depthBetween(skeleton, joint, named);
                if (depth < 0) {
                    continue;   // not under the named bone
                }
                weights[joint] = clamp01(weights[joint] + increasePerDepth * (depth + 1));
            }
        }
        return weights;
    }

    /** How many steps {@code joint} is below {@code ancestor}, or {@code -1} when it is not. */
    private static int depthBetween(Skeleton skeleton, int joint, int ancestor) {
        int depth = 0;
        int at = joint;
        while (at >= 0) {
            if (at == ancestor) {
                return depth;
            }
            at = skeleton.joint(at).parent();
            depth++;
        }
        return -1;
    }

    private static float clamp01(float value) {
        return value < 0f ? 0f : Math.min(value, 1f);
    }
}
