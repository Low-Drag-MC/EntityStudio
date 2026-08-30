package com.lowdragmc.entitystudio.core.animgraph;

import org.jetbrains.annotations.Nullable;

/**
 * One per-bone table a compiled graph needs, before it has a skeleton to expand it against.
 *
 * <p>Two ways a graph can name one, and the difference is who owns it:
 *
 * <ul>
 *   <li><b>Inline</b> — a Layered Blend Per Bone node's own branch filter, authored on the node and
 *       meaningful nowhere else. Compiled straight in (Unreal's {@code BranchFilter} blend mode).</li>
 *   <li><b>By reference</b> — an {@code es_blendprofile} asset, resolved at <b>bind</b> time like a
 *       clip or a blend space. Bind time and not compile time is the whole point of the asset: the
 *       compiler has no access to the library, and more importantly a shared table has to reach
 *       every blueprint that points at it without each one being re-saved.</li>
 * </ul>
 *
 * @param inline   the table itself, or {@code null} when this slot is a reference
 * @param assetRef the asset to resolve; empty when {@code inline} is set
 * @param usage    what the slot is for, so a profile plugged into the wrong kind of slot is
 *                 reported rather than silently reinterpreted — see {@link Usage}
 */
public record BlendProfileSlot(@Nullable BlendProfile inline, String assetRef, Usage usage) {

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
        /** A state machine transition: the numbers modify the crossfade. */
        TRANSITION
    }

    public BlendProfileSlot {
        assetRef = assetRef == null ? "" : assetRef;
    }

    public static BlendProfileSlot inline(BlendProfile profile, Usage usage) {
        return new BlendProfileSlot(profile, "", usage);
    }

    public static BlendProfileSlot asset(String assetRef, Usage usage) {
        return new BlendProfileSlot(null, assetRef, usage);
    }

    /** Whether the mode of a resolved profile is one this slot can actually read. */
    public boolean accepts(BlendProfileMode mode) {
        return usage == Usage.MASK ? mode.isMask() : !mode.isMask();
    }
}
