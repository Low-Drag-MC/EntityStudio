package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.KeyReduction;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigBake;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRetry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceRestores;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * A rig's controls keyed on a binding's body: each animatable control its channels
 * ({@link RigControlChannels}), and a weight.
 *
 * <p>Two ways onto the body:
 * <ul>
 *   <li><b>Laid over its pose</b> ({@link #component} null): a rig named by {@link #rig}, or with {@link #fk} one made
 *       from the body's skeleton ({@link FkRig}), run after whatever animates the body
 *       ({@link ControlRigLayer}), as {@link #blend} says.
 *   <li><b>The rig of a Control Rig component</b> on the body ({@link #component}): its controls set before it solves,
 *       its own way of driving the body untouched.
 * </ul>
 *
 * <p>Played on clients alone, as every pose is: a server runs no rig. A channel with no keys is left as the rig has it
 * (as the animation has it, laid over a pose; unchanged, added to one).
 *
 * @param rig          the rig asset; ignored with {@code fk} or a component
 * @param fk           a rig made from the body's skeleton, a control a bone
 * @param component    the Control Rig component whose rig is keyed; null to lay a rig over the pose
 * @param blend        how the keys meet the pose, laid over it
 * @param order        among the rigs laid over one body: lower first (and every absolute one before the rest)
 * @param weight       how much of the rig laid over the pose the body takes, 0 to 1; no keys = all of it. A
 *                     component's rig is not laid over anything and has none
 * @param controls     the keyed controls
 * @param whenFinished what a component's controls are left at when the sequence is over
 * @implNote Unreal's {@code UMovieSceneControlRigParameterTrack} with one section, its blend type and weight channel,
 *     laid over the mesh by {@code ControlRigLayerInstance}; on a Control Rig component's rig, the track Unreal makes
 *     for one ({@code FindOrCreateControlRigComponentTrack}). One section a track, where Unreal stacks several.
 */
public record ControlRigTrack(
        String rig,
        boolean fk,
        @Nullable ComponentPath component,
        ControlRigLayer.Blend blend,
        int order,
        RichCurve weight,
        List<Control> controls,
        WhenFinished whenFinished)
        implements SequenceTrack {

    public static final SequenceTrackType<ControlRigTrack> TYPE = SequenceTrackTypes.register(new SequenceTrackType<>(
                    "es:control_rig", ControlRigTrack.class, ControlRigTrack::write, ControlRigTrack::read)
            .playedBy(Runtime::start));

    /**
     * One control's keys.
     *
     * @param channels as many as {@code type} has, each empty where it is not keyed
     */
    public record Control(String name, RigControlType type, List<RichCurve> channels) {

        public Control {
            List<RichCurve> padded = new ArrayList<>(channels);
            while (padded.size() < RigControlChannels.count(type)) {
                padded.add(new RichCurve());
            }
            channels = List.copyOf(padded.subList(0, RigControlChannels.count(type)));
        }

        /** Its channels at {@code time} into {@code dest}, NaN for one with no keys. */
        public void eval(float time, float[] dest) {
            for (int i = 0; i < channels.size(); i++) {
                RichCurve curve = channels.get(i);
                dest[i] = curve.isEmpty() ? Float.NaN : curve.eval(time);
            }
        }
    }

    public ControlRigTrack {
        controls = List.copyOf(controls);
        weight = weight == null ? new RichCurve() : weight;
        blend = blend == null ? ControlRigLayer.Blend.ABSOLUTE : blend;
        whenFinished = whenFinished == null ? WhenFinished.RESTORE : whenFinished;
        rig = rig == null ? "" : rig;
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    public static Builder builder() {
        return new Builder();
    }

    // ---- laid over a pose: what a playback and a bake do alike

    /**
     * The rig this track lays over a body posing {@code skeleton}: the skeleton's FK rig, or the asset it names as
     * {@code assets} has it. Null when that is not found, and for a track keying a component's rig.
     */
    @Nullable
    public ControlRigDefinition rigFor(Skeleton skeleton, @Nullable ESAssets assets) {
        if (component != null) {
            return null;
        }
        if (fk) {
            return FkRig.definition(skeleton);
        }
        return assets == null || rig.isEmpty() ? null : assets.get(ESAssetKinds.CONTROL_RIG, rig);
    }

    /**
     * The layer that lays {@code definition} over a body posing {@code skeleton} for this track, lined up among the
     * body's other layers ({@link #priorityOf}).
     *
     * @param serial which of the binding's tracks began first: its place among them
     */
    public ControlRigLayer layerFor(ControlRigDefinition definition, Skeleton skeleton, int serial) {
        return new ControlRigLayer(definition, skeleton, blend, priorityOf(blend, order, serial));
    }

    /**
     * Hands {@code layer} what this track keys at {@code time}: its weight there, and each control's channels.
     *
     * @param rigToWorld   where the body stands
     * @param deltaSeconds what the rig is stepped by ({@link #stepOf})
     */
    public void keyAt(ControlRigLayer layer, float time, Trs rigToWorld, float deltaSeconds) {
        keyAt(layer, time, rigToWorld, deltaSeconds, new float[RigControlChannels.MAX], null, null);
    }

    /** {@link #keyAt}, with one control held at {@code held} over its keys, or keyed with no type when it has none. */
    private void keyAt(
            ControlRigLayer layer,
            float time,
            Trs rigToWorld,
            float deltaSeconds,
            float[] channels,
            @Nullable String heldControl,
            @Nullable float[] held) {
        layer.frame(rigToWorld, RigWorld.NONE, deltaSeconds, weight.isEmpty() ? 1f : weight.eval(time));
        boolean heldKeyed = false;
        for (Control control : controls) {
            Arrays.fill(channels, Float.NaN);
            if (held != null && control.name().equals(heldControl)) {
                System.arraycopy(held, 0, channels, 0, Math.min(held.length, channels.length));
                heldKeyed = true;
            } else {
                control.eval(time, channels);
            }
            layer.key(control.name(), control.type(), channels);
        }
        if (held != null && !heldKeyed) {
            layer.key(heldControl, null, held);
        }
    }

    // ---- saved

    private static CompoundTag write(ControlRigTrack track) {
        CompoundTag tag = new CompoundTag();
        if (!track.rig.isEmpty()) {
            tag.putString("rig", track.rig);
        }
        if (track.fk) {
            tag.putBoolean("fk", true);
        }
        if (track.component != null) {
            CompoundTag component = new CompoundTag();
            track.component.write(component);
            tag.put("on", component);
        }
        tag.putString("blend", track.blend.name());
        if (track.order != 0) {
            tag.putInt("order", track.order);
        }
        TransformTrack.putCurve(tag, "weight", track.weight);
        ListTag controls = new ListTag();
        for (Control control : track.controls) {
            CompoundTag each = new CompoundTag();
            each.putString("name", control.name);
            each.putString("type", control.type.name());
            ListTag channels = new ListTag();
            for (RichCurve curve : control.channels) {
                CompoundTag channel = new CompoundTag();
                TransformTrack.putCurve(channel, "curve", curve);
                channels.add(channel);
            }
            each.put("channels", channels);
            controls.add(each);
        }
        tag.put("controls", controls);
        if (track.whenFinished != WhenFinished.RESTORE) {
            tag.putString("whenFinished", track.whenFinished.name());
        }
        return tag;
    }

    private static ControlRigTrack read(CompoundTag tag) {
        List<Control> controls = new ArrayList<>();
        for (Tag each : tag.getList("controls", Tag.TAG_COMPOUND)) {
            CompoundTag control = (CompoundTag) each;
            RigControlType type = typeOf(control.getString("type"));
            List<RichCurve> channels = new ArrayList<>();
            for (Tag channel : control.getList("channels", Tag.TAG_COMPOUND)) {
                channels.add(TransformTrack.getCurve((CompoundTag) channel, "curve"));
            }
            controls.add(new Control(control.getString("name"), type, channels));
        }
        ControlRigLayer.Blend blend;
        try {
            blend = ControlRigLayer.Blend.valueOf(tag.getString("blend"));
        } catch (IllegalArgumentException unknown) {
            blend = ControlRigLayer.Blend.ABSOLUTE;
        }
        return new ControlRigTrack(
                tag.getString("rig"),
                tag.getBoolean("fk"),
                tag.contains("on") ? ComponentPath.read(tag.getCompound("on")) : null,
                blend,
                tag.getInt("order"),
                TransformTrack.getCurve(tag, "weight"),
                controls,
                "KEEP".equals(tag.getString("whenFinished")) ? WhenFinished.KEEP : WhenFinished.RESTORE);
    }

    private static RigControlType typeOf(String name) {
        try {
            return RigControlType.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return RigControlType.FLOAT;
        }
    }

    // ---- built in Java

    public static final class Builder {
        private String rig = "";
        private boolean fk;

        @Nullable
        private ComponentPath component;

        private ControlRigLayer.Blend blend = ControlRigLayer.Blend.ABSOLUTE;
        private int order;
        private final RichCurve weight = new RichCurve();
        private final List<String> names = new ArrayList<>();
        private final List<RigControlType> types = new ArrayList<>();
        private final List<RichCurve[]> curves = new ArrayList<>();
        private WhenFinished whenFinished = WhenFinished.RESTORE;
        private boolean smooth;

        /** A rig asset laid over the body's pose. */
        public Builder rig(String ref) {
            this.rig = ref == null ? "" : ref;
            this.fk = false;
            return this;
        }

        /** A rig made from the body's skeleton, laid over its pose: a control a bone, each named after its bone. */
        public Builder fk() {
            this.fk = true;
            this.rig = "";
            return this;
        }

        /** The rig of a Control Rig component on the body, keyed where it runs. */
        public Builder component(ComponentPath path) {
            this.component = path;
            return this;
        }

        public Builder blend(ControlRigLayer.Blend blend) {
            this.blend = blend;
            return this;
        }

        public Builder order(int order) {
            this.order = order;
            return this;
        }

        public Builder weight(float time, float value) {
            weight.addKey(time, value);
            return this;
        }

        /**
         * A key on one channel of a control: {@code channel} counts as {@link RigControlChannels} does (for a
         * transform, 0-2 location, 3-5 rotation in degrees, 6-8 scale).
         */
        public Builder key(String control, RigControlType type, int channel, float time, float value) {
            if (channel < 0 || channel >= RigControlChannels.count(type)) {
                throw new IllegalArgumentException(
                        "a " + type + " control has no channel " + channel + " (keying " + control + ")");
            }
            int at = names.indexOf(control);
            if (at >= 0 && types.get(at) != type) {
                throw new IllegalArgumentException(
                        control + " is keyed as a " + types.get(at) + " already, not a " + type);
            }
            if (at < 0) {
                names.add(control);
                types.add(type);
                RichCurve[] made = new RichCurve[RigControlChannels.count(type)];
                for (int i = 0; i < made.length; i++) {
                    made[i] = new RichCurve();
                }
                curves.add(made);
                at = names.size() - 1;
            }
            curves.get(at)[channel].addKey(time, value);
            return this;
        }

        /** Eased through its keys instead of linear. */
        public Builder smooth() {
            this.smooth = true;
            return this;
        }

        /** {@link #loadClip(Clip, Skeleton, float, float, boolean)} as a body playing the clip shows it. */
        public Builder loadClip(Clip clip, Skeleton skeleton, float start, float frameRate) {
            return loadClip(clip, skeleton, start, frameRate, false);
        }

        /**
         * A clip as keys of an FK rig: each bone's transform from its parent, sampled {@code frameRate} times a second
         * from the clip's start to its end ({@link ClipFrames}), keyed from {@code start} on. A channel that never moves
         * is keyed at its two ends only.
         *
         * @param asAuthored the clip as its file has it, for keys to be baked back into it
         *     ({@link FkRig#framesOf(Clip, Skeleton, float, boolean)})
         * @implNote Unreal's Load Anim Sequence Into Section on an FK Control Rig section: frame by frame, the pose
         *     read back into the controls and keyed.
         */
        public Builder loadClip(Clip clip, Skeleton skeleton, float start, float frameRate, boolean asAuthored) {
            List<float[]> frames = FkRig.framesOf(clip, skeleton, frameRate, asAuthored);
            float[] times = new float[frames.size()];
            for (int i = 0; i < times.length; i++) {
                times[i] = ClipFrames.time(i, clip.duration(), frameRate);
            }
            float[] series = new float[frames.size()];
            for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                String bone = FkRig.controlName(skeleton, joint);
                for (int channel = 0; channel < RigControlChannels.MAX; channel++) {
                    int at = joint * RigControlChannels.MAX + channel;
                    for (int i = 0; i < series.length; i++) {
                        series[i] = frames.get(i)[at];
                    }
                    keyFrames(bone, RigControlType.EULER_TRANSFORM, channel, start, clip.duration(), times, series, 0f);
                }
            }
            return this;
        }

        /** {@link #bakeClip(RigBake.Baked, float, float)} with every frame keyed. */
        public Builder bakeClip(RigBake.Baked baked, float start) {
            return bakeClip(baked, start, 0f);
        }

        /**
         * A clip read into a rig's controls ({@link RigBake#bake}) as keys of them, from {@code start} on: a key a frame
         * for each channel that moves, a channel that never does keyed at its two ends only.
         *
         * @param tolerance the most a channel may be off where a key is left out; none for zero
         * @implNote Unreal's Bake To Control Rig keys every frame and then, asked to, smart-reduces the keys by a
         *     tolerance given as a percentage ({@code FControlRigParameterTrackEditor::LoadAnimationIntoSection},
         *     ControlRigParameterTrackEditor.cpp:1300-1323); ours is in the channel's own unit.
         */
        public Builder bakeClip(RigBake.Baked baked, float start, float tolerance) {
            float[] times = baked.times();
            float[] series = new float[times.length];
            for (RigBake.Control control : baked.controls()) {
                for (int channel = 0; channel < RigControlChannels.count(control.type()); channel++) {
                    for (int i = 0; i < series.length; i++) {
                        series[i] = control.frames()[i][channel];
                    }
                    keyFrames(
                            control.name(), control.type(), channel, start, baked.duration(), times, series, tolerance);
                }
            }
            return this;
        }

        /** One channel's value at each of {@code times} of a clip {@code duration} long, keyed from {@code start} on. */
        private void keyFrames(
                String control,
                RigControlType type,
                int channel,
                float start,
                float duration,
                float[] times,
                float[] values,
                float tolerance) {
            float first = values[0];
            boolean moves = false;
            for (float value : values) {
                moves |= Math.abs(value - first) > 1e-5f;
            }
            if (!moves) {
                // keyed at both ends: held over the clip, whatever else is keyed after it
                key(control, type, channel, start, first);
                if (duration > 0f) {
                    key(control, type, channel, start + duration, first);
                }
                return;
            }
            boolean[] kept = KeyReduction.keep(times, values, tolerance);
            for (int i = 0; i < times.length; i++) {
                if (kept[i]) {
                    key(control, type, channel, start + times[i], values[i]);
                }
            }
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        /** A track of its keys as they are now: the builder may go on keying, or build again, without changing it. */
        public ControlRigTrack build() {
            List<Control> controls = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                List<RichCurve> channels = new ArrayList<>();
                for (RichCurve curve : curves.get(i)) {
                    channels.add(smoothed(curve));
                }
                controls.add(new Control(names.get(i), types.get(i), channels));
            }
            return new ControlRigTrack(rig, fk, component, blend, order, smoothed(weight), controls, whenFinished);
        }

        private RichCurve smoothed(RichCurve curve) {
            RichCurve copy = curve.copy();
            if (smooth) {
                TransformTrack.smooth(copy);
            }
            return copy;
        }
    }

    // ---- played

    /**
     * The tracks playing on this client, for an editor that shows their rigs and lets controls be dragged:
     * render thread.
     */
    private static final Set<Runtime> PLAYING = Collections.newSetFromMap(new WeakHashMap<>());

    /** A Control Rig track playing on this client, as an editor sees it. Render thread. */
    public interface Playing {

        ControlRigTrack track();

        /** The rig it runs on the body now; null while it has none (no body, no skeleton, no such rig). */
        @Nullable
        ControlRig rig();

        /**
         * Holds one control at {@code values} (its channels, as the track keys them: for an added rig, the change)
         * whatever its keys say, from the next frame until {@code values} is null: what a control being dragged shows
         * before it is keyed.
         */
        void hold(String control, @Nullable float[] values);
    }

    /**
     * What a track laid over a pose lays its rig on, on {@code target}: its first pose source that poses a skeleton
     * (one that only places objects has no bones to lay over), across an entity's mounts the driving one first, as
     * everything that asks a body for one component ranks them.
     */
    @Nullable
    public static PoseSourceComponent poseSourceOf(SequenceTarget target) {
        return target.find(PoseSourceComponent.class, POSES);
    }

    private static final Predicate<PoseSourceComponent> POSES = source -> source.poseSkeleton() != null;

    /** The Control Rig tracks of {@code player} playing on {@code binding}'s body, in the binding's order. */
    public static List<Playing> playing(SequencePlayer player, UUID binding) {
        List<Runtime> found = new ArrayList<>();
        for (Runtime runtime : PLAYING) {
            if (runtime.context.player() == player
                    && runtime.context.binding() != null
                    && runtime.context.binding().id().equals(binding)) {
                found.add(runtime);
            }
        }
        found.sort(Comparator.comparingInt(runtime -> runtime.serial));
        return List.copyOf(found);
    }

    private static int started;

    /**
     * The time a rig is stepped by from the evaluation before: none going back, and none from before the start, which
     * a playback marks with a time below zero.
     */
    public static float stepOf(float time, float previous) {
        return previous < 0f || !(time > previous) ? 0f : time - previous;
    }

    /**
     * Where a layer goes among a body's: every absolute one first, then by order, then by which track began first:
     * nothing is left to when each was laid on.
     */
    static long priorityOf(ControlRigLayer.Blend blend, int order, int serial) {
        long group = blend == ControlRigLayer.Blend.ABSOLUTE ? 0L : 1L;
        long ordered = (group << 32) | ((long) order - Integer.MIN_VALUE);
        return (ordered << 30) | (serial & 0x3FFFFFFFL);
    }

    /**
     * Keys one control of a component's rig with {@code channels}: written every time, over whatever else set it since,
     * and a change only when they differ from {@code last}, the channels it was keyed with the time before, which they
     * then become. Not measured against the value read back from the rig, which a transform's angles (out of its
     * quaternion) and a number beyond the control's limits never equal: a lazy rig would be asked to solve every
     * frame, a paused sequence's too.
     *
     * @param channels as {@link RigControlChannels#set} takes them, NaN for one not keyed
     * @param last     {@link RigControlChannels#MAX} numbers, NaN-filled before the first time
     * @return whether the channels changed
     */
    static boolean key(
            ControlRig running, RigControlElement element, float[] channels, float[] last, RigControlValue value) {
        running.getControlValue(element, value);
        RigControlChannels.set(
                value, element.settings().controlType, element.settings().rotationOrder(), channels);
        running.setControlValue(element, value, null);
        // NaN equals NaN here: a channel with no keys is no change
        if (Arrays.equals(channels, last)) {
            return false;
        }
        System.arraycopy(channels, 0, last, 0, last.length);
        return true;
    }

    private static final class Runtime implements TrackRuntime, Playing {

        private final ControlRigTrack track;
        private final TrackContext context;
        /** Started in the order of the binding's tracks: what the editor's rows are matched to. */
        private final int serial = started++;

        private final float[] channels = new float[RigControlChannels.MAX];
        /** The keyed component's controls captured, to be put back. */
        private final Set<String> captured = new HashSet<>();

        private final Matrix4f matrix = new Matrix4f();
        private final Trs rigToWorld = new Trs();
        private final RigControlValue value = new RigControlValue();
        /** The channels each control was keyed with last frame, the control held alone last; NaN for none. */
        private final float[][] lastKeyed;

        /** The rig keyed last frame: one met for the first time holds none of the keys yet. */
        @Nullable
        private ControlRig keyedRig;

        /** The control held alone last frame, if one was. */
        @Nullable
        private String lastHeld;

        @Nullable
        private String heldControl;

        @Nullable
        private float[] held;

        // laid over a pose
        @Nullable
        private PoseSourceComponent layeredOn;

        @Nullable
        private ControlRigLayer layer;

        // a component's rig
        @Nullable
        private ControlRigComponent keyedOn;

        private Runtime(ControlRigTrack track, TrackContext context) {
            this.track = track;
            this.context = context;
            lastKeyed = new float[track.controls.size() + 1][RigControlChannels.MAX];
            for (float[] last : lastKeyed) {
                Arrays.fill(last, Float.NaN);
            }
        }

        /**
         * One for every track on a client, its body there or not yet: an editor matches the binding's tracks to these
         * by their order ({@link #playing}).
         */
        @Nullable
        static TrackRuntime start(ControlRigTrack track, TrackContext context) {
            if (!context.isClient()) {
                return null;
            }
            Runtime runtime = new Runtime(track, context);
            PLAYING.add(runtime);
            return runtime;
        }

        @Override
        public ControlRigTrack track() {
            return track;
        }

        @Override
        @Nullable
        public ControlRig rig() {
            ControlRigLayer on = layer;
            if (on != null) {
                return on.rig();
            }
            ControlRigComponent component = keyedOn;
            return component == null ? null : component.currentRig();
        }

        @Override
        public void hold(String control, @Nullable float[] values) {
            heldControl = values == null ? null : control;
            held = values == null ? null : values.clone();
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            float at = context.within(time);
            if (track.component != null) {
                keyComponent(at);
            } else {
                layOver(at, stepOf(time, previous));
            }
        }

        /** The controls of the body's Control Rig component, before it solves this frame. */
        private void keyComponent(float time) {
            SequenceTarget target = context.target();
            ESComponent found = target == null ? null : target.component(track.component);
            ControlRigComponent component = found instanceof ControlRigComponent rigged ? rigged : null;
            if (component != keyedOn) {
                restore();
                keyedOn = component;
            }
            ControlRig running = component == null ? null : component.controlRig();
            if (running == null) {
                return;
            }
            boolean changed = running != keyedRig;
            keyedRig = running;
            List<Control> controls = track.controls;
            for (int i = 0; i < controls.size(); i++) {
                Control control = controls.get(i);
                values(control, time);
                changed |= setOn(component, running, control.name(), control.type(), lastKeyed[i]);
            }
            if (heldAlone()) {
                Arrays.fill(channels, Float.NaN);
                System.arraycopy(held, 0, channels, 0, Math.min(held.length, channels.length));
                changed |= !heldControl.equals(lastHeld);
                lastHeld = heldControl;
                changed |= setOn(component, running, heldControl, null, lastKeyed[controls.size()]);
            } else {
                lastHeld = null;
            }
            // keys standing still (a paused sequence, a stretch with none) let a lazy rig rest
            if (changed) {
                component.requestEvaluation();
            }
        }

        /**
         * {@link #channels} into the component's control of that name, captured first to be put back.
         *
         * @param type what the keys were made for: a control of another kind keys nothing. Null for any
         * @param last the channels the control was keyed with last frame
         * @return whether it was keyed with other channels than last frame
         */
        private boolean setOn(
                ControlRigComponent component,
                ControlRig running,
                String name,
                @Nullable RigControlType type,
                float[] last) {
            RigControlElement element = running.hierarchy().findControl(name);
            if (element == null || (type != null && element.settings().controlType != type)) {
                return false;
            }
            if (track.whenFinished == WhenFinished.RESTORE && !captured.contains(name)) {
                // once a control: each capture is a holder, and the value goes back when the last holder lets go
                captured.add(name);
                SequenceRestores.capture(component, restoreKey(name), () -> {
                    RigControlValue before = new RigControlValue();
                    running.getControlValue(element, before);
                    return before;
                });
            }
            return key(running, element, channels, last, value);
        }

        /** The rig laid over the body's pose, handed this frame's keys. */
        private void layOver(float time, float deltaSeconds) {
            PoseSourceComponent source = poseSource();
            if (source != layeredOn || (layer != null && layer.skeleton() != source.poseSkeleton())) {
                takeOff();
                layeredOn = source;
            }
            if (source == null) {
                return;
            }
            if (layer == null) {
                layer = make(source);
                if (layer == null) {
                    return;
                }
                source.addRigLayer(layer);
            }
            ESObject owner = source.owner();
            if (owner != null) {
                rigToWorld.set(owner.levelMatrix(matrix, context.partialTicks()));
            }
            track.keyAt(layer, time, rigToWorld, deltaSeconds, channels, heldControl, held);
        }

        @Nullable
        private PoseSourceComponent poseSource() {
            SequenceTarget target = context.target();
            return target == null ? null : poseSourceOf(target);
        }

        /** Whether the control held is one the track has no keys for: held all the same. */
        private boolean heldAlone() {
            if (held == null) {
                return false;
            }
            for (Control control : track.controls) {
                if (control.name().equals(heldControl)) {
                    return false;
                }
            }
            return true;
        }

        /** The control's channels at {@code time}, the held value over them for the control being dragged. */
        private void values(Control control, float time) {
            Arrays.fill(channels, Float.NaN);
            if (held != null && control.name().equals(heldControl)) {
                System.arraycopy(held, 0, channels, 0, Math.min(held.length, channels.length));
                return;
            }
            control.eval(time, channels);
        }

        /** The layer for the body: its rig, made for its skeleton; null while the skeleton or the rig is not there. */
        @Nullable
        private ControlRigLayer make(PoseSourceComponent source) {
            Skeleton skeleton = source.poseSkeleton();
            if (skeleton == null || makeRetry.waiting()) {
                return null;
            }
            try {
                ESObject owner = source.owner();
                PrefabInstance tree = owner == null ? null : owner.tree();
                ControlRigDefinition definition = track.rigFor(skeleton, tree == null ? null : tree.assets());
                if (definition == null) {
                    makeRetry.failed();
                    if (!toldMissing && !track.rig.isEmpty()) {
                        toldMissing = true;
                        EntityStudio.LOGGER.warn(
                                "[es] control rig '{}' of a sequence's Control Rig track is not here; it keys nothing",
                                track.rig);
                    }
                    return null;
                }
                makeRetry.resolved();
                return track.layerFor(definition, skeleton, serial);
            } catch (RuntimeException e) {
                // a rig that cannot be made keys nothing; the rest of the sequence plays on
                makeRetry.failed();
                if (!toldMissing) {
                    toldMissing = true;
                    EntityStudio.LOGGER.error("[es] a sequence's Control Rig track could not make its rig", e);
                }
                return null;
            }
        }

        private final AssetRetry makeRetry = new AssetRetry();
        private boolean toldMissing;

        private void takeOff() {
            if (layeredOn != null && layer != null) {
                layeredOn.removeRigLayer(layer);
            }
            layer = null;
            layeredOn = null;
        }

        private String restoreKey(String control) {
            return "control_rig:" + control;
        }

        /** What the component's keyed controls held before this, once the last playback keying them is over. */
        private void restore() {
            ControlRigComponent component = keyedOn;
            if (component == null || captured.isEmpty()) {
                captured.clear();
                return;
            }
            // every hold let go of first: a write that throws must not leave the others held for ever
            List<String> names = new ArrayList<>(captured);
            List<RigControlValue> values = new ArrayList<>(names.size());
            for (String name : names) {
                values.add(SequenceRestores.release(component, restoreKey(name)));
            }
            captured.clear();
            ControlRig running = component.currentRig();
            for (int i = 0; i < names.size(); i++) {
                RigControlElement element =
                        running == null ? null : running.hierarchy().findControl(names.get(i));
                if (values.get(i) != null && element != null) {
                    running.setControlValue(element, values.get(i), null);
                }
            }
            component.requestEvaluation();
        }

        @Override
        public void finish() {
            try {
                takeOff();
                restore();
            } finally {
                keyedOn = null;
                PLAYING.remove(this);
            }
        }
    }
}
