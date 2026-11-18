package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import java.util.List;
import java.util.Set;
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
