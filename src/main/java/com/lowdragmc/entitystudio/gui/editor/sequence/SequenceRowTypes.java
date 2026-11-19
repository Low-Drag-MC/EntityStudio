package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Where;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack.WhenFinished;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FocusTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The kinds of row the sequence editor has: one for each kind of track ours, the channels under the tracks that have
 * several, and the row a track nothing here understands is kept as.
 */
public final class SequenceRowTypes {

    private SequenceRowTypes() {}

    private static final String WHEN_FINISHED = "whenFinished";
    private static final String VALUE = "value";

    /** What a property's row keeps the kind of component under, and the property's name as a script knows it. */
    static final String COMPONENT = "component";

    static final String PROPERTY_NAME = "property";
    private static final List<String> KEEP_OR_RESTORE = List.of(WhenFinished.KEEP.name(), WhenFinished.RESTORE.name());

    // ---- curves and points ----

    /** The times any of {@code curves} has a key at, each once. */
    private static List<Float> times(RichCurve... curves) {
        TreeSet<Float> times = new TreeSet<>();
        for (RichCurve curve : curves) {
            for (RichCurveKey key : curve.keys()) {
                times.add(key.time);
            }
        }
        return new ArrayList<>(times);
    }

    /** How a key goes on to the next: each key's own. */
    static final String SHAPE = "shape";

    static final String LINEAR = RichCurveInterpMode.LINEAR.name();
    static final String STEP = RichCurveInterpMode.CONSTANT.name();
    static final String SMOOTH = RichCurveInterpMode.CUBIC.name();

    private static final Field SHAPE_FIELD = Field.choice(SHAPE, LINEAR, List.of(LINEAR, STEP, SMOOTH))
            .named("es.sequence.field.shape", "es.sequence.tip.shape");

    // ---- the colours the kinds of row are told apart by ----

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

    /** How {@code key} goes on to the next, as a point says it: straight, held, or eased. */
    private static String shapeOf(RichCurveKey key) {
        return switch (key.interpMode) {
            case LINEAR -> LINEAR;
            case CONSTANT -> STEP;
            default -> SMOOTH;
        };
    }

    /** The shape of whichever of {@code curves} has a key at {@code time}; straight when none has. */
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
     * What a point keeps a number's tangents under, once they have been set by hand in the curve box: the number's
     * own key and one of these after it. A point with neither has them worked out from its neighbours.
     */
    static final String ARRIVE = "~in";

    static final String LEAVE = "~out";

    /**
     * The numbers each point of a keyed row carries, in the order its kind lists them: what the row's curves are of.
     * None for a row that is not keys with a shape — sections, events, shots.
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

    /** The key of what the field {@code key} of a point of a row of {@code type} is called; empty for one it has not. */
    static String labelOf(SequenceRowType type, String key) {
        for (Field field : type.values()) {
            if (field.key().equals(key)) {
                return field.label();
            }
        }
        return "";
    }

    /** Keeps on {@code point} the tangents {@code key} was given by hand, for the number {@code field}. */
    private static void keepTangents(Point point, String field, RichCurveKey key) {
        if (key.tangentMode == RichCurveTangentMode.USER || key.tangentMode == RichCurveTangentMode.BREAK) {
            point.values.put(field + ARRIVE, key.arriveTangent);
            point.values.put(field + LEAVE, key.leaveTangent);
        }
    }

    /** {@link #keepTangents} for whichever key {@code curve} has at {@code time}. */
    private static void keepTangentsAt(Point point, String field, RichCurve curve, float time) {
        for (RichCurveKey key : curve.keys()) {
            if (key.time == time) {
                keepTangents(point, field, key);
                return;
            }
        }
    }

