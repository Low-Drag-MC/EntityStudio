package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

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
public final class ClipDocument extends KeyedDocument
        implements com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyDocument {

    /** {@link Clip} requires a positive duration; this is the importer's own single-pose fallback. */
    public static final float MIN_DURATION = 1f / 60f;
    /** Key of the editor-only segment inside a clip tag. See {@link #editorSegment()}. */
    public static final String EDITOR_TAG = "esEditor";

    private String name;
    private boolean loop;
    private boolean enableRootMotion;
    private boolean forceRootLock;
    /** Whether the clip's poses are deltas — doc 30 §3.2. {@link AdditiveSettings#NONE} by default. */
    private AdditiveSettings additiveSettings = AdditiveSettings.NONE;

    private float authoredDuration;
    private final List<Channel> channels = new ArrayList<>();
    /** The notifies and their tracks — the edits live on {@link NotifyList}, shared with the montage document. */
    private final NotifyList notifyLanes = new NotifyList(this::touch);
    /**
     * Sync markers — landmarks other clips line themselves up against, not things that fire.
     * See {@link com.lowdragmc.entitystudio.core.clip.SyncMarker}.
     */
    private final List<Marker> markers = new ArrayList<>();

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
     * {@link #setPreviewIfUnset}.
     *
     * <p>One subject — a Source Model or a Prefab, see {@link PreviewSubject} — and, apart from it,
     * the skeleton the clip is authored for when that is not the subject's own.
     */
    private PreviewSubject previewSubject = PreviewSubject.NONE;

    private String previewSkeletonRef = "";
    /** What a pre-subject file recorded under {@code previewMesh}; read for migration, never written. */
    private String legacyPreviewMeshRef = "";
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

        public String jointName() {
            return jointName;
        }

        public TrackPath path() {
            return path;
        }

        @Override
        public int components() {
            return path.components();
        }

        @Override
        public String label() {
            return jointName + "/" + path;
        }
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

        public String jointName() {
            return jointName;
        }

        public AdditivePath path() {
            return path;
        }

        @Override
        public int components() {
            return 3;
        }

        @Override
        public String label() {
            return jointName + "/" + path;
        }
    }

    /**
     * One placed notify, as edited — Unreal's {@code FAnimNotifyEvent}; it becomes a
     * {@link NotifyEvent}. Mutable, through the document ({@link NotifyList} is the one writer).
     *
     * <p>{@link NotifyItem#instance()} is the typed notify itself — a named notify, a sound, a
     * script — and its rows edit it in place. Instant or window is not a field here: {@link
     * NotifyItem#isState()} asks the type, so there is no flag to keep in step with the duration.
     */
    public static final class NotifyItem {
        final int id;
        float time;
        float duration;
        int track;
        com.lowdragmc.entitystudio.core.notify.Notify notify;
        float triggerWeightThreshold = NotifyEvent.DEFAULT_WEIGHT_THRESHOLD;
        float triggerChance = 1f;
        boolean triggerOnDedicatedServer = true;
        boolean triggerOnFollower;
        NotifyTickType tickType = NotifyTickType.QUEUED;
        boolean fireInEditor = true;
        /** ARGB; {@code 0} = the type's colour. */
        int color;

        NotifyItem(
                int id, float time, float duration, int track, com.lowdragmc.entitystudio.core.notify.Notify notify) {
            this.id = id;
            this.time = time;
            this.duration = duration;
            this.track = track;
            this.notify = notify;
        }

        NotifyItem(NotifyEvent from) {
            this(
                    from.id(),
                    from.time(),
                    from.duration(),
                    from.track(),
                    from.instance().copy());
            triggerWeightThreshold = from.triggerWeightThreshold();
            triggerChance = from.triggerChance();
            triggerOnDedicatedServer = from.triggerOnDedicatedServer();
            triggerOnFollower = from.triggerOnFollower();
            tickType = from.tickType();
            fireInEditor = from.fireInEditor();
            color = from.color();
        }

        /**
         * The asset form, clamped into the clip: a window cannot close after the clip has ended.
         * The notify goes in <b>as is</b> — the asset is rebuilt on every edit and the runtime
         * only reads it — so an edit in the rows is live in the preview at once.
         */
        public NotifyEvent toEvent(float clipDuration) {
            float at = Math.min(time, clipDuration);
            float length = Math.min(duration, Math.max(0f, clipDuration - at));
            return new NotifyEvent(
                    id,
                    at,
                    length,
                    track,
                    notify,
                    triggerWeightThreshold,
                    triggerChance,
                    triggerOnDedicatedServer,
                    triggerOnFollower,
                    tickType,
                    fireInEditor,
                    color);
        }

        /** An independent copy — what an undo snapshot holds. */
        public NotifyItem copy() {
            NotifyItem made = new NotifyItem(id, time, duration, track, notify.copy());
            made.triggerWeightThreshold = triggerWeightThreshold;
            made.triggerChance = triggerChance;
            made.triggerOnDedicatedServer = triggerOnDedicatedServer;
            made.triggerOnFollower = triggerOnFollower;
            made.tickType = tickType;
            made.fireInEditor = fireInEditor;
            made.color = color;
            return made;
        }

        public int id() {
            return id;
        }

        public float time() {
            return time;
        }

        public float duration() {
            return duration;
        }

        public boolean isState() {
            return notify.kind() == com.lowdragmc.entitystudio.core.notify.NotifyKind.STATE;
        }

        public float endTime() {
            return time + duration;
        }

        public int track() {
            return track;
        }
        /** The typed notify itself; {@code instance} because {@code Object.notify()} owns the better name. */
        public com.lowdragmc.entitystudio.core.notify.Notify instance() {
            return notify;
        }

        public com.lowdragmc.entitystudio.core.notify.NotifyType<?> type() {
            return notify.type();
        }
        /** What the bar says — see {@link NotifyEvent#label()}. */
        public String label() {
            String label = notify.label();
            return label.isEmpty() ? notify.type().id() : label;
        }

        public float triggerWeightThreshold() {
            return triggerWeightThreshold;
        }

        public float triggerChance() {
            return triggerChance;
        }

        public boolean triggerOnDedicatedServer() {
            return triggerOnDedicatedServer;
        }

        public boolean triggerOnFollower() {
            return triggerOnFollower;
        }

        public NotifyTickType tickType() {
            return tickType;
        }

        public boolean fireInEditor() {
            return fireInEditor;
        }
        /** The author's colour, or {@code 0} for the type's. */
        public int color() {
            return color;
        }
        /** What the bar is drawn in — see {@link NotifyEvent#effectiveColor()}. */
        public int effectiveColor() {
            return color != 0 ? color : notify.type().color();
        }
    }

    // ------------------------------------------------------------------ construction

    public static ClipDocument fromAsset(Clip clip) {
        ClipDocument doc = new ClipDocument(clip.name(), clip.loop(), clip.duration(), clip.rootMotion());
        doc.enableRootMotion = clip.enableRootMotion();
        doc.forceRootLock = clip.forceRootLock();
        doc.additiveSettings = clip.additive();
        for (int t = 0; t < clip.trackCount(); t++) {
            Track track = clip.track(t);
            Channel channel = new Channel(track.jointName(), track.path(), track.interp());
            unpackKeys(channel, track.copyTimes(), track.copyValues());
            doc.channels.add(channel);
        }
        for (int n = 0; n < clip.notifyCount(); n++) {
            doc.notifyLanes.addFromEvent(clip.notify(n));
        }
        doc.notifyLanes.setTracks(clip.notifyTracks());
        for (int m = 0; m < clip.syncMarkerCount(); m++) {
            doc.markers.add(
                    new Marker(clip.syncMarker(m).time(), clip.syncMarker(m).name()));
        }
        doc.readCurves(clip.curveCount(), clip::curve);
        return doc;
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
        if (cachedAsset != null
                && cachedVersion == version()
                && cachedSkeleton == bakeSkeleton
                && cachedPoseEpoch == poseEpoch) {
            return cachedAsset;
        }
        cachedAsset = AdditiveBake.bake(sourceAsset(), additive, posed, bakeSkeleton);
        cachedVersion = version();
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
                continue; // a track with no keyframes is not a track
            }
            tracks.add(buildTrack(channel));
        }
        NotifyEvent[] events = notifyLanes.toEvents(duration);
        List<ClipCurve> built = buildCurves(); // a curve with no keys is left out, as a channel is
        com.lowdragmc.entitystudio.core.clip.SyncMarker[] syncMarkers =
                new com.lowdragmc.entitystudio.core.clip.SyncMarker[markers.size()];
        for (int i = 0; i < syncMarkers.length; i++) {
            Marker marker = markers.get(i);
            syncMarkers[i] =
                    new com.lowdragmc.entitystudio.core.clip.SyncMarker(Math.min(marker.time, duration), marker.name);
        }
        return new Clip(
                        name,
                        duration,
                        loop,
                        tracks.toArray(new Track[0]),
                        events,
                        notifyLanes.toTracks(),
                        built.toArray(new ClipCurve[0]),
                        syncMarkers,
                        rootMotion)
                .withRootMotionEnabled(enableRootMotion)
                .withForceRootLock(forceRootLock)
                .withAdditive(additiveSettings);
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

    // ------------------------------------------------------------------ clip properties

    public String name() {
        return name;
    }

    public void setName(String value) {
        String next = value == null ? "" : value;
        if (next.equals(name)) return;
        name = next;
        touch();
    }

    public boolean loop() {
        return loop;
    }

    public void setLoop(boolean value) {
        if (value == loop) return;
        loop = value;
        touch();
    }

    /** {@link Clip#enableRootMotion()}: whether a montage may move the owner by this clip. */
    public boolean enableRootMotion() {
        return enableRootMotion;
    }

    public void setEnableRootMotion(boolean value) {
        if (value == enableRootMotion) return;
        enableRootMotion = value;
        touch();
    }

    /** {@link Clip#forceRootLock()}: whether the root is held at its first frame wherever this clip plays. */
    public boolean forceRootLock() {
        return forceRootLock;
    }

    public void setForceRootLock(boolean value) {
        if (value == forceRootLock) return;
        forceRootLock = value;
        touch();
    }

    /**
     * {@link Clip#additive()}: whether this clip's poses are deltas, and from what (doc 30 §3.2).
     *
     * <p>⚠️ Not to be confused with {@link AdditiveChannel}, the editor's correction layer — that one
     * is folded into the clip's own tracks on save ({@link AdditiveBake}) and nothing at runtime
     * knows it existed. This is the opposite: the runtime, not the editor, does the subtracting.
     */
    public AdditiveSettings additive() {
        return additiveSettings;
    }

    public void setAdditiveType(AdditiveType type) {
        if (type == additiveSettings.type()) return;
        additiveSettings = new AdditiveSettings(
                type, additiveSettings.basePose(), additiveSettings.baseClipRef(), additiveSettings.baseFrame());
        touch();
    }

    public void setAdditiveBasePose(AdditiveBasePose basePose) {
        if (basePose == additiveSettings.basePose()) return;
        additiveSettings = new AdditiveSettings(
                additiveSettings.type(), basePose, additiveSettings.baseClipRef(), additiveSettings.baseFrame());
        touch();
    }

    public void setAdditiveBaseClip(String ref) {
        if (ref.equals(additiveSettings.baseClipRef())) return;
        additiveSettings = new AdditiveSettings(
                additiveSettings.type(), additiveSettings.basePose(), ref, additiveSettings.baseFrame());
        touch();
    }

    public void setAdditiveBaseFrame(int frame) {
        int clamped = Math.max(0, frame);
        if (clamped == additiveSettings.baseFrame()) return;
        additiveSettings = new AdditiveSettings(
                additiveSettings.type(), additiveSettings.basePose(), additiveSettings.baseClipRef(), clamped);
        touch();
    }

    /** The effective duration: never below the content, never zero. */
    public float duration() {
        return Math.max(Math.max(authoredDuration, contentEnd()), MIN_DURATION);
    }

    /** What the author asked for; {@link #duration()} raises it to fit the content. */
    public float authoredDuration() {
        return authoredDuration;
    }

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
        for (NotifyItem notify : notifyLanes.notifies()) {
            end = Math.max(end, notify.endTime()); // a window's end, or the point itself
        }
        for (Marker marker : markers) {
            end = Math.max(end, marker.time);
        }
        end = Math.max(end, curvesEndTime());
        for (AdditiveChannel channel : additive) {
            // a correction keyed past the last pose key still extends the clip; without this the
            // bake would produce a track ending after the duration, which Clip refuses outright
            end = Math.max(end, channel.endTime());
        }
        return end;
    }

    @Nullable
    public RootMotionTrack rootMotion() {
        return rootMotion;
    }

    // ------------------------------------------------------------------ preview rig

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    /** The bare mesh a file from before the subject existed named, or {@code ""} — see {@code PreviewSubjects.forLegacyMesh}. */
    public String legacyPreviewMeshRef() {
        return legacyPreviewMeshRef;
    }

    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        PreviewSubject next = subject == null ? PreviewSubject.NONE : subject;
        if (next.equals(previewSubject)) return;
        previewSubject = next;
        touch();
    }

    public String previewSkeletonRef() {
        return previewSkeletonRef;
    }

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
    public void setPreviewIfUnset(@Nullable PreviewSubject subject, @Nullable String skeletonRef) {
        if (previewSubject.isEmpty() && subject != null) {
            previewSubject = subject;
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
    public Skeleton bakeSkeleton() {
        return bakeSkeleton;
    }

    // ------------------------------------------------------------------ channels

    /** Live view in track order — the order {@link #sourceAsset()} writes them in. */
    public List<Channel> channels() {
        return channels;
    }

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

    // ------------------------------------------------------------------ additive layer

    /** Live view of every correction channel, in the order they were created. */
    public List<AdditiveChannel> additiveChannels() {
        return additive;
    }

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
     * An editable sync marker. Mirrors {@link NotifyItem}'s shape because the lane is the same shape —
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

        public float time() {
            return time;
        }

        public String name() {
            return name;
        }
    }

    // ------------------------------------------------------------------ sync markers

    /** Live view, ordered by time. */
    public List<Marker> markers() {
        return markers;
    }

    public Marker addMarker(float time, String name) {
        Marker marker = new Marker(Math.max(0f, time), name == null || name.isEmpty() ? "Marker" : name);
        markers.add(marker);
        sortMarkers();
        touch();
        return marker;
    }

    /** Puts an existing marker back — see {@link #insertCurve} for why it is the same instance. */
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

    // ------------------------------------------------------------------ notifies (NotifyDocument)

    /** Everything else {@link NotifyDocument} needs is a default over this. */
    @Override
    public NotifyList notifyLanes() {
        return notifyLanes;
    }

    @Override
    public com.lowdragmc.entitystudio.core.notify.NotifySource notifySource() {
        return com.lowdragmc.entitystudio.core.notify.NotifySource.CLIP;
    }

    /** The marker half of {@link #replaceNotifies}, and what a marker lane's undo restores. */
    public void replaceMarkers(List<Float> times, List<String> names) {
        markers.clear();
        for (int i = 0; i < times.size(); i++) {
            markers.add(new Marker(times.get(i), i < names.size() ? names.get(i) : "Marker"));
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
        enableRootMotion = other.enableRootMotion;
        forceRootLock = other.forceRootLock;
        additiveSettings = other.additiveSettings;
        authoredDuration = other.authoredDuration;
        rootMotion = other.rootMotion;
        channels.clear();
        channels.addAll(other.channels);
        notifyLanes.copyFrom(other.notifyLanes);
        markers.clear();
        markers.addAll(other.markers);
        curves().clear();
        curves().addAll(other.curves());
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
        previewSubject.write(tag);
        if (!previewSkeletonRef.isEmpty()) {
            tag.putString("previewSkeleton", previewSkeletonRef);
        }
        return tag;
    }

    /** Installs an {@link #editorSegment()}. Missing or empty means "no corrections", not an error. */
    public void applyEditorSegment(@Nullable CompoundTag tag) {
        additive.clear();
        previewSubject = PreviewSubject.read(tag);
        // a file from before the subject existed recorded a bare mesh. Kept for whoever opens the
        // tab to turn into the source it came from — that takes the library, which a document
        // does not have — and never written back.
        legacyPreviewMeshRef = tag == null ? "" : tag.getString("previewMesh");
        previewSkeletonRef = tag == null ? "" : tag.getString("previewSkeleton");
        if (tag != null) {
            ListTag list = tag.getList("additive", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                AdditiveChannel channel = new AdditiveChannel(
                        entry.getString("joint"),
                        AdditivePath.values()[entry.getByte("path")],
                        Interpolation.values()[entry.getByte("interp")]);
                unpackKeys(
                        channel,
                        FloatPacking.unpack(entry.getIntArray("times")),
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
