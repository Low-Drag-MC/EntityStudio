package com.lowdragmc.entitystudio.runtime.sequence;

/**
 * One track being played, for one playback on one side: made when the playback starts, asked once per evaluation (a
 * server's tick, a client's frame), and told when it is over.
 */
public interface TrackRuntime {

    /**
     * The sequence is at {@code time}.
     *
     * @param time     seconds into the sequence
     * @param previous where the evaluation before this one was; equal to {@code time} for a jump
     * @param played   whether it got here by playing — what happens at a moment (an event) happens only then, and never
     *                 for a seek or a paused evaluation, as Unreal's event track fires only for time played through
     */
    void evaluate(float time, float previous, boolean played);

    /**
     * The playback was sent to {@code time} — a seek somebody asked for, said before the evaluation there. Not said for
     * a client being put back in step with its server, which is an evaluation not played and nothing more: what
     * begins things once tells the two apart by this.
     */
    default void sought(float time) {}

    /** The playback is paused or going again: for what runs on a clock of its own (a montage). */
    default void paused(boolean paused) {}

    /** The playback is over: put back what is to be put back, let go of what was held. */
    default void finish() {}
}
