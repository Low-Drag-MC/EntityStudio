package com.lowdragmc.entitystudio.runtime.sequence;

/**
 * One row of a {@link Sequence}: what happens to a binding (or, for a row of the sequence itself, to nobody) over
 * time. Data only; what plays it is made by its {@link SequenceTrackType} on each side that has something to do.
 *
 * @implNote Unreal's {@code UMovieSceneTrack}. Unreal's keyed tracks hold sections that hold channels; ours hold their
 *     channels directly (one implied section over the whole sequence, like Unity's infinite clip), and only tracks of
 *     clips have sections.
 */
public interface SequenceTrack {

    SequenceTrackType<?> type();

    /** What a track leaves behind when the sequence ends: Unreal's When Finished, per track. */
    enum WhenFinished {
        KEEP,
        /** What was there before the sequence began is put back. */
        RESTORE
    }
}
