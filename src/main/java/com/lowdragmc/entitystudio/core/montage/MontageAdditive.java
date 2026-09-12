package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;

/**
 * Which kind of pose a playing montage is contributing to a slot — design doc 30 §3.4.
 *
 * <p>Unreal asks the <b>track</b> ({@code FAnimTrack::IsAdditive}, used at
 * {@code AnimInstanceProxy.cpp:1620-1622}), which answers from its first segment and leaves a track
 * of mixed segments undefined. We ask <b>the segment under the playhead</b> instead: it is the same
 * answer for the uniform case everybody authors, and for a mixed track it is at least the truth
 * about what is playing right now rather than about what played first.
 */
public final class MontageAdditive {

    private MontageAdditive() {
    }

    /**
     * The kind the montage is contributing on {@code slotName} — {@code NONE} both for an ordinary
     * clip and for <b>nothing at all</b>: a gap between two segments has no clip to ask, and the
     * ordinary path is the one that handles a montage contributing no pose.
     */
    public static AdditiveType kindOf(MontageEvalState state, String slotName) {
        Montage montage = state.montage();
        int slotIndex = montage.slotIndex(slotName);
        AdditiveType kind = slotIndex < 0 ? null : kindOfTrack(state, slotIndex);
        return kind == null ? AdditiveType.NONE : kind;
    }

    /**
     * The kind for a player with <b>no slots</b> — the server's graph-less path, where every track is
     * laid onto one pose ({@link MontagePose}). Taken from the first track with something under the
     * playhead: a montage that mixed kinds across tracks could not be laid onto one pose at all, and
     * the first track is the one whose root motion is taken too.
     */
    public static AdditiveType kindOfAnyTrack(MontageEvalState state) {
        Montage montage = state.montage();
        for (int slotIndex = 0; slotIndex < montage.slotTrackCount(); slotIndex++) {
            AdditiveType kind = kindOfTrack(state, slotIndex);
            if (kind != null) {
                return kind;
            }
        }
        return AdditiveType.NONE;
    }

    /** The clip under the playhead on one track, or {@code null} when the track has nothing there. */
    public static Clip clipAt(MontageEvalState state, int slotIndex) {
        MontageSlotTrack track = state.montage().slotTrack(slotIndex);
        float position = Math.max(0f, Math.min(state.position(), track.length()));
        int segmentIndex = track.segmentIndexAt(position);
        return segmentIndex < 0 ? null : state.instance().clip(slotIndex, segmentIndex);
    }

    private static AdditiveType kindOfTrack(MontageEvalState state, int slotIndex) {
        Clip clip = clipAt(state, slotIndex);
        return clip == null ? null : clip.additive().type();
    }
}
