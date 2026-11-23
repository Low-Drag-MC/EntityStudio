package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineState;

/** What the panels of one open sequence share: the document, and the timeline's playhead and snapping. */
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

    /** The preview played to its end starts over from the top; off, it is held on its last moment. The tab's alone. */
    private boolean loopPlayback = true;

    public boolean loopPlayback() {
        return loopPlayback;
    }

    public void setLoopPlayback(boolean loop) {
        this.loopPlayback = loop;
    }

    public static SequenceDocument documentOf(ClipTimelineContext ctx) {
        return ((SequenceEditorState) ctx.state()).document;
    }
}
