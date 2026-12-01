package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.notify.NotifyCollector;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonRemapping;
import java.util.Arrays;
import java.util.Comparator;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An immutable animation clip: a set of {@link Track}s plus notifies and metadata.
 * Time unit is seconds (glTF / Unity native). A clip is independent of any skeleton;
 * a {@link ClipBinding} resolves its joint names against a concrete skeleton at load time.
 */
public final class Clip {
    private final String name;
    private final float duration;
    private final boolean loop;
    private final Track[] tracks;
    private final NotifyEvent[] notifies;
    /** Covers every {@link NotifyEvent#track()}; at least one. See {@link NotifyTrack}. */
    private final NotifyTrack[] notifyTracks;

    private final ClipCurve[] curves;
    private final SyncMarker[] syncMarkers;
    private final RootMotionTrack rootMotion; // nullable
    /**
     * Whether whatever plays this clip may take its {@link #rootMotion} as movement — Unreal's
     * per-sequence {@code bEnableRootMotion} (doc 24 §4.9.1). Off by default: an imported clip
     * carries its root track for the graph's in-place preview, and moving the owner is a choice
     * the author makes per clip. In the pose graph the flag alone never moves the owner: it makes a
     * clip feed the graph's root motion under any mode (for warping nodes to read), and whether the
     * owner moves by that is the graph-wide {@code RootMotionMode}'s call. Without it a clip feeds
     * nothing under any mode, Root Motion from Everything included, as in Unreal.
     */
    private final boolean enableRootMotion;
    /**
     * The root held where the first frame has it, wherever this clip plays — Unreal's per-sequence
     * {@code bForceRootLock}, "Force Root Bone Lock even if Root Motion is not enabled" (applied in
     * {@code UE::Anim::Decompression::DecompressPose}). Off by default.
     *
     * <p>At the first frame, which is Unreal's {@code RootMotionRootLock = AnimFirstFrame}; Unreal defaults
     * the lock to the reference pose instead. No choice of place here because there is none for an
     * extracted clip either: the importer pins every clip's root at its own first key.
     *
     * <p>For a clip authored travelling (a walk that moves its root forward, a jump that lifts it) played by
     * something that does not take the travel as movement. Every pose graph player under the default
     * {@code Root Motion from Montages Only} is one, and plays the root as authored: the mesh walks off
     * ahead of its body and snaps back every loop. Locked, the clip plays on the spot. Movement does not
     * change — a montage that takes the travel still takes it; only the pose stops showing it.
     *
     * <p>Its position, height included, and its heading — not its lean. Unreal resets the whole root
     * transform; our rigs' root motion joint is a hips that leans, rolls and tucks the whole body (see
     * {@code ImportSettings.extractVerticalRootMotion}), and locking its rotation outright would play a walk
     * from a frozen pelvis. So the turn the importer lifts stays at the first frame's and the rest of the
     * rotation plays. The height is locked whatever the source's vertical setting, as Unreal's is: a clip
     * whose crouch is the point of it — a landing — is one not to lock.
     *
     * <p>Only what the importer lifted out of the root can be held: a clip with no {@link #rootMotion}
     * (its root never moves, or its source keeps the travel baked in) plays as it is.
     */
    private final boolean forceRootLock;
    /**
     * Whether this clip's poses are deltas, and from what — Unreal's four {@code AdditiveSettings}
     * fields (doc 30 §3.2). {@link AdditiveSettings#NONE} for every clip an importer produces and
     * every one written before additive existed.
     */
    private final AdditiveSettings additive;
    /**
     * Asset reference of the skeleton this clip was authored/imported against (empty when unspecified). Used by
     * {@link ClipBinding#bind(Clip, com.lowdragmc.entitystudio.core.skeleton.Skeleton, com.lowdragmc.entitystudio.core.animgraph.SkeletonResolver)}
     * to build a {@link SkeletonRemapping} when played on a compatible skeleton (doc 23 §2.3).
     */
    private final String skeletonRef;

