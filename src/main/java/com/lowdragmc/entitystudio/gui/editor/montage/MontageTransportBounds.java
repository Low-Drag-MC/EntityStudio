package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;

/**
 * Where the editor's transport leaves the playhead when a run has nowhere left to go.
 *
 * <p>Its own class, rather than two methods on the viewport, so that it can be pinned without a
 * client ({@code MontageTransportBoundsTest}): both numbers were once wrong by one section, which no
 * arithmetic check catches and which looked to an author like looping had stopped working.
 */
final class MontageTransportBounds {

    private MontageTransportBounds() {}

    /**
     * Where a run that ran out of links began: the start of the section it was in.
     *
     * <p>Not zero. A montage is a set of sections an author previews one at a time; starting over at
     * the top makes previewing the second or third stage of a chain impossible — it plays once and
     * then loops the first stage for ever.
     */
    static float startOfSection(Montage asset, int section) {
        return section >= 0 && section < asset.sectionCount() ? asset.sectionStart(section) : 0f;
    }

    /**
     * Where it leaves the playhead: just inside the end of the section it was in.
     *
     * <p>Must not be on it. A section's end and the next one's start are the same number, so a
     * playhead left exactly there is in the next section, on a frame this run never played, and at a
     * position that ends the instant it is played from: a loop restarted there, ended at once,
     * restarted again, and the transport froze on a single frame. The runtime backs off by
     * {@code KINDA_SMALL} for the same reason ({@code MontageInstance.advance}); this agrees with it.
     *
     * <p>{@code duration} bounds the answer and is what an unknown section falls back to — a
     * playhead past the end is worse than one at it.
     */
    static float endOfSection(Montage asset, int section, float duration) {
        if (section < 0 || section >= asset.sectionCount()) {
            return duration;
        }
        float inside = Math.max(asset.sectionStart(section), asset.sectionEnd(section) - MontageInstance.KINDA_SMALL);
        return Math.min(inside, duration);
    }
}
