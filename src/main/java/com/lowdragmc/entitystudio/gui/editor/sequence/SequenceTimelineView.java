package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;

/**
 * The sequence editor's timeline (the one shared with the clip and montage editors): the sequence's own tracks, then
 * each slot with its tracks and their channels (doc 69 §6).
 */
public class SequenceTimelineView extends TimelineView {

    private final SequenceEditorState sequenceState;
    private final SequenceEditorView view;

    public SequenceTimelineView(SequenceEditorState state, SequenceEditorView view) {
        super(state, view, "es_sequence");
        this.sequenceState = state;
        this.view = view;
        addEventListener(UIEvents.TICK, e -> reselect());
    }

    /** Rows that key from where the author stands ask the preview where that is. */
    public SequenceEditorPreview preview() {
        return view.preview();
    }

    /** Null before the tab is in an editor. */
    @Nullable
    public Editor editor() {
        return view.getEditor();
    }

    /** The tab this is the timeline of. */
    public SequenceEditorView view() {
        return view;
    }

    @Override
    protected List<ClipTrack> buildRoots() {
        return SequenceTracks.of(sequenceState.document);
    }

    static final int DISABLED_VEIL = 0x55E53935;

    /**
     * A disabled object's rows are red all over: the header, each track, their lanes and curves. A track's header is
     * dragged to another place among its siblings, an object's onto another object's header.
     */
    @Override
    protected void decorateRow(ClipTrack track, UIElement part) {
        if (sequenceState.writable && part.hasClass("es-clip-track-header")) {
            reorderable(track, part);
        }
        UUID id = slotOf(track);
        SequenceDocument.Slot slot = id == null ? null : sequenceState.document.slot(id);
        if (slot == null || !slot.disabled) {
            return;
        }
        UIElement veil = new UIElement();
        veil.addClass("es-sequence-disabled");
        veil.layout(l -> {
            l.positionType(TaffyPosition.ABSOLUTE);
            l.left(0);
            l.top(0);
            l.widthPercent(100);
            l.heightPercent(100);
        });
        veil.style(style -> style.backgroundTexture(new ColorRectTexture(DISABLED_VEIL)));
        // seen through and clicked through: the row under it works as ever
        veil.setAllowHitTest(false);
        part.addChild(veil);
    }

    private void reorderable(ClipTrack track, UIElement header) {
        SequenceDocument document = sequenceState.document;
        if (track instanceof SequenceTracks.TrackRow at && document.siblingsOf(at.row()) != null) {
            Row row = at.row();
            SequenceRowDrag.from(header, row, () -> at.displayName().getString());
            SequenceRowDrag.into(
                    header,
                    dragging -> dragging instanceof SequenceRowDrag drag
                            && drag.row() != row
                            && document.siblingsOf(drag.row()) != null
                            && document.siblingsOf(drag.row()) == document.siblingsOf(row),
                    dragging -> moveTrack(((SequenceRowDrag) dragging).row(), row));
        } else if (track instanceof SequenceTracks.Header at && at.slot() != null) {
            UUID id = at.slot().id;
            SequenceRowDrag.into(
                    header,
                    dragging -> {
                        UUID dragged = SequenceSlotDrag.idOf(dragging);
                        return dragged != null && !dragged.equals(id) && document.slot(dragged) != null;
                    },
                    dragging -> moveObject(document.slot(SequenceSlotDrag.idOf(dragging)), document.slot(id)));
        }
    }

