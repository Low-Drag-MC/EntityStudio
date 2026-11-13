package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.jetbrains.annotations.Nullable;

/**
 * One per-bone table a compiled graph needs, before it has a skeleton to expand it against.
 *
 * <p>Two ways a graph can name one, and the difference is who owns it:
 *
 * <ul>
 *   <li>Inline: a Layered Blend Per Bone node's own branch filter, meaningful nowhere else (Unreal's
 *       {@code BranchFilter} blend mode). Carried as the bones and depths that were written, not as a
 *       {@link BlendProfile}: a branch filter entry has a falloff length, and entries accumulate where they overlap.
 *       A profile has neither, so baking one dropped the depth — see
 *       {@link com.lowdragmc.entitystudio.core.skeleton.BranchFilterWeights}.</li>
 *   <li>By name: a {@link BlendProfile} on the skeleton, looked up at bind time, where {@code AnimGraphBinding}
 *       already holds the skeleton, so it costs a map read. It is also what makes one blueprint pick up a different
 *       rig's {@code UpperBody} when bound to that rig — Unreal's behaviour, and why the tables live on the
 *       skeleton.</li>
 * </ul>
 *
 * @param inline the table itself, or {@code null} when this slot names one
 * @param name   the profile to look up on the bound skeleton; empty when {@code inline} is set
 * @param usage  what the slot is for, so a profile plugged into the wrong kind of slot is reported rather than
 *               silently reinterpreted — see {@link Usage}
 */
public record BlendProfileSlot(@Nullable Filter inline, String name, Usage usage) {

    /**
     * One layer's inline branch filter, as authored: a bone and a {@code BlendDepth} per entry.
     *
     * <p>Validated and copied. A compiled graph is meant to be immutable, but the arrays arrive straight out of the
     * IR's mutable option map and {@code CompiledAnimGraph}'s {@code clone()} of the slot array is shallow, so without
     * a copy a compiled graph would alias the IR it was built from. Unchecked, a length mismatch is silently truncated
     * later ({@code BranchFilterWeights} takes the shorter), and trailing entries vanish from the mask with no
     * diagnostic.
     */
    public record Filter(String[] bones, int[] depths) {
        public Filter {
            if (bones.length != depths.length) {
                throw new IllegalArgumentException(
                        "bones and depths must have equal length: " + bones.length + " != " + depths.length);
            }
            bones = bones.clone();
            depths = depths.clone();
        }
    }

    /**
     * What reads this slot.
     *
     * <p>The two are not interchangeable, and the failure would be quiet in both directions. A
     * {@link BlendProfileMode#TIME_FACTOR} profile handed to a layered blend has a default of 1, so the layer replaces
     * the whole skeleton, every bone the author never mentioned. A {@link BlendProfileMode#BLEND_MASK} profile handed
     * to a transition is ignored ({@code BlendProfileWeights} gives every bone the transition's own weight), so the
     * table does nothing. Both look like a plausible pose, so the binding reports it.
     */
    public enum Usage {
        /** A Layered Blend Per Bone layer: the numbers are read as alphas. */
        MASK,
        /** A crossfade — a state machine transition's, or a blend list's: the numbers modify it. */
        TRANSITION
    }

    public BlendProfileSlot {
        name = name == null ? "" : name;
    }

    public static BlendProfileSlot inline(String[] bones, int[] depths, Usage usage) {
        return new BlendProfileSlot(new Filter(bones, depths), "", usage);
    }

    public static BlendProfileSlot named(String name, Usage usage) {
        return new BlendProfileSlot(null, name, usage);
    }

    /** Whether the mode of a resolved profile is one this slot can actually read. */
    public boolean accepts(BlendProfileMode mode) {
        return usage == Usage.MASK ? mode.isMask() : !mode.isMask();
    }
}
