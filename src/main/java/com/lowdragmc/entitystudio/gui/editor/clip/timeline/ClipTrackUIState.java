package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

/**
 * Per-row <b>view</b> state — everything about how a row is displayed that is not in the clip.
 *
 * <p>Photon's {@code TrackUIState}: the base holds only what the host needs, and <b>each editor
 * subclasses it</b> for its own selection, marquee and drag bookkeeping
 * ({@code SignalTrackEditor.SignalTrackUIState}, {@code AnimationTrackEditor.AnimationTrackUIState}).
 *
 * <p>⚠️ Selection lives <b>here</b>, not in a global editor state. The first version of this file
 * hoisted it into {@code ClipEditorState} so the Details pane could see it; Photon's answer is
 * {@code ctx.inspectProperty(...)} — whoever selects something pushes what to show. Hoisting it
 * meant every row kind shared one selection model and none of them could have a marquee.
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
