package com.lowdragmc.entitystudio.runtime.sequence;

/**
 * One row of a {@link Sequence}: what happens to a binding (or to nobody, for a row of the sequence itself) over its
 * time. Data only — what it does while playing is made by its {@link SequenceTrackType} for each side that has
 * something to do.
 *
 * @implNote Unreal's {@code UMovieSceneTrack}. Unreal's keyed tracks hold sections that hold channels; ours hold their
 *     channels directly (one implied section over the whole sequence, as Unity's infinite clip), and only the tracks
 *     whose content is clips have sections.
 */
public interface SequenceTrack {

    SequenceTrackType<?> type();

    /** What a track leaves behind when the sequence ends: Unreal's When Finished, per track. */
    enum WhenFinished {
        /** What it last wrote stays. */
        KEEP,
        /** What was there before the sequence began is put back. */
        RESTORE
    }
}
