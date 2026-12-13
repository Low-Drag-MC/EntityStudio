package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A kind of row in the sequence editor: a track of one kind taken apart into row settings and per-point values, and
 * put back together. One per kind of track ({@link SequenceRowTypes}), and one per kind of channel under a track that
 * has several.
 *
 * <p>Fields are described, not drawn: Details builds an editor for each from its {@link FieldKind}, so a new kind of
 * track needs no UI of its own. Its name, tips and per-field labels are lang keys, each written out as a string literal
 * where the kind is defined: the lang check only finds literals.
 */
public abstract class SequenceRowType {

    /** What a field holds, which decides how Details edits it. */
    public enum FieldKind {
        NUMBER,
        SWITCH,
        TEXT,
        /** {@code 0xRRGGBB}. */
        COLOR,
        /** One of the sequence's objects, by id. */
        SLOT,
        /** One of the sequence's objects that can be looked through, by id. */
        CAMERA_SLOT,
        /** One of the sequence's other objects that the row's own can follow, by id. */
        FOLLOWED_SLOT,
        /** One of {@link Field#choices}. */
        CHOICE,
        FX,
        /** A Photon post-processing effect from the library. */
        POST_EFFECT,
        /** A clip or a montage from the library. */
        ANIMATION,
        SOUND,
        /** A component type the row's object has. */
        COMPONENT,
        /** A keyable number property of the component named by the row's {@code component} field. */
        NUMBER_PROPERTY,
        /** A colour property of that component. */
        COLOR_PROPERTY,
        /** One of the row's object's mesh renderers, kept as the row's {@code component} is. */
        RENDERER,
        /** One material slot of the renderer that row names, or all of them ({@code MeshRendererBase.ALL_SLOTS}). */
        MATERIAL_SLOT,
        /** A {@code Vector3f} (offset, rotation, scale), never changed in place. */
        VECTOR,
        /**
         * A parameter channel's four numbers ({@code c0} to {@code c3}) edited as one colour, past 1 an intensity. Only
         * in {@link #details}: each number is still a field of its own, keyed on a curve of its own.
         */
        CHANNEL_COLOR,
        /** The same for its two or three numbers, edited as one vector. */
        CHANNEL_VECTOR,
        /** A list of {@code FxDrive}s over a point's length, for the effect named by the point's {@code fx} field. */
        FX_DRIVES,
        /** A {@code ShakeValue}: a number, or one of Photon's number functions over the point's length. */
        SHAKE_VALUE,
        /** A {@code CompoundTag} written as NBT, never changed in place. */
        TAG,
        /**
         * An event's name — one of the director script's events, or any other — and what it carries: a row per
         * parameter of the director's event of that name (the point's {@code payload} and {@code objects}), the
         * {@code payload} as NBT for any other.
         */
        EVENT,
        /**
         * The warp targets of an animation section ({@code AnimationTrack.Warp}), each at one of the sequence's
         * objects; named after the Motion Warping windows of the animation in the point's {@code animation} field.
         */
        WARPS,
        /**
         * Which rig a Control Rig row keys and how: one made from the body's skeleton or a rig asset, laid over its
         * pose as the row's {@code blend} says, or the rig of one of the body's Control Rig components.
         */
        CONTROL_RIG
    }

