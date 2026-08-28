package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import org.jetbrains.annotations.Nullable;

/**
 * Marker-based sync: the arithmetic that lets a walk and a run agree about where their feet are
 * rather than merely about what fraction of their own loop they are at.
 *
 * <p>Both directions are Unreal's, from {@code AnimSequence.cpp}:
 * {@link #positionAt} is {@code GetMarkerSyncPositionFromMarkerIndicies} (:4177), and
 * {@link #timeFor} is {@code GetMarkerIndicesForPosition} (:4259) composed with
 * {@code GetCurrentTimeFromMarkers} (:4229).
 *
 * <h2>How the two halves fit together</h2>
 *
 * <p>The group's leader turns its own playhead into a {@link Position} — "40% of the way from
 * {@code LeftFoot} to {@code RightFoot}" — and every follower turns that back into a time <b>in its
 * own clip</b>, using its own markers of those names. Nothing about the leader's duration, its
 * number of steps, or where in its cycle those steps sit reaches the follower; only the names and
 * the fraction do. That is the whole difference from phase sync, which shares a number that only
 * means the same thing in both clips if both cycles have the same internal shape.
 *
 * <h2>⚠️ One deliberate simplification from Unreal</h2>
 *
 * <p>Unreal tracks marker <i>indices</i> across frames on the tick record, so a player knows which
 * of its several {@code LeftFoot} markers it last passed. We derive the pair from the playhead
 * instead ({@link #positionAt}) and, on the follower side, break ties by <b>which candidate pair
 * lands nearest the follower's current time</b> — which is Unreal's own tie-break in the same
 * function, and gives the same answer for a playhead that moves forward in steps smaller than the
 * gap between two same-named markers. What it cannot do is survive a jump of more than half a
 * cycle in one frame; a clip scrubbed like that re-anchors to the nearest interpretation, which is
 * the behaviour you want from a scrub anyway.
 */
public final class MarkerSync {

    private MarkerSync() {
    }

    /**
     * Where a playhead sits, expressed in a way another clip can act on.
     *
     * <p>An empty name is Unreal's {@code NAME_None}: the clip boundary rather than a marker.
     * {@code ("", "LeftFoot", 0.5)} means "half way from the start of the clip to the first
     * {@code LeftFoot}", which is what a non-looping clip's opening stretch looks like.
     *
     * @param alpha 0 at {@code previousName}, 1 at {@code nextName}
     */
    public record Position(String previousName, String nextName, float alpha) {

        /** Nothing to sync against — no marker on either side. Unreal's {@code IsValid()} inverted. */
        public boolean isEmpty() {
            return previousName.isEmpty() && nextName.isEmpty();
        }
    }

    /** The position a clip with no usable markers reports, and the one followers ignore. */
    public static final Position NONE = new Position("", "", 0f);

    /**
     * The leader's half: this clip's playhead as a marker position.
     *
     * @param time normalized time (0..duration), as {@link Clip#normalizeTime} produces
     */
    public static Position positionAt(Clip clip, float time) {
        int count = clip.syncMarkerCount();
        if (count == 0) {
            return NONE;
        }
        // the pair that brackets `time`; either side may fall off the end, which is the boundary case
        int prev = -1;
        int next = -1;
        for (int i = 0; i < count; i++) {
            if (clip.syncMarker(i).time() <= time) {
                prev = i;
            } else {
                next = i;
                break;
            }
        }
        if (clip.loop()) {
            // ⚠️ On a looping clip there is no boundary: past the last marker the next one is the
            // first marker of the following lap, and before the first it is the last of the
            // previous. Falling back to the clip's start and end here instead would make the
            // stretch across the loop point the one place two clips are NOT locked together — the
            // seam nobody looks at, in the mode whose entire purpose is looping locomotion.
            if (prev < 0) {
                prev = count - 1;
            }
            if (next < 0) {
                next = 0;
            }
        }
        float duration = clip.duration();
        String previousName = prev < 0 ? "" : clip.syncMarker(prev).name();
        String nextName = next < 0 ? "" : clip.syncMarker(next).name();
        float prevTime = prev < 0 ? 0f : clip.syncMarker(prev).time();
        float nextTime = next < 0 ? duration : clip.syncMarker(next).time();
        float current = time;
        // Unreal's three cases, verbatim (AnimSequence.cpp:4206-4219)
        if (prevTime > nextTime) {
            if (prevTime > current) {
                prevTime -= duration;
            }
            if (nextTime < current) {
                nextTime += duration;
            }
        } else if (prevTime > current) {
            current += duration;
        }
        if (prevTime == nextTime) {
            prevTime -= duration;
        }
        return new Position(previousName, nextName, (current - prevTime) / (nextTime - prevTime));
    }

