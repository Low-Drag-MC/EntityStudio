package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;

/**
 * A node that plays clips on a playhead — a Sequence Player, or a Blend Space playing several clips locked to one
 * normalized phase. What asks "where is this state's animation up to" asks this interface, not the concrete node:
 *
 * <ul>
 *   <li>a transition's exit time and the Playback Ratio pin anchor to the state's most-relevant player, which design
 *       doc 06 §6.2 defines as a Sequence Player or a Blend Space;
 *   <li>sync groups (§7) pick a leader among members and align the rest to it.
 * </ul>
 */
public interface PhasedPlayer {

    /** Blend weight this node was last updated with — how relevant it is to what you see now. */
    float lastWeight(AnimGraphInstance instance);

    /** Playhead as a fraction of the (blended) duration: wrapped when looping, clamped otherwise. */
    float playbackRatio(AnimGraphInstance instance);

    /** Did this frame cross {@code exitNorm × duration}, or a loop-equivalent of it? */
    boolean crossedExitTime(AnimGraphInstance instance, float exitNorm);

    /**
     * Does the playhead stand at or past {@code exitNorm × duration} with no way of crossing it again — a player that
     * does not loop, already there. Always false for one that loops: its next lap crosses the point, which is what
     * {@link #crossedExitTime} is for.
     *
     * <p>A state machine's exit time stays open for a player this returns true for, frame after frame, so a rule false
     * on the crossing frame can still fire later.
     */
    boolean pastExitTime(AnimGraphInstance instance, float exitNorm);

    /** Index of the sync group this player belongs to, or {@code -1} when it runs on its own clock. */
    int syncGroup();

    SyncRole syncRole();

    /**
     * The cycle length this player would run at on its own — what the group adopts as its rate when
     * this player leads. A blend space's is the weighted blend of its samples'.
     */
    float naturalDuration(AnimGraphInstance instance);
}
