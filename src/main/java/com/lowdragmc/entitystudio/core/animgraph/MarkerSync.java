package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.SyncMarker;
import org.jetbrains.annotations.Nullable;

/**
 * Marker-based sync: the arithmetic that lets a walk and a run agree about where their feet are rather than merely
 * about what fraction of their own loop they are at.
 *
 * <p>Both directions are Unreal's, from {@code AnimSequence.cpp}: {@link #positionAt} is
 * {@code GetMarkerSyncPositionFromMarkerIndicies}, and {@link #timeFor} is {@code GetMarkerIndicesForPosition}
 * composed with {@code GetCurrentTimeFromMarkers}.
 *
 * <p>The group's leader turns its own playhead into a {@link Position} ("40% of the way from {@code LeftFoot} to
 * {@code RightFoot}"), and every follower turns that back into a time in its own clip, using its own markers of those
 * names. Only the names and the fraction reach the follower, not the leader's duration or step count. That is the
 * difference from phase sync, which shares a number that only means the same thing in both clips if both cycles have
 * the same internal shape.
 *
 * <p>One deliberate simplification from Unreal, which tracks marker indices across frames on the tick record, so a
 * player knows which of its several {@code LeftFoot} markers it last passed. We derive the pair from the playhead
 * instead ({@link #positionAt}) and, on the follower side, break ties by which candidate pair lands nearest the
 * follower's current time — Unreal's own tie-break in the same function, giving the same answer for a playhead that
 * moves forward in steps smaller than the gap between two same-named markers. It cannot survive a jump of more than
 * half a cycle in one frame: a clip scrubbed like that re-anchors to the nearest interpretation, which is what a scrub
 * wants anyway.
 */
public final class MarkerSync {

    private MarkerSync() {}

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
            // On a looping clip there is no boundary: past the last marker the next one is the
            // first of the following lap, and before the first it is the last of the previous.
            // Falling back to the clip's start and end instead would leave the stretch across the
            // loop point the one place two clips are not locked together.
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
            // one marker paired with itself: the lap from it to the next lap's. By here current is at or past it (the
            // branch above moved it a lap on otherwise); taking the lap before instead put a time after the marker
            // past the end of its pair, an alpha above 1
            nextTime += duration;
        }
        return new Position(previousName, nextName, (current - prevTime) / (nextTime - prevTime));
    }

    /**
     * The follower's half: the time in this clip that matches the leader's position, or {@code -1} when this clip
     * cannot honour it.
     *
     * <p>-1 rather than a guess: a clip with no marker of the leader's names has no opinion about where
     * {@code LeftFoot} is, and inventing one (the phase, zero, the first marker) would look synced and be wrong. The
     * caller runs it on phase sync instead, the honest weaker guarantee.
     *
     * @param currentTime this clip's normalized playhead, used only to choose between several candidate pairs with
     *                    the same names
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
                // the pair wraps the loop point. A marker paired with itself (a clip with one, or a leader with one
                // whose name this clip has once) is a whole lap, as the leader's half measures it: left at zero
                // length, every alpha landed on the marker and the follower stood still on it
                if (nextTime < prevTime || (n >= count && nextTime == prevTime)) {
                    nextTime += duration;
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
                break; // the first match after p is this p's pair; later ones belong to later p
            }
        }
        return best;
    }

    /**
     * How far apart two times are, the short way round on a looping clip.
     *
     * <p>Not plain {@code abs(a - b)}, which picks the wrong pair at the seam: a candidate at 0.02 and a playhead at
     * 0.98 are 0.04 apart on a one-second loop and 0.96 by subtraction, so the follower would jump a whole cycle back
     * as it crosses the loop point.
     */
    private static float cyclicDistance(float a, float b, float duration, boolean looping) {
        float diff = Math.abs(a - b);
        return looping ? Math.min(diff, duration - diff) : diff;
    }

    /**
     * Whether two clips can be marker-synced at all — do they share any marker name? Only tests call it: the runtime
     * decides per frame, from the leader's markers ({@code AnimGraphInstance.syncMarkerPosition}) and the follower's
     * ({@link #timeFor}).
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
