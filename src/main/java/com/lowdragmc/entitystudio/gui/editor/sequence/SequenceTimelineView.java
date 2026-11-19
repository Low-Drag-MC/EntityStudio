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

    @Override
    public void selectTrack(ClipTrack track) {
        super.selectTrack(track);
        pickedSlot = slotOf(track);
    }

    @Override
    public void setActiveTrack(@Nullable ClipTrack track) {
        super.setActiveTrack(track);
        if (track != null) {
            pickedSlot = slotOf(track);
        }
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
     * them: the one the picture's handles move. Null with nothing picked yet, with a row of the sequence's own picked
     * last, or once the slot is gone.
     */
    @Nullable
    public SequenceDocument.Slot selectedSlot() {
        return pickedSlot == null ? null : sequenceState.document.slot(pickedSlot);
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
