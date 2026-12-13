package com.lowdragmc.entitystudio.gui.editor.sequence;

import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG;
import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG_ASSET;
import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG_BLEND;
import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG_COMPONENT;
import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG_FK;
import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG_ORDER;
import static com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RIG_SOURCE;

import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.RigControlRow;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack.WhenFinished;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A Control Rig row as the editor knows it (doc 70 §13.13): the rig it keys found on its object's prefab before
 * anything is played, a row for each control that rig has, the Details that pick the rig, and keys made from the rig
 * as it is playing (a control held still, dragged, or a clip read in).
 *
 * <p>The rows are made from the rig, keyed or not: a control is picked from its row, not typed in. A control row with
 * no keys is not saved, so the rows are made again on open and after every restore, as a post effect's channels are.
 */
final class SequenceControlRigs {

    private SequenceControlRigs() {}

    /**
     * A control of a rig that can be keyed: its name and kind, in the rig's order, and its channels as the rig has it
     * before anything keys it: what a first key of it starts from.
     */
    record Listed(String name, RigControlType type, float[] start) {}

    /**
     * The controls of each rig found so far, on each skeleton it was found on (one rig on bodies of several). Weak both
     * ways: nothing in a value keeps a key.
     */
    private static final Map<ControlRigDefinition, Map<Skeleton, List<Listed>>> LISTED = new WeakHashMap<>();

    // ------------------------------------------------------------------------------------------- the rig

    /** The rig {@code track} keys on its object's prefab, and the skeleton it is run on; null when it cannot be found. */
    private record Found(ControlRigDefinition definition, @Nullable Skeleton skeleton) {}

    @Nullable
    private static Found rigOf(Row track, @Nullable Slot slot) {
        ESObject body = slot == null ? null : SequenceProperties.bodyOf(slot);
        String source = track.text(RIG_SOURCE);
        if (body == null) {
            // a role nobody stands in for: who plays it is not known till then, but a rig asset has its controls itself
            String ref = track.text(RIG);
            ControlRigDefinition definition = !RIG_ASSET.equals(source) || ref.isEmpty() || slot == null
                    ? null
                    : ESAssets.installed(true).get(ESAssetKinds.CONTROL_RIG, ref);
            return definition == null ? null : new Found(definition, null);
        }
        ESAssets assets = ESAssets.installed(true);
        if (RIG_COMPONENT.equals(source)) {
            ESComponent found = SequenceRowTypes.componentOf(track.settings).in(body);
            if (!(found instanceof ControlRigComponent component)) {
                return null;
            }
            ControlRigDefinition definition = assets.get(
                    ESAssetKinds.CONTROL_RIG, component.controlRigRef().ref());
            return definition == null ? null : new Found(definition, skeleton(component.skeletonRef(), assets));
        }
        // what the track finds on the body when it is played
        PoseSourceComponent pose = poseSourceOf(body);
        Skeleton skeleton = pose == null ? null : skeleton(pose.skeletonRef(), assets);
        if (RIG_FK.equals(source)) {
            return skeleton == null ? null : new Found(FkRig.definition(skeleton), skeleton);
        }
        String ref = track.text(RIG);
        ControlRigDefinition definition = ref.isEmpty() ? null : assets.get(ESAssetKinds.CONTROL_RIG, ref);
        return definition == null ? null : new Found(definition, skeleton);
    }

    @Nullable
    private static Skeleton skeleton(String ref, ESAssets assets) {
        return ref == null || ref.isEmpty() ? null : assets.get(ESAssetKinds.SKELETON, ref);
    }

    /** What the track lays its rig over when played: the first pose source with a skeleton. */
    @Nullable
    private static PoseSourceComponent poseSourceOf(ESObject body) {
        return body.getComponentInChildren(
                PoseSourceComponent.class, source -> !source.skeletonRef().isEmpty());
    }

    /** The skeleton an FK row's rig is made from: that of {@link #poseSourceOf}. Null when there is none. */
    @Nullable
    static Skeleton skeletonOf(@Nullable Slot slot) {
        ESObject body = slot == null ? null : SequenceProperties.bodyOf(slot);
        PoseSourceComponent pose = body == null ? null : poseSourceOf(body);
        return pose == null ? null : skeleton(pose.skeletonRef(), ESAssets.installed(true));
    }