    /**
     * @param label   lang key of the name
     * @param tips    lang key of the Details hover text
     * @param initial the value of a new row or point
     * @param choices for a {@link FieldKind#CHOICE}
     */
    public record Field(
            String key,
            String label,
            String tips,
            FieldKind kind,
            Object initial,
            float min,
            float max,
            List<String> choices) {

        private static Field of(
                String key, FieldKind kind, Object initial, float min, float max, List<String> choices) {
            return new Field(key, "", "", kind, initial, min, max, choices);
        }

        /** Both keys must be string literals at the call site, or the lang check does not find them. */
        public Field named(String label, String tips) {
            return new Field(key, label, tips, kind, initial, min, max, choices);
        }

        public static Field number(String key, float initial) {
            return of(key, FieldKind.NUMBER, initial, -Float.MAX_VALUE, Float.MAX_VALUE, List.of());
        }

        public static Field number(String key, float initial, float min, float max) {
            return of(key, FieldKind.NUMBER, initial, min, max, List.of());
        }

        public static Field flag(String key, boolean initial) {
            return of(key, FieldKind.SWITCH, initial, 0f, 1f, List.of());
        }

        public static Field text(String key, String initial) {
            return of(key, FieldKind.TEXT, initial, 0f, 0f, List.of());
        }

        public static Field color(String key, int initial) {
            return of(key, FieldKind.COLOR, initial, 0f, 0f, List.of());
        }

        public static Field slot(String key) {
            return of(key, FieldKind.SLOT, "", 0f, 0f, List.of());
        }

        /** Offers cameras first, and never a light. */
        public static Field camera(String key) {
            return of(key, FieldKind.CAMERA_SLOT, "", 0f, 0f, List.of());
        }

        /**
         * Offers neither the row's own object nor, to one the server moves, what each client makes for itself (a
         * camera, a light): the server has nothing there to follow.
         */
        public static Field followed(String key) {
            return of(key, FieldKind.FOLLOWED_SLOT, "", 0f, 0f, List.of());
        }

        public static Field choice(String key, String initial, List<String> choices) {
            return of(key, FieldKind.CHOICE, initial, 0f, 0f, choices);
        }

        public static Field fx(String key) {
            return of(key, FieldKind.FX, "", 0f, 0f, List.of());
        }

        public static Field postEffect(String key, String initial) {
            return of(key, FieldKind.POST_EFFECT, initial, 0f, 0f, List.of());
        }

        public static Field animation(String key) {
            return of(key, FieldKind.ANIMATION, "", 0f, 0f, List.of());
        }

        public static Field sound(String key) {
            return of(key, FieldKind.SOUND, "", 0f, 0f, List.of());
        }

        public static Field component(String key, String initial) {
            return of(key, FieldKind.COMPONENT, initial, 0f, 0f, List.of());
        }

        /** A property of the component the same row names, by its script name. */
        public static Field property(String key, String initial, boolean colour) {
            return of(key, colour ? FieldKind.COLOR_PROPERTY : FieldKind.NUMBER_PROPERTY, initial, 0f, 0f, List.of());
        }

        public static Field renderer(String key) {
            return of(key, FieldKind.RENDERER, "", 0f, 0f, List.of());
        }

        public static Field materialSlot(String key) {
            return of(key, FieldKind.MATERIAL_SLOT, MeshRendererBase.ALL_SLOTS, 0f, 0f, List.of());
        }

        public static Field channelColor(String key) {
            return of(key, FieldKind.CHANNEL_COLOR, 4, 0f, 0f, List.of());
        }

        /** @param numbers two or three */
        public static Field channelVector(String key, int numbers) {
            return of(key, FieldKind.CHANNEL_VECTOR, numbers, 0f, 0f, List.of());
        }

        public static Field vector(String key, float initial) {
            return of(key, FieldKind.VECTOR, new Vector3f(initial), 0f, 0f, List.of());
        }

        public static Field fxDrives(String key) {
            return of(key, FieldKind.FX_DRIVES, List.of(), 0f, 0f, List.of());
        }

        /**
         * A number, or a function over the point's length.
         *
         * @param low  where a curve of it is first drawn from, in {@code min}
         * @param high and to, in {@code max}; the author widens either in the curve's own box
         */
        public static Field shakeValue(String key, float initial, float low, float high) {
            return of(key, FieldKind.SHAKE_VALUE, ShakeValue.of(initial), low, high, List.of());
        }

        public static Field tag(String key) {
            return of(key, FieldKind.TAG, new CompoundTag(), 0f, 0f, List.of());
        }

        public static Field event(String key, String initial) {
            return of(key, FieldKind.EVENT, initial, 0f, 0f, List.of());
        }

        public static Field warps(String key) {
            return of(key, FieldKind.WARPS, List.of(), 0f, 0f, List.of());
        }

        public static Field controlRig(String key) {
            return of(key, FieldKind.CONTROL_RIG, "", 0f, 0f, List.of());
        }
    }

    /** Where a row of this kind may be added. */
    public enum Where {
        /** Under an object. */
        SLOT,
        /** Among the sequence's own rows. */
        SEQUENCE,
        ANYWHERE,
        /** Only as a channel of another row, never added by itself. */
        CHANNEL
    }

