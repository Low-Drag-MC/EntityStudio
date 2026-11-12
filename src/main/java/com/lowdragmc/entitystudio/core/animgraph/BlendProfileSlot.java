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
 *   <li><b>Inline</b> — a Layered Blend Per Bone node's own branch filter, authored on the node and
 *       meaningful nowhere else (Unreal's {@code BranchFilter} blend mode). Carried as the bones and
 *       depths that were <b>written</b>, not as a {@link BlendProfile}: a branch filter entry has a
 *       falloff length, and entries accumulate where they overlap. A profile has neither, so baking
 *       one out of it dropped the depth on the floor — see
 *       {@link com.lowdragmc.entitystudio.core.skeleton.BranchFilterWeights}.</li>
 *   <li><b>By name</b> — a {@link BlendProfile} on the skeleton, looked up at <b>bind</b> time.
 *       Bind time is not a cost here: {@code AnimGraphBinding} is holding the skeleton already, so
 *       the lookup is a map read and no asset has to be resolved. It is also what makes the same
 *       blueprint pick up a different rig's {@code UpperBody} when it is bound to that rig, which is
 *       Unreal's behaviour and the reason the tables live on the skeleton at all.</li>
 * </ul>
 *
 * @param inline the table itself, or {@code null} when this slot names one
 * @param name   the profile to look up on the bound skeleton; empty when {@code inline} is set
 * @param usage  what the slot is for, so a profile plugged into the wrong kind of slot is
 *               reported rather than silently reinterpreted — see {@link Usage}
 */
public record BlendProfileSlot(@Nullable Filter inline, String name, Usage usage) {

    /**
     * One layer's inline branch filter, as authored: a bone and a {@code BlendDepth} per entry.
     *
     * <p>⚠️ Validated and <b>copied</b>, both of which the type this replaced did and this one had
     * lost. The arrays arrive straight out of the IR's mutable option map, and a compiled graph is
     * supposed to be immutable — {@code CompiledAnimGraph}'s own {@code clone()} of the slot array
     * is shallow, so without a copy here a compiled graph aliases the IR it was built from. And a
     * length mismatch used to throw at compile time; unchecked it is silently truncated later by
     * {@code Math.min(bones.length, depths.length)}, so trailing entries vanish from the mask with
     * no diagnostic anywhere.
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
     * <p>⚠️ The two are not interchangeable and the failure is quiet in both directions. A
     * {@link BlendProfileMode#TIME_FACTOR} profile handed to a layered blend has a default of 1, so
     * the layer would replace the <i>whole</i> skeleton — every bone the author never mentioned.
     * A {@link BlendProfileMode#BLEND_MASK} profile handed to a transition has a default of 0, so
     * every unmentioned bone would be told to take no part in the crossfade. Both look like a
     * plausible pose, so the binding says so instead.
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
