package com.lowdragmc.entitystudio.runtime.sequence;

/**
 * What a played-through moment is measured from, for the tracks whose keys begin something once (an event, a sound, an
 * effect): up to where their keys have been begun.
 *
 * <p>Not simply "where the last evaluation was": a client put back in step with its server is moved a fraction of a
 * second either way, and that is neither a seek nor playing — the moments it steps back over have been played, and
 * the ones it steps forward over have not. Only a seek ({@link TrackRuntime#sought}) moves the mark.
 */
public final class Begun {

    private float upTo = -1f;
    private boolean anywhere;

    /** The sequence was sent to {@code time} by a seek. */
    public void sought(float time) {
        anywhere = true;
        // sent to the top: its first moment is still to come
        upTo = time <= 0f ? -1f : time;
    }

    /**
     * The sequence is at {@code time} without having played there: where a playback joined part-way begins.
     *
     * @return whether this is where it begins, rather than somewhere it was already
     */
    public boolean arrivedAt(float time) {
        if (anywhere) {
            return false;
        }
        sought(time);
        return true;
    }

    /** Whether a moment at {@code at} is behind where the sequence has been begun up to. */
    public boolean isPast(float at) {
        return at <= upTo;
    }

    /** Whether a moment at {@code at} is played through as the sequence plays on to {@code time}. */
    public boolean reaches(float at, float time) {
        return at > upTo && at <= time;
    }

    public void playedTo(float time) {
        anywhere = true;
        upTo = Math.max(upTo, time);
    }
}
