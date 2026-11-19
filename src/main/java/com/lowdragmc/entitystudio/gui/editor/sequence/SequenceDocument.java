package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A sequence being edited (doc 69 §6). A {@link Sequence} is plain data made to be played — immutable lists, curves a
 * track owns outright — and what an editor needs is the other shape: things with an identity that can be picked up,
 * dragged and put down. So an open sequence is taken apart into slots, rows and points, edited as those, and put back
 * together as a {@link Sequence} whenever it is saved, played or remembered for undo ({@link #toSequence}).
 *
 * <p>One row a track, each of a {@link SequenceRowType kind} that knows how to make it from its track and its track
 * from it; a track with several channels (a transform, a post effect) has a row under it for each. A track of a kind
 * nothing here knows (an add-on's) is carried through untouched as a row that cannot be edited, so that opening a
 * sequence and saving it loses nothing of it.
 *
 * <p>Every change bumps {@link #version()}, which is what "is there anything to save" and "did that edit do anything"
 * both compare.
 */
public final class SequenceDocument implements TimelineDocument {

    /** A slot: who something stands for, and its rows. */
    public static final class Slot {
        public final UUID id;
        public String name;
        public SequenceBinding.Kind kind;
        public String prefab;
        public boolean clientOnly;
        public boolean keep;
        public final List<Row> rows = new ArrayList<>();

        Slot(UUID id, String name, SequenceBinding.Kind kind, String prefab, boolean clientOnly, boolean keep) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.prefab = prefab;
            this.clientOnly = clientOnly;
            this.keep = keep;
        }
    }

    /** One line of the timeline: a track, or one channel of a track. */
    public static final class Row {
        public final SequenceRowType type;

        /** What is said once for the whole row: the component a property is on, the slot a look-at looks at. */
        public final Map<String, Object> settings = new LinkedHashMap<>();

        public final List<Point> points = new ArrayList<>();

        /** The channels of a track that has several. */
        public final List<Row> children = new ArrayList<>();

        /** What a channel made by the author is called: a post effect's parameter. */
        public String label = "";

        /** The track itself, for a kind nothing here can take apart: written back as it was read. */
        @Nullable
        public SequenceTrack opaque;

        /**
         * The track the row was made from, and the track the row as it was then makes: while the row still makes that
         * one, nothing of it has been edited, and the track it was made from is what is written back. A row holds less
         * than a track can — one shape for all its keys, where a curve has one a key — so a track rebuilt from its
         * row is not always the track it was; one nobody touched must be.
         */
        @Nullable
        SequenceTrack source;

        @Nullable
        SequenceTrack unedited;

        /** The document it is in; set as the document takes it in ({@link SequenceDocument#adopt}). */
        @Nullable
        public SequenceDocument document;

        /** Puts {@code point} on the row, in time order. */
        public void add(Point point) {
            point.owner = this;
            points.add(point);
            points.sort(java.util.Comparator.comparingDouble(each -> each.time));
        }

        public Row(SequenceRowType type) {
            this.type = type;
            type.settings().forEach(field -> settings.put(field.key(), field.initial()));
        }

        public Object setting(String key) {
            return settings.get(key);
        }

        public float number(String key) {
            return settings.get(key) instanceof Number number ? number.floatValue() : 0f;
        }

        public String text(String key) {
            return settings.get(key) instanceof String text ? text : "";
        }

        public boolean flag(String key) {
            return Boolean.TRUE.equals(settings.get(key));
        }

        /** The latest moment anything on the row, or under it, reaches. */
        public float end() {
            float end = 0f;
            for (Point point : points) {
                end = Math.max(end, point.time + point.duration);
            }
            for (Row child : children) {
                end = Math.max(end, child.end());
            }
            return end;
        }
    }

    /** A key, or a stretch of time with a length: what is picked up and dragged. */
    public static final class Point {
        public float time;

        /** Seconds; 0 for a key. */
        public float duration;

        public final Map<String, Object> values = new LinkedHashMap<>();

        /** The row it is on; set as the document takes the row in ({@link SequenceDocument#adopt}). */
        @Nullable
        public Row owner;

        public Point(float time) {
            this.time = time;
        }

        public float number(String key) {
            return values.get(key) instanceof Number number ? number.floatValue() : 0f;
        }

        public String text(String key) {
            return values.get(key) instanceof String text ? text : "";
        }

        public boolean flag(String key) {
            return Boolean.TRUE.equals(values.get(key));
        }

        /** A copy: what is kept is replaced when it changes, never changed in place. */
        public Vector3f vector(String key) {
            return values.get(key) instanceof Vector3f vector ? new Vector3f(vector) : new Vector3f();
        }

        public Point copy() {
            Point copy = new Point(time);
            copy.duration = duration;
            copy.values.putAll(values);
            return copy;
        }
    }

    private float duration;
    private float frameRate;
    private int version;
    private final List<Slot> slots = new ArrayList<>();

    /** The rows that belong to no slot: camera cuts, shakes, fades, the sequence's own events. */
    private final List<Row> rows = new ArrayList<>();

    /**
     * The key machinery a sequence's curves are edited through: the curve rows the clip and montage timelines share
     * work on a {@link KeyedDocument}, which a sequence is not. It holds no curves of its own — only the views onto
     * what an effect section animates ({@code SequenceDriveRowEditor}) and onto the rows of keys
     * ({@link SequenceRowChannel}), kept across the timeline's rebuilds.
     *
     * <p>A row of keys is drawn as it is played, not as a channel of one way from key to key would have it: each of a
     * sequence's keys says how it goes on to the next.
     */
    private final KeyedDocument curveKeys = new KeyedDocument() {
        @Override
        public float sampleComponent(KeyChannel channel, int component, float time) {
            return channel instanceof SequenceRowChannel row
                    ? row.sample(component, time)
                    : super.sampleComponent(channel, component, time);
        }

        /** A copy of a row's keys remembers which point each was, and is put back onto them. */
        @Override
        public List<KeySnapshot> snapshotKeys(KeyChannel channel) {
            List<KeySnapshot> keys = super.snapshotKeys(channel);
            return channel instanceof SequenceRowChannel row ? row.remembering(keys) : keys;
        }

        @Override
        public void restoreKeys(KeyChannel channel, List<KeySnapshot> snapshot) {
            if (channel instanceof SequenceRowChannel row) {
                row.restoring(snapshot);
            }
            super.restoreKeys(channel, snapshot);
        }
    };

    public KeyedDocument curveKeys() {
        return curveKeys;
    }

    private SequenceDocument() {}

    public static SequenceDocument of(Sequence sequence) {
        SequenceDocument document = new SequenceDocument();
        document.load(sequence);
        return document;
    }

    private void load(Sequence sequence) {
        duration = sequence.duration();
        frameRate = sequence.frameRate();
        slots.clear();
        rows.clear();
        for (SequenceBinding binding : sequence.bindings()) {
            Slot slot = new Slot(
                    binding.id(),
                    binding.name(),
                    binding.kind(),
                    binding.prefab(),
                    binding.clientOnly(),
                    binding.keep());
            for (SequenceTrack track : binding.tracks()) {
                slot.rows.add(SequenceRowTypes.rowOf(track));
            }
            slots.add(slot);
        }
        for (SequenceTrack track : sequence.tracks()) {
            rows.add(SequenceRowTypes.rowOf(track));
        }
        allRows().forEach(this::adopt);
        // once every row knows its document: what a row makes may depend on it
        int next = 0;
        List<Row> all = allRows();
        for (SequenceBinding binding : sequence.bindings()) {
            for (SequenceTrack track : binding.tracks()) {
                remember(all.get(sequence.tracks().size() + next++), track);
            }
        }
        for (int i = 0; i < sequence.tracks().size(); i++) {
            remember(all.get(i), sequence.tracks().get(i));
        }
    }

    private void remember(Row row, SequenceTrack track) {
        if (row.opaque == null) {
            row.source = track;
            row.unedited = row.type.toTrack(row, this);
        }
    }

    /** Tells a row, its channels and their points whose they are. */
    private void adopt(Row row) {
        row.document = this;
        for (Point point : row.points) {
            point.owner = row;
        }
        row.children.forEach(this::adopt);
    }

    /** The sequence as it stands: what is saved, what is played, what an undo goes back to. */
    public Sequence toSequence() {
        List<SequenceBinding> bindings = new ArrayList<>();
        for (Slot slot : slots) {
            bindings.add(new SequenceBinding(
                    slot.id, slot.name, slot.kind, slot.prefab, slot.clientOnly, slot.keep, tracksOf(slot.rows)));
        }
        return new Sequence(duration, frameRate, bindings, tracksOf(rows));
    }

    private List<SequenceTrack> tracksOf(List<Row> from) {
        List<SequenceTrack> tracks = new ArrayList<>();
        for (Row row : from) {
            SequenceTrack track = row.opaque != null ? row.opaque : row.type.toTrack(row, this);
            if (track != null && row.source != null && track.equals(row.unedited)) {
                // nothing of it was edited: the track it was made from, with everything a row cannot hold
                track = row.source;
            }
            if (track != null) {
                tracks.add(track);
            }
        }
        return tracks;
    }

    public CompoundTag snapshot() {
        return SequenceCodec.write(toSequence());
    }

    /** Back to {@code snapshot}: every slot, row and point is made again, and none of the old ones is in it. */
    public void restore(CompoundTag snapshot) {
        load(SequenceCodec.read(snapshot));
        version++;
    }

    @Override
    public float duration() {
        return duration;
    }

    public void setDuration(float seconds) {
        float clamped = Math.max(0.05f, seconds);
        if (clamped != duration) {
            duration = clamped;
            version++;
        }
    }

    public float frameRate() {
        return frameRate;
    }

    public void setFrameRate(float value) {
        float clamped = Math.max(1f, Math.min(240f, value));
        if (clamped != frameRate) {
            frameRate = clamped;
            version++;
        }
    }

    @Override
    public int version() {
        return version;
    }

    /** Something of the document was changed in place. */
    public void touch() {
        version++;
    }

    public List<Slot> slots() {
        return slots;
    }

    public List<Row> rows() {
        return rows;
    }

    @Nullable
    public Slot slot(UUID id) {
        for (Slot slot : slots) {
            if (slot.id.equals(id)) {
                return slot;
            }
        }
        return null;
    }

    @Nullable
    public Slot slot(String name) {
        for (Slot slot : slots) {
            if (slot.name.equals(name)) {
                return slot;
            }
        }
        return null;
    }

    /** A slot of {@code kind} under a name no other has, starting from {@code wanted}. */
    public Slot addSlot(SequenceBinding.Kind kind, String wanted) {
        Set<String> taken = new HashSet<>();
        for (Slot slot : slots) {
            taken.add(slot.name);
        }
        String name = wanted;
        for (int n = 2; taken.contains(name); n++) {
            name = wanted + " " + n;
        }
        // not the id a name implies: a slot renamed keeps its id, and another may take the old name
        Slot slot = new Slot(UUID.randomUUID(), name, kind, "", kind.isBuiltIn(), false);
        slots.add(slot);
        version++;
        return slot;
    }

    public void removeSlot(Slot slot) {
        if (slots.remove(slot)) {
            version++;
        }
    }

    /** Renames a slot, to a name no other has; nothing for one that is taken or empty. */
    public boolean renameSlot(Slot slot, String name) {
        String wanted = name == null ? "" : name.trim();
        if (wanted.isEmpty() || wanted.equals(slot.name) || slot(wanted) != null) {
            return false;
        }
        slot.name = wanted;
        version++;
        return true;
    }

    /**
     * Keys where a slot stands and which way it faces at {@code time}: on its transform track, which it is given
     * when it has none; over the key already at that moment, when there is one. What "put it here" writes — the
     * numbers are the sequence's own, measured from its origin.
     */
    public void keyTransform(Slot slot, float time, float x, float y, float z, float yaw, float pitch) {
        keyPosition(slot, time, x, y, z);
        keyFacing(slot, time, yaw, pitch);
    }

    /**
     * Keys where a slot stands at {@code time} and nothing of which way it faces: what a move of it in the level
     * writes ({@link #keyTransform}, for the rest).
     */
    public void keyPosition(Slot slot, float time, float x, float y, float z) {
        Point at = keyAt(transformOf(slot).children.get(0), time);
        at.values.put("x", x);
        at.values.put("y", y);
        at.values.put("z", z);
        version++;
    }

    /** Keys which way a slot faces at {@code time} and nothing of where it stands: what a turn of it writes. */
    public void keyFacing(Slot slot, float time, float yaw, float pitch) {
        Point facing = keyAt(transformOf(slot).children.get(1), time);
        facing.values.put("yaw", yaw);
        facing.values.put("pitch", Math.max(-90f, Math.min(90f, pitch)));
        version++;
    }

    /**
     * Keys how far a slot is tilted about the way it faces at {@code time}, in degrees, and nothing else of it: the
     * third part of a turn of something that can be turned any way (a camera, a light).
     */
    public void keyRoll(Slot slot, float time, float roll) {
        Point at = keyAt(transformOf(slot).children.get(2), time);
        at.values.put("value", roll);
        version++;
    }

    /** A slot's transform track, which it is given, first of its tracks, when it has none. */
    private Row transformOf(Slot slot) {
        Row transform = transform(slot);
        if (transform == null) {
            transform = SequenceRowTypes.create(SequenceRowTypes.TRANSFORM);
            slot.rows.add(0, transform);
            adopt(transform);
        }
        return transform;
    }

    /** A slot's transform track; null for a slot nothing has placed. */
    @Nullable
    public static Row transform(Slot slot) {
        Row transform = null;
        for (Row row : slot.rows) {
            if (row.type == SequenceRowTypes.TRANSFORM) {
                transform = row;
            }
        }
        return transform;
    }

    /**
     * The key of {@code row} at {@code time}, made when there is none within a thousandth of a second — as a key
     * added on the lane is, going on to the next as the key before it does.
     */
    private static Point keyAt(Row row, float time) {
        for (Point point : row.points) {
            if (Math.abs(point.time - time) < 1e-3f) {
                return point;
            }
        }
        Point point = row.type.newPoint(row, time);
        row.add(point);
        return point;
    }

    /** The rows a row is one of: its slot's, or the sequence's own. Null for a channel, which is its track's. */
    @Nullable
    public List<Row> siblingsOf(Row row) {
        if (rows.contains(row)) {
            return rows;
        }
        for (Slot slot : slots) {
            if (slot.rows.contains(row)) {
                return slot.rows;
            }
        }
        return null;
    }

    /** The slot a row is under, as a track of it or as a channel of one; null for a row of the sequence's own. */
    @Nullable
    public Slot slotOf(Row row) {
        for (Slot slot : slots) {
            for (Row track : slot.rows) {
                if (track == row || track.children.contains(row)) {
                    return slot;
                }
            }
        }
        return null;
    }

    /** The track a channel is under; null for a row that is a track itself, or is in the document no longer. */
    @Nullable
    public Row trackOf(Row channel) {
        for (Row track : allRows()) {
            if (track.children.contains(channel)) {
                return track;
            }
        }
        return null;
    }

    /** Whether the sequence has a row of {@code type} among its own or under any slot. */
    public boolean has(SequenceRowType type) {
        for (Row row : allRows()) {
            if (row.type == type) {
                return true;
            }
        }
        return false;
    }

    public void addRow(@Nullable Slot slot, Row row) {
        (slot == null ? rows : slot.rows).add(row);
        adopt(row);
        version++;
    }

    /** A channel added under a track: a post effect's parameter. */
    public void addChannel(Row track, Row channel) {
        track.children.add(channel);
        adopt(channel);
        version++;
    }

    public void removeRow(Row row) {
        List<Row> siblings = siblingsOf(row);
        if (siblings != null && siblings.remove(row)) {
            version++;
            return;
        }
        // a channel of some track
        for (Row each : allRows()) {
            if (each.children.remove(row)) {
                version++;
                return;
            }
        }
    }

    /** Every track's row, the sequence's own first; channels not included. */
    public List<Row> allRows() {
        List<Row> all = new ArrayList<>(rows);
        for (Slot slot : slots) {
            all.addAll(slot.rows);
        }
        return all;
    }

    /** The latest moment anything is keyed at: what the timeline scrolls to, whatever the length is set to. */
    public float contentEnd() {
        float end = 0f;
        for (Row row : allRows()) {
            end = Math.max(end, row.end());
        }
        return end;
    }
}