    /**
     * {@code moved} to the place of {@code onto}, among the same tracks. The view state of each row that moved (folded
     * or not, how tall) goes with it, and back with it on an undo: it is kept by where a row is.
     */
    private void moveTrack(Row moved, Row onto) {
        SequenceDocument document = sequenceState.document;
        List<Row> siblings = document.siblingsOf(moved);
        if (siblings == null) {
            return;
        }
        String parent = SequenceTracks.parentKey(document.slotOf(moved));
        Map<String, String> forward = new HashMap<>();
        Map<String, String> back = new HashMap<>();
        view.edit(
                "es.sequence.edit.move_track",
                () -> {
                    List<Row> before = List.copyOf(siblings);
                    if (!document.moveRow(moved, siblings.indexOf(onto))) {
                        return;
                    }
                    for (int i = 0; i < before.size(); i++) {
                        int now = siblings.indexOf(before.get(i));
                        if (now != i) {
                            String was = SequenceTracks.rowKey(parent, i, before.get(i));
                            String is = SequenceTracks.rowKey(parent, now, before.get(i));
                            forward.put(was, is);
                            back.put(is, was);
                        }
                    }
                },
                () -> renameStates(renamer(forward)),
                () -> renameStates(renamer(back)));
        if (forward.isEmpty()) {
            return;
        }
        renameStates(renamer(forward));
        selectAfterRebuild = moved;
        reselectFor = 5;
        requestRebuild();
    }

    /** A row's key, and those of the rows under it, from where it was to where it is. */
    private static UnaryOperator<String> renamer(Map<String, String> renamed) {
        return key -> {
            for (Map.Entry<String, String> each : renamed.entrySet()) {
                String from = each.getKey();
                if (key.equals(from) || key.startsWith(from + "_")) {
                    return each.getValue() + key.substring(from.length());
                }
            }
            return key;
        };
    }

    /** {@code moved} to the place of {@code onto} among the objects. */
    private void moveObject(@Nullable SequenceDocument.Slot moved, @Nullable SequenceDocument.Slot onto) {
        SequenceDocument document = sequenceState.document;
        if (moved == null || onto == null) {
            return;
        }
        view.edit(
                "es.sequence.edit.move_object",
                () -> document.moveSlot(moved, document.slots().indexOf(onto)));
        requestRebuild();
    }

    /** A track just moved, to be selected again once the rows are made anew; null when none is. */
    @Nullable
    private Row selectAfterRebuild;

    /** Ticks left to find it in: the rebuild is a tick away, and an undo before then makes every row anew. */
    private int reselectFor;

    private void reselect() {
        Row wanted = selectAfterRebuild;
        if (wanted == null) {
            return;
        }
        SequenceDocument document = sequenceState.document;
        List<Row> siblings = document.siblingsOf(wanted);
        // the row made by the rebuild, keyed by its new place: until then the rows of before still show it
        String key = siblings == null
                ? null
                : SequenceTracks.rowKey(
                        SequenceTracks.parentKey(document.slotOf(wanted)), siblings.indexOf(wanted), wanted);
        for (ClipTrack row : rows()) {
            if (row instanceof SequenceTracks.TrackRow track
                    && track.row() == wanted
                    && track.key().equals(key)) {
                selectAfterRebuild = null;
                selectTrack(row);
                return;
            }
        }
        if (--reselectFor <= 0) {
            selectAfterRebuild = null;
        }
    }

    /**
     * The slot of the row last worked in (the row, or a key on its lane or curves). Kept by id, not row: rows are
     * rebuilt on every structural change and undo, and the slot is still the one being worked on.
     */
    @Nullable
    private UUID pickedSlot;

    /**
     * The kind of the track last worked in, when that kind is {@link SequenceRowType#single() single} (camera cuts, a
     * look-at, a focus). Kept by kind, not row: a single kind is found again by kind after rebuilds or folding.
     */
    @Nullable
    private SequenceRowType pickedKind;

    /**
     * The sequence's own row (its header) is the one picked: the origin is what the handles move (doc 69 §32). Kept as
     * a flag, not the row: the rows are made again on every change, a drag of the origin's among them.
     */
    private boolean originPicked;

    @Override
    public void selectTrack(ClipTrack track) {
        super.selectTrack(track);
        picked(track);
        originPicked = track instanceof SequenceTracks.Header header && header.slot() == null;
    }

    @Override
    public void setActiveTrack(@Nullable ClipTrack track) {
        super.setActiveTrack(track);
        originPicked = false;
        if (track != null) {
            picked(track);
        }
    }

    @Override
    public void dropSelections() {
        super.dropSelections();
        originPicked = false;
    }

    @Override
    public void marqueeSelect(float x0, float y0, float x1, float y1, boolean additive) {
        super.marqueeSelect(x0, y0, x1, y1, additive);
        originPicked = false;
    }

