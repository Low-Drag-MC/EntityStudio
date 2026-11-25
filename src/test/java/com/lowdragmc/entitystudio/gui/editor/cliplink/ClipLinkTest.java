package com.lowdragmc.entitystudio.gui.editor.cliplink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a clip and its sequence keep of each other (doc 70 §13.14): each side written into an editor segment and read
 * back, a link holding only while both name each other, and the names a link's new files are given.
 */
class ClipLinkTest {

    private static final String CLIP = "file(./ldlib2/assets/ldlib2/resources/global/Walk.es_animation.nbt)";
    private static final String SEQUENCE = "file(./ldlib2/assets/ldlib2/resources/global/WalkSequence.es_sequence.nbt)";
    private static final String COPY = "file(./ldlib2/assets/ldlib2/resources/global/WalkSequence2.es_sequence.nbt)";
    private static final UUID BODY = UUID.nameUUIDFromBytes("body".getBytes());

    @Test
    void aClipsSideIsWrittenIntoItsSegmentAndReadBack() {
        CompoundTag segment = new CompoundTag();
        segment.putString("previewSkeleton", "kept");
        ClipLink.OnClip.write(segment, new ClipLink.OnClip(SEQUENCE, "WalkSequence.es_sequence.nbt"));
        assertEquals(new ClipLink.OnClip(SEQUENCE, "WalkSequence.es_sequence.nbt"), ClipLink.OnClip.read(segment));
        assertEquals("kept", segment.getString("previewSkeleton"), "the rest of the segment is left as it was");
        ClipLink.OnClip.write(segment, null);
        assertNull(ClipLink.OnClip.read(segment));
        assertFalse(segment.contains(ClipLink.ON_CLIP), "taking a link off leaves nothing of it behind");
        assertNull(ClipLink.OnClip.read(null));
    }

    @Test
    void aSequencesSideKeepsItsBodySkeletonRigAndSettings() {
        ClipLink.Settings settings = new ClipLink.Settings(24, true, 0.004f, false);
        ClipLink.OnSequence link = new ClipLink.OnSequence(
                CLIP, "../clips/Walk.es_animation.nbt", BODY, "skeleton(x)", "rig(y)", settings);
        CompoundTag segment = new CompoundTag();
        ClipLink.OnSequence.write(segment, link);
        assertEquals(link, ClipLink.OnSequence.read(segment));
    }

    /**
     * A write back refused and still owed is kept with the link in the file, so a tab opened on the sequence again
     * still owes it; and a link that owes nothing writes nothing for it.
     */
    @Test
    void aWriteBackStillOwedIsKeptWithTheLinkAndSettledByTakingItOff() {
        ClipLink.OnSequence link = new ClipLink.OnSequence(CLIP, "", BODY, "", "", ClipLink.Settings.DEFAULT);
        assertFalse(link.writeBackOwed(), "a link made owes nothing");
        CompoundTag segment = new CompoundTag();
        ClipLink.OnSequence.write(segment, link.withWriteBackOwed(true));
        ClipLink.OnSequence owing = ClipLink.OnSequence.read(segment);
        assertNotNull(owing);
        assertTrue(owing.writeBackOwed());
        assertEquals(link.withWriteBackOwed(true), owing);
        assertTrue(owing.withSettings(ClipLink.Settings.DEFAULT.withWriteOnSave(false))
                .writeBackOwed());
        assertTrue(owing.withClip(COPY, "").writeBackOwed(), "the same clip moved still has it owed");
        ClipLink.OnSequence.write(segment, owing.withWriteBackOwed(false));
        assertFalse(ClipLink.OnSequence.read(segment).writeBackOwed());
        assertEquals(link, ClipLink.OnSequence.read(segment), "settled, it reads back as the link it was");
        assertFalse(segment.getCompound(ClipLink.ON_SEQUENCE).contains("writeBackOwed"));
    }

    @Test
    void aSequencesSideWithNothingSetReadsAsTheDefaults() {
        CompoundTag segment = new CompoundTag();
        CompoundTag tag = new CompoundTag();
        tag.putString("clip", CLIP);
        tag.putUUID("binding", BODY);
        segment.put(ClipLink.ON_SEQUENCE, tag);
        ClipLink.OnSequence read = ClipLink.OnSequence.read(segment);
        assertEquals(ClipLink.Settings.DEFAULT, read.settings());
        assertEquals("", read.rig());
        assertTrue(read.settings().writeOnSave(), "a link writes back on save unless it was told not to");
    }

    @Test
    void aSequencesSideWithNoBodyOrNoClipIsNoLink() {
        CompoundTag noBody = new CompoundTag();
        CompoundTag tag = new CompoundTag();
        tag.putString("clip", CLIP);
        noBody.put(ClipLink.ON_SEQUENCE, tag);
        assertNull(ClipLink.OnSequence.read(noBody));
        CompoundTag noClip = new CompoundTag();
        CompoundTag other = new CompoundTag();
        other.putUUID("binding", BODY);
        noClip.put(ClipLink.ON_SEQUENCE, other);
        assertNull(ClipLink.OnSequence.read(noClip));
    }

