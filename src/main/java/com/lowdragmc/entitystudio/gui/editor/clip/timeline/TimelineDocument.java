package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

/**
 * What a {@link TimelineView} needs of the document behind it: how long it is, and a number that
 * changes whenever it does. The clip document and the montage document are both one of these.
 */
public interface TimelineDocument {

    /** Seconds; the ruler's end and the playhead's ceiling. */
    float duration();

    /** Bumped on every edit; what "did anything change" compares. */
    int version();
}