    /** The controls that can be keyed of the rig {@code track} keys, in the rig's order; none when it is not found. */
    static List<Listed> controlsOf(Row track, @Nullable Slot slot) {
        Found found = rigOf(track, slot);
        if (found == null) {
            return List.of();
        }
        synchronized (LISTED) {
            return LISTED.computeIfAbsent(found.definition(), definition -> new WeakHashMap<>())
                    .computeIfAbsent(found.skeleton(), skeleton -> list(found.definition(), skeleton));
        }
    }

    /** Built once to be looked at: the animatable controls as a rig bound to the skeleton has them. */
    static List<Listed> list(ControlRigDefinition definition, @Nullable Skeleton skeleton) {
        ControlRig rig = new ControlRig(definition);
        if (skeleton != null) {
            rig.bind(skeleton);
        }
        rig.constructIfRequired();
        if (rig.hasFailed()) {
            return List.of();
        }
        List<Listed> controls = new ArrayList<>();
        RigHierarchy hierarchy = rig.hierarchy();
        for (int i = 0; i < hierarchy.size(); i++) {
            RigElement each = hierarchy.get(i);
            if (each instanceof RigControlElement control && control.settings().isAnimatable()) {
                RigControlType type = control.settings().controlType;
                RigControlValue value =
                        hierarchy.getControlValue(control, RigControlValueType.CURRENT, new RigControlValue());
                float[] start = new float[RigControlChannels.count(type)];
                for (int channel = 0; channel < start.length; channel++) {
                    start[channel] = RigControlChannels.get(
                            value, type, control.settings().rotationOrder(), channel);
                }
                controls.add(new Listed(control.key().name(), type, start));
            }
        }
        return List.copyOf(controls);
    }

    // ------------------------------------------------------------------------------------------- the rows

    /**
     * Orders {@code track}'s channels: its weight, a row for each control of its rig in the rig's order (kept, or new
     * and empty), then the keyed rows of controls the rig has not got (keyed for a rig picked before, or one this client
     * cannot find): they key nothing, and are the author's to remove.
     *
     * @return whether the channels changed
     */
    static boolean sync(Row track, @Nullable Slot slot) {
        return track.type == SequenceRowTypes.CONTROL_RIG && order(track, controlsOf(track, slot));
    }

    static boolean order(Row track, List<Listed> controls) {
        List<Row> ordered = new ArrayList<>();
        Row weight = null;
        for (Row child : track.children) {
            if (child.type == SequenceRowTypes.RIG_WEIGHT && weight == null) {
                weight = child;
            }
        }
        if (weight == null) {
            weight = new Row(SequenceRowTypes.RIG_WEIGHT);
            weight.document = track.document;
        }
        // a component's rig is not laid over anything: no weight, unless one was keyed before
        if (!RIG_COMPONENT.equals(track.text(RIG_SOURCE)) || !weight.points.isEmpty()) {
            ordered.add(weight);
        }
        for (Listed control : controls) {
            Row row = named(track, control.name(), SequenceRowTypes.rigControl(control.type()));
            if (row == null) {
                row = SequenceRowTypes.rigControl(control.type(), control.name());
                row.document = track.document;
            }
            ordered.add(row);
        }
        for (Row child : track.children) {
            if (child.type instanceof RigControlRow && !child.points.isEmpty() && !ordered.contains(child)) {
                ordered.add(child);
            }
        }
        if (ordered.equals(track.children)) {
            return false;
        }
        track.children.clear();
        track.children.addAll(ordered);
        return true;
    }

    /** On open, after every restore, and when what the object is made from changes. */
    static void syncAll(SequenceDocument document) {
        for (Slot slot : document.slots()) {
            syncSlot(slot);
        }
    }

    /** @return whether any row's channels changed */
    static boolean syncSlot(Slot slot) {
        boolean changed = false;
        for (Row row : slot.rows) {
            changed |= sync(row, slot);
        }
        return changed;
    }

