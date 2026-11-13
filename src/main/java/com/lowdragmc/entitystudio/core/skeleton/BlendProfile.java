package com.lowdragmc.entitystudio.core.skeleton;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * A named per-bone number table, living on the {@link Skeleton} it was authored against — Unreal's
 * {@code UBlendProfile} ({@code USkeleton::BlendProfiles}).
 *
 * <p>One type, three jobs ({@link BlendProfileMode}): the alpha table a Layered Blend Per Bone layer masks with, and
 * the two ways a state machine transition can reach some bones sooner or harder than others. One type in Unreal and
 * here because it is one piece of data, a float per bone; splitting it would mean two editors, two codecs and two
 * ways to say "the upper body".
 *
 * <p>A Layered Blend Per Bone layer or a transition stores a name, and {@code AnimGraphBinding} looks it up on the
 * skeleton it is binding against, which it holds anyway, so nothing has to resolve an asset. As in Unreal, the same
 * blueprint bound to a different rig picks up that rig's {@code UpperBody} rather than dragging one rig's table onto
 * another's bones.
 *
 * <p>Entries name bones by name and are expanded late ({@link #expand}), so a table copied onto a rig that lacks some
 * of its bones degrades per bone with a diagnostic rather than being wrong wholesale.
 *
 * @param name    the name a graph refers to it by, and what the editor shows
 * @param mode    what the numbers mean, and therefore what an unmentioned bone is worth
 * @param entries sparse bone → scale list, applied in order (see {@link #expand})
 */
public record BlendProfile(String name, BlendProfileMode mode, List<Entry> entries) {

    /**
     * One bone's number.
     *
     * @param bone           bone name, resolved against the bound skeleton
     * @param scale          the number, meaning per {@link BlendProfileMode}
     * @param includeChildren also apply it to every descendant — Unreal's {@code bRecurse} on
     *                       {@code UBlendProfile::SetBoneBlendScale}. Stored rather than expanded at authoring time
     *                       so that "the whole arm" still means the whole arm on a rig with more finger joints.
     */
    public record Entry(String bone, float scale, boolean includeChildren) {}

    public BlendProfile {
        name = name == null ? "" : name;
        mode = mode == null ? BlendProfileMode.BLEND_MASK : mode;
        entries = List.copyOf(entries);
    }

    /** An empty profile — every bone at the mode's default, which for a mask is "affects nothing". */
    public static BlendProfile empty(String name, BlendProfileMode mode) {
        return new BlendProfile(name, mode, List.of());
    }

    /**
     * Expands into one weight per joint of {@code skeleton}.
     *
     * <p>Every joint starts at {@link BlendProfileMode#defaultScale()} and later entries override earlier ones where
     * they overlap. The order is load-bearing: "the whole arm at 1, but the hand back at 0" is two entries whose
     * subtrees nest, and it only says what the author means if the second one wins.
     *
     * <p>A missing bone is a diagnostic, not a throw: a profile authored against one rig and used on another is
     * ordinary, and the bones it does know should still work. But the report must not be skipped: a mask that
     * resolves none of its bones expands to all-default and looks exactly like a layer nobody wired up.
     *
     * @param diagnostics where unresolved bone names go; may be {@code null} to discard them
     */
    public float[] expand(Skeleton skeleton, Consumer<String> diagnostics) {
        int n = skeleton.jointCount();
        float[] weights = new float[n];
        Arrays.fill(weights, mode.defaultScale());
        boolean[] mark = null;
        for (Entry entry : entries) {
            int bone = skeleton.indexOf(entry.bone());
            if (bone < 0) {
                if (diagnostics != null) {
                    diagnostics.accept("blend profile '" + name + "': bone not in skeleton: " + entry.bone());
                }
                continue;
            }
            weights[bone] = entry.scale();
            if (!entry.includeChildren()) {
                continue;
            }
            // topological order (Skeleton's first invariant) puts every descendant after its parent, so one
            // forward pass marks the whole subtree. Allocated lazily: a profile of plain per-bone values never needs it
            if (mark == null) {
                mark = new boolean[n];
            }
            Arrays.fill(mark, false);
            mark[bone] = true;
            for (int i = bone + 1; i < n; i++) {
                int parent = skeleton.joint(i).parent();
                if (parent >= 0 && mark[parent]) {
                    mark[i] = true;
                    weights[i] = entry.scale();
                }
            }
        }
        return weights;
    }

    /** The scale an author gave this bone, or the mode's default — the editor's read side. */
    public float scaleOf(String bone) {
        float value = mode.defaultScale();
        for (Entry entry : entries) {
            if (entry.bone().equals(bone)) {
                value = entry.scale();
            }
        }
        return value;
    }
}