    /** The origin picked again: after an undo of a drag of it, which drops every row's selection as any undo does. */
    void pickOrigin() {
        originPicked = true;
        pickedSlot = null;
        pickedKind = null;
    }

    /** The sequence's own row is picked, and no object since: the handles are on the origin. */
    public boolean originPicked() {
        return originPicked && pickedSlot == null;
    }

    private void picked(ClipTrack track) {
        pickedSlot = slotOf(track);
        pickedKind =
                track instanceof SequenceTracks.TrackRow row && row.row().type.single() ? row.row().type : null;
        Row row = track instanceof SequenceTracks.TrackRow at
                ? at.row()
                : track instanceof SequenceTracks.CurveRow curves ? curves.row(sequenceState.document) : null;
        pickedControl = null;
        SequenceDocument.Slot slot = row == null ? null : sequenceState.document.slotOf(row);
        Row rig = row == null
                ? null
                : row.type == SequenceRowTypes.CONTROL_RIG ? row : sequenceState.document.trackOf(row);
        if (slot == null || rig == null || rig.type != SequenceRowTypes.CONTROL_RIG) {
            if (pickedRig != null && !pickedRig.slot().equals(pickedSlot)) {
                pickedRig = null;
            }
            return;
        }
        pickedRig = new RigPick(slot.id, rigIndex(slot, rig), SequenceControlRigs.signatureOf(rig));
        if (row.type instanceof SequenceRowTypes.RigControlRow) {
            pickedControl = new ControlPick(pickedRig, row.label);
        }
    }

    /**
     * The Control Rig row last worked in (it, a control of it, their curves or keys), kept by where it is: its object,
     * which of the object's Control Rig rows, and what rig it keys how (so that another row come into its place, one
     * before it removed, is not it). Rows are made again on every change, the row still the one being worked on.
     */
    @Nullable
    private RigPick pickedRig;

    private record RigPick(UUID slot, int rig, String signature) {}

    /** The control row last worked in, of {@link #pickedRig}. */
    @Nullable
    private ControlPick pickedControl;

    private record ControlPick(RigPick rig, String control) {}

    /** A control picked: its object, its Control Rig row and its own row. */
    record PickedControl(SequenceDocument.Slot slot, Row track, Row control) {}

    private static int rigIndex(SequenceDocument.Slot slot, Row rig) {
        int index = 0;
        for (Row row : slot.rows) {
            if (row == rig) {
                return index;
            }
            if (row.type == SequenceRowTypes.CONTROL_RIG) {
                index++;
            }
        }
        return -1;
    }

    /** The control being worked on: what the handles in the picture move. Null with none, or once it is gone. */
    @Nullable
    PickedControl pickedControl() {
        ControlPick pick = pickedControl;
        Row rig = pick == null ? null : resolve(pick.rig());
        if (rig == null) {
            return null;
        }
        for (Row child : rig.children) {
            if (child.type instanceof SequenceRowTypes.RigControlRow && child.label.equals(pick.control())) {
                return new PickedControl(sequenceState.document.slot(pick.rig().slot()), rig, child);
            }
        }
        return null;
    }

    /** The Control Rig row being worked on, of the picked object: whose controls go before the others' in the picture. */
    @Nullable
    Row pickedRig() {
        return pickedRig == null ? null : resolve(pickedRig);
    }

    @Nullable
    private Row resolve(RigPick pick) {
        SequenceDocument.Slot slot = sequenceState.document.slot(pick.slot());
        if (slot == null || !slot.id.equals(pickedSlot)) {
            return null;
        }
        int index = 0;
        for (Row row : slot.rows) {
            if (row.type == SequenceRowTypes.CONTROL_RIG && index++ == pick.rig()) {
                return SequenceControlRigs.signatureOf(row).equals(pick.signature()) ? row : null;
            }
        }
        return null;
    }

