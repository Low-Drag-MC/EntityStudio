package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The montage document's Persona rules: packed segments, pinned sections, relinking renames. */
class MontageDocumentTest {

    private static final float EPS = 1e-5f;

    @Test
    void anEmptyDocumentHasOneSlotOneSectionAndNoLength() {
        MontageDocument doc = MontageDocument.empty("m");
        assertEquals(1, doc.slots().size());
        assertEquals(MontageSlotTrack.DEFAULT_SLOT, doc.slots().get(0).name());
        assertEquals(1, doc.sections().size());
        assertEquals(Montage.DEFAULT_SECTION, doc.sections().get(0).name());
        assertEquals(0f, doc.duration(), 0f);
        assertFalse(doc.toAsset().hasValidSlotSetup());
        assertEquals(MontageSlotTrack.DEFAULT_SLOT, doc.previewSlot());
    }

    @Test
    void segmentsPackFromZeroInStartOrderAndTheLengthFollows() {
        MontageDocument doc = MontageDocument.empty("m");
        MontageDocument.Slot slot = doc.slots().get(0);
        MontageDocument.Segment a = doc.addSegment(slot, "a", 1f, 5f);     // asked for 5, lands at 0
        assertEquals(0f, a.startPos(), 0f);
        assertEquals(1f, doc.duration(), EPS);
        MontageDocument.Segment b = doc.addSegment(slot, "b", 0.5f, 0.2f); // asked for 0.2: sorts after a's 0, packs to a's end
        assertEquals(0f, a.startPos(), 0f);
        assertEquals(1f, b.startPos(), EPS);
        assertEquals(1.5f, doc.duration(), EPS);

        doc.moveSegment(a, 10f);                                         // drag past the neighbour: reordered
        assertEquals(0f, b.startPos(), 0f);
        assertEquals(0.5f, a.startPos(), EPS);
        assertEquals(List.of(b, a), slot.segments());
        doc.moveSegment(a, -0.3f);                                       // and back, dragged left of the first
        assertEquals(List.of(a, b), slot.segments());
        assertEquals(0f, a.startPos(), 0f);
        assertEquals(1f, b.startPos(), EPS);

        assertTrue(doc.removeSegment(a));
        assertEquals(0f, b.startPos(), 0f);
        assertEquals(0.5f, doc.duration(), EPS);
    }

    @Test
    void segmentRangeRateAndLoopsRepackTheTrack() {
        MontageDocument doc = MontageDocument.empty("m");
        MontageDocument.Slot slot = doc.slots().get(0);
        MontageDocument.Segment a = doc.addSegment(slot, "a", 2f, 0f);
        MontageDocument.Segment b = doc.addSegment(slot, "b", 1f, 9f);
        assertEquals(2f, b.startPos(), EPS);
        assertTrue(doc.setSegmentRange(a, 0.5f, 1.5f));
        assertEquals(1f, b.startPos(), EPS);
        doc.setSegmentPlayRate(a, 2f);
        assertEquals(0.5f, b.startPos(), EPS);
        doc.setSegmentLoopCount(a, 4);
        assertEquals(2f, b.startPos(), EPS);
        assertFalse(doc.setSegmentRange(a, 1f, 1f));                     // an empty range is refused
        doc.resetSegmentLength(a, 2f);
        assertEquals(0f, a.animStart(), 0f);
        assertEquals(2f, a.animEnd(), 0f);
        assertEquals(4f, b.startPos(), EPS);                              // 4 laps of 2 s at rate 2
    }

    @Test
    void sectionsStaySortedTheFirstPinnedAndNamesUnique() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        MontageDocument.Section b = doc.addSection(null, 1.5f);
        assertEquals("Section2", b.name());
        assertEquals("Section2", doc.sections().get(0).next());          // the previous one got linked to it
        MontageDocument.Section c = doc.addSection("Section2", 0.5f);   // taken: uniquified
        assertEquals("Section2 2", c.name());
        assertEquals(List.of("Default", "Section2 2", "Section2"),
                doc.sections().stream().map(MontageDocument.Section::name).toList());

