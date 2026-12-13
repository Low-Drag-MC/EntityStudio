package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Where;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack.WhenFinished;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CustomPrimitiveDataTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FocusTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.MaterialParameterTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ParameterKind;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The sequence editor's row kinds: one per track kind, the channels under multi-channel tracks, and the row that keeps
 * a track nothing here understands.
 */
public final class SequenceRowTypes {

    private SequenceRowTypes() {}

    private static final String WHEN_FINISHED = "whenFinished";
    private static final String VALUE = "value";

    /**
     * Row setting holding the component type of a property or colour row; with {@link #COMPONENT_OBJECT} and
     * {@link #COMPONENT_INDEX} it says which component of the body ({@link ComponentPath}). {@link #PROPERTY_NAME}
     * holds the script name.
     */
    static final String COMPONENT = "component";

    static final String COMPONENT_OBJECT = "object";
    static final String COMPONENT_INDEX = "index";
    static final String PROPERTY_NAME = "property";

    /** Which component of its object's body a property or colour row keys. */
    static ComponentPath componentOf(Map<String, Object> settings) {
        return new ComponentPath(
                settings.get(COMPONENT_OBJECT) instanceof String object ? object : "",
                settings.get(COMPONENT) instanceof String kind ? kind : "",
                settings.get(COMPONENT_INDEX) instanceof Number index ? index.intValue() : 0);
    }

    static void putComponent(Map<String, Object> settings, ComponentPath path) {
        settings.put(COMPONENT, path.kind());
        settings.put(COMPONENT_OBJECT, path.object());
        settings.put(COMPONENT_INDEX, path.index());
    }

    private static final List<String> KEEP_OR_RESTORE = List.of(WhenFinished.KEEP.name(), WhenFinished.RESTORE.name());

    /** A transform row's setting: what its keys are measured from ({@link TransformTrack.From}). */
    private static final String MEASURED_FROM = "measuredFrom";

    private static final List<String> ORIGIN_OR_START =
            List.of(TransformTrack.From.ORIGIN.name(), TransformTrack.From.START.name());

    /** Distinct key times across {@code curves}, sorted. */
    private static List<Float> times(RichCurve... curves) {
        TreeSet<Float> times = new TreeSet<>();
        for (RichCurve curve : curves) {
            for (RichCurveKey key : curve.keys()) {
                times.add(key.time);
            }
        }
        return new ArrayList<>(times);
    }

    /** Per-key interpolation to the next key. */
    static final String SHAPE = "shape";

    static final String LINEAR = RichCurveInterpMode.LINEAR.name();
    static final String STEP = RichCurveInterpMode.CONSTANT.name();
    static final String SMOOTH = RichCurveInterpMode.CUBIC.name();

    private static final Field SHAPE_FIELD = Field.choice(SHAPE, LINEAR, List.of(LINEAR, STEP, SMOOTH))
            .named("es.sequence.field.shape", "es.sequence.tip.shape");

    private static final int WHITE = 0xFFD8DEE9;
    private static final int BLUE = 0xFF5B8DD9;
    private static final int GREEN = 0xFF9CCC65;
    private static final int PINK = 0xFFF06292;
    private static final int CYAN = 0xFF4DD0E1;
    private static final int PURPLE = 0xFFB98AF0;
    private static final int MINT = 0xFF60C8A0;
    private static final int AMBER = 0xFFE0B040;
    private static final int TEAL = 0xFF4FA3A0;
    private static final int RUST = 0xFFD07050;
    private static final int GREY = 0xFF9E9E9E;

    private static String shapeOf(RichCurveKey key) {
        return switch (key.interpMode) {
            case LINEAR -> LINEAR;
            case CONSTANT -> STEP;
            default -> SMOOTH;
        };
    }

    /** The shape of the first of {@code curves} with a key at {@code time}; linear when none has. */
    private static String shapeAt(float time, RichCurve... curves) {
        for (RichCurve curve : curves) {
            for (RichCurveKey key : curve.keys()) {
                if (key.time == time) {
                    return shapeOf(key);
                }
            }
        }
        return LINEAR;
    }

    /**
     * Suffixes on a number's field key under which a point stores tangents set by hand in the curve box. A point
     * without them has its tangents worked out from its neighbours.
     */
    static final String ARRIVE = "~in";

    static final String LEAVE = "~out";

    /**
     * The numbers a keyed row's curves are of, in the kind's order. Empty for a row that is not shaped keys (sections,
     * events, shots).
     */
    public static List<String> curveFields(SequenceRowType type) {
        if (type.windows()) {
            return List.of();
        }
        boolean keyed = false;
        List<String> fields = new ArrayList<>();
        for (Field field : type.values()) {
            if (field.key().equals(SHAPE)) {
                keyed = true;
            } else if (field.kind() == SequenceRowType.FieldKind.NUMBER) {
                fields.add(field.key());
            }
        }
        return keyed ? fields : List.of();
    }

    /** Lang key of a point field's name; empty when {@code type} has no such field. */
    static String labelOf(SequenceRowType type, String key) {
        for (Field field : type.values()) {
            if (field.key().equals(key)) {
                return field.label();
            }
        }
        return "";
    }

    /** Stores on {@code point} the tangents of {@code key} if they were set by hand. */
    private static void keepTangents(Point point, String field, RichCurveKey key) {
        if (key.tangentMode == RichCurveTangentMode.USER || key.tangentMode == RichCurveTangentMode.BREAK) {
            point.values.put(field + ARRIVE, key.arriveTangent);
            point.values.put(field + LEAVE, key.leaveTangent);
        }
    }

    private static void keepTangentsAt(Point point, String field, RichCurve curve, float time) {
        for (RichCurveKey key : curve.keys()) {
            if (key.time == time) {
                keepTangents(point, field, key);
                return;
            }
        }
    }

    /**
     * The played curve of one number of a row, each key interpolated as its point says. Eased keys get auto tangents,
     * except a key with tangents set by hand, which keeps them.
     */
    static RichCurve curve(Row row, String key) {
        RichCurve curve = new RichCurve();
        // One key per point in row order: two at one moment are a jump, which merging would lose and adding keys one
        // at a time would reverse (a key added at a moment goes before the one already there).
        List<RichCurveKey> keys = new ArrayList<>();
        boolean eased = false;
        for (Point point : row.points) {
            RichCurveKey made = new RichCurveKey(point.time, point.number(key));
            String shape = point.text(SHAPE);
            if (STEP.equals(shape)) {
                made.interpMode = RichCurveInterpMode.CONSTANT;
            } else if (SMOOTH.equals(shape)) {
                made.interpMode = RichCurveInterpMode.CUBIC;
                eased = true;
            }
            // whatever this key's shape: its arrive tangent is used by an eased key before it
            if (point.values.get(key + ARRIVE) instanceof Float in
                    && point.values.get(key + LEAVE) instanceof Float out) {
                made.tangentMode = in.equals(out) ? RichCurveTangentMode.USER : RichCurveTangentMode.BREAK;
                made.arriveTangent = in;
                made.leaveTangent = out;
            }
            keys.add(made);
        }
        curve.loadKeys(keys);
        if (eased) {
            curve.autoSetTangents();
        }
        return curve;
    }

    private static WhenFinished whenFinished(Row row) {
        return WhenFinished.RESTORE.name().equals(row.text(WHEN_FINISHED)) ? WhenFinished.RESTORE : WhenFinished.KEEP;
    }

    private static UUID slotOf(Object value) {
        try {
            return value instanceof String text && !text.isEmpty() ? UUID.fromString(text) : new UUID(0L, 0L);
        } catch (IllegalArgumentException e) {
            return new UUID(0L, 0L);
        }
    }

    /** A channel of keys with one number each, which most tracks come down to. */
    private static class NumberChannel extends SequenceRowType {

        private final Field value;

        /** @param value keyed under {@link #VALUE} */
        NumberChannel(String id, String nameKey, String tipsKey, int tint, Field value) {
            super(id, nameKey, tipsKey, Where.CHANNEL, tint);
            this.value = value;
        }

        @Override
        public List<Field> values() {
            return List.of(value, SHAPE_FIELD);
        }

        @Override
        public String labelOf(Row row, Point point) {
            return trim(point.number(VALUE));
        }

        @Override
        public @Nullable Row fromTrack(SequenceTrack track) {
            return null;
        }

        @Override
        public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
            return null;
        }