    /** Picks a control's row, as a click on its shape in the picture does. */
    void selectControl(SequenceDocument.Slot slot, Row track, Row control) {
        for (ClipTrack row : rows()) {
            if (row instanceof SequenceTracks.TrackRow each && each.row() == control) {
                selectTrack(row);
                break;
            }
        }
        // even when its row is not showing (its Control Rig row folded)
        pickedSlot = slot.id;
        pickedKind = null;
        pickedRig = new RigPick(slot.id, rigIndex(slot, track), SequenceControlRigs.signatureOf(track));
        pickedControl = new ControlPick(pickedRig, control.label);
    }

    /**
     * The single-kind track last worked in (camera cuts, the picked slot's look-at or focus); null for any other row
     * or once the track is gone. The level view also draws what such a track is about (what a camera looks at).
     */
    @Nullable
    public Row selectedRow() {
        if (pickedKind == null) {
            return null;
        }
        SequenceDocument.Slot slot = pickedSlot == null ? null : sequenceState.document.slot(pickedSlot);
        if (pickedSlot != null && slot == null) {
            return null;
        }
        for (Row row : slot == null ? sequenceState.document.rows() : slot.rows) {
            if (row.type == pickedKind) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static UUID slotOf(ClipTrack row) {
        SequenceDocument.Slot slot = null;
        if (row instanceof SequenceTracks.Header header) {
            slot = header.slot();
        } else if (row instanceof SequenceTracks.TrackRow track) {
            slot = track.slot();
        } else if (row instanceof SequenceTracks.CurveRow curves) {
            slot = curves.slot();
        } else if (row instanceof SequenceTracks.DriveRow drive) {
            slot = drive.slot();
        }
        return slot == null ? null : slot.id;
    }

    /**
     * The slot being worked on (its header, a track, channel, curves, or a key on any of them): the one the handles
     * move and the level view draws. With the camera cuts worked on, the camera of the shot under the playhead. Null
     * with nothing picked, another sequence-level row picked last, or once the slot is gone.
     */
    @Nullable
    public SequenceDocument.Slot selectedSlot() {
        if (pickedSlot != null) {
            return sequenceState.document.slot(pickedSlot);
        }
        Row row = selectedRow();
        if (row == null || row.type != SequenceRowTypes.CAMERA_CUT) {
            return null;
        }
        // as the shot is looked up when played: one that runs to the sequence's end has its last moment too
        float playhead = Sequence.within(sequenceState.playhead(), sequenceState.document.duration());
        SequenceDocument.Slot camera = null;
        for (Point shot : row.points) {
            if (shot.time <= playhead && playhead < shot.time + shot.duration) {
                try {
                    camera = sequenceState.document.slot(UUID.fromString(shot.text("camera")));
                } catch (IllegalArgumentException e) {
                    camera = null; // a shot that names no camera yet
                }
            }
        }
        return camera;
    }

    /** The slot of the row last worked in, and only that: {@link #selectedSlot} without the camera of a shot. */
    @Nullable
    public SequenceDocument.Slot pickedObject() {
        return pickedSlot == null ? null : sequenceState.document.slot(pickedSlot);
    }

    /** Picks {@code slot} and its header, as a click on its body in the picture does. */
    public void selectSlot(SequenceDocument.Slot slot) {
        for (ClipTrack row : rows()) {
            if (row instanceof SequenceTracks.Header header
                    && header.slot() != null
                    && header.slot().id.equals(slot.id)) {
                selectTrack(row);
                break;
            }
        }
        // even when its header is not a visible row just now
        pickedSlot = slot.id;
        pickedKind = null;
        pickedControl = null;
    }

    /** Snaps to every key and both ends of every section, across all rows. */
    @Override
    protected void considerMoreSnaps(float[] best, float raw, float tolerance, @Nullable Set<?> exclude) {
        for (Row row : sequenceState.document.allRows()) {
            consider(best, raw, tolerance, exclude, row);
        }
    }

    private static void consider(float[] best, float raw, float tolerance, @Nullable Set<?> exclude, Row row) {
        for (Point point : row.points) {
            if (exclude != null && exclude.contains(point)) {
                continue;
            }
            consider(best, raw, tolerance, point.time);
            if (point.duration > 0f) {
                consider(best, raw, tolerance, point.time + point.duration);
            }
        }
        for (Row child : row.children) {
            consider(best, raw, tolerance, exclude, child);
        }
    }
}