    /**
     * A clip with no named curves — every clip an importer produces. An overload rather than a
     * changed signature, so the ordinary case does not make every call site and fixture say so.
     */
    public Clip(
            String name,
            float duration,
            boolean loop,
            Track[] tracks,
            NotifyEvent[] notifies,
            RootMotionTrack rootMotion) {
        this(name, duration, loop, tracks, notifies, NO_CURVES, rootMotion);
    }

    public Clip(
            String name,
            float duration,
            boolean loop,
            Track[] tracks,
            NotifyEvent[] notifies,
            ClipCurve[] curves,
            RootMotionTrack rootMotion) {
        this(name, duration, loop, tracks, notifies, curves, NO_MARKERS, rootMotion);
    }

    public Clip(
            String name,
            float duration,
            boolean loop,
            Track[] tracks,
            NotifyEvent[] notifies,
            ClipCurve[] curves,
            SyncMarker[] syncMarkers,
            RootMotionTrack rootMotion) {
        this(
                name,
                duration,
                loop,
                tracks,
                notifies,
                NO_NOTIFY_TRACKS,
                curves,
                syncMarkers,
                rootMotion,
                false,
                false,
                AdditiveSettings.NONE,
                "");
    }

    /** The full shape: named notify tracks as well. Missing track names are filled in by {@link NotifyTrack#covering}. */
    public Clip(
            String name,
            float duration,
            boolean loop,
            Track[] tracks,
            NotifyEvent[] notifies,
            NotifyTrack[] notifyTracks,
            ClipCurve[] curves,
            SyncMarker[] syncMarkers,
            RootMotionTrack rootMotion) {
        this(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                curves,
                syncMarkers,
                rootMotion,
                false,
                false,
                AdditiveSettings.NONE,
                "");
    }

    private Clip(
            String name,
            float duration,
            boolean loop,
            Track[] tracks,
            NotifyEvent[] notifies,
            NotifyTrack[] notifyTracks,
            ClipCurve[] curves,
            SyncMarker[] syncMarkers,
            RootMotionTrack rootMotion,
            boolean enableRootMotion,
            boolean forceRootLock,
            AdditiveSettings additive,
            String skeletonRef) {
        if (duration <= 0) throw new IllegalArgumentException("clip duration must be positive: " + duration);
        for (Track track : tracks) {
            if (track.endTime() > duration + 1e-4f) {
                throw new IllegalArgumentException("track " + track.jointName() + "/" + track.path() + " ends at "
                        + track.endTime() + " > duration " + duration);
            }
        }
        for (NotifyEvent notify : notifies) {
            if (notify.time() < 0 || notify.time() > duration) {
                throw new IllegalArgumentException(
                        "notify '" + notify.label() + "' at " + notify.time() + " outside [0, " + duration + "]");
            }
            // the same rule tracks obey: a window that closes after the clip has ended describes
            // something the clip cannot play
            if (notify.endTime() > duration + 1e-4f) {
                throw new IllegalArgumentException(
                        "notify '" + notify.label() + "' ends at " + notify.endTime() + " > duration " + duration);
            }
        }
        for (ClipCurve curve : curves) {
            // the same rule tracks obey, for the same reason: a clip is not allowed to describe
            // something happening after it has ended
            if (curve.endTime() > duration + 1e-4f) {
                throw new IllegalArgumentException(
                        "curve " + curve.name() + " ends at " + curve.endTime() + " > duration " + duration);
            }
        }
        for (SyncMarker marker : syncMarkers) {
            // the same rule events obey: a landmark outside the clip is one no follower could ever
            // be positioned against, and a leader would publish a pair nothing can resolve
            if (marker.time() < 0 || marker.time() > duration) {
                throw new IllegalArgumentException(
                        "sync marker '" + marker.name() + "' at " + marker.time() + " outside [0, " + duration + "]");
            }
        }
        this.name = name;
        this.duration = duration;
        this.loop = loop;
        this.tracks = tracks.clone();
        this.notifies = notifies.clone();
        this.curves = curves.clone();
        this.syncMarkers = syncMarkers.clone();
        // By time, then by track: two notifies at one instant fire in lane order, which is what
        // Unreal's FAnimNotifyEvent::TrackIndex means at runtime ("sorting priority").
        Arrays.sort(this.notifies, Comparator.comparingDouble(NotifyEvent::time).thenComparingInt(NotifyEvent::track));
        this.notifyTracks = NotifyTrack.covering(notifyTracks.clone(), this.notifies);
        // Sorted, and every lookup depends on it: the follower search walks forward from a matched
        // previous marker to find the next one, so an out-of-order array would hand back a pair that
        // brackets nothing.
        Arrays.sort(this.syncMarkers);
        this.rootMotion = rootMotion;
        this.enableRootMotion = enableRootMotion;
        this.forceRootLock = forceRootLock;
        this.additive = additive == null ? AdditiveSettings.NONE : additive;
        this.skeletonRef = skeletonRef == null ? "" : skeletonRef;
    }

