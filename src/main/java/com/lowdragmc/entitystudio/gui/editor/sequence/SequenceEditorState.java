package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineState;

/** What the panels of one open sequence agree on: the document, and the timeline's playhead and snapping. */
public final class SequenceEditorState extends TimelineState {

    public final SequenceDocument document;

    public SequenceEditorState(SequenceDocument document, boolean writable) {
        super(writable);
        this.document = document;
        setFrameRate(Math.round(document.frameRate()));
    }

    @Override
    public TimelineDocument timelineDocument() {
        return document;
    }

    /** The sequence a timeline's row is part of. */
    public static SequenceDocument documentOf(ClipTimelineContext ctx) {
        return ((SequenceEditorState) ctx.state()).document;
    }
}
