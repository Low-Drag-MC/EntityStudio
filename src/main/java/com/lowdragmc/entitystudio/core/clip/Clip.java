package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.Arrays;
import java.util.Comparator;
import java.util.function.Consumer;

/**
 * An immutable animation clip: a set of {@link Track}s plus events and metadata.
 * Time unit is seconds (glTF / Unity native). A clip is independent of any skeleton;
 * a {@link ClipBinding} resolves its joint names against a concrete skeleton at load time.
 */
public final class Clip {
    private final String name;
    private final float duration;
    private final boolean loop;
    private final Track[] tracks;
    private final ClipEvent[] events;
    private final ClipCurve[] curves;
    private final SyncMarker[] syncMarkers;
    private final RootMotionTrack rootMotion;   // nullable

    /**
     * A clip with no named curves — every clip an importer produces, and every one written before
     * curves existed.
     *
     * <p>An overload rather than a changed signature: "this clip has no curves" is the ordinary
     * case, and making two dozen call sites say so would put the word {@code EMPTY_CURVES} in front
     * of every test fixture in the project without telling anyone anything.
     */
    public Clip(String name, float duration, boolean loop, Track[] tracks, ClipEvent[] events,
                RootMotionTrack rootMotion) {
        this(name, duration, loop, tracks, events, NO_CURVES, rootMotion);
    }

    public Clip(String name, float duration, boolean loop, Track[] tracks, ClipEvent[] events,
                ClipCurve[] curves, RootMotionTrack rootMotion) {
        this(name, duration, loop, tracks, events, curves, NO_MARKERS, rootMotion);
    }

    public Clip(String name, float duration, boolean loop, Track[] tracks, ClipEvent[] events,
                ClipCurve[] curves, SyncMarker[] syncMarkers, RootMotionTrack rootMotion) {
        if (duration <= 0) throw new IllegalArgumentException("clip duration must be positive: " + duration);
        for (Track track : tracks) {
            if (track.endTime() > duration + 1e-4f) {
                throw new IllegalArgumentException("track " + track.jointName() + "/" + track.path()
                        + " ends at " + track.endTime() + " > duration " + duration);
            }
        }
        for (ClipEvent event : events) {
            if (event.time() < 0 || event.time() > duration) {
                throw new IllegalArgumentException("event '" + event.id() + "' at " + event.time()
                        + " outside [0, " + duration + "]");
            }
        }
        for (ClipCurve curve : curves) {
            // the same rule tracks obey, for the same reason: a clip is not allowed to describe
            // something happening after it has ended
            if (curve.endTime() > duration + 1e-4f) {
                throw new IllegalArgumentException("curve " + curve.name() + " ends at " + curve.endTime()
                        + " > duration " + duration);
            }
        }
        for (SyncMarker marker : syncMarkers) {
            // the same rule events obey: a landmark outside the clip is one no follower could ever
            // be positioned against, and a leader would publish a pair nothing can resolve
            if (marker.time() < 0 || marker.time() > duration) {
                throw new IllegalArgumentException("sync marker '" + marker.name() + "' at "
                        + marker.time() + " outside [0, " + duration + "]");
            }
        }
        this.name = name;
        this.duration = duration;
        this.loop = loop;
        this.tracks = tracks.clone();
        this.events = events.clone();
        this.curves = curves.clone();
        this.syncMarkers = syncMarkers.clone();
        Arrays.sort(this.events, Comparator.comparingDouble(ClipEvent::time));
        // ⚠️ Sorted, and every lookup depends on it: the follower search walks forward from a
        // matched previous marker to find the next one, so an out-of-order array would hand back a
        // pair that brackets nothing and a position between them that means nothing.
        Arrays.sort(this.syncMarkers);
        this.rootMotion = rootMotion;
    }

    private static final ClipCurve[] NO_CURVES = new ClipCurve[0];
    private static final SyncMarker[] NO_MARKERS = new SyncMarker[0];