    /**
     * A curve through one number of every point of a row, each key shaped as its point says. The eased keys' tangents
     * are worked out from their neighbours, as a curve keyed in code and told to be smooth has them — but for a key
     * whose tangents were set by hand, which keeps them.
     */
    static RichCurve curve(Row row, String key) {
        RichCurve curve = new RichCurve();
        // Each point a key of its own, in the row's order: two at one moment are a jump, which merging would lose
        // and adding one at a time would turn round (a key added at a moment goes before the one already there).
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
            // whatever its own shape: the tangent a key is arrived at with is the eased key before it's to use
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

    // ---- one number over time: the channel most tracks come down to ----

    /** A row of keys with one number each. */
    private static class NumberChannel extends SequenceRowType {

        private final Field value;

        /** @param value the channel's one number: under {@link #VALUE}, with its own name and what it does */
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

    // ---- transform ----

    /** Where a transform has its body: three numbers a key. */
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

    /** Which way it faces: yaw and pitch a key. */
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
                /** One an object: two would each put it somewhere, and the second would win. */
                @Override
                public boolean single() {
                    return true;
                }

                @Override
                public List<Field> settings() {
                    return List.of(Field.choice(WHEN_FINISHED, WhenFinished.KEEP.name(), KEEP_OR_RESTORE)
                            .named("es.sequence.field.when_finished", "es.sequence.tip.transform.when_finished"));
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
                            whenFinished(row));
                }
            };

    /** A transform row with its three channels and nothing on them. */
    private static Row blank() {
        Row row = new Row(TRANSFORM);
        row.children.add(new Row(POSITION));
        row.children.add(new Row(FACING));
        row.children.add(new Row(ROLL));
        return row;
    }

