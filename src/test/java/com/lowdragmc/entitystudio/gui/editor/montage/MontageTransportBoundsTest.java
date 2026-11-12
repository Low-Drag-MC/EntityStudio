package com.lowdragmc.entitystudio.gui.editor.montage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Where the montage editor's transport leaves the playhead when a run has nowhere left to go.</b>
 *
 * <p>Two numbers, and both were wrong in a way that no arithmetic check would have caught, because
 * each was only one section away from right:
 *
 * <ul>
 *   <li>A run that ends parks at the end of <b>the section it was in</b>, not at the end of the
 *       montage. Playing the second of three unlinked sections and being thrown to the third's last
 *       frame shows an author a pose the game will never hold.</li>
 *   <li>It parks <b>just inside</b> that end. A section's end and the next one's start are the same
 *       number, so a playhead left exactly on it is in the next section — and, far worse, is a
 *       position that ends the instant it is played from. Looping then restarted, ended
 *       immediately, and restarted again: the whole transport froze on one frame, which is what
 *       the report of looping being wholly broken, frozen on the frame between two sections, was.</li>
 * </ul>
 *
 * <p>The runtime has always parked just inside for the same reason
 * ({@code MontageInstance.advance}, "park just inside the last section"); this is the preview
 * agreeing with it.
 */
class MontageTransportBoundsTest {

    /** Three one-second sections, none of them linked — the shape the report describes. */
    private static Montage threeUnlinkedSections() {
        return new Montage(
                "chain",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment("clip", 0f, 3f)))),
                List.of(new MontageSection("1", 0f), new MontageSection("2", 1f), new MontageSection("3", 2f)),
                null,
                null,
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }

    @Test
    void aRunThatEndsParksJustInsideTheSectionItWasIn() {
        Montage asset = threeUnlinkedSections();
        float duration = 3f;

        for (int section = 0; section < 3; section++) {
            float parked = MontageTransportBounds.endOfSection(asset, section, duration);
            float end = asset.sectionEnd(section);
            assertTrue(parked < end, "section " + section + " parked on its own boundary: " + parked);
            assertEquals(end - MontageInstance.KINDA_SMALL, parked, 1e-6f, "and not merely somewhere before it");
            // ⚠️ The point of "just inside": the position still belongs to the section that ran, so
            // playing from it plays that section rather than ending at once.
            assertEquals(
                    section,
                    asset.sectionIndexFromPosition(parked),
                    "parked in the next section, which is the whole bug");
        }
    }

    @Test
    void aLoopComesBackToTheStartOfTheSectionThatRan() {
        Montage asset = threeUnlinkedSections();
        for (int section = 0; section < 3; section++) {
            assertEquals(
                    asset.sectionStart(section),
                    MontageTransportBounds.startOfSection(asset, section),
                    1e-6f,
                    "looping section " + section + " restarted somewhere else");
        }
        // ⚠️ Not zero for every section — which is what it used to be, and why previewing the
        // second or third stage of a chain played it once and then looped the first for ever
        assertTrue(MontageTransportBounds.startOfSection(asset, 2) > 0f);
    }

    @Test
    void aRunWithNoSectionToNameFallsBackToTheWholeAsset() {
        Montage asset = threeUnlinkedSections();
        assertEquals(3f, MontageTransportBounds.endOfSection(asset, -1, 3f), 1e-6f);
        assertEquals(3f, MontageTransportBounds.endOfSection(asset, 99, 3f), 1e-6f);
        assertEquals(0f, MontageTransportBounds.startOfSection(asset, -1), 1e-6f);
    }
}
