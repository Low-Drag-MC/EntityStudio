package com.lowdragmc.entitystudio.runtime.sequence;

/**
 * How far the tracks whose keys begin something once (an event, a sound, an effect) have begun their keys.
 *
 * <p>Not "where the last evaluation was": a client put back in step with its server moves a fraction of a second
 * either way, which is neither a seek nor play — moments it steps back over were played, ones it steps forward over
 * were not. Only a seek ({@link TrackRuntime#sought}) moves the mark.
 */
public final class Begun {

    private float upTo = -1f;
    private boolean anywhere;

    public void sought(float time) {
        anywhere = true;
        // at the top, the moment at 0 is still to come
        upTo = time <= 0f ? -1f : time;
    }

    /**
     * The sequence is at {@code time} without having played there, as a playback joined part-way is.
     *
     * @return true when this is its first position, false when it has been somewhere already
     */
    public boolean arrivedAt(float time) {
        if (anywhere) {
            return false;
        }
        sought(time);
        return true;
    }

    public boolean isPast(float at) {
        return at <= upTo;
    }

    public boolean reaches(float at, float time) {
        return at > upTo && at <= time;
    }

    public void playedTo(float time) {
        anywhere = true;
        upTo = Math.max(upTo, time);
    }
}
