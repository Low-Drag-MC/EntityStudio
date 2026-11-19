package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * The sequence editor's timeline: {@link TimelineView} with a sequence's rows — the sequence's own tracks, then each
 * slot with its tracks under it, each track's channels under the track (doc 69 §6, on the timeline the clip and montage
 * editors share).
 */
public class SequenceTimelineView extends TimelineView {

    private final SequenceEditorState sequenceState;
    private final SequenceEditorView view;

    public SequenceTimelineView(SequenceEditorState state, SequenceEditorView view) {
        super(state, view, "es_sequence");
        this.sequenceState = state;
        this.view = view;
    }

    /** What shows the sequence in the level: a row that keys from where the author stands asks it where that is. */
    public SequenceEditorPreview preview() {
        return view.preview();
    }

    @Override
    protected List<ClipTrack> buildRoots() {
        return SequenceTracks.of(sequenceState.document);
    }

    /**
     * The slot of the row last worked in — picked whole, or something on it picked: a key on its lane, a key in its
     * curves. By its id and not by the row: the rows are made again whenever the sequence's structure changes or an
     * edit is undone, and the slot being worked on is still the slot being worked on.
     */
    @Nullable
    private UUID pickedSlot;

    /**
     * The kind of the track last worked in, when it is a kind there is one of where it is: the camera cuts, an
     * object's look-at or its focus. By its kind and not by the row: one of a kind is found again by being that
     * kind, whatever has been made again or folded away since.
     */
    @Nullable
    private SequenceRowType pickedKind;

    @Override
    public void selectTrack(ClipTrack track) {
        super.selectTrack(track);
        picked(track);
    }

    @Override
    public void setActiveTrack(@Nullable ClipTrack track) {
        super.setActiveTrack(track);
        if (track != null) {
            picked(track);
        }
    }

    private void picked(ClipTrack track) {
        pickedSlot = slotOf(track);
        pickedKind =
                track instanceof SequenceTracks.TrackRow row && row.row().type.single() ? row.row().type : null;
    }

    /**
     * The track last worked in — picked whole, or a key on it picked — when it is one there is one of where it is:
     * the sequence's camera cuts, the picked slot's look-at or its focus. Null for any other row, and once the track
     * is gone. What is drawn of the sequence in the level is of the slot being worked on, and for a track that is
     * about something else in the level (what a camera looks at) of that too.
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
     * The slot being worked on in the timeline — its header, a track of it, a channel, its curves, or a key on any of
     * them: the one the picture's handles move, and the one drawn in the level. With the camera cuts worked on, the
     * camera of the shot the playhead is in: the cuts are about cameras, and that one is the one in question. Null
     * with nothing picked yet, with another row of the sequence's own picked last, or once the slot is gone.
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
        float playhead = sequenceState.playhead();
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

    /** Picks {@code slot}, and its header in the timeline: what a key of it clicked in the picture does. */
    public void selectSlot(SequenceDocument.Slot slot) {
        for (ClipTrack row : rows()) {
            if (row instanceof SequenceTracks.Header header
                    && header.slot() != null
                    && header.slot().id.equals(slot.id)) {
                selectTrack(row);
                break;
            }
        }
        // whether or not its header is a row just now: folded away under nothing, it is still the slot picked
        pickedSlot = slot.id;
        pickedKind = null;
    }

    /** Every other key, and both ends of every stretch: what lines one track up with another. */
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
