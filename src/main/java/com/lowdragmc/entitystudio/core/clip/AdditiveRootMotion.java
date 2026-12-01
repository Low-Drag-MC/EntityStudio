package com.lowdragmc.entitystudio.core.clip;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The root motion of an additive clip: the travel of its delta, not of the clip. Against a base pose that holds still
 * (the bind pose, a frame) that is the clip's own travel; against a base animation that plays alongside it (Selected
 * Animation Scaled) the base's travel over the same stretch comes off, so "the walk, leaning" measured against the walk
 * adds no second walk.
 *
 * <p>Taken only with the additive clip's own Enable Root Motion, under every Root Motion Mode, Everything included:
 * an additive is a correction to a pose something else already moves, and adds travel only when its author says so.
 *
 * @implNote Unreal reads an additive sequence's root track, whose data is the delta, in
 *     {@code UAnimSequence::ExtractRootMotionFromRange} ({@code AnimSequence.cpp:1606-1650}, the delta's scale made a
 *     transform again at {@code :1641-1645}), and only for a sequence with {@code bEnableRootMotion} ({@code :1550}). Here
 *     the two travels are each measured in their own heading and subtracted, which is Unreal's answer exactly while
 *     neither clip turns.
 */
public final class AdditiveRootMotion {

    private AdditiveRootMotion() {}

    /** The track whose travel comes off {@code clip}'s, or null: not additive, or measured against a still pose. */
    @Nullable
    public static RootMotionTrack movingBase(Clip clip, @Nullable Clip base) {
        AdditiveSettings additive = clip.additive();
        if (base == null || !additive.isAdditive() || !additive.basePose().variesOverTime()) {
            return null;
        }
        return base.rootMotion();
    }

    /**
     * Takes the base's share off one step of an additive clip's travel: {@code delta} (in the root's heading at
     * {@code from}, as {@link RootMotionTrack#localDeltaBetween} gives it) loses the base's travel between the same
     * fractions of its own length, and the returned yaw is {@code yaw} less the base's turn.
     */
    public static float subtractBase(
            RootMotionTrack base, float clipDuration, float from, float to, boolean loop, Vector3f delta, float yaw) {
        float scale = clipDuration > 0f ? base.duration() / clipDuration : 0f;
        delta.sub(base.localDeltaBetween(from * scale, to * scale, loop, new Vector3f()));
        return yaw - base.deltaYawBetween(from * scale, to * scale, loop);
    }
}
