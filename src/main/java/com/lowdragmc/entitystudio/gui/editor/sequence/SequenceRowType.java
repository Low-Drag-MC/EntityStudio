package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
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
 */
public abstract class SequenceRowType {

    /** What a field holds, which is how it is edited. */
    public enum FieldKind {
        NUMBER,
        SWITCH,
        TEXT,
        /** {@code 0xRRGGBB}. */
        COLOR,
        /** One of the sequence's slots, by its id. */
        SLOT,
        /** One of {@link Field#choices}. */
        CHOICE,
        /** A Photon effect, picked from the ones there are. */
        FX,
        /** A Photon post-processing effect, picked from the ones there are. */
        POST_EFFECT,
        /** Three numbers on one row — an offset, a rotation, a scale: a {@code Vector3f}, never changed in place. */
        VECTOR,
        /**
         * What a Photon effect's own properties do over a point's length: a list of {@code FxDrive}s, for the effect
         * the point's {@code fx} field names.
         */
        FX_DRIVES
    }

    /**
     * @param key     what it is kept under, and (as {@code es.sequence.field.<key>}) what it is called
     * @param initial what a new row or point has
     * @param choices for a {@link FieldKind#CHOICE}
     */
    public record Field(String key, FieldKind kind, Object initial, float min, float max, List<String> choices) {

        public static Field number(String key, float initial) {
            return new Field(key, FieldKind.NUMBER, initial, -Float.MAX_VALUE, Float.MAX_VALUE, List.of());
        }

        public static Field number(String key, float initial, float min, float max) {
            return new Field(key, FieldKind.NUMBER, initial, min, max, List.of());
        }

        public static Field flag(String key, boolean initial) {
            return new Field(key, FieldKind.SWITCH, initial, 0f, 1f, List.of());
        }

        public static Field text(String key, String initial) {
            return new Field(key, FieldKind.TEXT, initial, 0f, 0f, List.of());
        }

        public static Field color(String key, int initial) {
            return new Field(key, FieldKind.COLOR, initial, 0f, 0f, List.of());
        }

        public static Field slot(String key) {
            return new Field(key, FieldKind.SLOT, "", 0f, 0f, List.of());
        }

        public static Field choice(String key, String initial, List<String> choices) {
            return new Field(key, FieldKind.CHOICE, initial, 0f, 0f, choices);
        }

        public static Field fx(String key) {
            return new Field(key, FieldKind.FX, "", 0f, 0f, List.of());
        }

        public static Field postEffect(String key, String initial) {
            return new Field(key, FieldKind.POST_EFFECT, initial, 0f, 0f, List.of());
        }

        /** Three numbers that all start at {@code initial}. */
        public static Field vector(String key, float initial) {
            return new Field(key, FieldKind.VECTOR, new Vector3f(initial), 0f, 0f, List.of());
        }

        public static Field fxDrives(String key) {
            return new Field(key, FieldKind.FX_DRIVES, List.of(), 0f, 0f, List.of());
        }

        public String labelKey() {
            return "es.sequence.field." + key;
        }
    }

    /** Where a row of this kind may be added. */
    public enum Where {
        /** Under a slot. */
        SLOT,
        /** Among the sequence's own rows. */
        SEQUENCE,
        /** Either. */
        ANYWHERE,
        /** Only as a channel of another row: never added by itself. */
        CHANNEL
    }

    private final String id;
    private final Where where;

    protected SequenceRowType(String id, Where where) {
        this.id = id;
        this.where = where;
    }

    public final String id() {
        return id;
    }

    public final Where where() {
        return where;
    }

    /** What the row is called: {@code es.sequence.row.<id>}. */
    public final String nameKey() {
        return "es.sequence.row." + id;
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

    /** A point's colour on the lane, {@code 0xAARRGGBB}. */
    public int colour(Row row, Point point) {
        return 0xFFE0E0E0;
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