    // ---- property, colour ----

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
                    row.settings.put("component", property.component());
                    row.settings.put("property", property.property());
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
                            row.text("component"), row.text("property"), curve(row, VALUE), whenFinished(row));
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
                    row.settings.put("component", color.component());
                    row.settings.put("property", color.property());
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
                    ColorTrack.Builder builder = new ColorTrack.Builder(row.text("component"), row.text("property"))
                            .whenFinished(whenFinished(row));
                    for (Point point : row.points) {
                        builder.key(point.time, (int) point.number("color"));
                    }
                    return builder.build();
                }
            };

    // ---- animation ----

    public static final SequenceRowType ANIMATION =
            new SequenceRowType(
                    "animation", "es.sequence.row.animation", "es.sequence.row.animation.tips", Where.SLOT, BLUE) {
                /** A body's: a camera and a light of the sequence's own have nothing that plays one. */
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
                                    .named("es.sequence.field.blend_out", "es.sequence.tip.animation.blend_out"));
                }

                @Override
                public boolean windows() {
                    return true;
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
                        point.values.put("animation", section.animation());
                        point.values.put("offset", section.offset());
                        point.values.put("rate", section.rate());
                        point.values.put("blendIn", section.blendIn());
                        point.values.put("blendOut", section.blendOut());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<AnimationTrack.Section> sections = new ArrayList<>();
                    for (Point point : row.points) {
                        sections.add(new AnimationTrack.Section(
                                point.text("animation"),
                                point.time,
                                point.duration,
                                point.number("offset"),
                                point.number("rate"),
                                point.number("blendIn"),
                                point.number("blendOut")));
                    }
                    return new AnimationTrack(row.text("slot"), sections);
                }
            };

    // ---- events, cues ----

    public static final SequenceRowType EVENT =
            new SequenceRowType("event", "es.sequence.row.event", "es.sequence.row.event.tips", Where.ANYWHERE, AMBER) {
                @Override
                public List<Field> settings() {
                    return List.of(Field.flag("cosmetic", false)
                            .named("es.sequence.field.cosmetic", "es.sequence.tip.event.cosmetic"));
                }

                @Override
                public List<Field> values() {
                    return List.of(
                            Field.text("name", "event")
                                    .named("es.sequence.field.event_name", "es.sequence.tip.event.name"),
                            Field.text("payload", "")
                                    .named("es.sequence.field.payload", "es.sequence.tip.event.payload"));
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
                        point.values.put(
                                "payload",
                                key.payload().isEmpty() ? "" : key.payload().toString());
                        row.points.add(point);
                    }
                    return row;
                }

                @Override
                public @Nullable SequenceTrack toTrack(Row row, SequenceDocument document) {
                    List<EventTrack.Key> keys = new ArrayList<>();
                    for (Point point : row.points) {
                        keys.add(new EventTrack.Key(point.time, point.text("name"), payload(point.text("payload"))));
                    }
                    return new EventTrack(keys, row.flag("cosmetic"));
                }
            };

    /** What an event carries, as it is typed: nothing for text that is not a compound. */
    private static CompoundTag payload(String text) {
        if (text.isBlank()) {
            return new CompoundTag();
        }
        try {
            return TagParser.parseTag(text);
        } catch (CommandSyntaxException e) {
            return new CompoundTag();
        }
    }

    /**
     * Photon effects on a slot's body: a stretch for one that is there for a length, and one whose length is set to
     * nothing in Details for a burst that is begun and left to live out its own time.
     */
    public static final SequenceRowType FX =
            new SequenceRowType("fx", "es.sequence.row.fx", "es.sequence.row.fx.tips", Where.SLOT, PURPLE) {
                @Override
                public List<Field> values() {
                    return List.of(
                            // the picker's own rule: what an effect row does is under its name and ".tips"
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

                /** With the effect and the place of the section before it, and nothing of what that one animates. */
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

    /** The field of an effect section that holds what it animates. */
    public static final String DRIVES = "drives";

    /** What an effect section does to its effect's own properties over its length; none for any other point. */
    public static List<FxDrive> drivesOf(Point point) {
        return drivesOf(point.values);
    }

    /** The same, of a point's values. */
    @SuppressWarnings("unchecked")
    static List<FxDrive> drivesOf(Map<String, Object> values) {
        return values.get(DRIVES) instanceof List<?> drives ? (List<FxDrive>) drives : List.of();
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

    // ---- camera: cuts, shakes, fades, look-at, focus ----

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
                /** One a sequence: there is one view to say whose it is. */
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

                /** A shot laid over the view in a colour of its own: it does not take the view, and is to be seen not to. */
                @Override
                public int colour(Row row, Point point) {
                    return point.flag("additive") ? 0xFF8A6FD0 : tint();
                }

                /** The camera it looks through, by its slot's name. */
                @Override
                public String labelOf(Row row, Point point) {
                    SequenceDocument document = row.document;
                    SequenceDocument.Slot slot =
                            document == null ? null : document.slot(slotOf(point.values.get("camera")));
                    return slot == null ? "" : slot.name;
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
     * The shakes of a camera: under what is looked through, and seen by as much as the view is that camera's. One that
     * a sequence made in code put among its own tracks — over whatever is looked through — is shown and edited where
     * it is, and not offered there.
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
                            Field.number("scale", 1f, 0f, 100f)
                                    .named("es.sequence.field.shake_scale", "es.sequence.tip.shake.scale"),
                            Field.number("frequency", impact.frequency(), 0f, 200f)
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
                            Field.number("right", impact.right())
                                    .named("es.sequence.field.shake_right", "es.sequence.tip.shake.right"),
                            Field.number("up", impact.up())
                                    .named("es.sequence.field.shake_up", "es.sequence.tip.shake.up"),
                            Field.number("forward", impact.forward())
                                    .named("es.sequence.field.shake_forward", "es.sequence.tip.shake.forward"),
                            Field.number("pitch", impact.pitch())
                                    .named("es.sequence.field.shake_pitch", "es.sequence.tip.shake.pitch"),
                            Field.number("yaw", impact.yaw())
                                    .named("es.sequence.field.shake_yaw", "es.sequence.tip.shake.yaw"),
                            Field.number("roll", impact.roll())
                                    .named("es.sequence.field.shake_roll", "es.sequence.tip.shake.roll"),
                            Field.number("fov", impact.fov())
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
                        // the shake is as long as its section: one length to drag, and its blend out at the section's
                        // end
                        CameraShake shake = new CameraShake(
                                point.duration,
                                point.number("blendIn"),
                                point.number("blendOut"),
                                point.number("frequency"),
                                CameraShake.Pattern.WAVE.name().equals(point.text("pattern"))
                                        ? CameraShake.Pattern.WAVE
                                        : CameraShake.Pattern.NOISE,
                                point.number("right"),
                                point.number("up"),
                                point.number("forward"),
                                point.number("pitch"),
                                point.number("yaw"),
                                point.number("roll"),
                                point.number("fov"));
                        sections.add(new ShakeTrack.Section(point.time, 0f, shake, point.number("scale")));
                    }
                    return new ShakeTrack(sections);
                }
            };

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

    public static final SequenceRowType FOCUS =
            new SequenceRowType("focus", "es.sequence.row.focus", "es.sequence.row.focus.tips", Where.SLOT, CYAN) {
                /** A camera's: what is kept sharp is what its lens is focused on. */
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

    // ---- post effect ----

    /** A post effect's weight: its first channel. */
    public static final SequenceRowType WEIGHT = new NumberChannel(
            "weight",
            "es.sequence.row.weight",
            "es.sequence.row.weight.tips",
            PINK,
            Field.number(VALUE, 1f, 0f, 1f).named("es.sequence.field.weight", "es.sequence.tip.weight.value"));

    /**
     * One of a post effect's numbers: a channel named after the effect's own parameter. One for each number the effect
     * has, there from when the effect is picked; with no key on it the effect's own value stands.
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
                            // a number nothing keys is the effect's own to say: its channel is there to be keyed, and
                            // is
                            // nothing of the track until it is
                            params.put(child.label, curve(child, VALUE));
                        }
                    }
                    return new PostEffectTrack(row.text("effect"), weight, params);
                }
            };

    // ---- what nothing here understands ----

    /** A track of a kind nobody here wrote: kept as it is, shown, and not edited. */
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

    /** The kinds a track may be, in the order the Add Track menu lists them. */
    public static final List<SequenceRowType> TRACKS = List.of(
            TRANSFORM,
            ANIMATION,
            PROPERTY,
            COLOR,
            LOOK_AT,
            FOCUS,
            FX,
            SOUND,
            EVENT,
            CAMERA_CUT,
            SHAKE,
            FADE,
            POST_EFFECT);

    /** The row {@code track} is edited as. */
    public static Row rowOf(SequenceTrack track) {
        for (SequenceRowType type : TRACKS) {
            Row row = type.fromTrack(track);
            if (row != null) {
                return row;
            }
        }
        return UNKNOWN.fromTrack(track);
    }

    /** A new, empty row of {@code type}, with the channels a track of that kind always has. */
    public static Row create(SequenceRowType type) {
        if (type == TRANSFORM) {
            return blank();
        }
        Row row = new Row(type);
        if (type == POST_EFFECT) {
            row.children.add(new Row(WEIGHT));
        }
        return row;
    }

    /** A new channel of a post effect, for its parameter {@code name}. */
    public static Row parameter(String name) {
        Row row = new Row(PARAMETER);
        row.label = name;
        return row;
    }

    // ---- labels ----

    /** A number as a label has room for: three places at most, no trailing zeros. */
    static String trim(float value) {
        String text = String.format(java.util.Locale.ROOT, "%.3f", value);
        if (text.contains(".")) {
            text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return text;
    }

    /** The last part of a path or an id: what fits on a lane. */
    static String shortName(String ref) {
        int cut = Math.max(ref.lastIndexOf('/'), ref.lastIndexOf(':'));
        return cut >= 0 && cut < ref.length() - 1 ? ref.substring(cut + 1) : ref;
    }

    /**
     * Whether a shot can be of {@code slot}: a camera of the sequence's own, or a body, which is looked through by the
     * camera it wears or by its eyes. Not a light — and not the sequence itself, for null.
     */
    static boolean canBeLookedThrough(@Nullable SequenceDocument.Slot slot) {
        return slot != null && slot.kind != SequenceBinding.Kind.LIGHT;
    }
}
