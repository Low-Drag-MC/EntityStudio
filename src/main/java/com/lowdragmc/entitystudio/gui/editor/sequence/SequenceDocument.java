package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLink;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviewScene;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A sequence being edited (doc 69 §6). A {@link Sequence} is immutable data made to be played; the editor needs things
 * with an identity that can be dragged, so an open sequence is taken apart into slots, rows and points and put back
 * together ({@link #toSequence}) whenever it is saved, played or remembered for undo.
 *
 * <p>One row a track, of a {@link SequenceRowType kind} that converts both ways; a track with several channels (a
 * transform, a post effect) has a child row for each. A track of a kind nothing here knows (an add-on's) is carried
 * through as a row that cannot be edited, so opening and saving a sequence loses nothing.
 *
 * <p>Every change bumps {@link #version()}, which both "is there anything to save" and "did that edit do anything"
 * compare.
 */
public final class SequenceDocument implements TimelineDocument {

    /** An object of the sequence: who it stands for, and its rows. */
    public static final class Slot {
        public final UUID id;
        public String name;
        public SequenceBinding.Kind kind;
        public String prefab;
        public boolean clientOnly;
        public boolean keep;

        /** Left out of every playing, the preview's too ({@code SequenceBinding.disabled}). */
        public boolean disabled;

        /** A light's own settings ({@code SequenceBinding.settings}); replaced whole, never changed in place. */
        public CompoundTag settings = new CompoundTag();

        public final List<Row> rows = new ArrayList<>();

        Slot(UUID id, String name, SequenceBinding.Kind kind, String prefab, boolean clientOnly, boolean keep) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.prefab = prefab;
            this.clientOnly = clientOnly;
            this.keep = keep;
        }

        /** As {@link SequenceBinding#isLocal}: each client makes it for itself, and no server has one. */
        public boolean isLocal() {
            return kind.isBuiltIn() || kind == SequenceBinding.Kind.SPAWN && clientOnly;
        }
    }

    /** One line of the timeline: a track, or one channel of a track. */
    public static final class Row {
        public final SequenceRowType type;

        /** Said once for the whole row: the component a property is on, the slot a look-at looks at. */
        public final Map<String, Object> settings = new LinkedHashMap<>();

        public final List<Point> points = new ArrayList<>();

        public final List<Row> children = new ArrayList<>();

        /** Name of a channel the author made (a post effect's parameter). */
        public String label = "";

        /** The track itself, for a kind nothing here can take apart: written back as it was read. */
        @Nullable
        public SequenceTrack opaque;

        /**
         * The track the row was read from, and what the row made right after reading. While the row still makes
         * {@code unedited}, nobody edited it and {@code source} is written back: a row holds less than a track (one
         * shape per point for all its numbers, where each curve has its own per key), so a rebuilt track is not always
         * the one that was read.
         */
        @Nullable
        SequenceTrack source;

        @Nullable
        SequenceTrack unedited;

        /** Set by {@link SequenceDocument#adopt}. */
        @Nullable
        public SequenceDocument document;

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

        /** The latest moment reached by anything on the row or its channels. */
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

    /** A key, or a section with a length. */
    public static final class Point {
        public float time;

        /** Seconds; 0 for a key. */
        public float duration;

        public final Map<String, Object> values = new LinkedHashMap<>();

        /** Set by {@link SequenceDocument#adopt}. */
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

        /** A copy: stored vectors are replaced when they change, never changed in place. */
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
    private String director = "";
    private SequencePreviewScene previewScene = SequencePreviewScene.NONE;
    private int version;

    /**
     * The clip this sequence is written back into, kept in the file's editor-only segment. Not an edit and not in an
     * undo snapshot, as a clip's link is not ({@code ClipDocument#sequenceLink}).
     */
    @Nullable
    private ClipLink.OnSequence clipLink;

    private final List<Slot> slots = new ArrayList<>();

    /** The rows that belong to no slot: camera cuts, shakes, fades, the sequence's own events. */
    private final List<Row> rows = new ArrayList<>();

    /**
     * The curve rows shared with the clip and montage timelines work on a {@link KeyedDocument}, which a sequence is
     * not. This one holds no curves of its own, only the views onto what an effect section animates
     * ({@code SequenceDriveRowEditor}) and onto rows of keys ({@link SequenceRowChannel}); they live here so they
     * survive the timeline's rebuilds.
     *
     * <p>A row of keys is sampled as it plays, not with one interpolation for the whole channel: each sequence key
     * says how it goes on to the next.
     */
    private final KeyedDocument curveKeys = new KeyedDocument() {
        @Override
        public float sampleComponent(KeyChannel channel, int component, float time) {
            return channel instanceof SequenceRowChannel row
                    ? row.sample(component, time)
                    : super.sampleComponent(channel, component, time);
        }

        /** A copy of a row's keys remembers which point each was, so a restore puts it back onto them. */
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
        director = sequence.director();
        previewScene = sequence.preview();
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
            slot.disabled = binding.disabled();
            slot.settings = binding.settings().copy();
            for (SequenceTrack track : binding.tracks()) {
                slot.rows.add(SequenceRowTypes.rowOf(track));
            }
            slots.add(slot);
        }
        for (SequenceTrack track : sequence.tracks()) {
            rows.add(SequenceRowTypes.rowOf(track));
        }
        allRows().forEach(this::adopt);
        // only after adopt: what a row makes may depend on its document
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

    private void adopt(Row row) {
        row.document = this;
        for (Point point : row.points) {
            point.owner = row;
        }
        row.children.forEach(this::adopt);
    }

    /** What is saved, played, and remembered for undo. */
    public Sequence toSequence() {
        List<SequenceBinding> bindings = new ArrayList<>();
        for (Slot slot : slots) {
            bindings.add(new SequenceBinding(
                    slot.id,
                    slot.name,
                    slot.kind,
                    slot.prefab,
                    slot.clientOnly,
                    slot.keep,
                    slot.disabled,
                    slot.settings,
                    tracksOf(slot.rows)));
        }
        return new Sequence(duration, frameRate, bindings, tracksOf(rows), director, previewScene);
    }

    private List<SequenceTrack> tracksOf(List<Row> from) {
        List<SequenceTrack> tracks = new ArrayList<>();
        for (Row row : from) {
            SequenceTrack track = row.opaque != null ? row.opaque : row.type.toTrack(row, this);
            if (track != null && row.source != null && track.equals(row.unedited)) {
                // unedited: the source keeps what a row cannot hold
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

    @Nullable
    public ClipLink.OnSequence clipLink() {
        return clipLink;
    }

    /** Not an edit: see {@link #clipLink}. */
    public void setClipLink(@Nullable ClipLink.OnSequence link) {
        clipLink = link;
    }

    /** What the file keeps beside the sequence that the game never reads. */
    public CompoundTag editorSegment() {
        CompoundTag tag = new CompoundTag();
        ClipLink.OnSequence.write(tag, clipLink);
        return tag;
    }

    /**
     * Makes every slot, row and point anew; none of the old objects is in the document afterwards, so whoever held one
     * must find it again by id, kind or position.
     */
    public void restore(CompoundTag snapshot) {
        load(SequenceCodec.read(snapshot));
        version++;
    }

    @Override
    public float duration() {
        return duration;
    }

    /** The shortest a sequence can be set to. */
    public static final float MIN_DURATION = 0.05f;

    public void setDuration(float seconds) {
        float clamped = Math.max(MIN_DURATION, seconds);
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

    /** The script asset that directs each playing ({@code Sequence.director}); empty for none. */
    public String director() {
        return director;
    }

    public void setDirector(@Nullable String script) {
        String now = script == null ? "" : script;
        if (!now.equals(director)) {
            director = now;
            version++;
        }
    }

    /** Where the editor previews the sequence ({@code Sequence.preview}). */
    public SequencePreviewScene previewScene() {
        return previewScene;
    }

    /**
     * Previews it in another scene at that scene's origin, or in the editor's own world for an empty id. The layout
     * goes with the old scene it was a place in; the roles' objects are kept, as a scene saved under another name has
     * the same ones.
     */
    public void setPreviewScene(@Nullable String scene) {
        String now = scene == null ? "" : scene;
        if (!now.equals(previewScene.scene())) {
            previewScene = SequencePreviewScene.of(now);
            version++;
        }
    }

    /** Lays the preview out on an anchor of its scene; null for back at the scene's origin. */
    public void setPreviewAnchor(@Nullable UUID anchor) {
        if (previewScene.isNone()) {
            return;
        }
        SequencePreviewScene now =
                anchor == null ? SequencePreviewScene.of(previewScene.scene()) : previewScene.onAnchor(anchor);
        if (!now.equals(previewScene)) {
            previewScene = now;
            version++;
        }
    }

    /** Lays the preview out at a place of its scene, in the scene's numbers, off any anchor. */
    public void setPreviewSpot(Vec3 at, float yaw) {
        if (previewScene.isNone()) {
            return;
        }
        SequencePreviewScene now = previewScene.laidOutAt(at, yaw);
        if (!now.equals(previewScene)) {
            previewScene = now;
            version++;
        }
    }

    /** The object of the preview scene that plays {@code slot}, a role; null for none. */
    @Nullable
    public UUID sceneObject(Slot slot) {
        return slot.kind == SequenceBinding.Kind.ROLE ? SequenceBinding.sceneObjectOf(slot.settings) : null;
    }

    /**
     * Has an object of the preview scene play {@code slot}, a role, or nobody for null. An object plays one role: one
     * that played another leaves it.
     */
    public void setSceneObject(Slot slot, @Nullable UUID object) {
        if (slot.kind != SequenceBinding.Kind.ROLE || Objects.equals(object, sceneObject(slot))) {
            return;
        }
        if (object != null) {
            for (Slot other : slots) {
                if (other != slot && object.equals(sceneObject(other))) {
                    other.settings = SequenceBinding.withSceneObject(other.settings, null);
                }
            }
        }
        slot.settings = SequenceBinding.withSceneObject(slot.settings, object);
        version++;
    }

    @Override
    public int version() {
        return version;
    }

    /** Bumps the version after a change made in place. */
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

    /** Under a name no other slot has, starting from {@code wanted}. */
    public Slot addSlot(SequenceBinding.Kind kind, String wanted) {
        Set<String> taken = new HashSet<>();
        for (Slot slot : slots) {
            taken.add(slot.name);
        }
        String name = wanted;
        for (int n = 2; taken.contains(name); n++) {
            name = wanted + " " + n;
        }
        // random, not derived from the name: a renamed slot keeps its id, and another may take the old name
        Slot slot = new Slot(UUID.randomUUID(), name, kind, "", kind.isBuiltIn(), false);
        slots.add(slot);
        version++;
        return slot;
    }

    /**
     * Takes {@code slot} out with what refers to it, which left in would name nobody: the shots through it, the
     * look-at and focus tracks and attach sections aimed at it; event parameters and warp targets at it are cleared.
     * One change, so an undo brings all of it back.
     */
    public void removeSlot(Slot slot) {
        if (!slots.remove(slot)) {
            return;
        }
        String id = slot.id.toString();
        for (Row row : rows) {
            if (row.type == SequenceRowTypes.CAMERA_CUT) {
                row.points.removeIf(shot -> id.equals(shot.text("camera")));
            }
        }
        for (Slot other : slots) {
            other.rows.removeIf(row -> (row.type == SequenceRowTypes.LOOK_AT || row.type == SequenceRowTypes.FOCUS)
                    && id.equals(row.text("target")));
            for (Row row : other.rows) {
                if (row.type == SequenceRowTypes.ATTACH) {
                    row.points.removeIf(section -> id.equals(section.text("target")));
                }
                forgetInEvents(row, id);
            }
        }
        for (Row row : rows) {
            forgetInEvents(row, id);
        }
        version++;
    }

    /**
     * An event key's parameter or an animation's warp target at object {@code id} is set to nobody, not left to
     * whichever object comes to share its name.
     */
    private static void forgetInEvents(Row row, String id) {
        if (row.type == SequenceRowTypes.ANIMATION) {
            for (Point point : row.points) {
                List<AnimationTrack.Warp> warps = SequenceRowTypes.warpsOf(point.values);
                if (warps.stream().anyMatch(warp -> warp.object().toString().equals(id))) {
                    point.values.put(
                            SequenceRowTypes.WARPS,
                            warps.stream()
                                    .map(warp -> warp.object().toString().equals(id)
                                            ? new AnimationTrack.Warp(
                                                    warp.name(),
                                                    EventTrack.NOBODY,
                                                    warp.part(),
                                                    warp.follow(),
                                                    warp.direction(),
                                                    warp.offset(),
                                                    warp.rotation())
                                            : warp)
                                    .toList());
                }
            }
            return;
        }
        if (row.type != SequenceRowTypes.EVENT) {
            return;
        }
        for (Point point : row.points) {
            if (point.values.get(SequenceRowTypes.OBJECTS) instanceof CompoundTag objects) {
                CompoundTag kept = objects.copy();
                for (String param : objects.getAllKeys()) {
                    if (id.equals(objects.getString(param))) {
                        kept.putString(param, EventTrack.NOBODY.toString());
                    }
                }
                point.values.put(SequenceRowTypes.OBJECTS, kept);
            }
        }
    }

    /** Has {@code slot} left out of every playing, or back in. */
    public void setDisabled(Slot slot, boolean disabled) {
        if (slot.disabled != disabled) {
            slot.disabled = disabled;
            version++;
        }
    }

    /** False, changing nothing, for an empty name or one another slot has. */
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
     * Keys position and facing on the slot's transform track (made when missing), over any key already at
     * {@code time}. Numbers are in the sequence's space, measured from its origin.
     */
    public void keyTransform(Slot slot, float time, float x, float y, float z, float yaw, float pitch) {
        keyPosition(slot, time, x, y, z);
        keyFacing(slot, time, yaw, pitch);
    }

    /** Keys position only: what moving the slot in the level writes. */
    public void keyPosition(Slot slot, float time, float x, float y, float z) {
        Point at = keyAt(transformOf(slot).children.get(0), time);
        at.values.put("x", x);
        at.values.put("y", y);
        at.values.put("z", z);
        version++;
    }

    /** Keys facing only: what turning the slot writes. */
    public void keyFacing(Slot slot, float time, float yaw, float pitch) {
        Point facing = keyAt(transformOf(slot).children.get(1), time);
        facing.values.put("yaw", yaw);
        facing.values.put("pitch", Math.max(-90f, Math.min(90f, pitch)));
        version++;
    }

    /** Keys roll only, in degrees: for things that turn any way (a camera, a light). */
    public void keyRoll(Slot slot, float time, float roll) {
        Point at = keyAt(transformOf(slot).children.get(2), time);
        at.values.put("value", roll);
        version++;
    }

    /** Made as the slot's first track when it has none. */
    private Row transformOf(Slot slot) {
        Row transform = transform(slot);
        if (transform == null) {
            transform = SequenceRowTypes.create(SequenceRowTypes.TRANSFORM);
            slot.rows.add(0, transform);
            adopt(transform);
        }
        return transform;
    }

    /** Null for a slot with no transform track. */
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

    /** The key within 1 ms of {@code time}, else a new one made as a key added on the lane is. */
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

    /** The list a track row is in: its slot's, or the sequence's own. Null for a channel. */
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

    /** For a track or a channel of one; null for a row of the sequence's own. */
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

    /** Null for a row that is a track itself, or is no longer in the document. */
    @Nullable
    public Row trackOf(Row channel) {
        for (Row track : allRows()) {
            if (track.children.contains(channel)) {
                return track;
            }
        }
        return null;
    }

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

    public void addChannel(Row track, Row channel) {
        track.children.add(channel);
        adopt(channel);
        version++;
    }

    /**
     * Moves a track to {@code index} among its siblings (its object's, or the sequence's own): the place of the one
     * there now, which moves up or down by one.
     *
     * @return whether it moved; false for a channel, which keeps the order its track gives it
     */
    public boolean moveRow(Row row, int index) {
        List<Row> siblings = siblingsOf(row);
        return siblings != null && move(siblings, row, index);
    }

    /** Moves an object to {@code index} among the objects. */
    public boolean moveSlot(Slot slot, int index) {
        return move(slots, slot, index);
    }

    private <T> boolean move(List<T> list, T item, int index) {
        int from = list.indexOf(item);
        int to = Math.max(0, Math.min(index, list.size() - 1));
        if (from < 0 || from == to) {
            return false;
        }
        list.remove(from);
        list.add(to, item);
        version++;
        return true;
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

    /** Every track row, the sequence's own first ({@code load} relies on the order); no channels. */
    public List<Row> allRows() {
        List<Row> all = new ArrayList<>(rows);
        for (Slot slot : slots) {
            all.addAll(slot.rows);
        }
        return all;
    }

    /** The latest moment anything is keyed at; the timeline scrolls this far whatever the length is set to. */
    public float contentEnd() {
        float end = 0f;
        for (Row row : allRows()) {
            end = Math.max(end, row.end());
        }
        return end;
    }
}
