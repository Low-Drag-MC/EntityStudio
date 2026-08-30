package com.lowdragmc.entitystudio.core.skeleton;


import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A named per-bone number table, living on the {@link Skeleton} it was authored against — Unreal's
 * {@code UBlendProfile} ({@code USkeleton::BlendProfiles}, {@code Skeleton.h:526}).
 *
 * <p><b>One type, three jobs</b> ({@link BlendProfileMode}): the alpha table a Layered Blend Per
 * Bone layer masks with, and the two ways a state machine transition can be made to reach some
 * bones sooner or harder than others. They are one type in Unreal and one type here because they
 * are one piece of data — a float per bone — and splitting them would mean two editors, two
 * codecs and two ways to say "the upper body".
 *
 * <h2>Named by a graph, resolved against the rig it binds to</h2>
 *
 * <p>A Layered Blend Per Bone layer or a transition stores a <b>name</b>, and
 * {@code AnimGraphBinding} looks it up on the skeleton it is binding against — which it is holding
 * anyway, so nothing has to resolve an asset. The consequence is Unreal's: the same blueprint bound
 * to a different rig picks up <i>that</i> rig's {@code UpperBody}, rather than dragging one rig's
 * table onto another rig's bones.
 *
 * <p>Entries still name bones by name and are still expanded late ({@link #expand}), so a table
 * copied onto a rig that lacks some of its bones degrades per bone with a diagnostic rather than
 * producing a wrong answer wholesale.
 *
 * @param name    the name a graph refers to it by, and what the editor shows
 * @param mode    what the numbers mean, and therefore what an unmentioned bone is worth
 * @param entries sparse bone → scale list, <b>applied in order</b> (see {@link #expand})
 */
public record BlendProfile(String name, BlendProfileMode mode, List<Entry> entries) {

    /**
     * One bone's number.
     *
     * @param bone           bone name, resolved against the bound skeleton
     * @param scale          the number, meaning per {@link BlendProfileMode}
     * @param includeChildren also apply it to every descendant — Unreal's {@code bRecurse} on
     *                       {@code UBlendProfile::SetBoneBlendScale} ({@code BlendProfile.h:148}).
     *                       Stored rather than expanded at authoring time so that "the whole arm"
     *                       still means the whole arm on a rig with more finger joints.
     */
    public record Entry(String bone, float scale, boolean includeChildren) {
    }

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
     * <p>Every joint starts at {@link BlendProfileMode#defaultScale()} and <b>later entries
     * override earlier ones where they overlap</b>. That ordering is load-bearing and is Unreal's
     * branch-filter rule: "the whole arm at 1, but the hand back at 0" is two entries whose subtrees
     * nest, and it only says what the author means if the second one wins.
     *
     * <p>⚠️ A missing bone is a <b>diagnostic, not a throw</b>. A profile authored against one rig
     * and used on another is an ordinary thing to have done, and the useful behaviour is "the bones
     * it does know about still work" — which is also why this cannot silently skip the report: a
     * mask that resolves none of its bones expands to all-default and then looks exactly like a
     * layer nobody wired up.
     *
     * @param diagnostics where unresolved bone names go; may be {@code null} to discard them
     */
    public float[] expand(Skeleton skeleton, Consumer<String> diagnostics) {
        int n = skeleton.jointCount();
        float[] weights = new float[n];
        java.util.Arrays.fill(weights, mode.defaultScale());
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
            // Topological order (Skeleton's first invariant) means every descendant appears after
            // its parent, so one forward pass marks the whole subtree — no recursion, no queue.
            // Allocated lazily: a profile of plain per-bone values never needs it at all.
            if (mark == null) {
                mark = new boolean[n];
            }
            java.util.Arrays.fill(mark, false);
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

    /**
     * A branch filter as a profile — the inline {@code bone:depth} form a Layered Blend Per Bone
     * node can carry instead of referencing an asset (Unreal's {@code BranchFilter} blend mode,
     * {@code AnimNode_LayeredBoneBlend.h:50-51}).
     *
     * <p>v1a depths, unchanged: {@code >= 0} includes the bone and its subtree, {@code -1} excludes
     * them. Graded depths are v1b, and until they exist a positive depth means the same as 0 —
     * which is why the caller reports one rather than letting it read as a fade that never happens.
     */
    public static BlendProfile fromBranchFilter(String[] bones, int[] depths) {
        List<Entry> entries = new ArrayList<>(bones.length);
        for (int i = 0; i < bones.length; i++) {
            entries.add(new Entry(bones[i], depths[i] >= 0 ? 1f : 0f, true));
        }
        return new BlendProfile("branch filter", BlendProfileMode.BLEND_MASK, entries);
    }
}