        doc.moveSection(doc.sections().get(0), 1f);                     // the first does not move
        assertEquals(0f, doc.sections().get(0).time(), 0f);
        doc.moveSection(c, 1.8f);
        assertEquals(List.of("Default", "Section2", "Section2 2"),
                doc.sections().stream().map(MontageDocument.Section::name).toList());
        doc.moveSection(c, 9f);                                          // clamped to the length
        assertEquals(2f, c.time(), 0f);
    }

    @Test
    void deletingASectionUnlinksItAndTheLastOneCannotGo() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        MontageDocument.Section first = doc.sections().get(0);
        MontageDocument.Section second = doc.addSection("B", 1f);
        doc.setSectionNext(second, "B");
        assertEquals("B", first.next());
        assertTrue(doc.removeSection(second));
        assertEquals("", first.next());
        assertFalse(doc.removeSection(first));
        assertEquals(1, doc.sections().size());

        // deleting the first pins the next one to 0
        MontageDocument.Section c = doc.addSection("C", 1f);
        assertTrue(doc.removeSection(first));
        assertSame(c, doc.sections().get(0));
        assertEquals(0f, c.time(), 0f);
    }

    @Test
    void renamingASectionRelinksEverythingThatPointedAtIt() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        MontageDocument.Section loop = doc.addSection("Loop", 1f);
        doc.setSectionNext(loop, "Loop");
        assertEquals("Loop", doc.sections().get(0).next());
        assertTrue(doc.renameSection(loop, "Cycle"));
        assertEquals("Cycle", doc.sections().get(0).next());
        assertEquals("Cycle", loop.next());
        assertFalse(doc.renameSection(loop, "Default"));                  // taken
        assertFalse(doc.renameSection(loop, ""));
        assertFalse(doc.setSectionNext(loop, "Nowhere"));
        assertTrue(doc.setSectionNext(loop, ""));
        assertFalse(loop.hasNext());
    }

    @Test
    void theBulkLinkActionsAreCreateDefaultAndClear() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 3f, 0f);
        doc.addSection("B", 1f);
        doc.addSection("C", 2f);
        doc.clearSectionLinks();
        for (MontageDocument.Section section : doc.sections()) {
            assertFalse(section.hasNext());
        }
        doc.linkSectionsInOrder();
        assertEquals("B", doc.sections().get(0).next());
        assertEquals("C", doc.sections().get(1).next());
        assertFalse(doc.sections().get(2).hasNext());
    }

    /**
     * ⚠️ Clamped when the length changes, not on the way to disk. The asset's constructor clamps
     * too — it must — but that is only reached by Save, so a montage whose segments got shorter
     * showed a section past its own end and then silently rewrote it the moment it was saved.
     *
     * <p>⚠️ And a <b>state</b> is pulled back <b>whole</b> rather than pinned to the end with its
     * duration cut to nothing: a window with no duration is a point, which fires BEGIN and never
     * END, so the author's damage window would silently become one that never closes.
     */
    @Test
    void shorteningTheMontagePullsSectionsAndNotifiesBackWithIt() {
        MontageDocument doc = MontageDocument.empty("m");
        MontageDocument.Slot slot = doc.slots().get(0);
        MontageDocument.Segment segment = doc.addSegment(slot, "a", 2f, 0f);
        MontageDocument.Section late = doc.addSection("Late", 1.5f);
        var notify = doc.addNotify(1.8f, 0, new com.lowdragmc.entitystudio.core.notify.TestNotifies.NamedState("hit"));
        doc.setNotifyDuration(notify, 0.2f);

        doc.setSegmentRange(segment, 0f, 1f);                    // the montage is now 1 s long
        assertEquals(1f, doc.duration(), EPS);
        assertEquals(1f, late.time(), EPS);
        assertEquals(0.8f, notify.time(), EPS, "back far enough for the whole window to fit");
        assertEquals(0.2f, notify.duration(), EPS, "and it is still a window");
        // and what the asset says is what the document showed
        assertEquals(1f, doc.toAsset().section(1).time(), EPS);
        assertEquals(0.8f, doc.toAsset().notify(0).time(), EPS);
        assertEquals(0.2f, doc.toAsset().notify(0).duration(), EPS);

        // a window longer than the whole montage is all that is left of it, from 0
        doc.setNotifyDuration(notify, 5f);
        doc.setSegmentRange(segment, 0f, 0.5f);
        assertEquals(0f, notify.time(), EPS);
        assertEquals(0.5f, notify.duration(), EPS);
    }

    /**
     * ⚠️ The section BEFORE the new one in time. The list is kept sorted, so linking "the last
     * element" links the latest section — and playback reaching the end of the montage jumps
     * backwards into the newly inserted one.
     */
    @Test
    void insertingASectionLinksTheOneBeforeItNotTheLastOne() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        MontageDocument.Section second = doc.addSection("B", 1.5f);
        assertEquals("B", doc.sections().get(0).next());
        MontageDocument.Section middle = doc.addSection("C", 0.5f);
        assertEquals(List.of("Default", "C", "B"),
                doc.sections().stream().map(MontageDocument.Section::name).toList());
        // Default already led to B, so it keeps that; C is what the new one hangs off nothing
        assertEquals("B", doc.sections().get(0).next());
        assertFalse(middle.hasNext());
        assertFalse(second.hasNext());

        // and with an unlinked neighbour, the neighbour is what gets linked
        doc.clearSectionLinks();
        MontageDocument.Section last = doc.addSection("D", 1.8f);
        assertEquals("D", second.next());
        assertFalse(last.hasNext());
    }

    @Test
    void theBulkLinkActionsDoNothingWhenThereIsNothingToDo() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        doc.addSection("B", 1f);
        doc.linkSectionsInOrder();
        int version = doc.version();
        doc.linkSectionsInOrder();
        assertEquals(version, doc.version(), "already linked in order");
        doc.clearSectionLinks();
        version = doc.version();
        doc.clearSectionLinks();
        assertEquals(version, doc.version(), "already unlinked");
    }

    @Test
    void slotsAreAddedRenamedDuplicatedAndNeverAllRemoved() {
        MontageDocument doc = MontageDocument.empty("m");
        MontageDocument.Slot first = doc.slots().get(0);
        MontageDocument.Slot second = doc.addSlot(null);
        assertEquals("Slot", second.name());
        assertEquals("Slot 2", doc.addSlot("Slot").name());
        assertTrue(doc.renameSlot(second, "UpperBody"));
        assertFalse(doc.renameSlot(second, "DefaultSlot"));
        doc.setPreviewSlot("UpperBody");
        assertTrue(doc.renameSlot(second, "Arms"));
        assertEquals("Arms", doc.previewSlot());                          // the preview slot follows a rename
        doc.addSegment(second, "a", 1f, 0f);
        MontageDocument.Slot copy = doc.duplicateSlot(second);
        assertEquals("Arms Copy", copy.name());
        assertEquals(1, copy.segments().size());
        assertNotSame(second.segments().get(0), copy.segments().get(0));
        assertTrue(doc.removeSlot(copy));
        assertTrue(doc.removeSlot(second));
        assertTrue(doc.removeSlot(doc.slots().get(1)));
        assertFalse(doc.removeSlot(first));
        assertEquals("DefaultSlot", doc.previewSlot());                   // back to the first when the named one is gone
    }

    @Test
    void theAssetIsCachedByVersionAndCarriesEverything() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.setName("Attack");
        doc.setGroup("Combat");
        doc.setBlendIn(new MontageBlend(0.1f, AlphaBlendOption.EXP_OUT, ""));
        // ⚠️ These three used to be left at their defaults, and the asset's constructor takes them
        // as three of eleven positional arguments — a default asserted against a default says
        // nothing about which parameter the value went into, or whether it went in at all
        doc.setBlendOut(new MontageBlend(0.4f, AlphaBlendOption.CUBIC, "UpperBodyProfile"));
        doc.setSyncGroup("Combo");
        doc.setBlendOutTriggerTime(0.3f);
        doc.setAutoBlendOut(false);
        doc.addSegment(doc.slots().get(0), "swing", 1f, 0f);
        doc.addSection("B", 0.5f);
        doc.addNotify(0.2f, 1, new com.lowdragmc.entitystudio.core.notify.TestNotifies.Named("hit"));
        Montage once = doc.toAsset();
        assertSame(once, doc.toAsset());
        assertEquals("Attack", once.name());
        assertEquals("Combat", once.group());
        assertEquals(0.1f, once.blendIn().time(), 0f);
        assertEquals(AlphaBlendOption.EXP_OUT, once.blendIn().option());
        assertEquals(0.4f, once.blendOut().time(), 0f);
        assertEquals(AlphaBlendOption.CUBIC, once.blendOut().option());
        assertEquals("UpperBodyProfile", once.blendOut().blendProfile());
        assertEquals("Combo", once.syncGroup());
        // syncSlotIndex has no setter of its own; it is carried by fromAsset/toAsset and asserted
        // by anAssetRoundTripsThroughTheDocument
        assertEquals(0.3f, once.blendOutTriggerTime(), 0f);
        assertFalse(once.enableAutoBlendOut());
        assertEquals(1f, once.length(), EPS);
        assertEquals("B", once.sectionName(1));
        assertEquals("B", once.section(0).next());
        assertEquals(1, once.notifyCount());
        assertEquals(1, once.notify(0).track());
        doc.setSyncGroup("g");
        assertNotSame(once, doc.toAsset());
    }

    /**
     * ⚠️ {@code restore} assigns twelve fields one by one, and a snapshot goes out through the file
     * tag and back — so a field the codec drops, or one {@code restore} forgets, is an undo that
     * quietly loses a setting. Every one is set to something that is <b>not</b> its default before
     * the snapshot and to something else afterwards: a field left at its default is "restored"
     * correctly by an assignment that never happens.
     */
    @Test
    void aSnapshotRestoresInPlaceAndTheFileTagCarriesTheEditorSegment() {
        // opened from an asset, because syncSlotIndex has no setter and this is the only way an
        // author's document arrives carrying one
        MontageDocument doc = MontageDocument.fromAsset(new Montage("Attack", "Combat",
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("swing", 0f, 1f)))),
                Montage.defaultSections(),
                new MontageBlend(0.1f, AlphaBlendOption.EXP_OUT, "InProfile"),
                new MontageBlend(0.4f, AlphaBlendOption.CUBIC, "OutProfile"),
                0.3f, false, "Combo", 2,
                new NotifyEvent[]{com.lowdragmc.entitystudio.core.notify.TestNotifies.point(0.2f, "hit")}));
        doc.setPreviewSubject(PreviewSubject.prefab("entitystudio:hfman"));
        doc.setPreviewSkeletonRef("rig");
        doc.addNotifyTrack();
        doc.addNotifyTrack();
        doc.setPreviewSlot("DefaultSlot");
        CompoundTag snapshot = doc.snapshot();
        int version = doc.version();

        // every field moved off what the snapshot holds — through a restore of its own for the
        // ones the panels have no setter for, which is what an undo past this point would do
        doc.restore(MontageDocument.empty("Something Else").snapshot());
        doc.addSection("B", 0.5f);
        assertEquals("Something Else", doc.name());
        assertEquals(MontageBlend.DEFAULT, doc.blendOut());
        assertEquals("", doc.syncGroup());
        assertEquals(0, doc.syncSlotIndex());
        assertEquals(0, doc.notifies().size());
        assertEquals(2, doc.sections().size());

        doc.restore(snapshot);

        assertEquals(1, doc.sections().size());
        assertEquals(1, doc.slots().get(0).segments().size());
        assertEquals("Attack", doc.name());
        assertEquals("Combat", doc.group());
        assertEquals(new MontageBlend(0.1f, AlphaBlendOption.EXP_OUT, "InProfile"), doc.blendIn());
        assertEquals(new MontageBlend(0.4f, AlphaBlendOption.CUBIC, "OutProfile"), doc.blendOut());
        assertEquals(0.3f, doc.blendOutTriggerTime(), 0f);
        assertFalse(doc.autoBlendOut());
        assertEquals("Combo", doc.syncGroup());
        assertEquals(2, doc.syncSlotIndex());
        assertEquals(1, doc.notifies().size());
        assertEquals("hit", doc.notifies().get(0).label());
        assertEquals(3, doc.notifyTrackCount(), "the two added tracks came back with the snapshot");
        assertEquals(PreviewSubject.prefab("entitystudio:hfman"), doc.previewSubject());
        assertEquals("rig", doc.previewSkeletonRef());
        assertEquals("DefaultSlot", doc.previewSlot());
        assertNotEquals(version, doc.version());

        MontageDocument reopened = MontageDocument.fromFileTag(doc.toFileTag());
        assertEquals(PreviewSubject.prefab("entitystudio:hfman"), reopened.previewSubject());
        assertEquals("rig", reopened.previewSkeletonRef());
        assertEquals(3, reopened.notifyTrackCount());
        assertEquals("DefaultSlot", reopened.previewSlot());
        assertEquals(1f, reopened.duration(), EPS);
    }

    @Test
    void anAssetRoundTripsThroughTheDocument() {
        // ⚠️ blendOut, syncGroup and syncSlotIndex non-default on the way in: at their defaults the
        // document could drop them entirely and this would still be green
        Montage montage = new Montage("m", "G",
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("a", 0f, 0.2f, 1f, -1f, 2))),
                        new MontageSlotTrack("Face")),
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 1f, "B")),
                new MontageBlend(0.5f), new MontageBlend(0.75f, AlphaBlendOption.EXP_IN, "Profile"),
                0.2f, false, "Combo", 3,
                new NotifyEvent[]{com.lowdragmc.entitystudio.core.notify.TestNotifies.state(0.1f, 0.3f, "w")});
        MontageDocument doc = MontageDocument.fromAsset(montage);
        Montage back = doc.toAsset();
        assertEquals(montage.length(), back.length(), EPS);
        assertEquals(montage.slotTrack(0), back.slotTrack(0));
        assertEquals(montage.slotTrack(1), back.slotTrack(1));
        assertEquals(montage.section(1), back.section(1));
        assertEquals(0.5f, back.blendIn().time(), 0f);
        assertEquals(montage.blendOut(), back.blendOut());
        assertEquals(0.2f, back.blendOutTriggerTime(), 0f);
        assertFalse(back.enableAutoBlendOut());
        assertEquals("Combo", back.syncGroup());
        assertEquals(3, back.syncSlotIndex());
        assertEquals("w", back.notify(0).label());
        assertEquals(0.3f, back.notify(0).duration(), EPS);
    }

    @Test
    void openingWithoutARigGuessesQuietly() {
        MontageDocument doc = MontageDocument.empty("m");
        int version = doc.version();
        doc.setPreviewIfUnset(PreviewSubject.source("model"), "rig");
        assertEquals(version, doc.version());                            // not an edit
        assertEquals(PreviewSubject.source("model"), doc.previewSubject());
        assertEquals("rig", doc.previewSkeletonRef());
        doc.setPreviewIfUnset(PreviewSubject.source("other"), "other");
        assertEquals(PreviewSubject.source("model"), doc.previewSubject());   // only when unset
        assertEquals("rig", doc.previewSkeletonRef());
    }

    /** A montage's own notify track: empty until something is placed on it, then as authored. */
    @Test
    void aFreshDocumentHasNoNotifiesAndKeepsTheOnesAdded() {
        MontageDocument doc = MontageDocument.empty("m");
        assertEquals(0, doc.notifies().size());
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        doc.addNotify(0.2f, 0, new com.lowdragmc.entitystudio.core.notify.TestNotifies.Named("hit"));
        doc.addNotify(1.2f, 0, new com.lowdragmc.entitystudio.core.notify.TestNotifies.Named("recover"));
        // ⚠️ Where and what, not only how many: a document that ignored the time and the instance
        // and inserted two defaults would answer 2 as happily
        assertEquals(2, doc.notifies().size());
        assertEquals("hit", doc.notifies().get(0).label());
        assertEquals(0.2f, doc.notifies().get(0).time(), EPS);
        assertEquals("recover", doc.notifies().get(1).label());
        assertEquals(1.2f, doc.notifies().get(1).time(), EPS);
    }

    /**
     * The door every in-place notify edit goes through — a gizmo drag on an effect notify, and every
     * row of the Details pane. The notify object has already changed by then; all the document has
     * to do is count it, and the preview watches the version to know it must re-read.
     */
    @Test
    void tellingTheDocumentANotifyWasEditedIsAnEdit() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        doc.addNotify(0.2f, 0, new com.lowdragmc.entitystudio.core.notify.TestNotifies.Named("hit"));
        int version = doc.version();

        doc.notifyEdited();

        assertNotEquals(version, doc.version());
    }

    // ------------------------------------------------------------------ the montage's own curves

    /**
     * A montage carries named curves of its own, edited with the clip editor's curve box and written
     * into the asset — {@code UAnimMontage} inherits {@code RawCurveData} from
     * {@code UAnimSequenceBase}, which is what makes its own timeline the place to author them.
     */
    @Test
    void curvesAreAuthoredOnTheDocumentAndReachTheAsset() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        assertEquals(0, doc.toAsset().curveCount());

        var curve = doc.addCurve("Hit", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);
        doc.insertKey(curve, 0.5f, new float[]{1f});
        doc.insertKey(curve, 1.5f, new float[]{3f});

        Montage asset = doc.toAsset();
        assertEquals(1, asset.curveCount());
        assertEquals("Hit", asset.curve(0).name());
        assertEquals(2, asset.curve(0).keyCount());
        assertEquals(2f, doc.sampleCurve(curve, 1.0f), EPS, "and it samples the way a clip's does");
    }

    /** ⚠️ A row with no keys is not a curve — the rule a channel with no keys already obeys. */
    @Test
    void anEmptyCurveIsNotWrittenIntoTheAsset() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        doc.addCurve("Empty", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);

        assertEquals(1, doc.curves().size(), "the row stays: an author has just added it");
        assertEquals(0, doc.toAsset().curveCount());
    }

    /** Editing a curve is an edit: the version moves, so the preview and the dirty flag both notice. */
    @Test
    void aCurveEditBumpsTheVersion() {
        MontageDocument doc = MontageDocument.empty("m");
        var curve = doc.addCurve("Hit", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);
        int version = doc.version();

        doc.insertKey(curve, 0.5f, new float[]{1f});

        assertNotEquals(version, doc.version());
    }

    /** They travel in the file and back out of it, and through the in-place restore an undo uses. */
    @Test
    void curvesSurviveSaveAndRestore() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        var curve = doc.addCurve("Hit", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);
        doc.insertKey(curve, 0.5f, new float[]{2f});
        CompoundTag saved = doc.toFileTag();

        MontageDocument reopened = MontageDocument.fromFileTag(saved);
        assertEquals(1, reopened.curves().size());
        assertEquals("Hit", reopened.curves().get(0).name());
        assertEquals(2f, reopened.sampleCurve(reopened.curves().get(0), 0.5f), EPS);

        // ⚠️ Restoring INTO a document that already has curves of its own, which is the shape an
        // undo has: going back to a state with fewer of them. Restoring into an empty document would
        // pass without the clear, and the first thing anyone undoes is the curve they just added.
        MontageDocument live = MontageDocument.empty("m");
        var stale = live.addCurve("Stale", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);
        live.insertKey(stale, 0.25f, new float[]{9f});
        live.restore(saved);
        assertEquals(1, live.curves().size());
        assertEquals("Hit", live.curves().get(0).name());
        assertEquals(2f, live.sampleCurve(live.curves().get(0), 0.5f), EPS);
    }

    /**
     * ⚠️ A montage's length is its segments', and a curve keyed past the last one does NOT stretch
     * it — {@code UAnimMontage::CalculateSequenceLength} counts animation, not curves, and the
     * playhead never reaches such a key. Pinned because {@link ClipDocument} does the opposite (a
     * clip's own curve does extend it), so "which one is it" has to be written down somewhere.
     */
    @Test
    void aCurveKeyedPastTheLastSegmentDoesNotStretchTheMontage() {
        MontageDocument doc = MontageDocument.empty("m");
        doc.addSegment(doc.slots().get(0), "a", 2f, 0f);
        var curve = doc.addCurve("Hit", com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR);
        doc.insertKey(curve, 5f, new float[]{1f});

        assertEquals(2f, doc.duration(), EPS);
        assertEquals(2f, doc.toAsset().length(), EPS);
    }

    /**
     * {@code CUSTOM} is offered with the rest now that a montage's blend carries the
     * {@link com.lowdragmc.entitystudio.core.blend.BlendCurve} it follows (Unreal's {@code CustomCurve} on
     * {@code FAlphaBlendArgs}) — it used to be left out, when picking it would have silently meant linear.
     */
    @Test
    void theMontagesBlendOptionMenuOffersEveryOptionCustomIncluded() {
        var offered = MontageDocument.blendOptionNames();
        assertEquals(AlphaBlendOption.values().length, offered.size());
        assertTrue(offered.contains(AlphaBlendOption.CUSTOM.name()));
        assertTrue(offered.contains(AlphaBlendOption.HERMITE_CUBIC.name()), "and the rest are there");
    }

    /** The drawn curve is part of the blend the document hands the asset, whichever blend it is. */
    @Test
    void aBlendsDrawnCurveReachesTheAsset() {
        MontageDocument doc = MontageDocument.empty("Curved");
        var drawn = new com.lowdragmc.entitystudio.core.blend.BlendCurve(
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR, new float[]{0f, 0.25f, 1f},
                new float[]{0f, 0.8f, 1f});
        doc.setBlendOut(doc.blendOut().withOption(AlphaBlendOption.CUSTOM).withCustomCurve(drawn));
        assertEquals(drawn, doc.toAsset().blendOut().customCurve());
        assertEquals(AlphaBlendOption.CUSTOM, doc.toAsset().blendOut().option());
        assertTrue(doc.toAsset().blendIn().customCurve().isLinearRamp(), "the blend in kept its own");
    }
}
