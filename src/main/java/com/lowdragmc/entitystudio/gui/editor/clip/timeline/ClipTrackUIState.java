package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

/**
 * Per-row view state — everything about how a row is displayed that is not in the clip.
 *
 * <p>Photon's {@code TrackUIState}: the base holds only what the host needs, and each editor
 * subclasses it for its own selection, marquee and drag bookkeeping.
 *
 * <p>Selection lives here, not in a global editor state. It was once hoisted into
 * {@code ClipEditorState} so the Details pane could see it, which made every row kind share one
 * selection model and left none of them able to have a marquee. Photon's answer is
 * {@code ctx.inspectProperty(...)}: whoever selects something pushes what to show.
 *
 * <p>Lives in the host, keyed by {@link ClipTrack#key()} rather than by the track object, because a
 * rebuild makes new track records out of the document.
 */
public class ClipTrackUIState {

    /** Whether the expanded row pair is shown. */
    public boolean expanded;

    /** Height of the expanded row pair, dragged by the resize grip at its bottom. */
    public float expandedHeight = ClipTimelineContext.EXPANDED_HEIGHT;
}
