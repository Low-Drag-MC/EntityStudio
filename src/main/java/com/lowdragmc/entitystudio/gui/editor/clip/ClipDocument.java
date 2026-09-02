package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The edit-time, mutable form of a {@link Clip} — the clip editor's document, the counterpart of
 * {@code BlendSpaceDocument}.
 *
 * <p>{@link Clip} is immutable and its constructor <b>throws</b> on invalid data (duration ≤ 0, a
 * track ending past the duration, an event outside {@code [0, duration]}). Editing has to happen
 * somewhere that cannot be in an invalid state on the way from one valid state to another, and a
 * throw inside a UI callback takes the editor down. That somewhere is this class: every edit is a
 * method here, every method leaves the document valid, and {@link #toAsset()} can therefore never
 * throw.
 *
 * <h2>What it holds</h2>
 *
 * <ul>
 *   <li><b>Channels</b> — the base animation's own {@code (joint, path)} curves, as imported.</li>
 *   <li><b>Notifies</b> — points and windows on lanes, which become {@link NotifyEvent}s.</li>
 *   <li><b>Curves</b> — named float curves, which become {@link ClipCurve}s.</li>
 *   <li><b>Additive layer</b> — per-joint corrections, <b>editor-only</b>, baked into the channels
 *       on the way out. See {@link AdditiveBake}.</li>
 * </ul>
 *
 * <h2>Duration is derived, not authored</h2>
 *
 * <p>The importer already computes {@code duration = max(last key time)} (glTF's own rule), so an
 * independently authored duration would be a second answer to a question the content already
 * answers — and the shorter of the two is exactly the invalid state {@link Clip} rejects.
 * {@link #authoredDuration} is therefore a <i>floor-raising</i> override: the effective
 * {@link #duration()} is {@code max(authored, contentEnd, MIN_DURATION)}. Padding a clip works;
 * "shortening" it below its own keys does not, and cropping is deleting keys.
 *
 * <h2>What is deliberately not editable here</h2>
 *
 * <p>{@link RootMotionTrack} is carried through verbatim. It is extracted at import time from the
 * root joint's curve (doc 05 §4) and editing the pose curves without re-extracting would leave the
 * two describing different motion.
 */
public final class ClipDocument {

    /** {@link Clip} requires a positive duration; this is the importer's own single-pose fallback. */
    public static final float MIN_DURATION = 1f / 60f;
    /**
     * Two key times closer than this are the same key. {@link Track} requires <i>strictly</i>
     * ascending times, so "close enough to collide" has to be a decision made here rather than an
     * exception thrown there.
     */
    public static final float TIME_EPSILON = 1e-4f;
    /** Key of the editor-only segment inside a clip tag. See {@link #editorSegment()}. */
    public static final String EDITOR_TAG = "esEditor";

    private String name;
    private boolean loop;
    private float authoredDuration;
    private final List<Channel> channels = new ArrayList<>();
    private final List<Notify> notifies = new ArrayList<>();
    /**
     * How many notify lanes the timeline shows — Unreal's {@code AnimNotifyTracks}, which is
     * editor data ({@code AnimSequenceBase.h}: {@code WITH_EDITORONLY_DATA}). Never below one, and
     * never below the highest lane a notify sits on; an empty lane an author added survives a
     * save because it is written to the editor-only segment.
     */
    private int notifyLaneCount = 1;
    /**
     * Sync markers — landmarks other clips line themselves up against, not things that fire.
     * See {@link com.lowdragmc.entitystudio.core.clip.SyncMarker}.
     */
    private final List<Marker> markers = new ArrayList<>();
    private final List<Curve> curves = new ArrayList<>();
    private final List<AdditiveChannel> additive = new ArrayList<>();
    @Nullable
    private RootMotionTrack rootMotion;
    /**
     * What the editor previews this clip on — <b>saved with the clip</b>, in the editor-only segment.
     *
     * <p>These went in {@code ClipEditorState} at first, which meant they lasted exactly as long as
     * the tab: picking a mesh, saving, and reopening put you back where you started. They belong in
     * the file for the same reason the additive layer does — the file is what Save writes, and
     * {@link #EDITOR_TAG} is the part of it the runtime never reads, so a preview choice costs
     * nothing at load time and cannot rot into anything the game depends on.
     *
     * <p>⚠️ Changing one <b>is</b> an edit and dirties the tab. What is not an edit is the
     * <i>inference</i> that fills them when a clip is opened without them — see
     * {@link #setPreviewRigIfUnset}.
     */
    private String previewMeshRef = "";
    private String previewSkeletonRef = "";
    /**
     * The rig the additive layer is baked against, when one is known.
     *
     * <p>Only needed for a correction on a joint the base animation does not already animate: a
     * correction composes with a base transform, and for an unanimated joint that base is the bind
     * pose. Unreal has exactly the same dependency — its bake evaluates into a pose that starts at
     * the reference pose ({@code AnimCompressionTypes.cpp:681-709}).
     *
     * <p>Null is a legitimate state (a document opened before its preview rig resolved); the bake
     * degrades to composing against identity for those joints rather than refusing.
     */
    @Nullable
    private Skeleton bakeSkeleton;

    /** Bumped by every mutation; {@link #toAsset()} rebuilds only when it moved. */
    private int version;
    @Nullable
    private Clip cachedAsset;
    private int cachedVersion = -1;
    /** The rig {@link #cachedAsset} was baked against; part of the cache key, not of the version. */
    @Nullable
    private Skeleton cachedSkeleton;

    private ClipDocument(String name, boolean loop, float authoredDuration, @Nullable RootMotionTrack rootMotion) {
        this.name = name;
        this.loop = loop;
        this.authoredDuration = authoredDuration;
        this.rootMotion = rootMotion;
    }

    // ------------------------------------------------------------------ nested types

    /**
     * Anything with an interpolation mode and a list of keys — a base channel, a named curve, one
     * axis-set of an additive correction.
     *
     * <p>It exists so the key machinery is written once. Inserting, moving, deleting, re-tangenting
     * and switching interpolation are the same operations whatever the keys mean, and three copies
     * of "a fresh CUBIC key takes its neighbours' slopes" is three chances for two of them to drift.
     */
    public abstract static class KeyChannel {
        Interpolation interp;
        final List<Key> keys = new ArrayList<>();

        KeyChannel(Interpolation interp) {
            this.interp = interp;
        }

        /** How many floats one key carries. */
        public abstract int components();

        /** What the details pane and element ids call this channel. */
        public abstract String label();

        public Interpolation interp() { return interp; }
        public int keyCount() { return keys.size(); }
        public Key key(int index) { return keys.get(index); }
        /** Live view, ordered by time. Mutate through {@link ClipDocument}, never directly. */
        public List<Key> keys() { return keys; }

        public int indexOf(Key key) {
            for (int i = 0; i < keys.size(); i++) {
                if (keys.get(i) == key) return i;
            }
            return -1;
        }

        public float endTime() { return keys.isEmpty() ? 0f : keys.get(keys.size() - 1).time; }
    }

    /**
     * One {@code (joint, path)} curve of the base animation — what becomes a {@link Track}.
     *
     * <p>A channel with no keys is a legitimate transient state (you added a row, then deleted its
     * last key); it keeps its row in the UI but is omitted from the asset, because a track with no
     * keyframes is not a track.
     */
    public static final class Channel extends KeyChannel {
        private final String jointName;
        private final TrackPath path;

        private Channel(String jointName, TrackPath path, Interpolation interp) {
            super(interp);
            this.jointName = jointName;
            this.path = path;
        }

        public String jointName() { return jointName; }
        public TrackPath path() { return path; }

        @Override
        public int components() { return path.components(); }

        @Override
        public String label() { return jointName + "/" + path; }
    }

    /**
     * One named float curve — Unreal's {@code FFloatCurve}, the second of its three timeline rows.
     * Named, not bound to anything: see {@link ClipCurve}.
     */
    public static final class Curve extends KeyChannel {
        private String name;

        private Curve(String name, Interpolation interp) {
            super(interp);
            this.name = name;
        }

        public String name() { return name; }

        @Override
        public int components() { return 1; }

        @Override
        public String label() { return name; }
    }

    /**
     * Which part of a joint's local transform an additive correction moves.
     *
     * <p>Three components each, <b>including rotation</b>. Unreal's {@code FTransformCurve} is three
     * {@code FVectorCurve}s and the rotation one holds <b>euler angles</b>, not a quaternion
     * ({@code AnimCurveTypes.h:302-337}). That is not an implementation detail: a quaternion cannot
     * be keyed component-wise into anything an author can reason about, and a correction is exactly
     * the case where someone wants to type "-8 degrees about X".
     *
     * <p>Degrees, XYZ order — the convention LDLib2 already shows for every other rotation in this
     * editor ({@code QuaternionAccessor} displays {@code getEulerAnglesXYZ} in degrees), so a number
     * typed here means what the same number means in the Inspector.
     */
    public enum AdditivePath {
        TRANSLATION,
        ROTATION,
        SCALE;

        /** The value a correction has when it corrects nothing. */
        public float identity() {
            return this == SCALE ? 1f : 0f;
        }
    }

    /** One joint's correction to one part of its transform. Editor-only; see {@link AdditiveBake}. */
    public static final class AdditiveChannel extends KeyChannel {
        private final String jointName;
        private final AdditivePath path;

        private AdditiveChannel(String jointName, AdditivePath path, Interpolation interp) {
            super(interp);
            this.jointName = jointName;
            this.path = path;
        }

        public String jointName() { return jointName; }
        public AdditivePath path() { return path; }

        @Override
        public int components() { return 3; }

        @Override
        public String label() { return jointName + "/" + path; }
    }

    /**
     * One keyframe.
     *
     * <p>{@code inTangent}/{@code outTangent} only mean anything while the channel is
     * {@link Interpolation#CUBIC} — glTF CUBICSPLINE stores {@code (in, value, out)} per key, in
     * units <b>per second</b>. They are kept across a switch to LINEAR/STEP and back, so toggling
     * interpolation to look at something is not destructive.
     */
    public static final class Key {
        private float time;
        private final float[] value;
        private final float[] inTangent;
        private final float[] outTangent;

        private Key(float time, float[] value, float[] inTangent, float[] outTangent) {
            this.time = time;
            this.value = value;
            this.inTangent = inTangent;
            this.outTangent = outTangent;
        }

        public float time() { return time; }
        /** Live array of {@code components()} floats. Write through {@link ClipDocument#setKeyValue}. */
        public float[] value() { return value; }
        public float[] inTangent() { return inTangent; }
        public float[] outTangent() { return outTangent; }
    }

    /**
     * One notify — Unreal's {@code FAnimNotifyEvent}; it becomes a {@link NotifyEvent}. A point
     * when {@link #duration()} is zero, a window otherwise. Mutable, through the document.
     */
    public static final class Notify {
        private float time;
        private float duration;
        private int track;
        private String name;
        /** Structured arguments; see {@link NotifyEvent}. Live — mutate through the document. */
        private CompoundTag args;
        /** What runs it, or null for a named notify. Live: its rows edit it in place. */
        @Nullable
        private NotifyHandler handler;
        private float triggerWeightThreshold = NotifyEvent.DEFAULT_WEIGHT_THRESHOLD;
        private float triggerChance = 1f;
        private boolean triggerOnDedicatedServer = true;
        private boolean triggerOnFollower;
        private NotifyTickType tickType = NotifyTickType.QUEUED;

        private Notify(float time, String name, CompoundTag args, int track) {
            this.time = time;
            this.name = name;
            this.args = args == null ? new CompoundTag() : args;
            this.track = track;
        }

        private Notify(NotifyEvent from) {
            this(from.time(), from.name(), from.args(), from.track());   // args() copies
            duration = from.duration();
            handler = from.handler() == null ? null : from.handler().copy();
            triggerWeightThreshold = from.triggerWeightThreshold();
            triggerChance = from.triggerChance();
            triggerOnDedicatedServer = from.triggerOnDedicatedServer();
            triggerOnFollower = from.triggerOnFollower();
            tickType = from.tickType();
        }

        /** The asset form, clamped into the clip: a window cannot close after the clip has ended. */
        public NotifyEvent toEvent(float clipDuration) {
            float at = Math.min(time, clipDuration);
            float length = Math.min(duration, Math.max(0f, clipDuration - at));
            return new NotifyEvent(at, length, track, name, args, handler == null ? null : handler.copy(),
                    triggerWeightThreshold, triggerChance, triggerOnDedicatedServer, triggerOnFollower,
                    tickType);
        }

        /** An independent copy — what an undo snapshot holds. */
        public Notify copy() {
            Notify made = new Notify(time, name, args.copy(), track);
            made.duration = duration;
            made.handler = handler == null ? null : handler.copy();
            made.triggerWeightThreshold = triggerWeightThreshold;
            made.triggerChance = triggerChance;
            made.triggerOnDedicatedServer = triggerOnDedicatedServer;
            made.triggerOnFollower = triggerOnFollower;
            made.tickType = tickType;
            return made;
        }

        public float time() { return time; }
        public float duration() { return duration; }
        public boolean isState() { return duration > 0f; }
        public float endTime() { return time + duration; }
        public int track() { return track; }
        public String name() { return name; }
        public CompoundTag args() { return args; }
        @Nullable
        public NotifyHandler handler() { return handler; }
        public float triggerWeightThreshold() { return triggerWeightThreshold; }
        public float triggerChance() { return triggerChance; }
        public boolean triggerOnDedicatedServer() { return triggerOnDedicatedServer; }
        public boolean triggerOnFollower() { return triggerOnFollower; }
        public NotifyTickType tickType() { return tickType; }
    }

    // ------------------------------------------------------------------ construction

    public static ClipDocument fromAsset(Clip clip) {
        ClipDocument doc = new ClipDocument(clip.name(), clip.loop(), clip.duration(), clip.rootMotion());
        for (int t = 0; t < clip.trackCount(); t++) {
            Track track = clip.track(t);
            Channel channel = new Channel(track.jointName(), track.path(), track.interp());
            unpackKeys(channel, track.copyTimes(), track.copyValues());
            doc.channels.add(channel);
        }
        for (int n = 0; n < clip.notifyCount(); n++) {
            doc.notifies.add(new Notify(clip.notify(n)));
        }
        doc.notifyLaneCount = doc.lanesInUse();
        for (int m = 0; m < clip.syncMarkerCount(); m++) {
            doc.markers.add(new Marker(clip.syncMarker(m).time(), clip.syncMarker(m).name()));
        }
        for (int c = 0; c < clip.curveCount(); c++) {
            ClipCurve source = clip.curve(c);
            Curve curve = new Curve(source.name(), source.interp());
            unpackKeys(curve, source.copyTimes(), source.copyValues());
            doc.curves.add(curve);
        }
        return doc;
    }

    /** Splits a packed {@code (times, values)} pair back into {@link Key}s. */
    private static void unpackKeys(KeyChannel channel, float[] times, float[] values) {
        int comp = channel.components();
        boolean cubic = channel.interp == Interpolation.CUBIC;
        for (int k = 0; k < times.length; k++) {
            float[] value = new float[comp];
            float[] in = new float[comp];
            float[] out = new float[comp];
            if (cubic) {
                int base = k * comp * 3;
                System.arraycopy(values, base, in, 0, comp);
                System.arraycopy(values, base + comp, value, 0, comp);
                System.arraycopy(values, base + 2 * comp, out, 0, comp);
            } else {
                System.arraycopy(values, k * comp, value, 0, comp);
            }
            channel.keys.add(new Key(times[k], value, in, out));
        }
    }

    /** An empty document — a single-pose clip with no channels, the "new clip" starting point. */
    public static ClipDocument empty(String name) {
        return new ClipDocument(name, true, MIN_DURATION, null);
    }

    /**
     * The immutable asset this document currently describes, <b>with the additive layer baked in</b>.
     *
     * <p>Baked here rather than only on save, so a correction shows in the preview the moment it is
     * made — which is what Unreal does too: its bake is part of producing the data anything actually
     * plays. The document's own channels stay un-baked, so a correction remains editable and
     * removable; see {@link #sourceAsset()}.
     *
     * <p>Cached: the same document at the same {@link #version()} hands back the <b>same
     * instance</b>, which is what lets a preview detect "did anything change" with an identity
     * comparison and no deep equality.
     */
    public Clip toAsset() {
        // ⚠️ Neither the rig nor the un-keyed poses are part of the version — see setBakeSkeleton
        // and posedBones. They ARE part of what the bake produces, so they are part of the cache key.
        if (cachedAsset != null && cachedVersion == version && cachedSkeleton == bakeSkeleton
                && cachedPoseEpoch == poseEpoch) {
            return cachedAsset;
        }
        cachedAsset = AdditiveBake.bake(sourceAsset(), additive, posed, bakeSkeleton);
        cachedVersion = version;
        cachedSkeleton = bakeSkeleton;
        cachedPoseEpoch = poseEpoch;
        return cachedAsset;
    }

    // ------------------------------------------------------------------ un-keyed bone poses

    /**
     * Bones the author has moved but not yet keyed — Unreal's {@code BoneControllers}.
     *
     * <p>⚠️ <b>Not part of {@link #version()} and never written to disk.</b> A moved bone is not an
     * edit to the clip; it becomes one when {@link ClipRecorder#keySelected} turns it into an
     * additive key. Counting it as an edit would mark the tab unsaved for something Save cannot
     * save, which is the shape of the bug this class already had once ({@link #setBakeSkeleton}).
     *
     * <p>They do change what {@link #toAsset()} produces, which is how a drag shows up in the
     * preview immediately — so {@link #poseEpoch} is part of that cache key instead.
     */
    private final java.util.Map<String, BonePose> posed = new java.util.LinkedHashMap<>();
    private int poseEpoch;
    private int cachedPoseEpoch = -1;

    /** Live view, keyed by joint name. Mutate through {@link #posedBone}/{@link #clearPosed}. */
    public java.util.Map<String, BonePose> posedBones() {
        return posed;
    }

    /** The joint's un-keyed pose, creating an identity one the first time it is asked for. */
    public BonePose posedBone(String jointName) {
        return posed.computeIfAbsent(jointName, name -> new BonePose());
    }

    /** Call after mutating a {@link BonePose} so the preview re-bakes. Not an edit; no version bump. */
    public void posesChanged() {
        poseEpoch++;
    }

    public void clearPosed() {
        if (posed.isEmpty()) {
            return;
        }
        posed.clear();
        posesChanged();
    }

    public boolean hasPosedBones() {
        for (BonePose pose : posed.values()) {
            if (!pose.isIdentity()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The asset as authored, <b>before</b> the additive layer is applied.
     *
     * <p>This is what an undo snapshot and the file's editor segment record, and it is why baking is
     * not destructive: {@code source + layer} always reproduces {@link #toAsset()}, whereas the
     * baked clip alone could only be un-baked by inverting the composition — which works right up
     * until a scale is zero.
     */
    public Clip sourceAsset() {
        float duration = duration();
        List<Track> tracks = new ArrayList<>(channels.size());
        for (Channel channel : channels) {
            if (channel.keys.isEmpty()) {
                continue;   // a track with no keyframes is not a track
            }
            tracks.add(buildTrack(channel));
        }
        NotifyEvent[] events = new NotifyEvent[notifies.size()];
        for (int i = 0; i < events.length; i++) {
            events[i] = notifies.get(i).toEvent(duration);
        }
        List<ClipCurve> built = new ArrayList<>(curves.size());
        for (Curve curve : curves) {
            if (curve.keys.isEmpty()) {
                continue;   // same rule as a channel
            }
            built.add(buildCurve(curve));
        }
        com.lowdragmc.entitystudio.core.clip.SyncMarker[] syncMarkers =
                new com.lowdragmc.entitystudio.core.clip.SyncMarker[markers.size()];
        for (int i = 0; i < syncMarkers.length; i++) {
            Marker marker = markers.get(i);
            syncMarkers[i] = new com.lowdragmc.entitystudio.core.clip.SyncMarker(
                    Math.min(marker.time, duration), marker.name);
        }
        return new Clip(name, duration, loop, tracks.toArray(new Track[0]), events,
                built.toArray(new ClipCurve[0]), syncMarkers, rootMotion);
    }

    private Track buildTrack(Channel channel) {
        // q and -q are the same rotation, but sampling nlerps between adjacent keys without
        // re-checking the hemisphere (Track's own contract, fixed at import) — so a rotation key
        // typed in by hand can silently make the interpolation take the long way round. Restoring
        // the invariant is this method's job, and only on the way out: the authored values stay as
        // the user wrote them.
        boolean fixHemisphere = channel.path == TrackPath.ROTATION && channel.keys.size() > 1;
        float[][] packed = packKeys(channel, fixHemisphere);
        return new Track(channel.jointName, channel.path, channel.interp, packed[0], packed[1]);
    }

    private ClipCurve buildCurve(Curve curve) {
        float[][] packed = packKeys(curve, false);
        return new ClipCurve(curve.name, curve.interp, packed[0], packed[1]);
    }

    /** @return {@code {times, values}} in the layout {@link Track} and {@link ClipCurve} both want. */
    static float[][] packKeys(KeyChannel channel, boolean fixHemisphere) {
        int comp = channel.components();
        boolean cubic = channel.interp == Interpolation.CUBIC;
        int keyCount = channel.keys.size();
        float[] times = new float[keyCount];
        float[] values = new float[keyCount * comp * (cubic ? 3 : 1)];
        float[] previous = fixHemisphere ? new float[comp] : null;
        for (int k = 0; k < keyCount; k++) {
            Key key = channel.keys.get(k);
            times[k] = key.time;
            float sign = 1f;
            if (fixHemisphere) {
                if (k == 0) {
                    System.arraycopy(key.value, 0, previous, 0, comp);
                } else {
                    float dot = 0f;
                    for (int c = 0; c < comp; c++) {
                        dot += previous[c] * key.value[c];
                    }
                    sign = dot < 0f ? -1f : 1f;
                    for (int c = 0; c < comp; c++) {
                        previous[c] = key.value[c] * sign;
                    }
                }
            }
            if (cubic) {
                int base = k * comp * 3;
                for (int c = 0; c < comp; c++) {
                    values[base + c] = key.inTangent[c] * sign;
                    values[base + comp + c] = key.value[c] * sign;
                    values[base + 2 * comp + c] = key.outTangent[c] * sign;
                }
            } else {
                int base = k * comp;
                for (int c = 0; c < comp; c++) {
                    values[base + c] = key.value[c] * sign;
                }
            }
        }
        return new float[][]{times, values};
    }

    // ------------------------------------------------------------------ clip properties

    public int version() { return version; }

    private void touch() { version++; }

    public String name() { return name; }

    public void setName(String value) {
        String next = value == null ? "" : value;
        if (next.equals(name)) return;
        name = next;
        touch();
    }

    public boolean loop() { return loop; }

    public void setLoop(boolean value) {
        if (value == loop) return;
        loop = value;
        touch();
    }

    /** The effective duration: never below the content, never zero. */
    public float duration() {
        return Math.max(Math.max(authoredDuration, contentEnd()), MIN_DURATION);
    }

    /** What the author asked for; {@link #duration()} raises it to fit the content. */
    public float authoredDuration() { return authoredDuration; }

    /**
     * ⚠️ Bumps the version only when the <b>effective</b> duration moves.
     *
     * <p>Comparing against {@code authoredDuration} instead was the "always dirty" bug. The Basic
     * Settings row reads {@link #duration()} and writes this, and a clip imported at 50/3 seconds
     * displays as {@code 16.6667} — so the value that came back out of the widget differed from the
     * one that went in, in the seventh decimal. The document was dirty from the moment it opened,
     * Save cleared the flag and the next commit set it back, and there was <b>no history entry to
     * show for it</b>: {@code commitEdit} found the two snapshots identical and pushed nothing,
     * while the version had already moved.
     *
     * <p>An authored floor below the content is not written to the file at all —
     * {@link #sourceAsset()} writes {@link #duration()} — so changing it without changing that has
     * changed nothing anyone could save. The field still takes the value, because it becomes
     * visible again if enough keys are deleted; it just is not an edit until it is.
     */
    public void setAuthoredDuration(float value) {
        float next = Math.max(0f, value);
        if (next == authoredDuration) return;
        float before = duration();
        // ⚠️ The widget handing back its own rounded display is not a request. Reading `duration()`
        // and writing this one means the number that comes out has been through a text field: 50/3
        // shows as 16.6667, which is a hair ABOVE the content and therefore really would raise the
        // floor — by 0.00003 seconds, forever, on every rebuild.
        if (Math.abs(next - before) <= TIME_EPSILON) {
            return;
        }
        authoredDuration = next;
        if (duration() != before) {
            touch();
        }
    }

    /** The last moment anything happens: the latest key, notify, curve key or correction. */
    public float contentEnd() {
        float end = 0f;
        for (Channel channel : channels) {
            end = Math.max(end, channel.endTime());
        }
        for (Notify notify : notifies) {
            end = Math.max(end, notify.time);
        }
        for (Marker marker : markers) {
            end = Math.max(end, marker.time);
        }
        for (Curve curve : curves) {
            end = Math.max(end, curve.endTime());
        }
        for (AdditiveChannel channel : additive) {
            // a correction keyed past the last pose key still extends the clip; without this the
            // bake would produce a track ending after the duration, which Clip refuses outright
            end = Math.max(end, channel.endTime());
        }
        return end;
    }

    @Nullable
    public RootMotionTrack rootMotion() { return rootMotion; }

    // ------------------------------------------------------------------ preview rig

    public String previewMeshRef() { return previewMeshRef; }

    public void setPreviewMeshRef(@Nullable String ref) {
        String next = ref == null ? "" : ref;
        if (next.equals(previewMeshRef)) return;
        previewMeshRef = next;
        touch();
    }

    public String previewSkeletonRef() { return previewSkeletonRef; }

    public void setPreviewSkeletonRef(@Nullable String ref) {
        String next = ref == null ? "" : ref;
        if (next.equals(previewSkeletonRef)) return;
        previewSkeletonRef = next;
        touch();
    }

    /**
     * Fills the preview rig only if the clip did not already carry one, <b>without</b> counting as
     * an edit.
     *
     * <p>⚠️ The version must not move here, and the reason is the bug this editor has already had
     * twice: something that runs by itself when a tab opens marks the document unsaved before the
     * author has done anything, Save clears it, and reopening sets it again. Inference is a guess
     * offered on arrival; choosing a mesh is an edit. Only the second moves the version.
     */
    public void setPreviewRigIfUnset(String meshRef, String skeletonRef) {
        if (previewMeshRef.isEmpty()) {
            previewMeshRef = meshRef == null ? "" : meshRef;
        }
        if (previewSkeletonRef.isEmpty()) {
            previewSkeletonRef = skeletonRef == null ? "" : skeletonRef;
        }
    }

    /**
     * Points the additive bake at a rig, for corrections on joints the animation does not animate.
     *
     * <p>⚠️ <b>Does not bump the version</b>, and the version is why: it answers two questions —
     * "is this document unsaved" and "is the baked clip stale" — and which rig the editor happens to
     * be previewing with is an answer to only the second. It used to {@code touch()} here, so the
     * moment the preview resolved a skeleton (one or two ticks after the tab opened) the document
     * went dirty, before the author had done anything. Save cleared it and reopening set it again.
     * The tab said "Unsaved changes" about a change that does not exist and that no undo could find.
     *
     * <p>The cache is invalidated on the rig instead — see {@link #toAsset()}. That is the honest
     * split: a bake output depends on the rig, a <i>file</i> does not.
     */
    public void setBakeSkeleton(@Nullable Skeleton skeleton) {
        bakeSkeleton = skeleton;
    }

    @Nullable
    public Skeleton bakeSkeleton() { return bakeSkeleton; }

    // ------------------------------------------------------------------ channels

    /** Live view in track order — the order {@link #sourceAsset()} writes them in. */
    public List<Channel> channels() { return channels; }

    @Nullable
    public Channel channel(String jointName, TrackPath path) {
        for (Channel channel : channels) {
            if (channel.path == path && channel.jointName.equals(jointName)) {
                return channel;
            }
        }
        return null;
    }

    /** The channel for this joint and path, appending an empty one if it does not exist yet. */
    public Channel ensureChannel(String jointName, TrackPath path, Interpolation interp) {
        Channel existing = channel(jointName, path);
        if (existing != null) {
            return existing;
        }
        Channel created = new Channel(jointName, path, interp);
        channels.add(created);
        touch();
        return created;
    }

    public boolean removeChannel(Channel channel) {
        if (!channels.remove(channel)) return false;
        touch();
        return true;
    }

    /**
     * Every joint this clip animates, in track order.
     *
     * <p>Corrected joints count. A correction is baked into the tracks on the way out
     * ({@link AdditiveBake}), so a joint the base animation ignores but the author has keyed a
     * correction on <b>is</b> animated by the clip anyone plays — and the skeleton tree greys out
     * the joints that are not, which would otherwise go on calling it unused after it had been
     * corrected. An empty correction row does not count, for the same reason an empty channel does
     * not: {@link #sourceAsset()} drops both.
     */
    public Set<String> animatedJoints() {
        Set<String> joints = new LinkedHashSet<>();
        for (Channel channel : channels) {
            if (!channel.keys.isEmpty()) {
                joints.add(channel.jointName);
            }
        }
        for (AdditiveChannel channel : additive) {
            if (!channel.keys.isEmpty()) {
                joints.add(channel.jointName);
            }
        }
        return joints;
    }

    // ------------------------------------------------------------------ named curves

    /** Live view, in the order they are shown and written. */
    public List<Curve> curves() { return curves; }

    @Nullable
    public Curve curve(String curveName) {
        for (Curve curve : curves) {
            if (curve.name.equals(curveName)) {
                return curve;
            }
        }
        return null;
    }

    /**
     * Adds an empty curve, making the name unique.
     *
     * <p>Unique because a curve <i>is</i> its name — that is the entire addressing scheme, for
     * {@code Get Curve Value} and for the blend that unions two clips' curves alike. Two rows called
     * {@code FootIK} would silently add together with nothing in the timeline to show why.
     */
    public Curve addCurve(String curveName, Interpolation interp) {
        Curve created = new Curve(uniqueCurveName(curveName), interp);
        curves.add(created);
        touch();
        return created;
    }

    /** Puts an existing curve back — what an undo does. Same instance; see {@link #insertNotify}. */
    public void insertCurve(Curve curve) {
        if (curves.contains(curve)) return;
        curves.add(curve);
        touch();
    }

    public boolean removeCurve(Curve curve) {
        if (!curves.remove(curve)) return false;
        touch();
        return true;
    }

    /** @return false when the name is empty or already taken — the rename is refused, not merged. */
    public boolean renameCurve(Curve curve, String curveName) {
        String next = curveName == null ? "" : curveName.trim();
        if (next.isEmpty() || next.equals(curve.name)) {
            return false;
        }
        Curve clash = curve(next);
        if (clash != null && clash != curve) {
            return false;
        }
        curve.name = next;
        touch();
        return true;
    }

    private String uniqueCurveName(String wanted) {
        String base = wanted == null || wanted.isBlank() ? "Curve" : wanted.trim();
        if (curve(base) == null) {
            return base;
        }
        for (int i = 1; ; i++) {
            String candidate = base + " " + i;
            if (curve(candidate) == null) {
                return candidate;
            }
        }
    }

    // ------------------------------------------------------------------ additive layer

    /** Live view of every correction channel, in the order they were created. */
    public List<AdditiveChannel> additiveChannels() { return additive; }

    @Nullable
    public AdditiveChannel additiveChannel(String jointName, AdditivePath path) {
        for (AdditiveChannel channel : additive) {
            if (channel.path == path && channel.jointName.equals(jointName)) {
                return channel;
            }
        }
        return null;
    }

    /** Every joint carrying a correction, in the order they were first corrected. */
    public List<String> additiveJoints() {
        List<String> joints = new ArrayList<>();
        for (AdditiveChannel channel : additive) {
            if (!joints.contains(channel.jointName)) {
                joints.add(channel.jointName);
            }
        }
        return joints;
    }

    public AdditiveChannel ensureAdditiveChannel(String jointName, AdditivePath path) {
        AdditiveChannel existing = additiveChannel(jointName, path);
        if (existing != null) {
            return existing;
        }
        AdditiveChannel created = new AdditiveChannel(jointName, path, Interpolation.LINEAR);
        additive.add(created);
        touch();
        return created;
    }

    public boolean removeAdditiveChannel(AdditiveChannel channel) {
        if (!additive.remove(channel)) return false;
        touch();
        return true;
    }

    /** Puts one back — undo, the same instance. */
    public void insertAdditiveChannel(AdditiveChannel channel) {
        if (additive.contains(channel)) return;
        additive.add(channel);
        touch();
    }

    /** Drops every correction on a joint — the row's "remove" action. */
    public boolean removeAdditiveJoint(String jointName) {
        boolean removed = additive.removeIf(channel -> channel.jointName.equals(jointName));
        if (removed) {
            touch();
        }
        return removed;
    }

    // ------------------------------------------------------------------ keys

    /**
     * Writes a key at {@code time}. A key already within {@link #TIME_EPSILON} is <b>overwritten</b>
     * rather than joined by a second one — {@link Track} needs strictly ascending times, and
     * "keyed twice at the same instant" has no meaning anyone would want.
     *
     * @param value copied, not retained.
     */
    public Key insertKey(KeyChannel channel, float time, float[] value) {
        float at = Math.max(0f, time);
        int comp = channel.components();
        Key existing = keyAt(channel, at);
        if (existing != null) {
            System.arraycopy(value, 0, existing.value, 0, comp);
            touch();
            return existing;
        }
        Key key = new Key(at, Arrays.copyOf(value, comp), new float[comp], new float[comp]);
        int index = insertionIndex(channel, at);
        channel.keys.add(index, key);
        if (channel.interp == Interpolation.CUBIC) {
            // a fresh CUBIC key with zero tangents is a flat spot in the curve. Only THIS key gets an
            // automatic tangent — re-tangenting the whole channel would throw away every tangent the
            // author had shaped by hand, and inserting a key is not a request to reset the curve.
            for (int c = 0; c < comp; c++) {
                float tangent = autoTangent(channel, index, c);
                key.inTangent[c] = tangent;
                key.outTangent[c] = tangent;
            }
        }
        touch();
        return key;
    }

    /** The key at (or within {@link #TIME_EPSILON} of) {@code time}, or null. */
    @Nullable
    public Key keyAt(KeyChannel channel, float time) {
        for (Key key : channel.keys) {
            if (Math.abs(key.time - time) <= TIME_EPSILON) {
                return key;
            }
        }
        return null;
    }

    private static int insertionIndex(KeyChannel channel, float time) {
        int i = 0;
        while (i < channel.keys.size() && channel.keys.get(i).time < time) {
            i++;
        }
        return i;
    }

    public boolean removeKey(KeyChannel channel, Key key) {
        if (!channel.keys.remove(key)) return false;
        touch();
        return true;
    }

    /**
     * Moves a key in time, keeping the list sorted.
     *
     * @return false when another key already occupies that instant — the caller's drag is refused
     *         rather than silently merging two keys into one.
     */
    public boolean moveKey(KeyChannel channel, Key key, float newTime) {
        float at = Math.max(0f, newTime);
        if (at == key.time) return true;
        Key blocker = keyAt(channel, at);
        if (blocker != null && blocker != key) {
            return false;
        }
        channel.keys.remove(key);
        key.time = at;
        channel.keys.add(insertionIndex(channel, at), key);
        touch();
        return true;
    }

    public void setKeyValue(KeyChannel channel, Key key, int component, float value) {
        if (component < 0 || component >= channel.components()) return;
        if (key.value[component] == value) return;
        key.value[component] = value;
        touch();
    }

    public void setKeyTangent(Key key, boolean incoming, int component, float value) {
        float[] target = incoming ? key.inTangent : key.outTangent;
        if (component < 0 || component >= target.length) return;
        if (target[component] == value) return;
        target[component] = value;
        touch();
    }

    /**
     * Switches a channel's interpolation.
     *
     * <p>Going to CUBIC synthesises {@linkplain #autoTangent automatic tangents}, so the curve
     * actually becomes a curve instead of collapsing into a row of flat spots. Going away from CUBIC
     * keeps the tangents on the keys, so coming back is not a fresh guess.
     */
    public void setInterpolation(KeyChannel channel, Interpolation interp) {
        if (channel.interp == interp) return;
        boolean wasCubic = channel.interp == Interpolation.CUBIC;
        channel.interp = interp;
        if (interp == Interpolation.CUBIC && !wasCubic && !hasAuthoredTangents(channel)) {
            retangent(channel);
        }
        touch();
    }

    private static boolean hasAuthoredTangents(KeyChannel channel) {
        for (Key key : channel.keys) {
            for (int c = 0; c < key.inTangent.length; c++) {
                if (key.inTangent[c] != 0f || key.outTangent[c] != 0f) return true;
            }
        }
        return false;
    }

    private static void retangent(KeyChannel channel) {
        int comp = channel.components();
        for (int k = 0; k < channel.keys.size(); k++) {
            Key key = channel.keys.get(k);
            for (int c = 0; c < comp; c++) {
                float tangent = autoTangent(channel, k, c);
                key.inTangent[c] = tangent;
                key.outTangent[c] = tangent;
            }
        }
    }

    /**
     * A key's automatic tangent — Unreal's {@code RCTM_Auto}, in units per second (glTF's
     * convention, which is also Unreal's for a rich curve).
     *
     * <p>The <b>central difference</b> through the two neighbours, the same value arriving and
     * leaving, and zero at both ends. That is {@code FRichCurve::AutoSetTangents} with the default
     * tension of 0, spelled out: {@code AutoCalcTangent} is
     * {@code (1-tension) * ((P - Prev) + (Next - P))}, which collapses to {@code Next - Prev}, then
     * {@code ComputeCurveTangent} divides it by {@code NextTime - PrevTime}
     * ({@code InterpCurvePoint.h:201-233}); <i>"in 'auto' mode, arrive and leave tangents are always
     * the same"</i> ({@code RichCurve.cpp:748-749}), and the first key's leave and the last key's
     * arrive are set flat ({@code :700}, {@code :730}).
     *
     * <p>⚠️ <b>Not the one-sided neighbour slopes this used to compute.</b> Those reproduce the
     * piecewise-linear curve <i>exactly</i> — each Hermite segment collapses back onto its own chord
     * — so switching a channel to CUBIC changed the numbers and changed nothing anyone could see.
     * That was reported as "cubic and linear look identical", and it was true. A central difference
     * is the thing that makes a corner into a curve.
     */
    private static float autoTangent(KeyChannel channel, int index, int component) {
        if (index <= 0 || index >= channel.keys.size() - 1) {
            return 0f;   // flat ends, so a curve does not shoot off past its first and last key
        }
        Key previous = channel.keys.get(index - 1);
        Key next = channel.keys.get(index + 1);
        float dt = next.time - previous.time;
        return dt <= 0f ? 0f : (next.value[component] - previous.value[component]) / dt;
    }

    /**
     * The channel's current value at {@code time} — what "add a key here" starts from, so that
     * keying a joint you have not touched does not move it.
     *
     * @return false when the channel has no keys to sample; {@code out} is untouched.
     */
    public boolean sample(Channel channel, float time, float[] out) {
        if (channel.keys.isEmpty()) {
            return false;
        }
        buildTrack(channel).sample(Math.max(0f, time), -1, out);
        return true;
    }

    /** The value of a named curve at {@code time}, or 0 when it has no keys. */
    public float sampleCurve(Curve curve, float time) {
        return curve.keys.isEmpty() ? 0f : buildCurve(curve).valueAt(Math.max(0f, time));
    }

    /**
     * One component of any channel at {@code time} — what the curve box draws and what "add a key
     * here" starts the other components from.
     *
     * <p>Evaluated as a one-component {@link ClipCurve} rather than by hand, so a component obeys
     * exactly the STEP/LINEAR/CUBIC rules its channel declares. Unreal splits the same way: a
     * transform curve <i>is</i> nine {@code FRichCurve}s, one per component
     * ({@code AnimTimelineTrack_TransformCurve.cpp:29-37}), and each is sampled on its own.
     *
     * @return 0 for a channel with no keys — {@link #sampleAdditive} is the one that knows a scale's
     *         "nothing" is 1 rather than 0, because only it knows what the numbers mean
     */
    public float sampleComponent(KeyChannel channel, int component, float time) {
        if (channel.keys.isEmpty() || component < 0 || component >= channel.components()) {
            return 0f;
        }
        float[][] packed = packKeys(channel, false);
        return new ClipCurve("c", channel.interp, packed[0],
                componentValues(packed[1], channel, component)).valueAt(Math.max(0f, time));
    }

    /** One component of a packed multi-component channel, re-packed as its own 1-component curve. */
    static float[] componentValues(float[] values, KeyChannel channel, int component) {
        int comp = channel.components();
        int per = channel.interp == Interpolation.CUBIC ? 3 : 1;
        int stride = comp * per;
        int keys = values.length / stride;
        float[] out = new float[keys * per];
        for (int k = 0; k < keys; k++) {
            for (int p = 0; p < per; p++) {
                out[k * per + p] = values[k * stride + p * comp + component];
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ key snapshots

    /**
     * One channel's keys, copied out.
     *
     * <p>The undo unit for everything the curve box does. A keyframe drag moves a set of keys past
     * each other, re-sorts the list and can re-tangent neighbours; hand-written inverses for that
     * are how an undo stack comes to disagree with the document. Photon's curve editor snapshots
     * for the same reason ({@code AnimationTrackEditor.snapshotChannels}).
     */
    public record KeySnapshot(float time, float[] value, float[] inTangent, float[] outTangent) {
    }

    public List<KeySnapshot> snapshotKeys(KeyChannel channel) {
        List<KeySnapshot> out = new ArrayList<>(channel.keys.size());
        for (Key key : channel.keys) {
            out.add(new KeySnapshot(key.time, key.value.clone(), key.inTangent.clone(), key.outTangent.clone()));
        }
        return out;
    }

    /**
     * Puts a snapshot back.
     *
     * <p>⚠️ New {@link Key} instances, so nothing may hold one across a restore. The curve box
     * addresses keys by <b>index</b> for exactly this reason — the same choice Photon made.
     */
    public void restoreKeys(KeyChannel channel, List<KeySnapshot> snapshot) {
        channel.keys.clear();
        for (KeySnapshot key : snapshot) {
            channel.keys.add(new Key(key.time(), key.value().clone(),
                    key.inTangent().clone(), key.outTangent().clone()));
        }
        touch();
    }

    /**
     * The correction at {@code time}, or the path's identity when the channel has no keys.
     *
     * <p>Identity rather than zero for all three: a scale correction of zero would collapse the
     * joint, so "no correction" has to mean "no correction" for every axis set.
     */
    public void sampleAdditive(String jointName, AdditivePath path, float time, float[] out) {
        AdditiveChannel channel = additiveChannel(jointName, path);
        AdditiveBake.sampleChannel(channel, path, Math.max(0f, time), out);
    }

    /**
     * An editable sync marker. Mirrors {@link Notify}'s shape because the lane is the same shape —
     * a named point in time you can drag — and differs in what it is <i>for</i>: crossing a notify
     * makes something happen, crossing a marker makes nothing happen at all. It is a landmark, and
     * the only thing that reads it is another clip trying to line itself up.
     */
    public static final class Marker {
        private float time;
        private String name;

        private Marker(float time, String name) {
            this.time = time;
            this.name = name;
        }

        public float time() { return time; }
        public String name() { return name; }
    }

    // ------------------------------------------------------------------ sync markers

    /** Live view, ordered by time. */
    public List<Marker> markers() { return markers; }

    public Marker addMarker(float time, String name) {
        Marker marker = new Marker(Math.max(0f, time), name == null || name.isEmpty() ? "Marker" : name);
        markers.add(marker);
        sortMarkers();
        touch();
        return marker;
    }

    /** Puts an existing marker back — see {@link #insertNotify} for why it is the same instance. */
    public void insertMarker(Marker marker) {
        if (markers.contains(marker)) {
            return;
        }
        markers.add(marker);
        sortMarkers();
        touch();
    }

    public boolean removeMarker(Marker marker) {
        if (!markers.remove(marker)) return false;
        touch();
        return true;
    }

    public void moveMarker(Marker marker, float time) {
        float at = Math.max(0f, time);
        if (at == marker.time) return;
        marker.time = at;
        sortMarkers();
        touch();
    }

    public void setMarkerName(Marker marker, String name) {
        // ⚠️ Never empty: SyncMarker refuses an unnamed one, because a marker with no name cannot be
        // matched against anything and matching is the only thing markers do. Rejecting it here
        // rather than at toAsset() keeps the failure at the keystroke that caused it.
        String next = name == null || name.isEmpty() ? "Marker" : name;
        if (next.equals(marker.name)) return;
        marker.name = next;
        touch();
    }

    private void sortMarkers() {
        markers.sort(Comparator.comparingDouble(Marker::time));
    }

    // ------------------------------------------------------------------ notifies

    /** Live view, ordered by time. */
    public List<Notify> notifies() { return notifies; }

    /** A point on lane 0. */
    public Notify addNotify(float time, String name, @Nullable CompoundTag args) {
        return addNotify(time, name, args, 0);
    }

    public Notify addNotify(float time, String name, @Nullable CompoundTag args, int track) {
        Notify notify = new Notify(Math.max(0f, time), name == null ? "" : name,
                args == null ? new CompoundTag() : args.copy(), Math.max(0, track));
        notifies.add(notify);
        notifyLaneCount = Math.max(notifyLaneCount, notify.track + 1);
        sortNotifies();
        touch();
        return notify;
    }

    /**
     * Puts an existing notify back — what an undo does.
     *
     * <p><b>The same instance, not an equal one.</b> Other history entries hold references to it:
     * a "move this notify" entry captured the object, and if undoing the *add* and redoing it
     * produced a fresh instance, that move would afterwards be mutating something the document no
     * longer contains. It would not throw; the notify would simply stop responding to its own undo
     * history, which is exactly how an undo stack comes to disagree with the document.
     */
    public void insertNotify(Notify notify) {
        if (notifies.contains(notify)) {
            return;
        }
        notifies.add(notify);
        notifyLaneCount = Math.max(notifyLaneCount, notify.track + 1);
        sortNotifies();
        touch();
    }

    public boolean removeNotify(Notify notify) {
        if (!notifies.remove(notify)) return false;
        touch();
        return true;
    }

    public void moveNotify(Notify notify, float time) {
        float at = Math.max(0f, time);
        if (at == notify.time) return;
        notify.time = at;
        sortNotifies();
        touch();
    }

    /** Zero makes it a point again; the window is clamped into the clip only on the way to the asset. */
    public void setNotifyDuration(Notify notify, float duration) {
        float length = Math.max(0f, duration);
        if (length == notify.duration) return;
        notify.duration = length;
        touch();
    }

    public void setNotifyTrack(Notify notify, int track) {
        int lane = Math.max(0, track);
        if (lane == notify.track) return;
        notify.track = lane;
        notifyLaneCount = Math.max(notifyLaneCount, lane + 1);
        sortNotifies();
        touch();
    }

    public void setNotifyName(Notify notify, String name) {
        String next = name == null ? "" : name;
        if (next.equals(notify.name)) return;
        notify.name = next;
        touch();
    }

    public void setNotifyArgs(Notify notify, @Nullable CompoundTag args) {
        CompoundTag next = args == null ? new CompoundTag() : args.copy();
        if (next.equals(notify.args)) return;
        notify.args = next;
        touch();
    }

    /** A different kind is a different object; null makes the notify a named one. */
    public void setNotifyHandler(Notify notify, @Nullable NotifyHandler handler) {
        if (handler == notify.handler) return;
        notify.handler = handler;
        touch();
    }

    /** A handler's own rows edited it in place; the document only learns that something changed. */
    public void notifyHandlerEdited(Notify notify) {
        if (notify.handler != null) {
            touch();
        }
    }

    public void setNotifyWeightThreshold(Notify notify, float threshold) {
        float next = Math.max(0f, threshold);
        if (next == notify.triggerWeightThreshold) return;
        notify.triggerWeightThreshold = next;
        touch();
    }

    public void setNotifyChance(Notify notify, float chance) {
        float next = Math.max(0f, Math.min(1f, chance));
        if (next == notify.triggerChance) return;
        notify.triggerChance = next;
        touch();
    }

    public void setNotifyDedicatedServer(Notify notify, boolean on) {
        if (on == notify.triggerOnDedicatedServer) return;
        notify.triggerOnDedicatedServer = on;
        touch();
    }

    public void setNotifyFollower(Notify notify, boolean on) {
        if (on == notify.triggerOnFollower) return;
        notify.triggerOnFollower = on;
        touch();
    }

    public void setNotifyTickType(Notify notify, NotifyTickType tickType) {
        NotifyTickType next = tickType == null ? NotifyTickType.QUEUED : tickType;
        if (next == notify.tickType) return;
        notify.tickType = next;
        touch();
    }

    private void sortNotifies() {
        notifies.sort(Comparator.comparingDouble(Notify::time).thenComparingInt(Notify::track));
    }

    /** Lowest lane count that shows every notify: one more than the highest lane in use, at least one. */
    private int lanesInUse() {
        int lanes = 1;
        for (Notify notify : notifies) {
            lanes = Math.max(lanes, notify.track + 1);
        }
        return lanes;
    }

    /** How many notify lanes the timeline shows. */
    public int notifyLaneCount() {
        return Math.max(notifyLaneCount, lanesInUse());
    }

    /** One more lane, below the last. Unreal's "Add Notify Track". */
    public int addNotifyLane() {
        notifyLaneCount = notifyLaneCount() + 1;
        touch();
        return notifyLaneCount - 1;
    }

    /**
     * Removes a lane and closes the gap — every notify on a later lane moves up one. Refused for
     * a lane that still carries a notify (Unreal asks first; we simply do not offer it), and for
     * the last lane standing.
     */
    public boolean removeNotifyLane(int lane) {
        if (lane < 0 || notifyLaneCount() <= 1 || lane >= notifyLaneCount()) {
            return false;
        }
        for (Notify notify : notifies) {
            if (notify.track == lane) {
                return false;
            }
        }
        for (Notify notify : notifies) {
            if (notify.track > lane) {
                notify.track--;
            }
        }
        notifyLaneCount = notifyLaneCount() - 1;
        sortNotifies();
        touch();
        return true;
    }

    /**
     * Replaces the whole notify list from a snapshot.
     *
     * <p><b>Snapshot/restore rather than inverse operations.</b> The timeline's undo for notifies is
     * "here is what the list looked like", which is Photon's shape — and it sidesteps the trap the
     * previous version fell into: an undo that re-created a notify left every other history entry
     * holding an object the document no longer contained, silently.
     *
     * <p>New {@link Notify} instances every time, deliberately. Nothing outside a single interaction
     * may hold one across an undo, and that is easier to guarantee than to remember.
     */
    public void replaceNotifies(List<Notify> snapshot, int laneCount) {
        notifies.clear();
        for (Notify notify : snapshot) {
            notifies.add(notify.copy());
        }
        notifyLaneCount = Math.max(1, laneCount);
        sortNotifies();
        touch();
    }

    /** The marker half of {@link #replaceNotifies}, and what a marker lane's undo restores. */
    public void replaceMarkers(List<float[]> times, List<String> names) {
        markers.clear();
        for (int i = 0; i < times.size(); i++) {
            markers.add(new Marker(times.get(i)[0], i < names.size() ? names.get(i) : "Marker"));
        }
        sortMarkers();
        touch();
    }

    // ------------------------------------------------------------------ undo snapshots / disk

    /**
     * The whole document as a tag: the <b>source</b> asset plus the editor-only layer.
     *
     * <p>Undo here is snapshot-based rather than per-operation inverses, the way Photon's timeline
     * does it: a keyframe drag can move a set of keys across each other, split a channel's ordering
     * and re-tangent its neighbours, and hand-written inverses for that are how an undo stack comes
     * to disagree with the document it is undoing. A clip is a few hundred keys — cheap enough that
     * correctness wins.
     *
     * <p><b>Source, not baked.</b> Snapshotting the baked asset and restoring it would load the
     * correction into the base channels and then apply it again, so a single undo would double every
     * correction in the document.
     */
    public CompoundTag snapshot() {
        CompoundTag tag = ClipCodec.write(sourceAsset());
        tag.put(EDITOR_TAG, editorSegment());
        return tag;
    }

    /** Replaces this document's contents in place, so open panels keep their reference to it. */
    public void restore(CompoundTag tag) {
        ClipDocument other = fromAsset(ClipCodec.read(tag));
        name = other.name;
        loop = other.loop;
        authoredDuration = other.authoredDuration;
        rootMotion = other.rootMotion;
        channels.clear();
        channels.addAll(other.channels);
        notifies.clear();
        notifies.addAll(other.notifies);
        markers.clear();
        markers.addAll(other.markers);
        curves.clear();
        curves.addAll(other.curves);
        applyEditorSegment(tag.contains(EDITOR_TAG, Tag.TAG_COMPOUND) ? tag.getCompound(EDITOR_TAG) : null);
    }

    /**
     * What the runtime is not allowed to care about: the additive layer, un-baked.
     *
     * <p>Unreal keeps its transform curves {@code WITH_EDITORONLY_DATA} and bakes them into the data
     * the game plays ({@code AnimCurveTypes.h:1068-1077}); this segment is the same idea in one
     * file. {@code ClipCodec.read} does not know the key exists, so a clip carrying one loads in the
     * game exactly as if it did not.
     */
    public CompoundTag editorSegment() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (AdditiveChannel channel : additive) {
            CompoundTag entry = new CompoundTag();
            entry.putString("joint", channel.jointName);
            entry.putByte("path", (byte) channel.path.ordinal());
            entry.putByte("interp", (byte) channel.interp.ordinal());
            float[][] packed = packKeys(channel, false);
            entry.putIntArray("times", FloatPacking.pack(packed[0]));
            entry.putIntArray("values", FloatPacking.pack(packed[1]));
            list.add(entry);
        }
        tag.put("additive", list);
        // ⚠️ Written even when empty is pointless, so they are omitted — an older file simply has no
        // preview rig recorded and gets one inferred, which is what it did before this existed.
        if (!previewMeshRef.isEmpty()) {
            tag.putString("previewMesh", previewMeshRef);
        }
        if (!previewSkeletonRef.isEmpty()) {
            tag.putString("previewSkeleton", previewSkeletonRef);
        }
        // only when the author added an empty lane: the ones in use are implied by the notifies
        if (notifyLaneCount > lanesInUse()) {
            tag.putInt("notifyLanes", notifyLaneCount);
        }
        return tag;
    }

    /** Installs an {@link #editorSegment()}. Missing or empty means "no corrections", not an error. */
    public void applyEditorSegment(@Nullable CompoundTag tag) {
        additive.clear();
        previewMeshRef = tag == null ? "" : tag.getString("previewMesh");
        previewSkeletonRef = tag == null ? "" : tag.getString("previewSkeleton");
        notifyLaneCount = Math.max(lanesInUse(), tag == null ? 1 : tag.getInt("notifyLanes"));
        if (tag != null) {
            ListTag list = tag.getList("additive", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                AdditiveChannel channel = new AdditiveChannel(entry.getString("joint"),
                        AdditivePath.values()[entry.getByte("path")],
                        Interpolation.values()[entry.getByte("interp")]);
                unpackKeys(channel, FloatPacking.unpack(entry.getIntArray("times")),
                        FloatPacking.unpack(entry.getIntArray("values")));
                additive.add(channel);
            }
        }
        touch();
    }

    /**
     * The tag to put on disk: the <b>baked</b> clip, plus the layer and the source tracks it was
     * baked from.
     *
     * <p>Both halves are needed and neither is redundant. The baked tracks are what the game plays,
     * because nothing at runtime reads the layer. The source tracks are what the editor re-opens
     * with, because composing a correction is not invertible. This is Unreal's own
     * {@code SourceRawAnimationData} arrangement, which it only stopped needing once its editor
     * model and its cooked data became separate things; ours is one file, so it carries both.
     */
    public CompoundTag toFileTag() {
        CompoundTag tag = ClipCodec.write(toAsset());
        CompoundTag editor = editorSegment();
        if (!additive.isEmpty()) {
            editor.put("source", ClipCodec.write(sourceAsset()).get("tracks"));
        }
        tag.put(EDITOR_TAG, editor);
        return tag;
    }

    /** The inverse of {@link #toFileTag()}: un-bakes by putting the source tracks back. */
    public static ClipDocument fromFileTag(CompoundTag tag) {
        CompoundTag editor = tag.contains(EDITOR_TAG, Tag.TAG_COMPOUND) ? tag.getCompound(EDITOR_TAG) : null;
        CompoundTag clipTag = tag;
        if (editor != null && editor.contains("source", Tag.TAG_LIST)) {
            // read the baked clip with its tracks swapped back for the pre-bake ones, so that
            // re-baking reproduces exactly the file we just read instead of composing twice
            clipTag = tag.copy();
            clipTag.put("tracks", editor.get("source"));
        }
        ClipDocument document = fromAsset(ClipCodec.read(clipTag));
        document.applyEditorSegment(editor);
        return document;
    }
}
