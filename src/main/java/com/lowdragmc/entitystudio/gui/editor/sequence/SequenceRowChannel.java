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
 * A keyed row's numbers as the curve box edits them: one key a point of the row, one component a number the point
 * carries (a position's three, a facing's two, a property's one). The row is where they are kept — what is saved,
 * played and undone — and this is a view of it: read again whenever the row has been changed by anything else, and
 * written back to it whenever the curve box changes a key ({@link #push}).
 *
 * <p>The curve the box draws is not this channel's own. A channel goes from key to key one way for all of them, and a
 * sequence's keys each say how they go on to the next; so the box is handed the row's curves as they are played
 * ({@link #sample}), and what it draws is what is seen in the level.
 *
 * <p>A key's tangents are worked out from its neighbours until its handle is dragged, and from then on are the
 * point's own ({@link SequenceRowTypes#ARRIVE}): a key moved after that keeps the slope it was given.
 */
public final class SequenceRowChannel extends KeyedDocument.ExternalChannel {

    /**
     * Closer than this for each unit of their size, two slopes are the same slope: what a float loses through the
     * curve's own arithmetic, which is more the steeper the slope.
     */
    private static final float SAME_SLOPE = 1e-4f;

    private static boolean sameSlope(float one, float other) {
        return Math.abs(one - other) <= SAME_SLOPE * Math.max(1f, Math.max(Math.abs(one), Math.abs(other)));
    }

    private final SequenceDocument document;

    /** Finds the row again each time, or null when it is gone: an undo makes every row of the document afresh. */
    private final Supplier<Row> where;

    private final List<String> fields;
    private final String label;

    /** The row the keys were last read from or written to, and the document as it then was. */
    @Nullable
    private Row readRow;

    private int readVersion = -1;

    /** Which point each key is. */
    private final IdentityHashMap<KeyedDocument.Key, Point> points = new IdentityHashMap<>();

    /** The tangents each key was last left with here, arriving then leaving: one that differs has been dragged. */
    private final IdentityHashMap<KeyedDocument.Key, float[]> shown = new IdentityHashMap<>();

    /** The row's curves as they are played, one a number; made again when the document has moved. */
    private RichCurve @Nullable [] curves;

    private int curvesVersion = -1;

    /** Inside {@link #push}: the document's own notice of the write is not another edit to write back. */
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

    /** The number component {@code index} is, as the row's kind names it. */
    public String field(int index) {
        return fields.get(index);
    }

    /** The point key {@code index} is; null for a key the row has none for. */
    @Nullable
    public Point pointOf(int index) {
        return index < 0 || index >= keyCount() ? null : points.get(key(index));
    }

    /**
     * Reads the row again if anything but this has changed it since it was read: an undo, a key dragged on the lane,
     * a number typed in Details, a key put from the level. Asked before every use, as the row is drawn.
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
        // handles for a key are the box's to offer on a channel that eases: any key of the row that does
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

    /** One curve a number, a key a point in the row's order; null when a curve came out with other keys than that. */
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

    /**
     * What number {@code component} is at {@code time}, as the sequence plays it: each key going on to the next as
     * its own point says.
     */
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
     * Writes the keys back to the row, when the curve box has changed any of them: each key's time and numbers to its
     * point, a point made for a key added and one taken away for a key removed, and the tangents of a key whose handle
     * was dragged kept on its point as set by hand.
     *
     * <p>Called for every edit of every channel the document keeps, so it first asks whether anything of this one is
     * other than the row it was read from, and does nothing when nothing is.
     */
    @Override
    protected void push() {
        Row row = where.get();
        if (writing) {
            return;
        }
        if (row == null || row != readRow || document.version() != readVersion) {
            // The row has been changed by something else since the keys were read — made again by an undo, or keyed
            // from the level, or another row's curves written — and a view not on the screen is read by nobody in
            // between. What is here is then what the row was: read again, never written over what it has become.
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

    // ---- a snapshot of the keys, taken by the curve box and put back by it ----
    //
    // The box undoes a drag, steps a group drag and remembers an edit by copying a channel's keys out and putting the
    // copy back, as new key objects. A copy of numbers says nothing of which point each key was — and a point carries
    // what a key of the box does not (how it goes on to the next), so a key put back onto its neighbour's point is a
    // different curve. So a copy taken here remembers its points, and is put back onto them.

    /** A copy of the keys that knows which point each was. */
    private static final class Remembered extends ArrayList<KeyedDocument.KeySnapshot> {
        private final List<Point> points = new ArrayList<>();
    }

    /** The points of the copy being put back, in its keys' order; null for one that remembers none. */
    @Nullable
    private List<Point> restoring;

    /** {@code keys}, as copied out of this channel just now, remembering the point of each. */
    List<KeyedDocument.KeySnapshot> remembering(List<KeyedDocument.KeySnapshot> keys) {
        Remembered remembered = new Remembered();
        remembered.addAll(keys);
        for (int i = 0; i < keys.size() && i < keyCount(); i++) {
            Point point = points.get(key(i));
            if (point == null) {
                // a key the row has no point for: nothing to remember of any of them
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
        // put back from a copy that remembers its points: each key the point it was, whether or not the row still
        // has it — a key taken away and put back is its own point again, with all it carried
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
        // the keys that are still the objects they were read as: each its own point
        for (KeyedDocument.Key key : keys()) {
            Point point = points.get(key);
            if (!next.containsKey(key) && point != null && before.contains(point) && taken.add(point)) {
                next.put(key, point);
            }
        }
        // The rest are new: a key added — or a copy put back that remembers nothing, for which the best that can be
        // said is that a key at a moment a point is still at is that point, and failing that the point in its place.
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
                // with what the key before it has that a key of the box does not: how it goes on to the next
                point = row.type.newPoint(row, key.time());
                point.owner = row;
            }
            taken.add(point);
            next.put(key, point);
        }
        // a key whose tangents are not what it was left with has had a handle dragged: its own from now on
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
        // A key put back from a copy says nothing of whether its tangents were set by hand. They were if they are not
        // what its neighbours make them: asked with the point's own taken off, and put on again if so. Not asked of
        // a key just added — the box gives a new key a slope of its own working, which is no author's.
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
        // and the keys as the row now plays them: a key moved changes the slope of its neighbours that are worked out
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