    @Test
    void settingsAreKeptInRange() {
        ClipLink.Settings wild = new ClipLink.Settings(0, true, Float.NaN, true);
        assertEquals(1, wild.frameRate());
        assertEquals(ClipLink.Settings.DEFAULT_TOLERANCE, wild.tolerance());
        assertEquals(240, new ClipLink.Settings(1000, false, -1f, true).frameRate());
        assertEquals(0f, new ClipLink.Settings(30, false, -1f, true).tolerance());
        assertEquals(0f, new ClipLink.Settings(30, false, 0.01f, true).bakeTolerance(), "keys not reduced: none");
        assertEquals(0.01f, new ClipLink.Settings(30, true, 0.01f, true).bakeTolerance());
    }

    @Test
    void aLinkHoldsOnlyWhileEachSideNamesTheOther() {
        ClipLink.OnClip onClip = new ClipLink.OnClip(SEQUENCE, "");
        ClipLink.OnSequence onSequence = new ClipLink.OnSequence(CLIP, "", BODY, "", "", ClipLink.Settings.DEFAULT);
        assertTrue(ClipLink.holds(CLIP, onClip, SEQUENCE, onSequence));
        // a sequence copied by hand names the clip, but the clip names the original: the copy writes nothing into it
        assertFalse(ClipLink.holds(CLIP, onClip, COPY, onSequence));
        // the clip linked to another sequence since
        assertFalse(ClipLink.holds(CLIP, new ClipLink.OnClip(COPY, ""), SEQUENCE, onSequence));
        assertFalse(ClipLink.holds(CLIP, null, SEQUENCE, onSequence));
        assertFalse(ClipLink.holds(CLIP, onClip, SEQUENCE, null));
        assertFalse(ClipLink.samePath("", ""), "nothing is not a path of anything");
    }

    /**
     * The way from one side to the other, kept beside each side's path: it still finds the other after the folder the
     * two are in is renamed, which neither is told of.
     */
    @Test
    void theWayToTheOtherSideStillFindsItAfterTheirFolderIsRenamed(@TempDir Path root) throws IOException {
        File folder = Files.createDirectories(root.resolve("Walks")).toFile();
        File clip = Files.createFile(folder.toPath().resolve("Walk.es_animation.nbt"))
                .toFile();
        File sequence = Files.createFile(folder.toPath().resolve("WalkSequence.es_sequence.nbt"))
                .toFile();
        File elsewhere = Files.createDirectories(root.resolve("Sequences")).toFile();
        assertEquals("WalkSequence.es_sequence.nbt", ClipLink.relative(clip, sequence));
        assertEquals("../Walks/Walk.es_animation.nbt", ClipLink.relative(new File(elsewhere, "X.nbt"), clip));

        String toSequence = ClipLink.relative(clip, sequence);
        String toClip = ClipLink.relative(sequence, clip);
        File renamed = root.resolve("Runs").toFile();
        assertTrue(folder.renameTo(renamed));
        File movedClip = new File(renamed, clip.getName());
        File movedSequence = ClipLink.follow(movedClip, toSequence);
        assertNotNull(movedSequence);
        assertTrue(movedSequence.isFile(), "found where it went: " + movedSequence);
        assertEquals(
                movedClip.toPath().normalize(),
                ClipLink.follow(movedSequence, toClip).toPath());
        assertNull(ClipLink.follow(movedClip, ""), "no way kept, nothing found");
    }

    @Test
    void aNameTakenIsNumberedOnFromTwo() {
        assertEquals("WalkSequence", ClipLink.freeName("WalkSequence", Set.of()::contains));
        assertEquals("WalkSequence2", ClipLink.freeName("WalkSequence", Set.of("WalkSequence")::contains));
        assertEquals(
                "WalkSequence3", ClipLink.freeName("WalkSequence", Set.of("WalkSequence", "WalkSequence2")::contains));
    }

    @Test
    void aPrefabNameIsMadeOfWhatANameCanHold() {
        assertEquals("walk", ClipLink.prefabWord("Walk"));
        assertEquals("run_jump.fall", ClipLink.prefabWord("Run Jump.Fall"));
        assertEquals("atk_all", ClipLink.prefabWord("ATK__ALL"));
        assertEquals("a_b", ClipLink.prefabWord("  a !! b  "));
        assertEquals("", ClipLink.prefabWord("走路"), "nothing left of a name in another script: the caller picks one");
        assertEquals("walk_2", ClipLink.prefabWord("走路walk 2"));
        assertEquals("x", ClipLink.prefabWord(".x."));
    }
}