        Row of(RichCurve curve, String label) {
            Row row = new Row(this);
            row.label = label;
            for (RichCurveKey key : curve.keys()) {
                Point point = new Point(key.time);
                point.values.put(VALUE, key.value);
                point.values.put(SHAPE, shapeOf(key));
                keepTangents(point, VALUE, key);
                row.points.add(point);
            }
            return row;
        }
    }

    public static final SequenceRowType POSITION =
            new SequenceRowType(
                    "position", "es.sequence.row.position", "es.sequence.row.position.tips", Where.CHANNEL, WHITE) {
                @Override
                public List<Field> values() {
                    return List.of(
                            Field.number("x", 0f).named("es.sequence.field.x", "es.sequence.tip.position.x"),
                            Field.number("y", 0f).named("es.sequence.field.y", "es.sequence.tip.position.y"),
                            Field.number("z", 0f).named("es.sequence.field.z", "es.sequence.tip.position.z"),
                            SHAPE_FIELD);
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    return null;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return null;
                }
            };

    public static final SequenceRowType FACING =
            new SequenceRowType(
                    "facing", "es.sequence.row.facing", "es.sequence.row.facing.tips", Where.CHANNEL, WHITE) {
                @Override
                public List<Field> values() {
                    return List.of(
                            Field.number("yaw", 0f).named("es.sequence.field.yaw", "es.sequence.tip.facing.yaw"),
                            Field.number("pitch", 0f, -90f, 90f)
                                    .named("es.sequence.field.pitch", "es.sequence.tip.facing.pitch"),
                            SHAPE_FIELD);
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    return null;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return null;
                }
            };

    static final NumberChannel ROLL = new NumberChannel(
            "roll",
            "es.sequence.row.roll",
            "es.sequence.row.roll.tips",
            WHITE,
            Field.number(VALUE, 0f).named("es.sequence.field.roll", "es.sequence.tip.roll.value"));

    public static final SequenceRowType TRANSFORM =
            new SequenceRowType(
                    "transform", "es.sequence.row.transform", "es.sequence.row.transform.tips", Where.SLOT, WHITE) {
                /** Two per object would each place it, and the second would win. */
                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.choice(MEASURED_FROM, TransformTrack.From.ORIGIN.name(), ORIGIN_OR_START)
                                    .named(
                                            "es.sequence.field.measured_from",
                                            "es.sequence.tip.transform.measured_from"),
                            Field.choice(WHEN_FINISHED, WhenFinished.KEEP.name(), KEEP_OR_RESTORE)
                                    .named(
                                            "es.sequence.field.when_finished",
                                            "es.sequence.tip.transform.when_finished"));
                }

                @Override
                public boolean hasPoints() {
                    return false;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof TransformTrack transform)) {
                        return null;
                    }
                    Row row = blank();
                    VectorCurve at = transform.position();
                    row.settings.put(MEASURED_FROM, transform.from().name());
                    row.settings.put(WHEN_FINISHED, transform.whenFinished().name());
                    for (float time : times(at.x, at.y, at.z)) {
                        Point point = new Point(time);
                        point.values.put("x", at.x.eval(time, 0f));
                        point.values.put("y", at.y.eval(time, 0f));
                        point.values.put("z", at.z.eval(time, 0f));
                        point.values.put(SHAPE, shapeAt(time, at.x, at.y, at.z));
                        keepTangentsAt(point, "x", at.x, time);
                        keepTangentsAt(point, "y", at.y, time);
                        keepTangentsAt(point, "z", at.z, time);
                        row.children.get(0).points.add(point);
                    }
                    for (float time : times(transform.yaw(), transform.pitch())) {
                        Point point = new Point(time);
                        point.values.put("yaw", transform.yaw().eval(time, 0f));
                        point.values.put("pitch", transform.pitch().eval(time, 0f));
                        point.values.put(SHAPE, shapeAt(time, transform.yaw(), transform.pitch()));
                        keepTangentsAt(point, "yaw", transform.yaw(), time);
                        keepTangentsAt(point, "pitch", transform.pitch(), time);
                        row.children.get(1).points.add(point);
                    }
                    row.children.set(2, ROLL.of(transform.roll(), ""));
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    Row at = row.children.get(0);
                    Row facing = row.children.get(1);
                    VectorCurve position = new VectorCurve();
                    position.x.set(curve(at, "x"));
                    position.y.set(curve(at, "y"));
                    position.z.set(curve(at, "z"));
                    return new TransformTrack(
                            position,
                            curve(facing, "yaw"),
                            curve(facing, "pitch"),
                            curve(row.children.get(2), VALUE),
                            whenFinished(row),
                            measuredFrom(row));
                }
            };

    /** What a transform row's keys are measured from (doc 69 §34). */
    public static TransformTrack.From measuredFrom(Row row) {
        return TransformTrack.From.START.name().equals(row.text(MEASURED_FROM))
                ? TransformTrack.From.START
                : TransformTrack.From.ORIGIN;
    }

    /** A transform row with its three empty channels. */
    private static Row blank() {
        Row row = new Row(TRANSFORM);
        row.children.add(new Row(POSITION));
        row.children.add(new Row(FACING));
        row.children.add(new Row(ROLL));
        return row;
    }

    public static final SequenceRowType PROPERTY =
            new SequenceRowType(
                    "property", "es.sequence.row.property", "es.sequence.row.property.tips", Where.SLOT, GREEN) {
                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.component(COMPONENT, "camera")
                                    .named("es.sequence.field.component", "es.sequence.tip.property.component"),
                            Field.property(PROPERTY_NAME, "fieldOfView", false)
                                    .named("es.sequence.field.property", "es.sequence.tip.property.property"),
                            Field.choice(WHEN_FINISHED, WhenFinished.RESTORE.name(), KEEP_OR_RESTORE)
                                    .named(
                                            "es.sequence.field.when_finished",
                                            "es.sequence.tip.property.when_finished"));
                }

                @Override
                public List<Field> values() {
                    return List.of(
                            Field.number(VALUE, 0f).named("es.sequence.field.value", "es.sequence.tip.property.value"),
                            SHAPE_FIELD);
                }

                @Override
                public String labelOf(Row row, Point point) {
                    return trim(point.number(VALUE));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof PropertyTrack property)) {
                        return null;
                    }
                    Row row = new Row(this);
                    putComponent(row.settings, property.component());
                    row.settings.put(PROPERTY_NAME, property.property());
                    row.settings.put(WHEN_FINISHED, property.whenFinished().name());
                    for (RichCurveKey key : property.curve().keys()) {
                        Point point = new Point(key.time);
                        point.values.put(VALUE, key.value);
                        point.values.put(SHAPE, shapeOf(key));
                        keepTangents(point, VALUE, key);
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return new PropertyTrack(
                            componentOf(row.settings), row.text(PROPERTY_NAME), curve(row, VALUE), whenFinished(row));
                }
            };

    public static final SequenceRowType COLOR =
            new SequenceRowType("color", "es.sequence.row.color", "es.sequence.row.color.tips", Where.SLOT, PINK) {
                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.component(COMPONENT, "light")
                                    .named("es.sequence.field.component", "es.sequence.tip.property.component"),
                            Field.property(PROPERTY_NAME, "color", true)
                                    .named("es.sequence.field.property", "es.sequence.tip.property.property"),
                            Field.choice(WHEN_FINISHED, WhenFinished.RESTORE.name(), KEEP_OR_RESTORE)
                                    .named(
                                            "es.sequence.field.when_finished",
                                            "es.sequence.tip.property.when_finished"));
                }

                @Override
                public List<Field> values() {
                    return List.of(Field.color("color", 0xFFFFFF)
                            .named("es.sequence.field.color", "es.sequence.tip.color.color"));
                }

                @Override
                public int colour(Row row, Point point) {
                    return 0xFF000000 | (int) point.number("color") & 0xFFFFFF;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof ColorTrack color)) {
                        return null;
                    }
                    Row row = new Row(this);
                    putComponent(row.settings, color.component());
                    row.settings.put(PROPERTY_NAME, color.property());
                    row.settings.put(WHEN_FINISHED, color.whenFinished().name());
                    for (float time : times(color.red(), color.green(), color.blue())) {
                        Point point = new Point(time);
                        point.values.put("color", color.colorAt(time) & 0xFFFFFF);
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    ColorTrack.Builder builder = new ColorTrack.Builder(
                                    componentOf(row.settings), row.text(PROPERTY_NAME))
                            .whenFinished(whenFinished(row));
                    for (Point point : row.points) {
                        builder.key(point.time, (int) point.number("color"));
                    }
                    return builder.build();
                }
            };

    public static final SequenceRowType ANIMATION =
            new SequenceRowType(
                    "animation", "es.sequence.row.animation", "es.sequence.row.animation.tips", Where.SLOT, BLUE) {
                /** Bodies only: the sequence's own cameras and lights have nothing that plays an animation. */
                @Override
                public boolean fits(@Nullable SequenceDocument.Slot slot) {
                    return slot != null && !slot.kind.isBuiltIn();
                }

                @Override
                public List<Field> settings() {
                    return List.of(Field.text("slot", "")
                            .named("es.sequence.field.animation_slot", "es.sequence.tip.animation.slot"));
                }

                @Override
                public List<Field> values() {
                    return List.of(
                            Field.animation("animation")
                                    .named("es.sequence.field.animation", "es.sequence.tip.animation.animation"),
                            Field.number("offset", 0f, 0f, Float.MAX_VALUE)
                                    .named("es.sequence.field.start_offset", "es.sequence.tip.animation.offset"),
                            Field.number("rate", 1f, 0.01f, 100f)
                                    .named("es.sequence.field.rate", "es.sequence.tip.animation.rate"),
                            Field.number("blendIn", AnimationTrack.Section.DEFAULT_BLEND, 0f, 60f)
                                    .named("es.sequence.field.blend_in", "es.sequence.tip.animation.blend_in"),
                            Field.number("blendOut", AnimationTrack.Section.DEFAULT_BLEND, 0f, 60f)
                                    .named("es.sequence.field.blend_out", "es.sequence.tip.animation.blend_out"),
                            Field.choice(MIX, RootMotionMix.DEFAULT.mixMode().name(), MIX_MODES)
                                    .named("es.sequence.field.root_motion_mix", "es.sequence.tip.animation.mix"),
                            Field.choice(TURN, RootMotionMix.DEFAULT.turn().name(), TURNS)
                                    .named("es.sequence.field.root_motion_turn", "es.sequence.tip.animation.turn"),
                            Field.warps(WARPS).named("es.sequence.field.warps", "es.sequence.tip.animation.warps"));
                }

                @Override
                public boolean windows() {
                    return true;
                }

                /**
                 * Every section says its kind, a new one on an empty row a clip: what is pasted onto a section takes
                 * only the values it has, and a montage pasted onto one saying nothing would be played as a clip.
                 */
                @Override
                public Point newPoint(Row row, float time) {
                    Point point = super.newPoint(row, time);
                    point.values.putIfAbsent(ANIMATION_KIND, AnimationTrack.Kind.CLIP.name());
                    return point;
                }

                @Override
                public String labelOf(Row row, Point point) {
                    return AssetLookup.assetName(point.text("animation"));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof AnimationTrack animation)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("slot", animation.slot());
                    for (AnimationTrack.Section section : animation.sections()) {
                        Point point = new Point(section.start());
                        point.duration = section.duration();
                        point.values.put(ANIMATION_KIND, section.kind().name());
                        point.values.put("animation", section.animation());
                        point.values.put("offset", section.offset());
                        point.values.put("rate", section.rate());
                        point.values.put("blendIn", section.blendIn());
                        point.values.put("blendOut", section.blendOut());
                        point.values.put(MIX, section.mix().mixMode().name());
                        point.values.put(TURN, section.mix().turn().name());
                        point.values.put(WARPS, section.warps());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<AnimationTrack.Section> sections = new ArrayList<>();
                    for (Point point : row.points) {
                        sections.add(new AnimationTrack.Section(
                                animationKindOf(point.values),
                                point.text("animation"),
                                point.time,
                                point.duration,
                                point.number("offset"),
                                point.number("rate"),
                                point.number("blendIn"),
                                point.number("blendOut"),
                                new RootMotionMix(
                                        enumOf(MoveMixMode.class, point.text(MIX)),
                                        enumOf(RootMotionTurn.class, point.text(TURN))),
                                warpsOf(point.values)));
                    }
                    return new AnimationTrack(row.text("slot"), sections);
                }
            };

    public static final SequenceRowType EVENT =
            new SequenceRowType("event", "es.sequence.row.event", "es.sequence.row.event.tips", Where.ANYWHERE, AMBER) {
                @Override
                public List<Field> settings() {
                    return List.of(Field.flag("cosmetic", false)
                            .named("es.sequence.field.cosmetic", "es.sequence.tip.event.cosmetic"));
                }

                /** The name, and with it what it carries ({@code payload}, {@code objects}): see {@link FieldKind#EVENT}. */
                @Override
                public List<Field> values() {
                    return List.of(
                            Field.event("name", "event")
                                    .named("es.sequence.field.event_name", "es.sequence.tip.event.name"),
                            Field.flag(IN_PREVIEW, false)
                                    .named("es.sequence.field.in_preview", "es.sequence.tip.event.in_preview"));
                }

                @Override
                public String labelOf(Row row, Point point) {
                    return point.text("name");
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof EventTrack events)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("cosmetic", events.cosmetic());
                    for (EventTrack.Key key : events.keys()) {
                        Point point = new Point(key.time());
                        point.values.put("name", key.name());
                        point.values.put(PAYLOAD, key.payload().copy());
                        CompoundTag objects = new CompoundTag();
                        key.objects().forEach((param, id) -> objects.putString(param, id.toString()));
                        point.values.put(OBJECTS, objects);
                        point.values.put(IN_PREVIEW, key.inPreview());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<EventTrack.Key> keys = new ArrayList<>();
                    for (Point point : row.points) {
                        // a copy: the point's own is the editor's, and a key's is the playing sequence's
                        CompoundTag payload =
                                point.values.get(PAYLOAD) instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
                        keys.add(new EventTrack.Key(
                                point.time,
                                point.text("name"),
                                payload,
                                objectsOf(point.values),
                                Boolean.TRUE.equals(point.values.get(IN_PREVIEW))));
                    }
                    return new EventTrack(keys, row.flag("cosmetic"));
                }
            };

    /** An event key's: fired in an editor's preview too ({@link EventTrack.Key#inPreview}). */
    static final String IN_PREVIEW = "inPreview";

    /** An event point's value parameters, by name, as their saved values ({@link FieldKind#EVENT}). */
    static final String PAYLOAD = "payload";

    /** An event point's body and prefab parameters, by name, as the ids of the objects they take. */
    static final String OBJECTS = "objects";

    /** An event point's {@link #OBJECTS}, read; an entry that is not an id is left out. */
    public static Map<String, UUID> objectsOf(Map<String, Object> values) {
        Map<String, UUID> objects = new LinkedHashMap<>();
        if (values.get(OBJECTS) instanceof CompoundTag tag) {
            for (String param : tag.getAllKeys()) {
                try {
                    objects.put(param, UUID.fromString(tag.getString(param)));
                } catch (IllegalArgumentException ignored) {
                    // not an id
                }
            }
        }
        return objects;
    }

    /**
     * Photon effects on a slot's body: a section for an effect that lasts a length, or a zero-length point (set in
     * Details) for a burst started and left to run its own time.
     */
    public static final SequenceRowType FX =
            new SequenceRowType("fx", "es.sequence.row.fx", "es.sequence.row.fx.tips", Where.SLOT, PURPLE) {
                @Override
                public List<Field> values() {
                    return List.of(
                            // the effect picker's rule: its tips key is the name key plus ".tips"
                            Field.fx("fx").named("es.sequence.field.fx", "es.sequence.field.fx.tips"),
                            Field.text("at", "").named("es.sequence.field.attach_point", "es.sequence.tip.fx.at"),
                            Field.vector("fxOffset", 0f).named("es.sequence.field.offset", "es.sequence.tip.fx.offset"),
                            Field.vector("fxRotation", 0f)
                                    .named("es.sequence.field.rotation", "es.sequence.tip.fx.rotation"),
                            Field.vector("fxScale", 1f).named("es.sequence.field.scale", "es.sequence.tip.fx.scale"),
                            Field.flag("attached", true)
                                    .named("es.sequence.field.attached", "es.sequence.tip.fx.attached"),
                            Field.number("playRate", 1f, 0f, 10f)
                                    .named("es.sequence.field.play_rate", "es.sequence.tip.fx.play_rate"),
                            Field.flag("destroyAtEnd", false)
                                    .named("es.sequence.field.destroy_at_end", "es.sequence.tip.fx.destroy_at_end"),
                            Field.fxDrives(DRIVES));
                }

                /** Copies the previous section's effect and placement, but not its drives. */
                @Override
                public Point newPoint(Row row, float time) {
                    Point point = super.newPoint(row, time);
                    point.values.put(DRIVES, List.of());
                    return point;
                }

                @Override
                public boolean windows() {
                    return true;
                }

                @Override
                public float minDuration() {
                    return 0f;
                }

                @Override
                public String labelOf(Row row, Point point) {
                    return shortName(point.text("fx"));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof FxTrack effects)) {
                        return null;
                    }
                    Row row = new Row(this);
                    for (FxTrack.Section section : effects.sections()) {
                        Point point = new Point(section.start());
                        point.duration = section.duration();
                        point.values.put("fx", section.fx());
                        point.values.put("at", section.at());
                        point.values.put("fxOffset", new Vector3f(section.offset()));
                        point.values.put("fxRotation", new Vector3f(section.rotation()));
                        point.values.put("fxScale", new Vector3f(section.scale()));
                        point.values.put("attached", section.attached());
                        point.values.put("playRate", section.playRate());
                        point.values.put("destroyAtEnd", section.destroyAtEnd());
                        point.values.put(DRIVES, List.copyOf(FxDrive.loadAll(section.drives())));
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<FxTrack.Section> sections = new ArrayList<>();
                    for (Point point : row.points) {
                        sections.add(new FxTrack.Section(
                                point.time,
                                point.duration,
                                point.text("fx"),
                                point.text("at"),
                                point.vector("fxOffset"),
                                point.vector("fxRotation"),
                                point.vector("fxScale"),
                                point.flag("attached"),
                                point.number("playRate"),
                                point.flag("destroyAtEnd"),
                                FxDrive.saveAll(drivesOf(point))));
                    }
                    return new FxTrack(sections);
                }
            };

    /** The effect section field holding what it animates on the effect's own properties. */
    public static final String DRIVES = "drives";

    /** Empty for any point that is not an effect section. */
    public static List<FxDrive> drivesOf(Point point) {
        return drivesOf(point.values);
    }

    @SuppressWarnings("unchecked")
    static List<FxDrive> drivesOf(Map<String, Object> values) {
        return values.get(DRIVES) instanceof List<?> drives ? (List<FxDrive>) drives : List.of();
    }

    /** An animation section's fields: how its travel mixes in, whether the body turns, its warp targets. */
    static final String MIX = "mix";

    static final String TURN = "turn";
    static final String WARPS = "warps";

    /** Whether the section's {@code animation} is a clip or a montage: an {@code AnimationTrack.Kind} by name. */
    public static final String ANIMATION_KIND = "kind";

    /** A clip for a point that says nothing, as a section read without one is. */
    public static AnimationTrack.Kind animationKindOf(Map<String, Object> values) {
        AnimationTrack.Kind kind =
                values.get(ANIMATION_KIND) instanceof String name ? enumOf(AnimationTrack.Kind.class, name) : null;
        return kind == null ? AnimationTrack.Kind.CLIP : kind;
    }

    private static final List<String> MIX_MODES =
            Arrays.stream(MoveMixMode.values()).map(Enum::name).toList();
    private static final List<String> TURNS =
            Arrays.stream(RootMotionTurn.values()).map(Enum::name).toList();

    /** Empty for any point that is not an animation section with warp targets. */
    @SuppressWarnings("unchecked")
    public static List<AnimationTrack.Warp> warpsOf(Map<String, Object> values) {
        return values.get(WARPS) instanceof List<?> warps ? (List<AnimationTrack.Warp>) warps : List.of();
    }

    /** Null for a name this build does not have: the section's default then. */
    @Nullable
    private static <E extends Enum<E>> E enumOf(Class<E> type, String name) {
        for (E value : type.getEnumConstants()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return null;
    }

    public static final SequenceRowType SOUND =
            new SequenceRowType("sound", "es.sequence.row.sound", "es.sequence.row.sound.tips", Where.ANYWHERE, MINT) {
                @Override
                public List<Field> values() {
                    return List.of(
                            Field.sound("sound").named("es.sequence.field.sound", "es.sequence.tip.sound.sound"),
                            Field.text("at", "").named("es.sequence.field.attach_point", "es.sequence.tip.sound.at"),
                            Field.flag("attached", true)
                                    .named("es.sequence.field.attached", "es.sequence.tip.sound.attached"),
                            Field.number("volume", 1f, 0f, 100f)
                                    .named("es.sequence.field.volume", "es.sequence.tip.sound.volume"),
                            Field.number("soundPitch", 1f, 0.1f, 4f)
                                    .named("es.sequence.field.sound_pitch", "es.sequence.tip.sound.pitch"));
                }

                @Override
                public String labelOf(Row row, Point point) {
                    return shortName(point.text("sound"));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof SoundTrack sounds)) {
                        return null;
                    }
                    Row row = new Row(this);
                    for (SoundTrack.Key key : sounds.keys()) {
                        Point point = new Point(key.time());
                        point.values.put("sound", key.sound());
                        point.values.put("at", key.at());
                        point.values.put("attached", key.attached());
                        point.values.put("volume", key.volume());
                        point.values.put("soundPitch", key.pitch());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<SoundTrack.Key> keys = new ArrayList<>();
                    for (Point point : row.points) {
                        keys.add(new SoundTrack.Key(
                                point.time,
                                point.text("sound"),
                                point.text("at"),
                                point.flag("attached"),
                                point.number("volume"),
                                point.number("soundPitch")));
                    }
                    return new SoundTrack(keys);
                }
            };

    private static final List<String> BLENDS = blends();

    private static List<String> blends() {
        List<String> names = new ArrayList<>();
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            if (option != AlphaBlendOption.CUSTOM) {
                names.add(option.name());
            }
        }
        return List.copyOf(names);
    }

    public static final SequenceRowType CAMERA_CUT =
            new SequenceRowType(
                    "camera_cut",
                    "es.sequence.row.camera_cut",
                    "es.sequence.row.camera_cut.tips",
                    Where.SEQUENCE,
                    TEAL) {
                /** One per sequence: there is one view to cut. */
                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public List<Field> settings() {
                    return List.of(Field.flag("hideHud", true)
                            .named("es.sequence.field.hide_hud", "es.sequence.tip.camera_cut.hide_hud"));
                }

                @Override
                public List<Field> values() {
                    return List.of(
                            Field.camera("camera")
                                    .named("es.sequence.field.camera", "es.sequence.tip.camera_cut.camera"),
                            Field.number("blendIn", 0f, 0f, 60f)
                                    .named("es.sequence.field.blend_in", "es.sequence.tip.camera_cut.blend_in"),
                            Field.number("blendOut", 0f, 0f, 60f)
                                    .named("es.sequence.field.blend_out", "es.sequence.tip.camera_cut.blend_out"),
                            Field.choice("blend", AlphaBlendOption.DEFAULT.name(), BLENDS)
                                    .named("es.sequence.field.blend", "es.sequence.tip.camera_cut.blend"),
                            Field.flag("additive", false)
                                    .named("es.sequence.field.additive", "es.sequence.tip.camera_cut.additive"));
                }

                @Override
                public boolean windows() {
                    return true;
                }

                /** An additive shot gets its own colour: it does not take the view, and that should be visible. */
                @Override
                public int colour(Row row, Point point) {
                    return point.flag("additive") ? 0xFF8A6FD0 : tint();
                }

                @Override
                public String labelOf(Row row, Point point) {
                    SequenceDocument document = row.document;
                    String camera = point.text("camera");
                    return document == null || camera.isEmpty() ? "" : SequenceFields.slotName(document, camera);
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof CameraCutTrack cuts)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("hideHud", cuts.hideHud());
                    for (CameraCutTrack.Shot shot : cuts.shots()) {
                        Point point = new Point(shot.start());
                        point.duration = Math.max(0f, shot.end() - shot.start());
                        point.values.put("camera", shot.camera().toString());
                        point.values.put("blendIn", shot.blendIn());
                        point.values.put("blendOut", shot.blendOut());
                        point.values.put("blend", shot.blend().name());
                        point.values.put("additive", shot.additive());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<CameraCutTrack.Shot> shots = new ArrayList<>();
                    for (Point point : row.points) {
                        AlphaBlendOption blend = AlphaBlendOption.DEFAULT;
                        for (AlphaBlendOption option : AlphaBlendOption.values()) {
                            if (option.name().equals(point.text("blend"))) {
                                blend = option;
                            }
                        }
                        shots.add(new CameraCutTrack.Shot(
                                slotOf(point.values.get("camera")),
                                point.time,
                                point.time + point.duration,
                                point.number("blendIn"),
                                point.number("blendOut"),
                                blend,
                                point.flag("additive")));
                    }
                    return new CameraCutTrack(shots, row.flag("hideHud"));
                }
            };

    /**
     * Camera shakes, under something that can be looked through; felt as much as the view is that camera's. One that a
     * code-built sequence put among its own tracks (over whatever is looked through) is shown and edited there, but not
     * offered there.
     */
    public static final SequenceRowType SHAKE =
            new SequenceRowType("shake", "es.sequence.row.shake", "es.sequence.row.shake.tips", Where.SLOT, RUST) {
                @Override
                public boolean fits(@Nullable SequenceDocument.Slot slot) {
                    return canBeLookedThrough(slot);
                }

                @Override
                public List<Field> values() {
                    CameraShake impact = CameraShake.IMPACT;
                    return List.of(
                            // each amount is a number or a function over the section; the two numbers after it are
                            // only where a curve of it is first drawn
                            Field.shakeValue("scale", 1f, 0f, 1f)
                                    .named("es.sequence.field.shake_scale", "es.sequence.tip.shake.scale"),
                            Field.shakeValue("frequency", impact.frequency().constant(), 0f, 40f)
                                    .named("es.sequence.field.frequency", "es.sequence.tip.shake.frequency"),
                            Field.choice(
                                            "pattern",
                                            impact.pattern().name(),
                                            List.of(CameraShake.Pattern.NOISE.name(), CameraShake.Pattern.WAVE.name()))
                                    .named("es.sequence.field.pattern", "es.sequence.tip.shake.pattern"),
                            Field.number("blendIn", impact.blendIn(), 0f, 60f)
                                    .named("es.sequence.field.blend_in", "es.sequence.tip.shake.blend_in"),
                            Field.number("blendOut", impact.blendOut(), 0f, 60f)
                                    .named("es.sequence.field.blend_out", "es.sequence.tip.shake.blend_out"),
                            Field.shakeValue("right", impact.right().constant(), 0f, 0.2f)
                                    .named("es.sequence.field.shake_right", "es.sequence.tip.shake.right"),
                            Field.shakeValue("up", impact.up().constant(), 0f, 0.2f)
                                    .named("es.sequence.field.shake_up", "es.sequence.tip.shake.up"),
                            Field.shakeValue("forward", impact.forward().constant(), 0f, 0.2f)
                                    .named("es.sequence.field.shake_forward", "es.sequence.tip.shake.forward"),
                            Field.shakeValue("pitch", impact.pitch().constant(), 0f, 5f)
                                    .named("es.sequence.field.shake_pitch", "es.sequence.tip.shake.pitch"),
                            Field.shakeValue("yaw", impact.yaw().constant(), 0f, 5f)
                                    .named("es.sequence.field.shake_yaw", "es.sequence.tip.shake.yaw"),
                            Field.shakeValue("roll", impact.roll().constant(), 0f, 5f)
                                    .named("es.sequence.field.shake_roll", "es.sequence.tip.shake.roll"),
                            Field.shakeValue("fov", impact.fov().constant(), 0f, 10f)
                                    .named("es.sequence.field.shake_fov", "es.sequence.tip.shake.fov"));
                }

                @Override
                public boolean windows() {
                    return true;
                }

                @Override
                public float newDuration() {
                    return CameraShake.IMPACT.duration();
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof ShakeTrack shakes)) {
                        return null;
                    }
                    Row row = new Row(this);
                    for (ShakeTrack.Section section : shakes.sections()) {
                        CameraShake shake = section.shake();
                        Point point = new Point(section.start());
                        point.duration = section.length();
                        point.values.put("scale", section.scale());
                        point.values.put("frequency", shake.frequency());
                        point.values.put("pattern", shake.pattern().name());
                        point.values.put("blendIn", shake.blendIn());
                        point.values.put("blendOut", shake.blendOut());
                        point.values.put("right", shake.right());
                        point.values.put("up", shake.up());
                        point.values.put("forward", shake.forward());
                        point.values.put("pitch", shake.pitch());
                        point.values.put("yaw", shake.yaw());
                        point.values.put("roll", shake.roll());
                        point.values.put("fov", shake.fov());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<ShakeTrack.Section> sections = new ArrayList<>();
                    for (Point point : row.points) {
                        // the shake lasts exactly its section: one length to drag, blending out at the section's end
                        CameraShake shake = new CameraShake(
                                point.duration,
                                point.number("blendIn"),
                                point.number("blendOut"),
                                amount(point, "frequency"),
                                CameraShake.Pattern.WAVE.name().equals(point.text("pattern"))
                                        ? CameraShake.Pattern.WAVE
                                        : CameraShake.Pattern.NOISE,
                                amount(point, "right"),
                                amount(point, "up"),
                                amount(point, "forward"),
                                amount(point, "pitch"),
                                amount(point, "yaw"),
                                amount(point, "roll"),
                                amount(point, "fov"));
                        sections.add(new ShakeTrack.Section(point.time, 0f, shake, amount(point, "scale")));
                    }
                    return new ShakeTrack(sections);
                }
            };

    private static ShakeValue amount(Point point, String key) {
        Object value = point.values.get(key);
        if (value instanceof ShakeValue shake) {
            return shake;
        }
        return value instanceof Number number ? ShakeValue.of(number.floatValue()) : ShakeValue.ZERO;
    }

    public static final SequenceRowType FADE =
            new SequenceRowType("fade", "es.sequence.row.fade", "es.sequence.row.fade.tips", Where.SEQUENCE, GREY) {
                @Override
                public List<Field> settings() {
                    return List.of(Field.color("color", 0x000000)
                            .named("es.sequence.field.color", "es.sequence.tip.fade.color"));
                }

                @Override
                public List<Field> values() {
                    return List.of(
                            Field.number("amount", 0f, 0f, 1f)
                                    .named("es.sequence.field.amount", "es.sequence.tip.fade.amount"),
                            SHAPE_FIELD);
                }

                @Override
                public String labelOf(Row row, Point point) {
                    return trim(point.number("amount"));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof FadeTrack fade)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("color", fade.color());
                    for (RichCurveKey key : fade.amount().keys()) {
                        Point point = new Point(key.time);
                        point.values.put("amount", key.value);
                        point.values.put(SHAPE, shapeOf(key));
                        keepTangents(point, "amount", key);
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return new FadeTrack(curve(row, "amount"), (int) row.number("color") & 0xFFFFFF);
                }
            };

    public static final SequenceRowType LOOK_AT =
            new SequenceRowType(
                    "look_at", "es.sequence.row.look_at", "es.sequence.row.look_at.tips", Where.SLOT, CYAN) {
                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.slot("target").named("es.sequence.field.target", "es.sequence.tip.look_at.target"),
                            Field.text("object", "")
                                    .named("es.sequence.field.target_part", "es.sequence.tip.look_at.object"),
                            Field.number("height", 0f)
                                    .named("es.sequence.field.height", "es.sequence.tip.look_at.height"));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof LookAtTrack look)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("target", look.target().toString());
                    row.settings.put("object", look.object());
                    row.settings.put("height", look.height());
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return new LookAtTrack(slotOf(row.setting("target")), row.text("object"), row.number("height"));
                }
            };

    public static final SequenceRowType ATTACH =
            new SequenceRowType("attach", "es.sequence.row.attach", "es.sequence.row.attach.tips", Where.SLOT, TEAL) {
                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public List<Field> values() {
                    return List.of(
                            Field.followed("target")
                                    .named("es.sequence.field.attach_to", "es.sequence.tip.attach.target"),
                            Field.text("object", "")
                                    .named("es.sequence.field.target_part", "es.sequence.tip.attach.object"),
                            Field.flag("followRotation", true)
                                    .named("es.sequence.field.follow_rotation", "es.sequence.tip.attach.rotation"));
                }

                @Override
                public boolean windows() {
                    return true;
                }

                /** What it follows, by that object's name. */
                @Override
                public String labelOf(Row row, Point point) {
                    SequenceDocument document = row.document;
                    String target = point.text("target");
                    return document == null || target.isEmpty() ? "" : SequenceFields.slotName(document, target);
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof AttachTrack attach)) {
                        return null;
                    }
                    Row row = new Row(this);
                    for (AttachTrack.Section section : attach.sections()) {
                        Point point = new Point(section.start());
                        point.duration = section.duration();
                        point.values.put("target", section.target().toString());
                        point.values.put("object", section.object());
                        point.values.put("followRotation", section.followRotation());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<AttachTrack.Section> sections = new ArrayList<>();
                    for (Point point : row.points) {
                        sections.add(new AttachTrack.Section(
                                point.time,
                                point.duration,
                                slotOf(point.values.get("target")),
                                point.text("object"),
                                point.flag("followRotation")));
                    }
                    return new AttachTrack(sections);
                }
            };

    /** When the object is there: a section a stretch of it ({@link LifetimeTrack}). */
    public static final SequenceRowType LIFETIME =
            new SequenceRowType(
                    "lifetime", "es.sequence.row.lifetime", "es.sequence.row.lifetime.tips", Where.SLOT, WHITE) {
                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public boolean windows() {
                    return true;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof LifetimeTrack lifetime)) {
                        return null;
                    }
                    Row row = new Row(this);
                    for (LifetimeTrack.Section section : lifetime.sections()) {
                        Point point = new Point(section.start());
                        point.duration = section.duration();
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<LifetimeTrack.Section> sections = new ArrayList<>();
                    for (Point point : row.points) {
                        sections.add(new LifetimeTrack.Section(point.time, point.duration));
                    }
                    return new LifetimeTrack(sections);
                }
            };

    public static final SequenceRowType FOCUS =
            new SequenceRowType("focus", "es.sequence.row.focus", "es.sequence.row.focus.tips", Where.SLOT, CYAN) {
                /** Only what can be looked through has a lens to focus. */
                @Override
                public boolean fits(@Nullable SequenceDocument.Slot slot) {
                    return canBeLookedThrough(slot);
                }

                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.slot("target").named("es.sequence.field.target", "es.sequence.tip.focus.target"),
                            Field.text("object", "")
                                    .named("es.sequence.field.target_part", "es.sequence.tip.focus.object"),
                            Field.number("offset", 0f)
                                    .named("es.sequence.field.focus_offset", "es.sequence.tip.focus.offset"));
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof FocusTrack focus)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("target", focus.target().toString());
                    row.settings.put("object", focus.object());
                    row.settings.put("offset", focus.offset());
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return new FocusTrack(slotOf(row.setting("target")), row.text("object"), row.number("offset"));
                }
            };

    /** A post effect's weight, always its first channel. */
    public static final SequenceRowType WEIGHT = new NumberChannel(
            "weight",
            "es.sequence.row.weight",
            "es.sequence.row.weight.tips",
            PINK,
            Field.number(VALUE, 1f, 0f, 1f).named("es.sequence.field.weight", "es.sequence.tip.weight.value"));

    /**
     * A post effect parameter channel, labelled with the parameter's name. One per number the effect has, present from
     * when the effect is picked; with no key on it the effect's own value stands.
     */
    public static final SequenceRowType PARAMETER = new NumberChannel(
            "parameter",
            "es.sequence.row.parameter",
            "es.sequence.row.parameter.tips",
            PINK,
            Field.number(VALUE, 0f).named("es.sequence.field.value", "es.sequence.tip.parameter.value"));

    public static final SequenceRowType POST_EFFECT =
            new SequenceRowType(
                    "post_effect",
                    "es.sequence.row.post_effect",
                    "es.sequence.row.post_effect.tips",
                    Where.SEQUENCE,
                    PINK) {
                @Override
                public List<Field> settings() {
                    return List.of(Field.postEffect("effect", "vignette")
                            .named("es.sequence.field.effect", "es.sequence.tip.post_effect.effect"));
                }

                @Override
                public boolean hasPoints() {
                    return false;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof PostEffectTrack effect)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put("effect", effect.effect());
                    row.children.add(((NumberChannel) WEIGHT).of(effect.weight(), ""));
                    effect.params()
                            .forEach((name, curve) -> row.children.add(((NumberChannel) PARAMETER).of(curve, name)));
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    RichCurve weight = new RichCurve();
                    Map<String, RichCurve> params = new TreeMap<>();
                    for (Row child : row.children) {
                        if (child.type == WEIGHT) {
                            weight = curve(child, VALUE);
                        } else if (!child.label.isBlank() && !child.points.isEmpty()) {
                            // an unkeyed channel is left out so the effect's own value stands
                            params.put(child.label, curve(child, VALUE));
                        }
                    }
                    return new PostEffectTrack(row.text("effect"), weight, params);
                }
            };

    // ---- a rig's controls keyed on a body (doc 70 §13.13)

    /** A Control Rig row's settings: which rig it keys, and how ({@link SequenceControlRigs}). */
    static final String RIG_SOURCE = "source";

    static final String RIG_FK = "FK";
    static final String RIG_ASSET = "ASSET";
    static final String RIG_COMPONENT = "COMPONENT";
    static final String RIG = "rig";
    static final String RIG_BLEND = "blend";
    static final String RIG_ORDER = "order";

    /** A control row's channel {@code i}, as its points hold it; {@link #rigKeyed} says whether it is saved. */
    public static String rigChannel(int i) {
        return "c" + i;
    }

    /** A control row's setting: whether channel {@code i} is keyed. Off, the rig or the animation keeps it. */
    static String rigKeyed(int i) {
        return "k" + i;
    }

    /** One of a rig's controls under a Control Rig row, named by its row's label: a key holds all its channels. */
    static final class RigControlRow extends SequenceRowType {

        final RigControlType controlType;
        private final List<Field> channels;
        private final List<Field> values;
        private final List<Field> settings;

        private RigControlRow(RigControlType controlType, List<Field> channels) {
            super(
                    "rig_control_" + controlType.name().toLowerCase(java.util.Locale.ROOT),
                    "es.sequence.row.rig_control",
                    "es.sequence.row.rig_control.tips",
                    Where.CHANNEL,
                    PURPLE);
            this.controlType = controlType;
            this.channels = channels;
            List<Field> all = new ArrayList<>(channels);
            all.add(SHAPE_FIELD);
            this.values = List.copyOf(all);
            List<Field> flags = new ArrayList<>();
            for (int i = 0; i < channels.size(); i++) {
                flags.add(Field.flag(rigKeyed(i), true)
                        .named(keyedLabel(channels.get(i).label()), "es.sequence.tip.rig.keyed"));
            }
            this.settings = List.copyOf(flags);
        }

        @Override
        public String icon() {
            return "rig_control";
        }

        @Override
        public List<Field> settings() {
            return settings;
        }

        @Override
        public List<Field> values() {
            return values;
        }

        /** The channels, in {@code RigControlChannels} order. */
        List<Field> channels() {
            return channels;
        }

        /**
         * A key added holds the control where it is there: as its keys have it, or as its rig has it before anything
         * keys it. Zeros would throw it to its parent's place and its scale to nothing.
         */
        @Override
        public Point newPoint(Row row, float time) {
            Point point = super.newPoint(row, time);
            float[] start = SequenceControlRigs.startingAt(row, time);
            for (int i = 0; i < channels.size() && i < start.length; i++) {
                point.values.put(rigChannel(i), start[i]);
                point.values.remove(rigChannel(i) + ARRIVE);
                point.values.remove(rigChannel(i) + LEAVE);
            }
            return point;
        }

        boolean keyed(Row row, int channel) {
            return !(row.settings.get(rigKeyed(channel)) instanceof Boolean on) || on;
        }

        @Override
        public @Nullable Row fromTrack(SequenceTrack track) {
            return null;
        }

        @Override
        public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
            return null;
        }
    }

    /** The name of the switch that says whether a channel of this name is keyed: not the value's own name. */
    private static String keyedLabel(String channel) {
        return switch (channel) {
            case "es.sequence.field.rig_location_x" -> "es.sequence.field.rig_keyed_location_x";
            case "es.sequence.field.rig_location_y" -> "es.sequence.field.rig_keyed_location_y";
            case "es.sequence.field.rig_location_z" -> "es.sequence.field.rig_keyed_location_z";
            case "es.sequence.field.rig_rotation_x" -> "es.sequence.field.rig_keyed_rotation_x";
            case "es.sequence.field.rig_rotation_y" -> "es.sequence.field.rig_keyed_rotation_y";
            case "es.sequence.field.rig_rotation_z" -> "es.sequence.field.rig_keyed_rotation_z";
            case "es.sequence.field.rig_scale_x" -> "es.sequence.field.rig_keyed_scale_x";
            case "es.sequence.field.rig_scale_y" -> "es.sequence.field.rig_keyed_scale_y";
            case "es.sequence.field.rig_scale_z" -> "es.sequence.field.rig_keyed_scale_z";
            case "es.sequence.field.rig_x" -> "es.sequence.field.rig_keyed_x";
            case "es.sequence.field.rig_y" -> "es.sequence.field.rig_keyed_y";
            default -> "es.sequence.field.rig_keyed_value";
        };
    }

    private static List<Field> rigChannels(RigControlType type) {
        List<Field> location = List.of(
                Field.number("c0", 0f).named("es.sequence.field.rig_location_x", "es.sequence.tip.rig.location"),
                Field.number("c1", 0f).named("es.sequence.field.rig_location_y", "es.sequence.tip.rig.location"),
                Field.number("c2", 0f).named("es.sequence.field.rig_location_z", "es.sequence.tip.rig.location"));
        return switch (type) {
            case BOOL ->
                List.of(Field.number("c0", 0f, 0f, 1f)
                        .named("es.sequence.field.rig_switch", "es.sequence.tip.rig.switch"));
            case INTEGER ->
                List.of(Field.number("c0", 0f).named("es.sequence.field.value", "es.sequence.tip.rig.whole"));
            case FLOAT, SCALE_FLOAT ->
                List.of(Field.number("c0", 0f).named("es.sequence.field.value", "es.sequence.tip.rig.value"));
            case VECTOR2D ->
                List.of(
                        Field.number("c0", 0f).named("es.sequence.field.rig_x", "es.sequence.tip.rig.value"),
                        Field.number("c1", 0f).named("es.sequence.field.rig_y", "es.sequence.tip.rig.value"));
            case POSITION -> location;
            case ROTATOR ->
                List.of(
                        Field.number("c0", 0f)
                                .named("es.sequence.field.rig_rotation_x", "es.sequence.tip.rig.rotation"),
                        Field.number("c1", 0f)
                                .named("es.sequence.field.rig_rotation_y", "es.sequence.tip.rig.rotation"),
                        Field.number("c2", 0f)
                                .named("es.sequence.field.rig_rotation_z", "es.sequence.tip.rig.rotation"));
            case SCALE ->
                List.of(
                        Field.number("c0", 1f).named("es.sequence.field.rig_scale_x", "es.sequence.tip.rig.scale"),
                        Field.number("c1", 1f).named("es.sequence.field.rig_scale_y", "es.sequence.tip.rig.scale"),
                        Field.number("c2", 1f).named("es.sequence.field.rig_scale_z", "es.sequence.tip.rig.scale"));
            case TRANSFORM_NO_SCALE, TRANSFORM, EULER_TRANSFORM -> {
                List<Field> all = new ArrayList<>(location);
                all.add(Field.number("c3", 0f)
                        .named("es.sequence.field.rig_rotation_x", "es.sequence.tip.rig.rotation"));
                all.add(Field.number("c4", 0f)
                        .named("es.sequence.field.rig_rotation_y", "es.sequence.tip.rig.rotation"));
                all.add(Field.number("c5", 0f)
                        .named("es.sequence.field.rig_rotation_z", "es.sequence.tip.rig.rotation"));
                if (type != RigControlType.TRANSFORM_NO_SCALE) {
                    all.add(Field.number("c6", 1f).named("es.sequence.field.rig_scale_x", "es.sequence.tip.rig.scale"));
                    all.add(Field.number("c7", 1f).named("es.sequence.field.rig_scale_y", "es.sequence.tip.rig.scale"));
                    all.add(Field.number("c8", 1f).named("es.sequence.field.rig_scale_z", "es.sequence.tip.rig.scale"));
                }
                yield List.copyOf(all);
            }
        };
    }

    private static final Map<RigControlType, RigControlRow> RIG_CONTROLS =
            new java.util.EnumMap<>(RigControlType.class);

    static {
        for (RigControlType type : RigControlType.values()) {
            RIG_CONTROLS.put(type, new RigControlRow(type, rigChannels(type)));
        }
    }

    static RigControlRow rigControl(RigControlType type) {
        return RIG_CONTROLS.get(type);
    }

    /** Every control row kind, for whoever looks a row kind up by its id. */
    static java.util.Collection<RigControlRow> rigControls() {
        return RIG_CONTROLS.values();
    }

    static Row rigControl(RigControlType type, String name) {
        Row row = new Row(rigControl(type));
        row.label = name;
        return row;
    }

    /** How much of a laid-over rig the body takes, always a Control Rig row's first channel. */
    public static final SequenceRowType RIG_WEIGHT =
            new NumberChannel(
                    "rig_weight",
                    "es.sequence.row.rig_weight",
                    "es.sequence.row.rig_weight.tips",
                    PURPLE,
                    Field.number(VALUE, 1f, 0f, 1f)
                            .named("es.sequence.field.weight", "es.sequence.tip.rig_weight.value")) {
                @Override
                public String icon() {
                    return "weight";
                }
            };

    public static final SequenceRowType CONTROL_RIG =
            new SequenceRowType(
                    "control_rig",
                    "es.sequence.row.control_rig",
                    "es.sequence.row.control_rig.tips",
                    Where.SLOT,
                    PURPLE) {
                /** Bodies only: the sequence's own cameras and lights have no skeleton. */
                @Override
                public boolean fits(@Nullable SequenceDocument.Slot slot) {
                    return slot != null && !slot.kind.isBuiltIn();
                }

                @Override
                public List<Field> settings() {
                    return List.of(Field.controlRig(RIG_SOURCE)
                            .named("es.sequence.field.rig_source", "es.sequence.tip.control_rig.source"));
                }

                @Override
                public boolean hasPoints() {
                    return false;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof ControlRigTrack rig)) {
                        return null;
                    }
                    Row row = new Row(this);
                    row.settings.put(
                            RIG_SOURCE, rig.component() != null ? RIG_COMPONENT : rig.fk() ? RIG_FK : RIG_ASSET);
                    row.settings.put(RIG, rig.rig());
                    if (rig.component() != null) {
                        putComponent(row.settings, rig.component());
                    }
                    row.settings.put(RIG_BLEND, rig.blend().name());
                    row.settings.put(RIG_ORDER, (float) rig.order());
                    row.settings.put(WHEN_FINISHED, rig.whenFinished().name());
                    row.children.add(((NumberChannel) RIG_WEIGHT).of(rig.weight(), ""));
                    for (ControlRigTrack.Control control : rig.controls()) {
                        row.children.add(controlOf(control));
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    String source = row.text(RIG_SOURCE);
                    RichCurve weight = new RichCurve();
                    List<ControlRigTrack.Control> controls = new ArrayList<>();
                    for (Row child : row.children) {
                        if (child.type == RIG_WEIGHT) {
                            weight = curve(child, VALUE);
                        } else if (child.type instanceof RigControlRow control && !child.points.isEmpty()) {
                            // a control with no keys is left out: the rig, or the animation under it, keeps it
                            List<RichCurve> channels = new ArrayList<>();
                            for (int i = 0; i < control.channels().size(); i++) {
                                channels.add(control.keyed(child, i) ? curve(child, rigChannel(i)) : new RichCurve());
                            }
                            controls.add(new ControlRigTrack.Control(child.label, control.controlType, channels));
                        }
                    }
                    return new ControlRigTrack(
                            RIG_ASSET.equals(source) ? row.text(RIG) : "",
                            RIG_FK.equals(source),
                            RIG_COMPONENT.equals(source) ? componentOf(row.settings) : null,
                            enumOf(ControlRigLayer.Blend.class, row.text(RIG_BLEND)),
                            Math.round(row.number(RIG_ORDER)),
                            weight,
                            controls,
                            whenFinished(row));
                }
            };

    /**
     * A control's keys as a row: a point at every moment any of its channels is keyed, holding every channel there; a
     * channel with no keys at all is kept unkeyed.
     */
    private static Row controlOf(ControlRigTrack.Control control) {
        Row row = rigControl(control.type(), control.name());
        List<RichCurve> keyed = new ArrayList<>();
        for (int i = 0; i < control.channels().size(); i++) {
            RichCurve curve = control.channels().get(i);
            if (curve.isEmpty()) {
                row.settings.put(rigKeyed(i), false);
            } else {
                keyed.add(curve);
            }
        }
        RichCurve[] curves = keyed.toArray(new RichCurve[0]);
        for (float time : times(curves)) {
            Point point = new Point(time);
            for (int i = 0; i < control.channels().size(); i++) {
                RichCurve curve = control.channels().get(i);
                point.values.put(
                        rigChannel(i),
                        curve.isEmpty() ? RigControlChannels.identity(control.type(), i) : curve.eval(time, 0f));
                keepTangentsAt(point, rigChannel(i), curve, time);
            }
            point.values.put(SHAPE, shapeAt(time, curves));
            row.points.add(point);
        }
        return row;
    }

    // ---- a mesh renderer's material parameters and custom primitive data keyed (doc 69 §37)

    /** A material parameters row's setting: which material slot of its renderer, or {@link MeshRendererBase#ALL_SLOTS}. */
    static final String MATERIAL_SLOT = "materialSlot";

    /** A custom data channel's setting, never shown: where its numbers start, which is what it is. */
    static final String DATA_INDEX = "at";

    /** A parameter channel's number {@code i}, as its points hold it. */
    public static String parameterChannel(int i) {
        return "c" + i;
    }

    public static int materialSlotOf(Row row) {
        return materialSlotOf(row.settings);
    }

    static int materialSlotOf(Map<String, Object> settings) {
        return settings.get(MATERIAL_SLOT) instanceof Number slot ? slot.intValue() : MeshRendererBase.ALL_SLOTS;
    }

    /**
     * One material parameter under a Material Parameters row, named by its row's label, or one run of custom primitive
     * data under a Custom Primitive Data row, from its {@link #DATA_INDEX}: a key holds all its numbers.
     */
    public static final class ParameterChannelRow extends SequenceRowType {

        final ParameterKind kind;
        private final List<Field> values;
        private final List<Field> details;

        private ParameterChannelRow(ParameterKind kind, boolean customData, String nameKey, String tipsKey) {
            super(
                    (customData ? "custom_data_" : "material_") + kind.name().toLowerCase(java.util.Locale.ROOT),
                    nameKey,
                    tipsKey,
                    Where.CHANNEL,
                    GREEN);
            this.kind = kind;
            List<Field> all = new ArrayList<>(parameterFields(kind));
            all.add(SHAPE_FIELD);
            this.values = List.copyOf(all);
            this.details = switch (kind) {
                case SCALAR -> values;
                case COLOR ->
                    List.of(
                            Field.channelColor("channels")
                                    .named("es.sequence.field.color", "es.sequence.tip.material.color_key"),
                            SHAPE_FIELD);
                case VECTOR2, VECTOR3 ->
                    List.of(
                            Field.channelVector("channels", kind.channels())
                                    .named("es.sequence.field.vector", "es.sequence.tip.material.vector_key"),
                            SHAPE_FIELD);
            };
        }

        @Override
        public String icon() {
            return "parameter";
        }

        @Override
        public List<Field> values() {
            return values;
        }

        @Override
        public List<Field> details() {
            return details;
        }

        @Override
        public String labelOf(Row row, Point point) {
            return kind == ParameterKind.SCALAR ? trim(point.number(parameterChannel(0))) : "";
        }

        @Override
        public int colour(Row row, Point point) {
            if (kind != ParameterKind.COLOR) {
                return super.colour(row, point);
            }
            return 0xFF000000 | byteOf(point, 0) << 16 | byteOf(point, 1) << 8 | byteOf(point, 2);
        }

        private static int byteOf(Point point, int channel) {
            return Math.round(Math.max(0f, Math.min(1f, point.number(parameterChannel(channel)))) * 255f);
        }

        int index(Row row) {
            return Math.max(
                    0, Math.min(Math.round(row.number(DATA_INDEX)), MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS - 1));
        }

        List<RichCurve> curves(Row row) {
            List<RichCurve> curves = new ArrayList<>();
            for (int i = 0; i < kind.channels(); i++) {
                curves.add(curve(row, parameterChannel(i)));
            }
            return curves;
        }

        @Override
        public @Nullable Row fromTrack(SequenceTrack track) {
            return null;
        }

        @Override
        public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
            return null;
        }
    }

    private static List<Field> parameterFields(ParameterKind kind) {
        return switch (kind) {
            case SCALAR ->
                List.of(Field.number("c0", 0f).named("es.sequence.field.value", "es.sequence.tip.material.value"));
            case VECTOR2 ->
                List.of(
                        Field.number("c0", 0f).named("es.sequence.field.vector_x", "es.sequence.tip.material.vector"),
                        Field.number("c1", 0f).named("es.sequence.field.vector_y", "es.sequence.tip.material.vector"));
            case VECTOR3 ->
                List.of(
                        Field.number("c0", 0f).named("es.sequence.field.vector_x", "es.sequence.tip.material.vector"),
                        Field.number("c1", 0f).named("es.sequence.field.vector_y", "es.sequence.tip.material.vector"),
                        Field.number("c2", 0f).named("es.sequence.field.vector_z", "es.sequence.tip.material.vector"));
            case COLOR ->
                List.of(
                        Field.number("c0", 1f).named("es.sequence.field.red", "es.sequence.tip.material.color"),
                        Field.number("c1", 1f).named("es.sequence.field.green", "es.sequence.tip.material.color"),
                        Field.number("c2", 1f).named("es.sequence.field.blue", "es.sequence.tip.material.color"),
                        Field.number("c3", 1f).named("es.sequence.field.alpha", "es.sequence.tip.material.alpha"));
        };
    }

    private static final Map<ParameterKind, ParameterChannelRow> MATERIAL_CHANNELS =
            new java.util.EnumMap<>(ParameterKind.class);
    private static final Map<ParameterKind, ParameterChannelRow> CUSTOM_DATA_CHANNELS =
            new java.util.EnumMap<>(ParameterKind.class);

    static {
        for (ParameterKind kind : ParameterKind.values()) {
            // a material's two-number one is never listed (ParameterKind.of): only one read from a file keys it
            MATERIAL_CHANNELS.put(
                    kind,
                    new ParameterChannelRow(
                            kind,
                            false,
                            "es.sequence.row.material_parameter",
                            "es.sequence.row.material_parameter.tips"));
            CUSTOM_DATA_CHANNELS.put(
                    kind,
                    new ParameterChannelRow(
                            kind,
                            true,
                            "es.sequence.row.custom_data_channel",
                            "es.sequence.row.custom_data_channel.tips"));
        }
    }

    /** Every parameter channel kind, for whoever looks a row kind up by its id. */
    static List<ParameterChannelRow> parameterChannels() {
        List<ParameterChannelRow> all = new ArrayList<>(MATERIAL_CHANNELS.values());
        all.addAll(CUSTOM_DATA_CHANNELS.values());
        return all;
    }

    static Row materialChannel(ParameterKind kind, String name) {
        Row row = new Row(MATERIAL_CHANNELS.get(kind));
        row.label = name;
        return row;
    }

    static boolean isMaterialChannel(Row row) {
        return row.type instanceof ParameterChannelRow channel && MATERIAL_CHANNELS.get(channel.kind) == channel;
    }

    static Row customDataChannel(ParameterKind kind, int index) {
        Row row = new Row(CUSTOM_DATA_CHANNELS.get(kind));
        row.settings.put(DATA_INDEX, (float) index);
        row.label = "[" + index + "]";
        return row;
    }

    /**
     * A channel's keys as a row: a point at every moment any of its numbers is keyed, holding each number there; a
     * number with no keys at all holds what an unkeyed one is written as.
     */
    private static Row keysOf(Row row, ParameterKind kind, List<RichCurve> channels) {
        RichCurve[] curves = channels.stream().filter(curve -> !curve.isEmpty()).toArray(RichCurve[]::new);
        for (float time : times(curves)) {
            Point point = new Point(time);
            for (int i = 0; i < channels.size(); i++) {
                RichCurve curve = channels.get(i);
                point.values.put(parameterChannel(i), curve.isEmpty() ? kind.unkeyed() : curve.eval(time, 0f));
                keepTangentsAt(point, parameterChannel(i), curve, time);
            }
            point.values.put(SHAPE, shapeAt(time, curves));
            row.points.add(point);
        }
        return row;
    }

    public static final SequenceRowType MATERIAL_PARAMETERS =
            new SequenceRowType(
                    "material_parameters",
                    "es.sequence.row.material_parameters",
                    "es.sequence.row.material_parameters.tips",
                    Where.SLOT,
                    GREEN) {
                /** Bodies only: the sequence's own cameras and lights draw no mesh. */
                @Override
                public boolean fits(@Nullable SequenceDocument.Slot slot) {
                    return slot != null && !slot.kind.isBuiltIn();
                }

                @Override
                public String icon() {
                    return "material";
                }

                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.renderer(COMPONENT)
                                    .named("es.sequence.field.renderer", "es.sequence.tip.material.renderer"),
                            Field.materialSlot(MATERIAL_SLOT)
                                    .named("es.sequence.field.material_slot", "es.sequence.tip.material.slot"),
                            Field.choice(WHEN_FINISHED, WhenFinished.RESTORE.name(), KEEP_OR_RESTORE)
                                    .named(
                                            "es.sequence.field.when_finished",
                                            "es.sequence.tip.material.when_finished"));
                }

                @Override
                public boolean hasPoints() {
                    return false;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof MaterialParameterTrack material)) {
                        return null;
                    }
                    Row row = new Row(this);
                    putComponent(row.settings, material.component());
                    row.settings.put(MATERIAL_SLOT, material.slot());
                    row.settings.put(WHEN_FINISHED, material.whenFinished().name());
                    for (MaterialParameterTrack.Parameter parameter : material.parameters()) {
                        Row channel = materialChannel(parameter.kind(), parameter.name());
                        row.children.add(keysOf(channel, parameter.kind(), parameter.channels()));
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<MaterialParameterTrack.Parameter> parameters = new ArrayList<>();
                    for (Row child : row.children) {
                        // an unkeyed one is left out, so the material's own value stands
                        if (child.type instanceof ParameterChannelRow channel
                                && !child.points.isEmpty()
                                && !child.label.isBlank()) {
                            parameters.add(new MaterialParameterTrack.Parameter(
                                    child.label, channel.kind, channel.curves(child)));
                        }
                    }
                    return new MaterialParameterTrack(
                            componentOf(row.settings), materialSlotOf(row), parameters, whenFinished(row));
                }
            };

    public static final SequenceRowType CUSTOM_PRIMITIVE_DATA =
            new SequenceRowType(
                    "custom_primitive_data",
                    "es.sequence.row.custom_primitive_data",
                    "es.sequence.row.custom_primitive_data.tips",
                    Where.SLOT,
                    GREEN) {
                @Override
                public boolean fits(@Nullable SequenceDocument.Slot slot) {
                    return slot != null && !slot.kind.isBuiltIn();
                }

                @Override
                public String icon() {
                    return "custom_data";
                }

                @Override
                public List<Field> settings() {
                    return List.of(
                            Field.renderer(COMPONENT)
                                    .named("es.sequence.field.renderer", "es.sequence.tip.custom_data.renderer"),
                            Field.choice(WHEN_FINISHED, WhenFinished.RESTORE.name(), KEEP_OR_RESTORE)
                                    .named(
                                            "es.sequence.field.when_finished",
                                            "es.sequence.tip.custom_data.when_finished"));
                }

                @Override
                public boolean hasPoints() {
                    return false;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    if (!(track instanceof CustomPrimitiveDataTrack data)) {
                        return null;
                    }
                    Row row = new Row(this);
                    putComponent(row.settings, data.component());
                    row.settings.put(WHEN_FINISHED, data.whenFinished().name());
                    for (CustomPrimitiveDataTrack.Channel channel : data.channels()) {
                        Row made = customDataChannel(channel.kind(), channel.index());
                        row.children.add(keysOf(made, channel.kind(), channel.channels()));
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<CustomPrimitiveDataTrack.Channel> channels = new ArrayList<>();
                    for (Row child : row.children) {
                        if (child.type instanceof ParameterChannelRow channel && !child.points.isEmpty()) {
                            channels.add(new CustomPrimitiveDataTrack.Channel(
                                    channel.index(child), channel.kind, channel.curves(child)));
                        }
                    }
                    return new CustomPrimitiveDataTrack(componentOf(row.settings), channels, whenFinished(row));
                }
            };

    /** A track of a kind this editor does not know: kept opaque, shown, and not edited. */
    public static final SequenceRowType UNKNOWN =
            new SequenceRowType(
                    "unknown", "es.sequence.row.unknown", "es.sequence.row.unknown.tips", Where.CHANNEL, 0xFF808080) {
                @Override
                public boolean editable() {
                    return false;
                }

                @Override
                public @Nullable Row fromTrack(SequenceTrack track) {
                    Row row = new Row(this);
                    row.opaque = track;
                    row.label = track.type().id();
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    return row.opaque;
                }
            };

    /** In Add Track menu order. */
    public static final List<SequenceRowType> TRACKS = List.of(
            LIFETIME,
            TRANSFORM,
            ATTACH,
            ANIMATION,
            CONTROL_RIG,
            PROPERTY,
            COLOR,
            MATERIAL_PARAMETERS,
            CUSTOM_PRIMITIVE_DATA,
            LOOK_AT,
            FOCUS,
            FX,
            SOUND,
            EVENT,
            CAMERA_CUT,
            SHAKE,
            FADE,
            POST_EFFECT);

    public static Row rowOf(SequenceTrack track) {
        for (SequenceRowType type : TRACKS) {
            Row row = type.fromTrack(track);
            if (row != null) {
                return row;
            }
        }
        return UNKNOWN.fromTrack(track);
    }

    /** An empty row of {@code type} with the channels that kind always has. */
    public static Row create(SequenceRowType type) {
        if (type == TRANSFORM) {
            return blank();
        }
        Row row = new Row(type);
        if (type == POST_EFFECT) {
            row.children.add(new Row(WEIGHT));
        }
        if (type == CONTROL_RIG) {
            // over the animation, a key taking a bone and the animation keeping the rest
            row.settings.put(RIG_SOURCE, RIG_FK);
            row.settings.put(RIG_BLEND, ControlRigLayer.Blend.OVERRIDE.name());
            row.settings.put(RIG_ORDER, 0f);
            row.settings.put(WHEN_FINISHED, WhenFinished.RESTORE.name());
            row.children.add(new Row(RIG_WEIGHT));
        }
        return row;
    }

    /** A new post effect channel for parameter {@code name}. */
    public static Row parameter(String name) {
        Row row = new Row(PARAMETER);
        row.label = name;
        return row;
    }

    /** At most three decimals, no trailing zeros. */
    static String trim(float value) {
        String text = String.format(java.util.Locale.ROOT, "%.3f", value);
        if (text.contains(".")) {
            text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return text;
    }

    /** The last part of a path or id, to fit on a lane. */
    static String shortName(String ref) {
        int cut = Math.max(ref.lastIndexOf('/'), ref.lastIndexOf(':'));
        return cut >= 0 && cut < ref.length() - 1 ? ref.substring(cut + 1) : ref;
    }

    /**
     * Whether {@code slot} can be looked through: a sequence camera, or a body (through the camera it wears or its
     * eyes). Not a light, and not the sequence itself (null).
     */
    static boolean canBeLookedThrough(@Nullable SequenceDocument.Slot slot) {
        return slot != null && slot.kind != SequenceBinding.Kind.LIGHT;
    }
}