    /** The same clip with {@link #enableRootMotion()} set; this instance when nothing changes. */
    public Clip withRootMotionEnabled(boolean on) {
        if (on == enableRootMotion) {
            return this;
        }
        return new Clip(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                curves,
                syncMarkers,
                rootMotion,
                on,
                forceRootLock,
                additive,
                skeletonRef);
    }

    /** The same clip with {@link #forceRootLock()} set; this instance when nothing changes. */
    public Clip withForceRootLock(boolean on) {
        if (on == forceRootLock) {
            return this;
        }
        return new Clip(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                curves,
                syncMarkers,
                rootMotion,
                enableRootMotion,
                on,
                additive,
                skeletonRef);
    }

    /**
     * The same clip with one more curve on it; this instance when it already has one by that name.
     *
     * <p>How a clip tells the graph something that is not a bone — Unreal's animation curves, and
     * the way a montage switches foot IK off while it owns the legs: the slot accumulates a playing
     * clip's curves weighted by its own blend, so a curve that is 1 for the length of an attack
     * fades in and out with the montage, and a skeletal control reading it fades with it.
     */
    public Clip withCurve(ClipCurve curve) {
        for (ClipCurve existing : curves) {
            if (existing.name().equals(curve.name())) {
                return this;
            }
        }
        ClipCurve[] grown = Arrays.copyOf(curves, curves.length + 1);
        grown[curves.length] = curve;
        return new Clip(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                grown,
                syncMarkers,
                rootMotion,
                enableRootMotion,
                forceRootLock,
                additive,
                skeletonRef);
    }

    /**
     * The same clip with these bone tracks and this length in place of its own: its notifies, curves, sync markers,
     * root motion and every setting as they are. What a clip edited elsewhere and baked back is written as.
     *
     * @throws IllegalArgumentException when something the clip keeps (a notify, a curve) or a track ends after
     *     {@code duration}
     */
    public Clip withTracks(Track[] tracks, float duration) {
        return withTracks(tracks, duration, rootMotion);
    }

    /** {@link #withTracks(Track[], float)} with this root motion in place of its own (none for none). */
    public Clip withTracks(Track[] tracks, float duration, @Nullable RootMotionTrack rootMotion) {
        return new Clip(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                curves,
                syncMarkers,
                rootMotion,
                enableRootMotion,
                forceRootLock,
                additive,
                skeletonRef);
    }

    /** The same clip with {@link #additive()} set; this instance when nothing changes. */
    public Clip withAdditive(AdditiveSettings settings) {
        AdditiveSettings wanted = settings == null ? AdditiveSettings.NONE : settings;
        if (wanted.equals(additive)) {
            return this;
        }
        return new Clip(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                curves,
                syncMarkers,
                rootMotion,
                enableRootMotion,
                forceRootLock,
                wanted,
                skeletonRef);
    }

