package com.lowdragmc.entitystudio.core.montage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The asset's derived length, section arithmetic and branching-point table (doc 24 §4.9.1). */
class MontageTest {

    private static final float EPS = 1e-5f;

    private static MontageSlotTrack track(String slot, float... clipLengths) {
        List<MontageSegment> segments = new ArrayList<>();
        float cursor = 0f;
        for (int i = 0; i < clipLengths.length; i++) {
            segments.add(new MontageSegment("clip" + i, cursor, clipLengths[i]));
            cursor += clipLengths[i];
        }
        return new MontageSlotTrack(slot, segments);
    }

    private static Montage montage(
            List<MontageSlotTrack> slots, List<MontageSection> sections, NotifyEvent... notifies) {
        return new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                slots,
                sections,
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                "",
                0,
                notifies);
    }

    @Test
    void lengthIsTheFurthestSegmentEndAcrossEverySlot() {
        Montage montage =
                montage(List.of(track("DefaultSlot", 1f, 1f), track("UpperBody", 0.5f)), Montage.defaultSections());
        assertEquals(2f, montage.length(), EPS);
        assertTrue(montage.isValidSlot("UpperBody"));
        assertFalse(montage.isValidSlot("Missing"));
        assertTrue(montage.hasValidSlotSetup());
    }

    @Test
    void anEmptyMontageHasNoLengthAndNothingToPlay() {
        Montage montage = montage(List.of(new MontageSlotTrack("DefaultSlot")), Montage.defaultSections());
        assertEquals(0f, montage.length(), 0f);
        assertFalse(montage.hasValidSlotSetup());
        assertFalse(montage.isValidSlot("DefaultSlot"));
        assertEquals(0, montage.sectionIndexFromPosition(0f));
    }

    @Test
    void sectionsAreSortedTheFirstIsPinnedToZeroAndLateOnesAreClampedToTheLength() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 2f)),
                List.of(new MontageSection("B", 1f), new MontageSection("A", 0.3f), new MontageSection("C", 5f)));
        assertEquals("A", montage.sectionName(0));
        assertEquals(0f, montage.section(0).time(), 0f);
        assertEquals("B", montage.sectionName(1));
        assertEquals("C", montage.sectionName(2));
        assertEquals(2f, montage.section(2).time(), 0f);
        assertEquals("", montage.sectionName(3));
    }

    @Test
    void aNextThatNamesNothingReadsAsNone() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 2f)),
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 1f, "Gone")));
        assertEquals(1, montage.nextSectionIndex(0));
        assertEquals(-1, montage.nextSectionIndex(1));
        assertFalse(montage.section(1).hasNext());
    }

    @Test
    void positionsMapToSectionsWithTheLastFrameBelongingToTheLastSection() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 2f)), List.of(new MontageSection("A", 0f), new MontageSection("B", 1f)));
        assertEquals(0, montage.sectionIndexFromPosition(0f));
        assertEquals(0, montage.sectionIndexFromPosition(0.5f));
        assertEquals(1, montage.sectionIndexFromPosition(1f));
        assertEquals(1, montage.sectionIndexFromPosition(2f)); // == length: inclusive
        assertEquals(-1, montage.sectionIndexFromPosition(2.5f));
        assertEquals(-1, montage.sectionIndexFromPosition(-0.1f));

        assertEquals(0.5f, montage.positionInSection(1, 1.5f), EPS);
        assertEquals(1.5f, montage.calculatePos(1, 0.5f), EPS);
        assertEquals(0f, montage.sectionStart(0), 0f);
        assertEquals(1f, montage.sectionEnd(0), 0f);
        assertEquals(1f, montage.sectionStart(1), 0f);
        assertEquals(2f, montage.sectionEnd(1), 0f);
        assertEquals(1f, montage.sectionLength(1), EPS);
        assertEquals(1, montage.sectionIndex("B"));
        assertEquals(-1, montage.sectionIndex("Z"));
        assertTrue(montage.isValidSectionName("A"));
    }

    /**
     * ⚠️ A <b>state</b> past the end is pulled back far enough for the whole window to fit, not
     * pinned to the end with its duration cut to nothing. A window of no duration is a point: it
     * fires BEGIN and never END, so an author's damage window would silently become one that never
     * closes — worse than one that moved. A point has no span and simply lands on the end.
     */
    @Test
    void notifiesAreClampedToTheLengthAndSortedByTimeThenTrack() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 1f)),
                Montage.defaultSections(),
                TestNotifies.point(0.5f, "late").withTrack(1),
                TestNotifies.state(0.8f, 0.6f, "window"),
                TestNotifies.point(0.5f, "early").withTrack(0),
                TestNotifies.point(3f, "beyond"));
        assertEquals("window", montage.notify(0).label());
        assertEquals(0.4f, montage.notify(0).time(), EPS, "0.8 → 1 − 0.6: the whole span still fits");
        assertEquals(0.6f, montage.notify(0).duration(), EPS, "and it is still a window");
        assertEquals("early", montage.notify(1).label());
        assertEquals("late", montage.notify(2).label(), "same time, higher track: second");
        assertEquals("beyond", montage.notify(3).label());
        assertEquals(1f, montage.notify(3).time(), 0f, "a point has no span to make room for");
        assertEquals(0f, montage.notify(3).duration(), 0f);
    }

    /** A window longer than the montage is all of it, from 0 — there is nowhere further back to go. */
    @Test
    void aWindowLongerThanTheMontageBecomesTheWholeMontage() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 1f)), Montage.defaultSections(), TestNotifies.state(0.8f, 5f, "window"));
        assertEquals(0f, montage.notify(0).time(), 0f);
        assertEquals(1f, montage.notify(0).duration(), EPS);
    }

    @Test
    void branchingPointsGetOneMarkerPerEdgeSortedByTime() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 1f)),
                Montage.defaultSections(),
                TestNotifies.state(0.5f, 0.3f, "DamageWindow").withTickType(NotifyTickType.BRANCHING_POINT),
                TestNotifies.point(0.2f, "Swing").withTickType(NotifyTickType.BRANCHING_POINT),
                TestNotifies.point(0.1f, "Queued"));
        assertEquals(0.2f, montage.branchingPoint(0).triggerTime(), 0f);
        assertTrue(montage.branchingPoint(0).begin());
        assertEquals(0.5f, montage.branchingPoint(1).triggerTime(), 0f);
        assertEquals(0.8f, montage.branchingPoint(2).triggerTime(), EPS);
        assertFalse(montage.branchingPoint(2).begin());
        // exactly three: the queued notify at 0.1 is not one of them
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> montage.branchingPoint(3));
        assertEquals(
                montage.branchingPoint(1).notifyIndex(),
                montage.branchingPoint(2).notifyIndex());
        assertArrayEquals(new int[] {montage.branchingPoint(1).notifyIndex()}, montage.branchingStateNotifyIndices());
    }

    @Test
    void theFirstBranchingPointIsFoundOnAHalfOpenIntervalEitherWay() {
        Montage montage = montage(
                List.of(track("DefaultSlot", 1f)),
                Montage.defaultSections(),
                TestNotifies.state(0.5f, 0.3f, "window").withTickType(NotifyTickType.BRANCHING_POINT),
                TestNotifies.point(0.2f, "point").withTickType(NotifyTickType.BRANCHING_POINT));
        assertEquals(0, montage.findFirstBranchingPoint(0f, 0.6f)); // 0.2 first
        assertEquals(1, montage.findFirstBranchingPoint(0.2f, 0.6f)); // start exclusive → 0.5
        assertEquals(1, montage.findFirstBranchingPoint(0.3f, 0.5f)); // end inclusive
        assertEquals(-1, montage.findFirstBranchingPoint(0.81f, 1f));
        assertEquals(2, montage.findFirstBranchingPoint(0.9f, 0.6f)); // backward: 0.8 end marker
        assertEquals(-1, montage.findFirstBranchingPoint(0.9f, 0.85f));
        assertEquals(1, montage.findFirstBranchingPoint(0.6f, 0.5f)); // backward end inclusive
        assertEquals(-1, montage.findFirstBranchingPoint(0.5f, 0.5f));
    }

    @Test
    void duplicateSlotsAndSectionsAreRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> montage(List.of(track("DefaultSlot", 1f), track("DefaultSlot", 1f)), Montage.defaultSections()));
        assertThrows(
                IllegalArgumentException.class,
                () -> montage(
                        List.of(track("DefaultSlot", 1f)),
                        List.of(new MontageSection("A", 0f), new MontageSection("A", 0.5f))));
    }

    @Test
    void defaultsAreUnreals() {
        Montage montage = new Montage(
                "m",
                null,
                List.of(),
                Montage.defaultSections(),
                null,
                null,
                Float.NaN,
                true,
                null,
                -3,
                Clip.NO_NOTIFIES);
        assertEquals(Montage.DEFAULT_GROUP, montage.group());
        assertEquals(MontageBlend.DEFAULT, montage.blendIn());
        assertEquals(0.25f, montage.blendOut().time(), 0f);
        assertEquals(AlphaBlendOption.HERMITE_CUBIC, montage.blendOut().option());
        assertEquals(-1f, montage.blendOutTriggerTime(), 0f);
        assertTrue(montage.enableAutoBlendOut());
        assertEquals("", montage.syncGroup());
        assertEquals(0, montage.syncSlotIndex());
        assertEquals("Default", montage.sectionName(0));
    }
}