    /**
     * Adds what {@code track}'s controls are listed from to {@code into}, as the library holds it now: its rig, and the
     * skeleton it is run on. Loads nothing ({@link ESAssets#getKnown}); another object for any is a re-save.
     */
    static void readFrom(Row track, @Nullable ESObject body, List<Object> into) {
        ESAssets assets = ESAssets.installed(true);
        String source = track.text(RIG_SOURCE);
        into.add(source);
        into.add(assets.getKnown(ESAssetKinds.CONTROL_RIG, track.text(RIG)));
        if (body == null) {
            return;
        }
        if (RIG_COMPONENT.equals(source)) {
            ComponentPath path = SequenceRowTypes.componentOf(track.settings);
            into.add(path);
            if (path.in(body) instanceof ControlRigComponent component) {
                into.add(assets.getKnown(
                        ESAssetKinds.CONTROL_RIG, component.controlRigRef().ref()));
                into.add(assets.getKnown(ESAssetKinds.SKELETON, component.skeletonRef()));
            }
            return;
        }
        PoseSourceComponent pose = poseSourceOf(body);
        into.add(pose == null ? null : assets.getKnown(ESAssetKinds.SKELETON, pose.skeletonRef()));
    }

    @Nullable
    private static Row named(Row track, String name, RigControlRow type) {
        for (Row child : track.children) {
            if (child.type == type && child.label.equals(name)) {
                return child;
            }
        }
        return null;
    }

