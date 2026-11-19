package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A kind of row in the sequence editor: what a track of one kind looks like taken apart — what is said once for the
 * whole row, what each of its points carries — and how it is put back together. One for each kind of track
 * ({@link SequenceRowTypes}), and one for each kind of channel under a track that has several.
 *
 * <p>The fields are described rather than drawn: the Details pane makes a row of its own for each from its
 * {@link FieldKind}, so a kind of track added here needs no interface written for it.
 *
 * <p>Everything an author reads of a kind is said here with it, each by its own key written out: what the kind is
 * called and what it does, what each field is called and what it does. A kind is also told apart at a glance: by its
 * colour, which its row's header and what is on its lane are drawn in, and by the mark before its name
 * ({@code SequenceIcons}).
 */
public abstract class SequenceRowType {

    /** What a field holds, which is how it is edited. */
    public enum FieldKind {
        NUMBER,
        SWITCH,
        TEXT,
        /** {@code 0xRRGGBB}. */
        COLOR,
        /** One of the sequence's objects, by its id. */
        SLOT,
        /** One of the sequence's objects that can be looked through, by its id. */
        CAMERA_SLOT,
        /** One of {@link Field#choices}. */
        CHOICE,
        /** A Photon effect, picked from the ones there are. */
        FX,
        /** A Photon post-processing effect, picked from the library. */
        POST_EFFECT,
        /** A clip or a montage, picked from the library. */
        ANIMATION,
        /** A sound, picked from the ones the game has. */
        SOUND,
        /** A kind of component, picked from the ones the row's object has. */
        COMPONENT,
        /** A number of the component the row's {@code component} names, picked from the ones that can be keyed. */
        NUMBER_PROPERTY,
        /** A colour of that component, picked the same way. */
        COLOR_PROPERTY,
        /** Three numbers on one row — an offset, a rotation, a scale: a {@code Vector3f}, never changed in place. */
        VECTOR,
        /**
         * What a Photon effect's own properties do over a point's length: a list of {@code FxDrive}s, for the effect
         * the point's {@code fx} field names.
         */
        FX_DRIVES
    }

    /**
     * @param key     what it is kept under
     * @param label   the key of what it is called
     * @param tips    the key of what Details says it does, when it is pointed at
     * @param initial what a new row or point has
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

        /**
         * The same field under its name and with what it does: both keys written out where the field is, so that
         * what checks the language files finds them.
         */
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

        /** One of the sequence's objects that can be looked through: its cameras first, and never a light. */
        public static Field camera(String key) {
            return of(key, FieldKind.CAMERA_SLOT, "", 0f, 0f, List.of());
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

        /** A property of the component the same row names, by its script name: a number's, or a colour's. */
        public static Field property(String key, String initial, boolean colour) {
            return of(key, colour ? FieldKind.COLOR_PROPERTY : FieldKind.NUMBER_PROPERTY, initial, 0f, 0f, List.of());
        }

        /** Three numbers that all start at {@code initial}. */
        public static Field vector(String key, float initial) {
            return of(key, FieldKind.VECTOR, new Vector3f(initial), 0f, 0f, List.of());
        }

        public static Field fxDrives(String key) {
            return of(key, FieldKind.FX_DRIVES, List.of(), 0f, 0f, List.of());
        }
    }

    /** Where a row of this kind may be added. */
    public enum Where {
        /** Under an object. */
        SLOT,
        /** Among the sequence's own rows. */
        SEQUENCE,
        /** Either. */
        ANYWHERE,
        /** Only as a channel of another row: never added by itself. */
        CHANNEL
    }

    private final String id;
    private final String nameKey;
    private final String tipsKey;
    private final Where where;
    private final int tint;

    /**
     * @param nameKey the key of what the kind is called
     * @param tipsKey the key of what it does, said where the kind is offered and where its row is pointed at
     * @param tint    the kind's colour, {@code 0xAARRGGBB}
     */
    protected SequenceRowType(String id, String nameKey, String tipsKey, Where where, int tint) {
        this.id = id;
        this.nameKey = nameKey;
        this.tipsKey = tipsKey;
        this.where = where;
        this.tint = tint;
    }

    /** The kind's colour, {@code 0xAARRGGBB}: its mark's, and what is on its lane. */
    public final int tint() {
        return tint;
    }

    public final String id() {
        return id;
    }

    public final Where where() {
        return where;
    }

    /** The key of what the row is called. */
    public final String nameKey() {
        return nameKey;
    }

    /** The key of what a row of this kind does. */
    public final String tipsKey() {
        return tipsKey;
    }

    /**
     * Whether a row of this kind may be added under {@code slot} — or, for null, among the sequence's own rows. By
     * {@link #where}, unless a kind is some objects' alone (a look-at turns a camera or a body, not the sequence).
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
     * Whether there is one row of this kind at most where it is put — one a sequence for a kind of the sequence's own
     * (there is one view to cut), one an object for an object's (it stands in one place, looks at one thing): a second
     * would only take from the first what the first had set.
     */
    public boolean single() {
        return false;
    }

    /** What is said once for the whole row. */
    public List<Field> settings() {
        return List.of();
    }

    /** What each point carries besides its time. */
    public List<Field> values() {
        return List.of();
    }

    /** Whether its points have a length: sections, shots, rather than keys. */
    public boolean windows() {
        return false;
    }

    /** Whether anything can be put on the row at all: a look-at is all settings. */
    public boolean hasPoints() {
        return !values().isEmpty() || windows();
    }

    /** How long a new window is, in seconds. */
    public float newDuration() {
        return 1f;
    }

    /**
     * The shortest a window's length may be set to. Zero where a window with no length means something of its own (an
     * effect begun and left to itself): such a point shows as a key, and is given a length again from Details.
     */
    public float minDuration() {
        return 0.05f;
    }

    /** Whether its settings may be changed and it may be removed: not a track nothing here understands. */
    public boolean editable() {
        return true;
    }

    /** What a point is labelled with on the lane; empty for a bare key. */
    public String labelOf(Row row, Point point) {
        return "";
    }

    /** A point's colour on the lane, {@code 0xAARRGGBB}: the kind's own, unless a point says something by its colour. */
    public int colour(Row row, Point point) {
        return tint;
    }

    /**
     * A new point at {@code time}: with what the one before it has, so that a key added between two holds the row
     * where it was rather than snapping it to nothing; with each field's initial value on an empty row.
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
            // but not its tangents: those were set for the key it is, and a new one's are its neighbours' to say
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

    /** The row for {@code track}, or null when the track is not of this kind. */
    @Nullable
    public abstract Row fromTrack(SequenceTrack track);

    /** The track the row stands for; null for a row that stands for none (a channel, or one with nothing in it). */
    @Nullable
    public abstract SequenceTrack toTrack(Row row, SequenceDocument document);
}