    /** The same clip with {@link #skeletonRef()} set; this instance when nothing changes. */
    public Clip withSkeletonRef(@Nullable String ref) {
        String wanted = ref == null ? "" : ref;
        if (wanted.equals(skeletonRef)) {
            return this;
        }
        return new Clip(
                name,
                duration,
                loop,
                tracks,
                notifies,
                notifyTracks,
                curves,
                syncMarkers,
                rootMotion,
                enableRootMotion,
                forceRootLock,
                additive,
                wanted);
    }

    /** Asset ref of the skeleton this clip was authored against, or {@code ""} when unspecified. */
    public String skeletonRef() {
        return skeletonRef;
    }

    private static final ClipCurve[] NO_CURVES = new ClipCurve[0];
    private static final SyncMarker[] NO_MARKERS = new SyncMarker[0];
    private static final NotifyTrack[] NO_NOTIFY_TRACKS = new NotifyTrack[0];
    /** For a caller with nothing to say — most importers and most fixtures. */
    public static final NotifyEvent[] NO_NOTIFIES = new NotifyEvent[0];

    public String name() {
        return name;
    }

    public float duration() {
        return duration;
    }

    public boolean loop() {
        return loop;
    }

    public int trackCount() {
        return tracks.length;
    }

    public Track track(int index) {
        return tracks[index];
    }
    /** Sorted by time, then track. */
    public int notifyCount() {
        return notifies.length;
    }

    public NotifyEvent notify(int index) {
        return notifies[index];
    }
    /** The named notify tracks; always covers every notify's track index. */
    public int notifyTrackCount() {
        return notifyTracks.length;
    }

    public NotifyTrack notifyTrack(int index) {
        return notifyTracks[index];
    }

    public NotifyTrack[] notifyTracks() {
        return notifyTracks.clone();
    }

    /** Sorted by time. See {@link SyncMarker} for why these are not events. */
    public int syncMarkerCount() {
        return syncMarkers.length;
    }

    public SyncMarker syncMarker(int index) {
        return syncMarkers[index];
    }

    public int curveCount() {
        return curves.length;
    }

    public ClipCurve curve(int index) {
        return curves[index];
    }

