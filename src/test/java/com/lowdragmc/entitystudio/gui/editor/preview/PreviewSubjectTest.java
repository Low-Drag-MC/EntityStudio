package com.lowdragmc.entitystudio.gui.editor.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class PreviewSubjectTest {

    /** A kind with nothing named is no subject; no subject names nothing — so equality is by meaning. */
    @Test
    void anEmptyReferenceCollapsesToNoneWhateverKindItClaims() {
        assertEquals(PreviewSubject.NONE, PreviewSubject.source(""));
        assertEquals(PreviewSubject.NONE, PreviewSubject.source(null));
        assertEquals(PreviewSubject.NONE, PreviewSubject.prefab(""));
        assertEquals(PreviewSubject.NONE, new PreviewSubject(PreviewSubject.Kind.NONE, "ignored"));
        assertEquals(PreviewSubject.NONE, new PreviewSubject(null, "x"));
        assertTrue(PreviewSubject.NONE.isEmpty());
        assertEquals("", PreviewSubject.NONE.ref());
    }

    @Test
    void eachKindAnswersOnlyItsOwnReference() {
        PreviewSubject source = PreviewSubject.source("file(./ldlib2/assets/hf_man.es_source)");
        PreviewSubject prefab = PreviewSubject.prefab("entitystudio:hfman");

        assertTrue(source.isSourceModel());
        assertFalse(source.isPrefab());
        assertEquals("file(./ldlib2/assets/hf_man.es_source)", source.sourceRef());
        assertEquals("", source.prefabId(), "a source is not a prefab, so the prefab row shows blank");

        assertTrue(prefab.isPrefab());
        assertEquals("entitystudio:hfman", prefab.prefabId());
        assertEquals("", prefab.sourceRef());
        assertFalse(
                prefab.equals(PreviewSubject.source("entitystudio:hfman")),
                "same text, different kind, different subject");
    }

    @Test
    void writingThenReadingAnEditorSegmentGivesTheSameSubjectBack() {
        for (PreviewSubject subject : new PreviewSubject[] {
            PreviewSubject.source("file(./ldlib2/assets/hf_man.es_source)"), PreviewSubject.prefab("entitystudio:hfman")
        }) {
            CompoundTag tag = new CompoundTag();
            subject.write(tag);
            assertEquals(subject, PreviewSubject.read(tag), subject.toString());
        }
    }

    /** ⚠️ NONE writes nothing — and takes a stale record with it, so clearing the subject is not a no-op on disk. */
    @Test
    void noneWritesNothingAndClearsWhatWasThere() {
        CompoundTag tag = new CompoundTag();
        PreviewSubject.prefab("entitystudio:hfman").write(tag);
        tag.putString("unrelated", "kept");

        PreviewSubject.NONE.write(tag);

        assertFalse(tag.contains(PreviewSubject.KIND_TAG));
        assertFalse(tag.contains(PreviewSubject.REF_TAG));
        assertEquals("kept", tag.getString("unrelated"));
        assertSame(PreviewSubject.NONE, PreviewSubject.read(tag));
        assertSame(PreviewSubject.NONE, PreviewSubject.read(null));
    }

    /** A kind this build does not know — a newer file — reads as nothing rather than throwing the tab away. */
    @Test
    void anUnknownKindReadsAsNone() {
        CompoundTag tag = new CompoundTag();
        tag.putString(PreviewSubject.KIND_TAG, "HOLOGRAM");
        tag.putString(PreviewSubject.REF_TAG, "x");
        assertSame(PreviewSubject.NONE, PreviewSubject.read(tag));
    }
}
