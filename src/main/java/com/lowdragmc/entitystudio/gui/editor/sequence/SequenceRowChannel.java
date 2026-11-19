package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A keyed row as the curve box edits it: one key per point, one component per number the point carries. The row is
 * the source of truth (saved, played, undone); this is a view, read again whenever something else has changed the row
 * and written back whenever the curve box changes a key ({@link #push}).
 *
 * <p>The box draws the row's played curves ({@link #sample}), not this channel's own interpolation, because each
 * sequence key says how it goes on to the next while a channel has one mode for all keys.
 *
 * <p>A key's tangents are worked out from its neighbours until its handle is dragged; from then on they are stored on
 * the point ({@link SequenceRowTypes#ARRIVE}) and kept when the key moves.
 */
public final class SequenceRowChannel extends KeyedDocument.ExternalChannel {

    /** Relative tolerance for float loss in the curve's arithmetic, which grows with the slope. */
    private static final float SAME_SLOPE = 1e-4f;

    private static boolean sameSlope(float one, float other) {
        return Math.abs(one - other) <= SAME_SLOPE * Math.max(1f, Math.max(Math.abs(one), Math.abs(other)));
    }

    private final SequenceDocument document;

    /** Looked up each time (null when gone): an undo rebuilds every row of the document. */
    private final Supplier<Row> where;

    private final List<String> fields;
    private final String label;

    /** The row the keys were last read from or written to, and the document version at that time. */
    @Nullable
    private Row readRow;

    private int readVersion = -1;

    private final IdentityHashMap<KeyedDocument.Key, Point> points = new IdentityHashMap<>();

    /** Tangents each key was last left with (arrive then leave); a key whose tangents differ has been dragged. */
    private final IdentityHashMap<KeyedDocument.Key, float[]> shown = new IdentityHashMap<>();

    /** The row's played curves, one per component; rebuilt when the document version moves. */
    private RichCurve @Nullable [] curves;

    private int curvesVersion = -1;

    /** Inside {@link #push}: the document's notice of our own write is not another edit to write back. */
    private boolean writing;

    SequenceRowChannel(SequenceDocument document, Supplier<Row> where, List<String> fields, String label) {
        super(Interpolation.LINEAR);
        this.document = document;
        this.where = where;
        this.fields = List.copyOf(fields);
        this.label = label;
    }

    @Override
    public int components() {
        return fields.size();
    }

    @Override
    public String label() {
        return label;
    }

    public String field(int index) {
        return fields.get(index);
    }

    @Nullable
    public Point pointOf(int index) {
        return index < 0 || index >= keyCount() ? null : points.get(key(index));
    }

    /**
     * Reads the row again if anything else changed it since (an undo, a lane drag, Details, a key put from the level).
     * Called before every use, as the row is drawn.
     */
    public void sync() {
        Row row = where.get();
        if (row != readRow || document.version() != readVersion) {
            read(row);
        }
    }

    private void read(@Nullable Row row) {
        readRow = row;
        readVersion = document.version();
        points.clear();
        shown.clear();
        List<KeyedDocument.KeySnapshot> keys = new ArrayList<>();
        RichCurve[] played = row == null ? null : curvesOf(row);
        if (row != null && played != null) {
            for (int i = 0; i < row.points.size(); i++) {
                Point point = row.points.get(i);
                float[] value = new float[fields.size()];
                float[] in = new float[fields.size()];
                float[] out = new float[fields.size()];
                for (int c = 0; c < fields.size(); c++) {
                    value[c] = point.number(fields.get(c));
                    RichCurveKey key = played[c].keys().get(i);
                    in[c] = key.arriveTangent;
                    out[c] = key.leaveTangent;
                }
                keys.add(new KeyedDocument.KeySnapshot(point.time, value, in, out));
            }
        }
        // the box offers tangent handles only on a cubic channel: cubic when any key of the row eases
        load(row != null && eases(row) ? Interpolation.CUBIC : Interpolation.LINEAR, keys);
        if (row != null && played != null) {
            for (int i = 0; i < keyCount(); i++) {
                points.put(key(i), row.points.get(i));
                shown.put(key(i), tangentsOf(key(i)));
            }
        }
    }

    private static boolean eases(Row row) {
        for (Point point : row.points) {
            if (SequenceRowTypes.SMOOTH.equals(point.text(SequenceRowTypes.SHAPE))) {
                return true;
            }
        }
        return false;
    }

    /** One curve per component; null when a curve's keys do not match the row's points one to one. */
    private RichCurve @Nullable [] curvesOf(Row row) {
        RichCurve[] made = new RichCurve[fields.size()];
        for (int c = 0; c < made.length; c++) {
            made[c] = SequenceRowTypes.curve(row, fields.get(c));
            if (made[c].keys().size() != row.points.size()) {
                return null;
            }
        }
        return made;
    }

    private float[] tangentsOf(KeyedDocument.Key key) {
        float[] both = new float[fields.size() * 2];
        System.arraycopy(key.inTangent(), 0, both, 0, fields.size());
        System.arraycopy(key.outTangent(), 0, both, fields.size(), fields.size());
        return both;
    }

    /** The value at {@code time} as the sequence plays it, each key interpolated as its own point says. */
    public float sample(int component, float time) {
        Row row = where.get();
        if (row == null || component < 0 || component >= fields.size()) {
            return 0f;
        }
        if (curves == null || curvesVersion != document.version()) {
            curves = curvesOf(row);
            curvesVersion = document.version();
        }
        return curves == null || row.points.isEmpty() ? 0f : curves[component].eval(time, 0f);
    }

    /**
     * Writes the keys back to the row: times and values to their points, points added / removed with keys, and the
     * tangents of a dragged key stored as set by hand. Called for every edit of every channel the document keeps, so
     * it does nothing when this channel matches the row it was read from.
     */
    @Override
    protected void push() {
        Row row = where.get();
        if (writing) {
            return;
        }
        if (row == null || row != readRow || document.version() != readVersion) {
            // Something else changed the document since the keys were read (an undo, a key from the level, another
            // channel's write; a view off screen is not synced in between): these keys may be stale, so read again,
            // never write over the row.
            restoring = null;
            read(row);
            return;
        }
        if (!changed(row)) {
            restoring = null;
            return;
        }
        writing = true;
        try {
            write(row);
        } finally {
            writing = false;
            restoring = null;
        }
    }

    // The curve box undoes a drag, steps a group drag and remembers an edit by copying a channel's keys out and putting
    // the copy back as new key objects. A point carries what a box key does not (how it goes on to the next), so a key
    // put back onto its neighbour's point would be a different curve: a copy taken here remembers its points.

    private static final class Remembered extends ArrayList<KeyedDocument.KeySnapshot> {
        private final List<Point> points = new ArrayList<>();
    }

    /** The points of the copy being put back, in key order; null when the copy remembers none. */
    @Nullable
    private List<Point> restoring;

    /** {@code keys}, just copied out of this channel, remembering the point of each. */
    List<KeyedDocument.KeySnapshot> remembering(List<KeyedDocument.KeySnapshot> keys) {
        Remembered remembered = new Remembered();
        remembered.addAll(keys);
        for (int i = 0; i < keys.size() && i < keyCount(); i++) {
            Point point = points.get(key(i));
            if (point == null) {
                return keys;
            }
            remembered.points.add(point);
        }
        return remembered.points.size() == keys.size() ? remembered : keys;
    }

    /** {@code snapshot} is about to be put back in place of the keys. */
    void restoring(List<KeyedDocument.KeySnapshot> snapshot) {
        restoring = snapshot instanceof Remembered remembered ? remembered.points : null;
    }

    private boolean changed(Row row) {
        if (keyCount() != row.points.size()) {
            return true;
        }
        for (KeyedDocument.Key key : keys()) {
            Point point = points.get(key);
            float[] were = shown.get(key);
            if (point == null || were == null || point.time != key.time()) {
                return true;
            }
            for (int c = 0; c < fields.size(); c++) {
                if (point.number(fields.get(c)) != key.value()[c]
                        || were[c] != key.inTangent()[c]
                        || were[fields.size() + c] != key.outTangent()[c]) {
                    return true;
                }
            }
        }
        return false;
    }

    private void write(Row row) {
        List<Point> before = new ArrayList<>(row.points);
        Set<Point> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        IdentityHashMap<KeyedDocument.Key, Point> next = new IdentityHashMap<>();
        // a remembered copy: each key gets its own point back, even one the row has since lost
        List<KeyedDocument.Key> putBack = new ArrayList<>();
        List<Point> remembered = restoring;
        if (remembered != null && remembered.size() == keyCount()) {
            for (int i = 0; i < keyCount(); i++) {
                if (taken.add(remembered.get(i))) {
                    remembered.get(i).owner = row;
                    next.put(key(i), remembered.get(i));
                    putBack.add(key(i));
                }
            }
        }
        for (KeyedDocument.Key key : keys()) {
            Point point = points.get(key);
            if (!next.containsKey(key) && point != null && before.contains(point) && taken.add(point)) {
                next.put(key, point);
            }
        }
        // The rest are new keys, or from a copy that remembers nothing: match a free point at the same time, else the
        // point at the same index, else make one.
        for (int i = 0; i < keyCount(); i++) {
            KeyedDocument.Key key = key(i);
            if (next.containsKey(key)) {
                continue;
            }
            Point point = null;
            for (Point each : before) {
                if (!taken.contains(each) && Math.abs(each.time - key.time()) <= KeyedDocument.TIME_EPSILON) {
                    point = each;
                    break;
                }
            }
            if (point == null && keyCount() == before.size() && !taken.contains(before.get(i))) {
                point = before.get(i);
            }
            if (point == null) {
                // newPoint copies the previous point's values, including its interpolation, which a box key lacks
                point = row.type.newPoint(row, key.time());
                point.owner = row;
            }
            taken.add(point);
            next.put(key, point);
        }
        // tangents that differ from what the key was left with were dragged: store them on the point from now on
        for (KeyedDocument.Key key : keys()) {
            Point point = next.get(key);
            float[] were = shown.get(key);
            point.time = key.time();
            for (int c = 0; c < fields.size(); c++) {
                String field = fields.get(c);
                point.values.put(field, key.value()[c]);
                if (were != null && (were[c] != key.inTangent()[c] || were[fields.size() + c] != key.outTangent()[c])) {
                    point.values.put(field + SequenceRowTypes.ARRIVE, key.inTangent()[c]);
                    point.values.put(field + SequenceRowTypes.LEAVE, key.outTangent()[c]);
                }
            }
        }
        row.points.clear();
        for (KeyedDocument.Key key : keys()) {
            row.points.add(next.get(key));
        }
        // A key put back from a copy does not say whether its tangents were set by hand: they were if they differ from
        // what the neighbours make them with the stored ones taken off. Not asked of a new key, whose slope the box
        // worked out itself.
        if (!putBack.isEmpty()) {
            for (KeyedDocument.Key key : putBack) {
                for (String field : fields) {
                    next.get(key).values.remove(field + SequenceRowTypes.ARRIVE);
                    next.get(key).values.remove(field + SequenceRowTypes.LEAVE);
                }
            }
            RichCurve[] plain = curvesOf(row);
            for (KeyedDocument.Key key : putBack) {
                int at = indexOf(key);
                for (int c = 0; plain != null && c < fields.size(); c++) {
                    RichCurveKey worked = plain[c].keys().get(at);
                    if (!sameSlope(worked.arriveTangent, key.inTangent()[c])
                            || !sameSlope(worked.leaveTangent, key.outTangent()[c])) {
                        next.get(key).values.put(fields.get(c) + SequenceRowTypes.ARRIVE, key.inTangent()[c]);
                        next.get(key).values.put(fields.get(c) + SequenceRowTypes.LEAVE, key.outTangent()[c]);
                    }
                }
            }
        }
        document.touch();
        // re-read the played tangents: a moved key changes the worked-out slope of its neighbours
        RichCurve[] played = curvesOf(row);
        points.clear();
        shown.clear();
        for (int i = 0; i < keyCount(); i++) {
            KeyedDocument.Key key = key(i);
            for (int c = 0; played != null && c < fields.size(); c++) {
                RichCurveKey worked = played[c].keys().get(i);
                key.inTangent()[c] = worked.arriveTangent;
                key.outTangent()[c] = worked.leaveTangent;
            }
            points.put(key, next.get(key));
            shown.put(key, tangentsOf(key));
        }
        readRow = row;
        readVersion = document.version();
    }
}