    public RootMotionTrack rootMotion() {
        return rootMotion;
    }
    /** See the field: whether a montage may move the owner by this clip's root track. */
    public boolean enableRootMotion() {
        return enableRootMotion;
    }
    /** See the field: whether the root is held at its first frame wherever this clip plays. */
    public boolean forceRootLock() {
        return forceRootLock;
    }
    /** Never null; {@link AdditiveSettings#NONE} for an ordinary clip. */
    public AdditiveSettings additive() {
        return additive;
    }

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
        sampleAt(normalizeTime(time), binding, dest, cursors);
    }

    /**
     * {@link #sample} at a time held within the clip rather than wrapped: a looping clip's end is its last keys, not its
     * first. What reads the clip as its file has it, a frame at a time ({@link ClipFrames}).
     */
    public void sampleWithin(float time, ClipBinding binding, LocalPose dest, SampleCursors cursors) {
        sampleAt(Math.min(Math.max(time, 0f), duration), binding, dest, cursors);
    }

    private void sampleAt(float t, ClipBinding binding, LocalPose dest, SampleCursors cursors) {
        float[] out = cursors.scratch;
        SkeletonRemapping remapping = binding.remapping();
        if (remapping == null || remapping.isIdentity()) {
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
            return;
        }
        Vector3f v = cursors.retargetVec;
        Quaternionf q = cursors.retargetQuat;
        for (int i = 0; i < tracks.length; i++) {
            int joint = binding.jointOf(i);
            if (joint < 0) continue;
            Track track = tracks[i];
            cursors.cursor[i] = track.sample(t, cursors.cursor[i], out);
            switch (track.path()) {
                case TRANSLATION -> {
                    v.set(out[0], out[1], out[2]);
                    remapping.retargetTranslation(joint, v);
                    dest.setTranslation(joint, v.x, v.y, v.z);
                }
                case ROTATION -> {
                    q.set(out[0], out[1], out[2], out[3]);
                    remapping.retargetRotation(joint, q);
                    dest.setRotation(joint, q.x, q.y, q.z, q.w);
                }
                case SCALE -> dest.setScale(joint, out[0], out[1], out[2]);
            }
        }
    }

    /**
     * Reports every notify the playhead crossed in {@code (prevTime, curTime]} of raw
     * playback time (not wrapped into the clip), in chronological order.
     *
     * <p>The one rule, for the graph's players, a blend space's samples and the editor's single-clip
     * preview alike — a preview that decided for itself when a footstep counts as crossed would
     * drift from the world, and an author would tune against a preview that lies. The forward,
     * paused and backward cases are Unreal's {@code UAnimSequenceBase::GetAnimNotifiesFromDeltaPositions}.
     *
     * <ul>
     *   <li>A point is crossed when {@code prev < time <= cur}.</li>
     *   <li>A state is reported when its window overlaps the interval:
     *       {@code time <= cur && endTime > prev}, with {@code reachedEnd} set when {@code cur} is
     *       at or past the window's end. It is reported every update it overlaps, which is how the
     *       dispatcher knows it is still active.</li>
     *   <li>Looping: once per lap; a wrap reports the tail of one lap then the head of the next.</li>
     *   <li>Non-looping: time saturates at {@code duration}; a point exactly there fires once.</li>
     *   <li>Paused ({@code cur == prev}): no point fires, but a state whose window contains
     *       {@code cur} is still reported, so pausing inside a window does not end it ("only Notify
     *       States will be extracted").</li>
     *   <li>Backwards ({@code cur < prev}: a negative play rate, a scrub to the left): a point is
     *       crossed when {@code cur <= time < prev} — the mirror image of forward, with the end the
     *       playhead came from exclusive. A state is reported when {@code time < prev && endTime >= cur},
     *       with {@code reachedEnd} once {@code cur} is at or before its start: a window played
     *       backwards ends where it began. Looping: once per lap, later laps first, so the order is
     *       still the order they were crossed in.</li>
     *   <li>The first update after the playhead was placed — a play, a scrub, a jump to a section —
     *       passes {@code placed}: see {@link #collectNotifies(float, float, boolean, boolean,
     *       NotifyCollector)}.</li>
     * </ul>
     *
     * @param loop whether the caller is cycling the clip — the player's word, which may override
     *             {@link #loop()}; a blend space always cycles its samples
     */
    public void collectNotifies(float prevTime, float curTime, boolean loop, NotifyCollector out) {
        collectNotifies(prevTime, curTime, loop, false, out);
    }

    /**
     * How far behind a placed playhead its first crossing reaches for a point — past one sitting
     * exactly there, and nowhere near anything before it.
     */
    public static final float PLACED_REACH = 1e-4f;

    /**
     * The same, for the first update after the playhead was placed at {@code prevTime} rather than
     * having moved there.
     *
     * <p>A point exactly where a play begins is not inside {@code (prev, cur]}, so a placed crossing
     * also takes the points at {@code prevTime} itself. Only the points: a window that ends exactly
     * there closed before the playhead arrived. Passing a {@code prevTime} nudged below the playhead
     * instead does both, and a montage jumping into a section opened and closed again, for one step,
     * every window that ended where that section begins.
     *
     * @param placed whether the playhead was put at {@code prevTime} since the last update
     */
    public void collectNotifies(float prevTime, float curTime, boolean loop, boolean placed, NotifyCollector out) {
        if (notifies.length == 0) {
            return;
        }
        if (!loop) {
            collectNonLooping(notifies, prevTime, curTime, duration, placed, out);
            return;
        }
        float at = wrap(curTime, duration);
        if (curTime == prevTime && !placed) {
            for (NotifyEvent notify : notifies) {
                if (notify.isState() && notify.time() <= at && notify.endTime() > at) {
                    out.accept(notify, at, false);
                }
            }
            return;
        }
        if (curTime < prevTime) {
            float pointsFrom = placed ? prevTime + PLACED_REACH : prevTime;
            long lapHigh = (long) Math.floor(pointsFrom / (double) duration);
            long lapLow = (long) Math.floor(curTime / (double) duration);
            for (long lap = lapHigh; lap >= lapLow; lap--) {
                double base = lap * (double) duration;
                for (NotifyEvent notify : notifies) {
                    reportBackwards(notify, base, prevTime, pointsFrom, curTime, at, out);
                }
            }
            return;
        }
        float pointsFrom = placed ? prevTime - PLACED_REACH : prevTime;
        long lapStart = (long) Math.floor(pointsFrom / (double) duration);
        long lapEnd = (long) Math.floor(curTime / (double) duration);
        for (long lap = lapStart; lap <= lapEnd; lap++) {
            double base = lap * (double) duration;
            for (NotifyEvent notify : notifies) {
                report(notify, base, prevTime, pointsFrom, curTime, at, out);
            }
        }
    }

    /**
     * The non-looping half of {@link #collectNotifies}'s rule, on any time-sorted notify array
     * with a hard end at {@code end}: a montage's own notify track is one of these too, and it
     * must cross its notifies exactly the way a clip crosses its own.
     */
    public static void collectNonLooping(
            NotifyEvent[] notifies, float prevTime, float curTime, float end, NotifyCollector out) {
        collectNonLooping(notifies, prevTime, curTime, end, false, out);
    }

    /** The same, {@code placed} as {@link #collectNotifies(float, float, boolean, boolean, NotifyCollector)} says. */
    public static void collectNonLooping(
            NotifyEvent[] notifies, float prevTime, float curTime, float end, boolean placed, NotifyCollector out) {
        if (notifies.length == 0) {
            return;
        }
        if (curTime == prevTime && !placed) {
            float at = Math.min(Math.max(curTime, 0f), end);
            for (NotifyEvent notify : notifies) {
                if (notify.isState() && notify.time() <= at && notify.endTime() > at) {
                    out.accept(notify, at, false);
                }
            }
            return;
        }
        if (curTime < prevTime) {
            float at = Math.min(Math.max(curTime, 0f), end);
            float from = Math.min(prevTime, end); // saturated at the end: nothing above it was ever reached
            float to = Math.max(curTime, 0f);
            if (from <= to) {
                return;
            }
            float pointsFrom = placed ? from + PLACED_REACH : from;
            for (NotifyEvent notify : notifies) {
                reportBackwards(notify, 0.0, from, pointsFrom, to, at, out);
            }
            return;
        }
        float to = Math.min(curTime, end);
        float from = prevTime;
        if (from > to || from == to && !placed) {
            return; // saturated at the end: nothing left to cross
        }
        float pointsFrom = placed ? from - PLACED_REACH : from;
        for (NotifyEvent notify : notifies) {
            report(notify, 0.0, from, pointsFrom, to, to, out);
        }
    }

    /**
     * {@link #report} with the playhead moving the other way — Unreal's backward branch. The end the
     * playhead left ({@code prev}) is exclusive and the end it reached ({@code cur}) inclusive, as
     * forward; a state has "reached its end" once the playhead is at or before its start.
     */
    private static void reportBackwards(
            NotifyEvent notify, double base, float prev, float pointsFrom, float cur, float at, NotifyCollector out) {
        double start = base + notify.time();
        if (!notify.isState()) {
            if (start < pointsFrom && start >= cur) {
                out.accept(notify, at, false);
            }
            return;
        }
        double end = base + notify.endTime();
        if (start < prev && end >= cur) {
            out.accept(notify, at, cur <= start);
        }
    }

    /**
     * One notify against one lap's copy of the interval — a point from {@code pointsFrom}, which is
     * {@code prev} but for a placed crossing, and a window from {@code prev} always.
     */
    private static void report(
            NotifyEvent notify, double base, float prev, float pointsFrom, float cur, float at, NotifyCollector out) {
        double start = base + notify.time();
        if (!notify.isState()) {
            if (start > pointsFrom && start <= cur) {
                out.accept(notify, at, false);
            }
            return;
        }
        double end = base + notify.endTime();
        if (start <= cur && end > prev) {
            out.accept(notify, at, cur >= end);
        }
    }
}