    private final String id;
    private final String nameKey;
    private final String tipsKey;
    private final Where where;
    private final int tint;

    /**
     * @param tipsKey shown where the kind is offered and when its row is hovered
     * @param tint    {@code 0xAARRGGBB}; the row header, icon and lane contents are drawn in it
     */
    protected SequenceRowType(String id, String nameKey, String tipsKey, Where where, int tint) {
        this.id = id;
        this.nameKey = nameKey;
        this.tipsKey = tipsKey;
        this.where = where;
        this.tint = tint;
    }

    /** {@code 0xAARRGGBB}. */
    public final int tint() {
        return tint;
    }

    public final String id() {
        return id;
    }

    /** The mark before its rows' names ({@link SequenceIcons}): its id, unless it shares another kind's. */
    public String icon() {
        return id;
    }

    public final Where where() {
        return where;
    }

    public final String nameKey() {
        return nameKey;
    }

    public final String tipsKey() {
        return tipsKey;
    }

    /**
     * Whether a row of this kind may be added under {@code slot}, or among the sequence's own rows for null. By
     * {@link #where}, unless a kind suits only some objects (a look-at turns a camera or a body, not the sequence).
     */
    public boolean fits(@Nullable Slot slot) {
        return switch (where) {
            case SLOT -> slot != null;
            case SEQUENCE -> slot == null;
            case ANYWHERE -> true;
            case CHANNEL -> false;
        };
    }

    /**
     * At most one row of this kind per place: per sequence for a sequence kind (there is one view to cut), per object
     * for an object kind (it stands in one place, looks at one thing). A second would only override the first.
     */
    public boolean single() {
        return false;
    }

    /** Set once for the whole row. */
    public List<Field> settings() {
        return List.of();
    }

    /** Carried by each point besides its time. */
    public List<Field> values() {
        return List.of();
    }

    /** What a point's Details edit: its {@link #values}, unless some of them are edited together as one. */
    public List<Field> details() {
        return values();
    }

    /** Whether its points have a length (sections, shots) rather than being keys. */
    public boolean windows() {
        return false;
    }

    /** False for a row that is all settings, such as a look-at. */
    public boolean hasPoints() {
        return !values().isEmpty() || windows();
    }

    /** In seconds. */
    public float newDuration() {
        return 1f;
    }

    /**
     * Zero where a window with no length means something of its own (an effect started and left to run): such a point
     * shows as a key and gets a length back from Details.
     */
    public float minDuration() {
        return 0.05f;
    }

    /** False for a track nothing here understands: its settings cannot change and it cannot be removed. */
    public boolean editable() {
        return true;
    }

    /** Empty for a bare key. */
    public String labelOf(Row row, Point point) {
        return "";
    }

    /** {@code 0xAARRGGBB}: the kind's tint unless the point's colour means something. */
    public int colour(Row row, Point point) {
        return tint;
    }

    /**
     * Copies the previous point's values, so a key added between two holds the row where it was instead of snapping to
     * defaults; on an empty row each field starts at its initial value.
     */
    public Point newPoint(Row row, float time) {
        Point point = new Point(time);
        Point before = null;
        for (Point each : row.points) {
            if (each.time <= time && (before == null || each.time >= before.time)) {
                before = each;
            }
        }
        if (before != null) {
            point.values.putAll(before.values);
            // but not hand-set tangents: those belong to that key; a new key's are worked out from its neighbours
            point.values
                    .keySet()
                    .removeIf(key -> key.endsWith(SequenceRowTypes.ARRIVE) || key.endsWith(SequenceRowTypes.LEAVE));
        } else {
            for (Field field : values()) {
                point.values.put(field.key(), field.initial());
            }
        }
        if (windows()) {
            point.duration = newDuration();
        }
        return point;
    }

    /** Null when the track is not of this kind. */
    @Nullable
    public abstract Row fromTrack(SequenceTrack track);

    /** Null for a row that stands for no track (a channel, or an empty row). */
    @Nullable
    public abstract SequenceTrack toTrack(Row row, SequenceDocument document);
}