    public String name() { return name; }
    public float duration() { return duration; }
    public boolean loop() { return loop; }
    public int trackCount() { return tracks.length; }
    public Track track(int index) { return tracks[index]; }
    public int eventCount() { return events.length; }
    public ClipEvent event(int index) { return events[index]; }

    /** Sorted by time. See {@link SyncMarker} for why these are not events. */
    public int syncMarkerCount() { return syncMarkers.length; }
    public SyncMarker syncMarker(int index) { return syncMarkers[index]; }
    public int curveCount() { return curves.length; }
    public ClipCurve curve(int index) { return curves[index]; }
    public RootMotionTrack rootMotion() { return rootMotion; }

    /** Index of the curve with that name, or {@code -1}. Cold path: a clip carries a handful. */
    public int curveIndexOf(String curveName) {
        for (int i = 0; i < curves.length; i++) {
            if (curves[i].name().equals(curveName)) {
                return i;
            }
        }
        return -1;
    }

    /** Normalizes a raw time into clip range: wraps when looping, clamps otherwise. */
    public float normalizeTime(float time) {
        if (loop) {
            return wrap(time, duration);
        }
        return Math.min(Math.max(time, 0f), duration);
    }

    static float wrap(float time, float duration) {
        float t = time % duration;
        return t < 0 ? t + duration : t;
    }

    /**
     * Samples all tracks at raw time {@code time} into {@code dest}. Channels without a track
     * keep their current value in {@code dest} — callers pre-fill with the bind pose (or the
     * previous layer's result). Tracks whose joint is unresolved in {@code binding} are skipped.
     * Zero allocation.
     */
    public void sample(float time, ClipBinding binding, LocalPose dest, SampleCursors cursors) {
        float t = normalizeTime(time);
        float[] out = cursors.scratch;
        for (int i = 0; i < tracks.length; i++) {
            int joint = binding.jointOf(i);
            if (joint < 0) continue;
            Track track = tracks[i];
            cursors.cursor[i] = track.sample(t, cursors.cursor[i], out);
            switch (track.path()) {
                case TRANSLATION -> dest.setTranslation(joint, out[0], out[1], out[2]);
                case ROTATION -> dest.setRotation(joint, out[0], out[1], out[2], out[3]);
                case SCALE -> dest.setScale(joint, out[0], out[1], out[2]);
            }
        }
    }

    /**
     * Emits every event in the half-open interval {@code (prevTime, curTime]} of <b>raw</b>
     * (unnormalized, monotonic) playback time, in chronological order.
     *
     * <ul>
     *   <li>Looping: events fire once per lap; a wrap emits the tail of the previous lap then
     *       the head of the next, with no spikes or double-fires.</li>
     *   <li>Non-looping: time saturates at {@code duration}; an event exactly at
     *       {@code duration} fires exactly once.</li>
     *   <li>{@code curTime <= prevTime} (reverse/scrub-back or no progress) emits nothing.</li>
     *   <li>On playback start pass a {@code prevTime} slightly below 0 (e.g. {@code -1e-4f})
     *       so that events at t=0 fire.</li>
     * </ul>
     */
    public void collectEvents(float prevTime, float curTime, Consumer<ClipEvent> out) {
        if (events.length == 0 || curTime <= prevTime) return;
        if (!loop) {
            float to = Math.min(curTime, duration);
            float from = prevTime;
            if (from >= to) return;
            for (ClipEvent event : events) {
                if (event.time() > from && event.time() <= to) {
                    out.accept(event);
                }
            }
            return;
        }
        long lapStart = (long) Math.floor(prevTime / (double) duration);
        long lapEnd = (long) Math.floor(curTime / (double) duration);
        for (long lap = lapStart; lap <= lapEnd; lap++) {
            double base = lap * (double) duration;
            for (ClipEvent event : events) {
                double abs = base + event.time();
                if (abs > prevTime && abs <= curTime) {
                    out.accept(event);
                }
            }
        }
    }
}
