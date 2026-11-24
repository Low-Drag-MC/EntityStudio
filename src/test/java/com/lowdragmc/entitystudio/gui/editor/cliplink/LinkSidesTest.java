package com.lowdragmc.entitystudio.gui.editor.cliplink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceFiles;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import java.io.File;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Each side of a link where it lives (doc 70 §13.14): in the clip file's editor segment and the clip document, in the
 * sequence file's own editor segment and the sequence document, never part of what the game reads or of an undo step.
 */
class LinkSidesTest {

    private static final ClipLink.OnClip ON_CLIP =
            new ClipLink.OnClip("file(./ldlib2/assets/x/Seq.es_sequence.nbt)", "Seq.es_sequence.nbt");
    private static final ClipLink.OnSequence ON_SEQUENCE = new ClipLink.OnSequence(
            "file(./ldlib2/assets/x/Walk.es_animation.nbt)",
            "Walk.es_animation.nbt",
            UUID.nameUUIDFromBytes("body".getBytes()),
            "skeleton",
            "",
            new ClipLink.Settings(24, true, 0.002f, true));

    private static Clip walk() {
        return new Clip(
                "walk",
                1f,
                true,
                new Track[] {
                    new Track("Head", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        0, 0, 0, 1, 0, 0, 0.7071068f, 0.7071068f
                    })
                },
                new NotifyEvent[0],
                null);
    }

    @Test
    void aClipsLinkGoesWithItsFileAndNotIntoWhatTheGameReads() {
        ClipDocument document = ClipDocument.fromAsset(walk());
        int version = document.version();
        document.setSequenceLink(ON_CLIP);
        assertEquals(version, document.version(), "linking is not an edit of the clip");
        CompoundTag file = document.toFileTag();
        assertEquals(ON_CLIP, ClipDocument.fromFileTag(file).sequenceLink());
        Clip played = ClipCodec.read(file);
        assertEquals(walk().trackCount(), played.trackCount(), "the game reads the clip and nothing else");
    }

    @Test
    void anUndoDoesNotBringBackAnOlderLink() {
        ClipDocument document = ClipDocument.fromAsset(walk());
        CompoundTag beforeLinking = document.snapshot();
        document.setSequenceLink(ON_CLIP);
        document.restore(beforeLinking);
        assertEquals(ON_CLIP, document.sequenceLink(), "a link is made in both files at once, not undone with an edit");
        document.setSequenceLink(null);
        ClipDocument other = ClipDocument.fromAsset(walk());
        other.setSequenceLink(ON_CLIP);
        document.restore(other.snapshot());
        assertNull(document.sequenceLink(), "nor one from another document's snapshot");
    }

    @Test
    void aSequencesLinkIsInItsOwnSegmentAndNotInAnUndoStep() {
        Sequence sequence = Sequence.builder().duration(2f).build();
        SequenceDocument document = SequenceDocument.of(sequence);
        document.setClipLink(ON_SEQUENCE);
        CompoundTag snapshot = document.snapshot();
        document.restore(snapshot);
        assertEquals(ON_SEQUENCE, document.clipLink(), "a restore keeps the link");
        assertEquals(ON_SEQUENCE, ClipLink.OnSequence.read(document.editorSegment()));
        document.setClipLink(null);
        assertTrue(document.editorSegment().isEmpty());
    }

    /**
     * A sequence file as the library lays it out ({@code {type, data}}), the segment inside {@code data}. Written here
     * rather than through {@link SequenceFiles#write}, which also tells the library's index, and that is not there
     * outside a running game.
     */
    private static File sequenceFile(Path dir, String name, float duration, CompoundTag segment) throws Exception {
        File file = dir.resolve(name + SequenceFiles.EXTENSION).toFile();
        CompoundTag data =
                SequenceCodec.write(Sequence.builder().duration(duration).build());
        if (segment != null) {
            data.put(ClipDocument.EDITOR_TAG, segment);
        }
        CompoundTag nbt = new CompoundTag();
        nbt.put("data", data);
        nbt.putString("type", SequenceCodec.TYPE);
        NbtIo.write(nbt, file.toPath());
        return file;
    }

    @Test
    void aSequenceFileCarriesItsSegmentBesideWhatTheGameReads(@TempDir Path dir) throws Exception {
        CompoundTag segment = new CompoundTag();
        ClipLink.OnSequence.write(segment, ON_SEQUENCE);
        File file = sequenceFile(dir, "Seq", 3f, segment);

        SequenceFiles.Read read = SequenceFiles.read(file);
        assertNotNull(read);
        assertEquals(3f, read.sequence().duration(), "the segment is not in the way of the sequence");
        assertEquals(ON_SEQUENCE, ClipLink.OnSequence.read(read.editor()));
        assertNull(SequenceFiles.read(sequenceFile(dir, "Plain", 1f, null)).editor());
        assertNull(SequenceFiles.read(dir.resolve("none.nbt").toFile()));
    }

    @Test
    void onlyTheSegmentChangesWhenALinkIsWrittenIntoAFile(@TempDir Path dir) throws Exception {
        File file = sequenceFile(dir, "Seq", 3f, null);
        CompoundTag before = NbtIo.read(file.toPath()).getCompound("data").copy();

        assertTrue(LinkFiles.changeEditorSegment(file, editor -> ClipLink.OnSequence.write(editor, ON_SEQUENCE)));
        CompoundTag after = NbtIo.read(file.toPath()).getCompound("data");
        assertEquals(ON_SEQUENCE, ClipLink.OnSequence.read(LinkFiles.editorSegment(file)));
        CompoundTag withoutSegment = after.copy();
        withoutSegment.remove(ClipDocument.EDITOR_TAG);
        assertEquals(before, withoutSegment, "the sequence itself is as it was");

        assertTrue(LinkFiles.changeEditorSegment(file, editor -> ClipLink.OnSequence.write(editor, null)));
        assertFalse(NbtIo.read(file.toPath()).getCompound("data").contains(ClipDocument.EDITOR_TAG));
        assertFalse(LinkFiles.changeEditorSegment(dir.resolve("none.nbt").toFile(), editor -> {}));
    }

    @Test
    void aFileCarriedOverWholeKeepsItsSegment(@TempDir Path dir) throws Exception {
        CompoundTag segment = new CompoundTag();
        ClipLink.OnSequence.write(segment, ON_SEQUENCE);
        File from = sequenceFile(dir, "A", 1f, segment);
        // what the library writes at a new path: the sequence, without the editor's part
        File to = sequenceFile(dir, "B", 1f, null);
        assertTrue(LinkFiles.copyWhole(from, to));
        assertEquals(ON_SEQUENCE, ClipLink.OnSequence.read(LinkFiles.editorSegment(to)));
        assertFalse(LinkFiles.copyWhole(dir.resolve("none.nbt").toFile(), to));
    }
}
