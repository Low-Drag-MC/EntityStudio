package com.lowdragmc.entitystudio.runtime.sequence;

import java.util.function.Consumer;

/**
 * One track being played, for one playback on one side: made when the playback starts, asked once per evaluation (a
 * server's tick, a client's frame), and told when it is over.
 */
public interface TrackRuntime {

    /**
     * @param time     seconds into the sequence
     * @param previous where the evaluation before this one was; equal to {@code time} for a jump
     * @param played   whether it got here by playing: what happens at a moment (an event) happens only then, never on a
     *                 seek or a paused evaluation, as Unreal's event track fires only for time played through
     */
    void evaluate(float time, float previous, boolean played);

    /**
     * A seek somebody asked for, told before the evaluation there. Not told when a client is put back in step with its
     * server, which is only an evaluation not played: what begins things once ({@link Begun}) tells the two apart by
     * this.
     */
    default void sought(float time) {}

    /**
     * Made as its binding comes in by playing, at {@code time} ({@code LifetimeTrack}), and told so before its first
     * evaluation: nothing keyed before then has happened, what is keyed after is played as it is reached. A seek there,
     * unless the track catches up on what it would have begun before.
     */
    default void cameIn(float time) {
        sought(time);
    }

    /** The playback is paused or going again: for what runs on a clock of its own (a montage). */
    default void paused(boolean paused) {}

    /** The playback is over: put back what is to be put back, let go of what was held. */
    default void finish() {}

    /**
     * The playback is over, and another takes its place before the next frame (an editor's preview that was changed). For
     * what a picture must not be without in between; the rest {@linkplain #finish finishes}.
     *
     * @param afterwards given what is to be done once the other has begun
     */
    default void giveWay(Consumer<Runnable> afterwards) {
        finish();
    }
}
