package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;

/**
 * <b>Where the editor's transport leaves the playhead when a run has nowhere left to go.</b>
 *
 * <p>Its own class, rather than two methods on the viewport, so that it can be pinned without a
 * client: both numbers were wrong in a way no arithmetic check would catch, because each was only
 * one section away from right, and what an author saw was the transport behaving as if looping had
 * stopped working. See {@code MontageTransportBoundsTest}.
 */
final class MontageTransportBounds {

    private MontageTransportBounds() {
    }

    /**
     * Where a run that ran out of links began: the start of the section it was in.
     *
     * <p>⚠️ Not zero. A montage is a set of sections an author previews one at a time, and starting
     * over at the top means previewing the second or third stage of a chain is impossible — it
     * plays once and then loops the first stage for ever.
     */
    static float startOfSection(Montage asset, int section) {
        return section >= 0 && section < asset.sectionCount() ? asset.sectionStart(section) : 0f;
    }

    /**
     * Where it leaves the playhead: <b>just inside</b> the end of the section it was in.
     *
     * <p>⚠️⚠️⚠️ Just inside, not on it. A section's end and the next one's start are the same
     * number, so a playhead left exactly there is in the <i>next</i> section, on a frame this run
     * never played — and, far worse, it is a position that ends the instant it is played from. A
     * loop restarted there, ended at once, restarted again, and the whole transport froze on a
     * single frame. The runtime has always backed off by {@code KINDA_SMALL} for this reason
     * ({@code MontageInstance.advance}: "park just inside the last section"); this is the preview
     * agreeing with it.
     *
     * <p>{@code duration} bounds the answer and is what an unknown section falls back to — a
     * playhead past the end is worse than one at it.
     */
    static float endOfSection(Montage asset, int section, float duration) {
        if (section < 0 || section >= asset.sectionCount()) {
            return duration;
        }
        float inside = Math.max(asset.sectionStart(section),
                asset.sectionEnd(section) - MontageInstance.KINDA_SMALL);
        return Math.min(inside, duration);
    }
}