    /** Whether the rig of the row a control row is under has its control; a row of one it has not got keys nothing. */
    static boolean isListed(SequenceDocument document, Row control) {
        Row track = trackOf(document, control);
        if (track == null) {
            return false;
        }
        for (Listed each : controlsOf(track, document.slotOf(track))) {
            if (each.name().equals(control.label) && SequenceRowTypes.rigControl(each.type()) == control.type) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    static Row trackOf(SequenceDocument document, Row control) {
        Row track = document.trackOf(control);
        return track != null && track.type == SequenceRowTypes.CONTROL_RIG ? track : null;
    }

    /** Which rig a row keys and how: a row come into another's place keys another. */
    static String signatureOf(Row track) {
        return track.text(RIG_SOURCE)
                + '|'
                + track.text(RIG)
                + '|'
                + SequenceRowTypes.componentOf(track.settings)
                + '|'
                + track.text(RIG_BLEND);
    }

    static ControlRigLayer.Blend blendOf(Row track) {
        try {
            return ControlRigLayer.Blend.valueOf(track.text(RIG_BLEND));
        } catch (IllegalArgumentException unknown) {
            return ControlRigLayer.Blend.ABSOLUTE;
        }
    }

    /** Whether the row's keys are changes added to the animation rather than values. */
    static boolean adds(Row track) {
        return !RIG_COMPONENT.equals(track.text(RIG_SOURCE)) && blendOf(track) == ControlRigLayer.Blend.ADDITIVE;
    }

    // ------------------------------------------------------------------------------------------- what is playing

    /** The playing of {@code track} on this client: its rig, and the hold a drag shows itself by. */
    @Nullable
    static ControlRigTrack.Playing playingOf(@Nullable SequencePlayer player, Slot slot, Row track) {
        if (player == null) {
            return null;
        }
        // the binding's Control Rig tracks are played in its order, and its rows are that order
        int index = 0;
        for (Row row : slot.rows) {
            if (row == track) {
                List<ControlRigTrack.Playing> playing = ControlRigTrack.playing(player, slot.id);
                ControlRigTrack.Playing found = index < playing.size() ? playing.get(index) : null;
                // what is playing is what was last sent: a row added, moved or set to another rig since is not it
                return found != null && keysTheSameRig(found.track(), track) ? found : null;
            }
            if (row.type == SequenceRowTypes.CONTROL_RIG) {
                index++;
            }
        }
        return null;
    }

    /** Whether a track playing keys the rig the row says, as the row says. */
    static boolean keysTheSameRig(ControlRigTrack playing, Row track) {
        String source = track.text(RIG_SOURCE);
        if (RIG_COMPONENT.equals(source)) {
            return SequenceRowTypes.componentOf(track.settings).equals(playing.component());
        }
        return playing.component() == null
                && playing.fk() == RIG_FK.equals(source)
                && (playing.fk() || playing.rig().equals(track.text(RIG)))
                && playing.blend() == blendOf(track);
    }

    @Nullable
    static RigControlElement elementOf(@Nullable ControlRig rig, Row control) {
        return rig == null ? null : rig.hierarchy().findControl(control.label);
    }

    static float[] channelsOf(ControlRig rig, RigControlElement element) {
        // read with the frame's poses joined: an element works its transforms out as it is asked
        ESAnimParallel.await();
        RigControlValue value =
                rig.hierarchy().getControlValue(element, RigControlValueType.CURRENT, new RigControlValue());
        RigControlType type = element.settings().controlType;
        float[] channels = new float[RigControlChannels.count(type)];
        for (int i = 0; i < channels.length; i++) {
            channels[i] = RigControlChannels.get(value, type, element.settings().rotationOrder(), i);
        }
        return channels;
    }

    /** What the row's own keys give each channel at {@code time}; nothing added (or the rig's own) for none. */
    static float[] keyedAt(Row control, float time) {
        RigControlRow kind = (RigControlRow) control.type;
        float[] channels = new float[kind.channels().size()];
        for (int i = 0; i < channels.length; i++) {
            float identity = RigControlChannels.identity(kind.controlType, i);
            // a channel switched off keys nothing: what its keys hold for it stands for nothing either
            if (!kind.keyed(control, i)) {
                channels[i] = identity;
                continue;
            }
            RichCurve curve = SequenceRowTypes.curve(control, SequenceRowTypes.rigChannel(i));
            channels[i] = curve.isEmpty() ? identity : curve.eval(time, identity);
        }
        return channels;
    }

    /**
     * What a key added to the control's row at {@code time} starts from, before anybody sets it: what its keys give
     * there, or with none, the control as its rig has it before anything keys it (nothing, on a row whose keys are
     * added).
     */
    static float[] startingAt(Row control, float time) {
        return control.points.isEmpty() ? restOf(control) : keyedAt(control, time);
    }

    /** The control as its rig has it before anything keys it; nothing, on a row whose keys are added. */
    static float[] restOf(Row control) {
        RigControlRow kind = (RigControlRow) control.type;
        float[] start = new float[kind.channels().size()];
        for (int i = 0; i < start.length; i++) {
            start[i] = RigControlChannels.identity(kind.controlType, i);
        }
        SequenceDocument document = control.document;
        Row track = document == null ? null : trackOf(document, control);
        if (track == null || adds(track)) {
            return start;
        }
        for (Listed each : controlsOf(track, document.slotOf(track))) {
            if (each.name().equals(control.label) && each.type() == kind.controlType) {
                System.arraycopy(each.start(), 0, start, 0, Math.min(start.length, each.start().length));
            }
        }
        return start;
    }

    /**
     * What a key of the control made now would hold: the control as the rig has it, or for a row whose keys are added,
     * the change its keys make. Null when nothing is playing it.
     */
    @Nullable
    static float[] keyNow(Row track, Row control, @Nullable ControlRigTrack.Playing playing, float time) {
        if (adds(track)) {
            return keyedAt(control, time);
        }
        ControlRig rig = playing == null ? null : playing.rig();
        RigControlElement element = elementOf(rig, control);
        return element == null ? null : channelsOf(rig, element);
    }

    /**
     * Keys a control as it is now at the playhead, or each control of a Control Rig row: one step of History. A control
     * nothing is playing is left as it is.
     */
    static void keyNow(ClipTimelineContext ctx, Row row) {
        if (!(ctx instanceof SequenceTimelineView timeline)) {
            return;
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        Slot slot = document.slotOf(row);
        Row track = row.type == SequenceRowTypes.CONTROL_RIG ? row : trackOf(document, row);
        if (slot == null || track == null) {
            return;
        }
        ControlRigTrack.Playing playing = playingOf(timeline.preview().playback(), slot, track);
        float time = Math.max(0f, ctx.playhead());
        List<Row> keyed = row == track ? List.copyOf(track.children) : List.of(row);
        boolean adds = adds(track);
        SequenceSettingsRowEditor.edit(ctx, "es.sequence.edit.key_control", () -> {
            for (Row control : keyed) {
                // every control of an added row keyed at once would be a key of no change for each
                if (!(control.type instanceof RigControlRow) || (adds && row == track && control.points.isEmpty())) {
                    continue;
                }
                float[] values = keyNow(track, control, playing, time);
                if (values != null) {
                    key(document, control, time, values);
                }
            }
        });
    }

    static Button keyButton(ClipTimelineContext ctx, Row row, String id) {
        Button key = new Button();
        key.setText("K").setOnClick(e -> keyNow(ctx, row)).setId(id).layout(l -> l.width(14)
                .height(14));
        key.style(style -> style.tooltips(Component.translatable(
                row.type == SequenceRowTypes.CONTROL_RIG
                        ? "es.sequence.rig.key_all.tips"
                        : "es.sequence.rig.key_control.tips")));
        return key;
    }

    /**
     * Channels a control row's switches turned on since {@code before} (its switches then): what its keys held for
     * them stood for nothing, and is set to where the rig has the control before anything keys it.
     */
    static void keyedFromNow(Row control, boolean[] before) {
        if (!(control.type instanceof RigControlRow kind)) {
            return;
        }
        float[] rest = null;
        for (int channel = 0; channel < before.length; channel++) {
            if (before[channel] || !kind.keyed(control, channel)) {
                continue;
            }
            rest = rest == null ? restOf(control) : rest;
            for (Point point : control.points) {
                point.values.put(SequenceRowTypes.rigChannel(channel), rest[channel]);
            }
        }
    }

    static boolean[] keyedNow(Row control) {
        if (!(control.type instanceof RigControlRow kind)) {
            return new boolean[0];
        }
        boolean[] keyed = new boolean[kind.channels().size()];
        for (int channel = 0; channel < keyed.length; channel++) {
            keyed[channel] = kind.keyed(control, channel);
        }
        return keyed;
    }

    /** A key of every channel at {@code time}, the one already there taken over. */
    static void key(SequenceDocument document, Row control, float time, float[] channels) {
        RigControlRow kind = (RigControlRow) control.type;
        Point point = null;
        for (Point each : control.points) {
            if (Math.abs(each.time - time) < 1e-4f) {
                point = each;
            }
        }
        if (point != null && holds(point, kind, channels)) {
            return; // the key there holds it so already: no edit
        }
        if (point == null) {
            point = control.type.newPoint(control, time);
            control.add(point);
        }
        for (int i = 0; i < kind.channels().size() && i < channels.length; i++) {
            String channel = SequenceRowTypes.rigChannel(i);
            point.values.put(channel, finite(channels[i], kind, i));
            point.values.remove(channel + SequenceRowTypes.ARRIVE);
            point.values.remove(channel + SequenceRowTypes.LEAVE);
        }
        point.values.putIfAbsent(SequenceRowTypes.SHAPE, SequenceRowTypes.LINEAR);
        document.touch();
    }

    private static float finite(float value, RigControlRow kind, int channel) {
        return Float.isFinite(value) ? value : RigControlChannels.identity(kind.controlType, channel);
    }

    private static boolean holds(Point point, RigControlRow kind, float[] channels) {
        for (int i = 0; i < kind.channels().size() && i < channels.length; i++) {
            if (!(point.values.get(SequenceRowTypes.rigChannel(i)) instanceof Float had)
                    || had != finite(channels[i], kind, i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * A clip read into an FK row's controls from {@code start}, a key a frame of the sequence's rate, the keys there
     * were over that stretch replaced. A bone the clip never moves is keyed at the clip's two ends only.
     *
     * @return false when the row is not an FK one, or its object's skeleton or the clip is not found
     */
    static boolean loadClip(SequenceDocument document, Row track, @Nullable Slot slot, String clipRef, float start) {
        Skeleton skeleton = skeletonOf(slot);
        Clip clip = clipRef.isEmpty() ? null : ESAssets.installed(true).get(ESAssetKinds.CLIP, clipRef);
        if (skeleton == null || clip == null) {
            return false;
        }
        sync(track, slot);
        return loadClip(document, track, skeleton, clip, start);
    }

    static boolean loadClip(SequenceDocument document, Row track, Skeleton skeleton, Clip clip, float start) {
        // a clip is a whole pose, not a change to one
        if (!RIG_FK.equals(track.text(RIG_SOURCE)) || adds(track)) {
            return false;
        }
        List<float[]> frames = FkRig.framesOf(clip, skeleton, document.frameRate());
        float rate = FkRig.framesPerSecond(document.frameRate());
        float end = start + clip.duration();
        for (int joint = 0; joint < skeleton.jointCount(); joint++) {
            String bone = FkRig.controlName(skeleton, joint);
            RigControlRow kind = SequenceRowTypes.rigControl(RigControlType.EULER_TRANSFORM);
            Row control = named(track, bone, kind);
            if (control == null) {
                control = SequenceRowTypes.rigControl(RigControlType.EULER_TRANSFORM, bone);
                control.document = document;
                track.children.add(control);
            }
            control.points.removeIf(point -> point.time >= start - 1e-4f && point.time <= end + 1e-4f);
            int at = joint * RigControlChannels.MAX;
            for (int channel = 0; channel < RigControlChannels.MAX; channel++) {
                if (!kind.keyed(control, channel)) {
                    // keyed from now on: the keys there were held a stand-in for it, the clip's ends hold it there
                    String key = SequenceRowTypes.rigChannel(channel);
                    for (Point point : control.points) {
                        float[] nearest = point.time < start ? frames.getFirst() : frames.getLast();
                        point.values.put(key, nearest[at + channel]);
                    }
                }
                control.settings.remove(SequenceRowTypes.rigKeyed(channel));
            }
            boolean moves = false;
            for (float[] frame : frames) {
                for (int channel = 0; channel < RigControlChannels.MAX && !moves; channel++) {
                    moves = Math.abs(frame[at + channel] - frames.getFirst()[at + channel]) > 1e-5f;
                }
            }
            for (int i = 0; i < frames.size(); i++) {
                // still, a bone is keyed at both ends: held there over the clip, whatever is keyed after it
                if (!moves && i > 0 && i < frames.size() - 1) {
                    continue;
                }
                Point point = new Point(Math.min(start + i / rate, end));
                for (int channel = 0; channel < RigControlChannels.MAX; channel++) {
                    point.values.put(SequenceRowTypes.rigChannel(channel), frames.get(i)[at + channel]);
                }
                point.values.put(SequenceRowTypes.SHAPE, SequenceRowTypes.LINEAR);
                control.add(point);
            }
        }
        document.touch();
        return true;
    }

    // ------------------------------------------------------------------------------------------- Details

    /**
     * Which rig, and how: one made from the body's skeleton or a rig asset, laid over its pose (how its keys meet it,
     * and in which order among others), or a Control Rig component's rig (and what it is left at after).
     */
    static void addSource(
            ConfiguratorGroup group,
            Field field,
            Map<String, Object> values,
            SequenceDocument document,
            @Nullable Slot slot,
            Consumer<Runnable> edit) {
        ConfiguratorSelectorConfigurator<String> source = new ConfiguratorSelectorConfigurator<>(
                field.label(),
                () -> values.get(RIG_SOURCE) instanceof String text && !text.isEmpty() ? text : RIG_FK,
                chosen -> {
                    if (!chosen.equals(values.get(RIG_SOURCE))) {
                        edit.accept(() -> {
                            switchSource(values, chosen, slot);
                            document.touch();
                        });
                    }
                },
                RIG_FK,
                true,
                sourcesFor(slot, values.get(RIG_SOURCE)),
                each -> Component.translatable("es.sequence.choice." + each).getString(),
                (chosen, rows) -> {
                    if (RIG_ASSET.equals(chosen)) {
                        Configurator picker = AssetPickers.row(
                                "es.sequence.field.rig",
                                ESAssetKinds.CONTROL_RIG,
                                () -> values.get(RIG) instanceof String text ? text : "",
                                value -> set(values, RIG, value == null ? "" : value, document, edit));
                        picker.setId("es_sequence_rig_asset");
                        picker.setTips(Component.translatable("es.sequence.tip.control_rig.rig"));
                        rows.addConfigurator(picker);
                    }
                    if (RIG_COMPONENT.equals(chosen)) {
                        rows.addConfigurator(componentRow(values, document, slot, edit));
                        rows.addConfigurator(whenFinishedRow(values, document, edit));
                    } else {
                        rows.addConfigurator(blendRow(values, document, edit));
                        rows.addConfigurator(orderRow(values, document, edit));
                    }
                });
        source.selector.layout(l -> l.widthPercent(100));
        source.setId("es_sequence_rig_source");
        source.setTips(Component.translatable(field.tips()));
        group.addConfigurator(source);
    }

    /**
     * The sources the Add menu offers this body: one made from its skeleton when it has one, a rig asset, and a
     * component's rig when it has a Control Rig component. The one the row has stays among them whatever the body is
     * now, or the row would show nothing.
     */
    static List<String> sourcesFor(@Nullable Slot slot, @Nullable Object current) {
        if (!(current instanceof String text) || text.isEmpty()) {
            current = RIG_FK;
        }
        List<String> sources = new ArrayList<>(3);
        if (RIG_FK.equals(current) || skeletonOf(slot) != null) {
            sources.add(RIG_FK);
        }
        sources.add(RIG_ASSET);
        if (RIG_COMPONENT.equals(current) || !rigComponentsOf(slot).isEmpty()) {
            sources.add(RIG_COMPONENT);
        }
        return sources;
    }

    private static Configurator blendRow(
            Map<String, Object> values, SequenceDocument document, Consumer<Runnable> edit) {
        List<String> blends = new ArrayList<>();
        for (ControlRigLayer.Blend blend : ControlRigLayer.Blend.values()) {
            blends.add(blend.name());
        }
        SelectorConfigurator<String> row = new SelectorConfigurator<>(
                "es.sequence.field.rig_blend",
                () -> values.get(RIG_BLEND) instanceof String text ? text : ControlRigLayer.Blend.ABSOLUTE.name(),
                value -> set(values, RIG_BLEND, value, document, edit),
                ControlRigLayer.Blend.ABSOLUTE.name(),
                true,
                blends,
                each -> Component.translatable("es.sequence.choice." + each).getString());
        row.selector.layout(l -> l.widthPercent(100));
        row.setId("es_sequence_rig_blend");
        row.setTips(Component.translatable("es.sequence.tip.control_rig.blend"));
        return row;
    }

    private static Configurator orderRow(
            Map<String, Object> values, SequenceDocument document, Consumer<Runnable> edit) {
        NumberConfigurator row = new NumberConfigurator(
                "es.sequence.field.rig_order",
                () -> values.get(RIG_ORDER) instanceof Number number ? number : 0f,
                value -> set(values, RIG_ORDER, (float) Math.round(value.floatValue()), document, edit),
                0f,
                true);
        row.setWheel(1f);
        row.setId("es_sequence_rig_order");
        row.setTips(Component.translatable("es.sequence.tip.control_rig.order"));
        return row;
    }

    private static Configurator whenFinishedRow(
            Map<String, Object> values, SequenceDocument document, Consumer<Runnable> edit) {
        List<String> choices = List.of(WhenFinished.RESTORE.name(), WhenFinished.KEEP.name());
        SelectorConfigurator<String> row = new SelectorConfigurator<>(
                "es.sequence.field.when_finished",
                () -> values.get("whenFinished") instanceof String text ? text : WhenFinished.RESTORE.name(),
                value -> set(values, "whenFinished", value, document, edit),
                WhenFinished.RESTORE.name(),
                true,
                choices,
                each -> Component.translatable("es.sequence.choice." + each).getString());
        row.selector.layout(l -> l.widthPercent(100));
        row.setId("es_sequence_rig_when_finished");
        row.setTips(Component.translatable("es.sequence.tip.control_rig.when_finished"));
        return row;
    }

    /**
     * Another rig picked: set up as the Add menu sets one up, the body's first Control Rig component for a component's,
     * a rig asset as it is authored, a rig from the skeleton over the animation.
     */
    static void switchSource(Map<String, Object> values, String source, @Nullable Slot slot) {
        values.put(RIG_SOURCE, source);
        if (RIG_COMPONENT.equals(source)) {
            List<ComponentPath> found = rigComponentsOf(slot);
            if (!found.isEmpty() && !found.contains(SequenceRowTypes.componentOf(values))) {
                SequenceRowTypes.putComponent(values, found.getFirst());
            }
        } else {
            ControlRigLayer.Blend blend =
                    RIG_ASSET.equals(source) ? ControlRigLayer.Blend.ABSOLUTE : ControlRigLayer.Blend.OVERRIDE;
            values.put(RIG_BLEND, blend.name());
        }
    }

    static List<ComponentPath> rigComponentsOf(@Nullable Slot slot) {
        List<ComponentPath> found = new ArrayList<>();
        ESObject body = slot == null ? null : SequenceProperties.bodyOf(slot);
        if (body != null) {
            SequenceProperties.walk(body, "", (component, path) -> {
                if (component instanceof ControlRigComponent) {
                    found.add(path);
                }
            });
        }
        return found;
    }

    /** The body's Control Rig components, each where it is; one picked that the body has not got still shows. */
    private static Configurator componentRow(
            Map<String, Object> values, SequenceDocument document, @Nullable Slot slot, Consumer<Runnable> edit) {
        List<ComponentPath> found = rigComponentsOf(slot);
        ComponentPath now = SequenceRowTypes.componentOf(values);
        if (!now.kind().isEmpty() && !found.contains(now)) {
            found.add(0, now);
        }
        ComponentPath first = found.isEmpty() ? ComponentPath.of(ControlRigComponent.TYPE) : found.getFirst();
        SelectorConfigurator<ComponentPath> row = new SelectorConfigurator<>(
                "es.sequence.field.rig_component",
                () -> SequenceRowTypes.componentOf(values),
                chosen -> {
                    if (chosen != null && !chosen.equals(SequenceRowTypes.componentOf(values))) {
                        edit.accept(() -> {
                            SequenceRowTypes.putComponent(values, chosen);
                            document.touch();
                        });
                    }
                },
                first,
                true,
                found,
                path -> SequenceProperties.nameOf(slot, path).getString());
        row.selector.layout(l -> l.widthPercent(100));
        row.setId("es_sequence_rig_component");
        row.setTips(Component.translatable("es.sequence.tip.control_rig.component"));
        return row;
    }

    /** For an FK row: a clip, read into its controls at the playhead. */
    static void addLoadClip(ConfiguratorGroup group, ClipTimelineContext ctx, Row track, @Nullable Slot slot) {
        if (!RIG_FK.equals(track.text(RIG_SOURCE)) || adds(track) || !ctx.writable()) {
            return;
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        String[] picked = {""};
        Configurator picker = AssetPickers.row(
                "es.sequence.field.rig_clip",
                ESAssetKinds.CLIP,
                () -> picked[0],
                value -> picked[0] = value == null ? "" : value);
        picker.setId("es_sequence_rig_clip");
        picker.setTips(Component.translatable("es.sequence.tip.control_rig.clip"));
        Button load = new Button();
        load.setText("es.sequence.rig.load_clip")
                .setOnClick(e -> SequenceSettingsRowEditor.edit(
                        ctx,
                        "es.sequence.edit.load_clip",
                        () -> loadClip(document, track, slot, picked[0], Math.max(0f, ctx.playhead()))))
                .setId("es_sequence_rig_load_clip");
        load.style(style -> style.tooltips(Component.translatable("es.sequence.rig.load_clip.tips")));
        picker.addInlineChild(load);
        group.addConfigurator(picker);
    }

    private static void set(
            Map<String, Object> values, String key, Object value, SequenceDocument document, Consumer<Runnable> edit) {
        if (Objects.equals(values.get(key), value)) {
            return;
        }
        edit.accept(() -> {
            values.put(key, value);
            document.touch();
        });
    }
}