    /**
     * The follower's half: the time in <b>this</b> clip that matches the leader's position, or
     * {@code -1} when this clip cannot honour it.
     *
     * <p>⚠️ Returning -1 rather than a guess is the point. A clip that carries no marker of the
     * leader's name has no opinion about where {@code LeftFoot} is, and inventing one — falling
     * back to the phase, clamping to zero, taking the first marker — would look synced and be
     * wrong. The caller runs it on phase sync instead, which is the honest weaker guarantee.
     *
     * @param currentTime this clip's normalized playhead, used only to disambiguate between
     *                    several candidate pairs with the same names
     */
    public static float timeFor(Clip clip, Position position, float currentTime) {
        if (position.isEmpty() || clip.syncMarkerCount() == 0) {
            return -1f;
        }
        float duration = clip.duration();
        int count = clip.syncMarkerCount();
        float best = -1f;
        float bestDiff = Float.MAX_VALUE;
        for (int p = 0; p < count; p++) {
            if (!clip.syncMarker(p).name().equals(position.previousName())) {
                continue;
            }
            // forward from p, wrapping once when the clip loops — Unreal's EndCount
            int end = clip.loop() ? count + p + 1 : count;
            for (int n = p + 1; n < end; n++) {
                int nextIndex = n % count;
                SyncMarker nextMarker = clip.syncMarker(nextIndex);
                if (!nextMarker.name().equals(position.nextName())) {
                    continue;
                }
                float prevTime = clip.syncMarker(p).time();
                float nextTime = nextMarker.time();
                if (nextTime < prevTime) {
                    nextTime += duration;   // the pair wraps the loop point
                }
                float candidate = prevTime + position.alpha() * (nextTime - prevTime);
                if (candidate >= duration) {
                    candidate -= duration;
                }
                float diff = cyclicDistance(candidate, currentTime, duration, clip.loop());
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = candidate;
                }
                break;   // the first match after p is this p's pair; later ones belong to later p
            }
        }
        return best;
    }

    /**
     * How far apart two times are, the short way round on a looping clip.
     *
     * <p>⚠️ Plain {@code abs(a - b)} is what makes the tie-break pick the wrong pair at the seam: a
     * candidate at 0.02 and a playhead at 0.98 are 0.04 apart on a one-second loop and 0.96 apart
     * by subtraction, so the pair on the far side of the clip wins and the follower jumps a whole
     * cycle backwards exactly as it crosses the loop point.
     */
    private static float cyclicDistance(float a, float b, float duration, boolean looping) {
        float diff = Math.abs(a - b);
        return looping ? Math.min(diff, duration - diff) : diff;
    }

    /**
     * Whether two clips can be marker-synced at all — do they share any marker name?
     *
     * <p>Used to decide a group's mode once rather than per frame, and to say something useful when
     * an author marks up one clip of a locomotion set and not the others.
     */
    public static boolean shareAnyMarker(@Nullable Clip a, @Nullable Clip b) {
        if (a == null || b == null) {
            return false;
        }
        for (int i = 0; i < a.syncMarkerCount(); i++) {
            for (int j = 0; j < b.syncMarkerCount(); j++) {
                if (a.syncMarker(i).name().equals(b.syncMarker(j).name())) {
                    return true;
                }
            }
        }
        return false;
    }
}
