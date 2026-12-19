package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipSettings.ClipFlags;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.Test;

/**
 * What a source keeps for its clips (doc 95): only what is on, the same bytes for the same settings, a source with
 * nothing set written as before, and the record decides what the clip comes out with.
 */
class SourceClipSettingsTest {

    private static Clip clip(String name) {
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
    }

    @Test
    void aClipNobodySetAnythingOnIsWrittenAsTheImportMadeIt() {
        Clip walk = clip("walk");
        assertSame(walk, SourceClipSettings.NONE.apply("walk", walk), "the very instance, so the file is the same");
        SourceClipSettings other = SourceClipSettings.NONE.with("run", new ClipFlags(true, false));
        assertSame(walk, other.apply("walk", walk), "a setting on another clip leaves this one alone");
    }

    @Test
    void whatIsSetIsLaidOnTheClip() {
        SourceClipSettings set = SourceClipSettings.NONE
                .with("walk", new ClipFlags(true, false))
                .with("roll", new ClipFlags(true, true));
        Clip walk = set.apply("walk", clip("walk"));
        assertTrue(walk.enableRootMotion());
        assertFalse(walk.forceRootLock());
        Clip roll = set.apply("roll", clip("roll"));
        assertTrue(roll.enableRootMotion() && roll.forceRootLock());
    }

    @Test
    void theRecordDecidesSoWhatWasTurnedOffStaysOff() {
        SourceClipSettings set = SourceClipSettings.NONE.with("walk", new ClipFlags(true, false));
        Clip lockedByImport = clip("walk").withForceRootLock(true);
        Clip walk = set.apply("walk", lockedByImport);
        assertTrue(walk.enableRootMotion());
        assertFalse(walk.forceRootLock(), "the record has the lock off, so it is off, whatever the import wrote");
        Clip onByImport = clip("idle").withRootMotionEnabled(true).withForceRootLock(true);
        Clip idle = set.apply("idle", onByImport);
        assertFalse(
                idle.enableRootMotion() || idle.forceRootLock(),
                "a clip the record does not name is off, as the clip editor's Off leaves it");
        Clip asImported = clip("idle");
        assertSame(asImported, set.apply("idle", asImported), "control: one already off comes back as it was");
    }

    @Test
    void onlyWhatIsOnIsKept() {
        SourceClipSettings set = SourceClipSettings.NONE.with("walk", new ClipFlags(true, false));
        assertFalse(set.isEmpty());
        SourceClipSettings cleared = set.with("walk", ClipFlags.NONE);
        assertTrue(cleared.isEmpty(), "both off forgets the clip");
        assertEquals(SourceClipSettings.NONE, cleared);
        assertSame(set, set.with("walk", new ClipFlags(true, false)), "no change, no new settings");
        assertTrue(new SourceClipSettings(Map.of("idle", ClipFlags.NONE)).isEmpty());
        assertEquals(ClipFlags.NONE, set.flags("nowhere"));
    }

    /**
     * The record of a source written by the build before clips could be set ({@code SourceModelResource} at master
     * {@code 14dbbb380}), as text so it stays fixed: read and written again it is the same bytes, and a source whose
     * clips are set and then all cleared is written as those bytes too.
     */
    @Test
    void aSourceNobodySetAClipOfIsWrittenByteForByteAsBefore() throws Exception {
        CompoundTag before = TagParser.parseTag("{file:\"walker.glb\",uuid:\"3f1c-77\",settings:{scale:1.5f,"
                + "rotateY180:0b,defaultLoop:1b,extractRootMotion:1b,fitHeight:0.0f,extractVerticalRootMotion:0b,"
                + "extractRootMotionTurn:1b,selection:{skipped:[],excluded:{}},bakeHelperJoints:0b,"
                + "createPhysicsAsset:0b,combineMeshes:\"none\"}}");

        SourceModel read = SourceModelResource.INSTANCE.deserializeResource(before, null);

        assertEquals(SourceClipSettings.NONE, read.clips(), "nothing set on its clips");
        assertArrayEquals(bytes(before), bytes(SourceModelResource.INSTANCE.serializeResource(read, null)));
        SourceModel set = read.withClips(SourceClipSettings.NONE.with("walk", new ClipFlags(true, false)));
        Tag withClips = SourceModelResource.INSTANCE.serializeResource(set, null);
        assertFalse(
                Arrays.equals(bytes(before), bytes(withClips)),
                "control: a clip set is written, so the comparison sees a difference");
        SourceModel cleared = set.withClips(set.clips().with("walk", ClipFlags.NONE));
        assertArrayEquals(
                bytes(before),
                bytes(SourceModelResource.INSTANCE.serializeResource(cleared, null)),
                "set and cleared again: as before");
    }

    private static byte[] bytes(Tag tag) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.write((CompoundTag) tag, new DataOutputStream(out));
        return out.toByteArray();
    }

    @Test
    void theSameSettingsAreTheSameTag() {
        SourceClipSettings a = SourceClipSettings.NONE
                .with("walk", new ClipFlags(true, false))
                .with("roll", new ClipFlags(true, true));
        SourceClipSettings b = SourceClipSettings.NONE
                .with("roll", new ClipFlags(true, true))
                .with("walk", new ClipFlags(true, false));
        assertEquals(List.copyOf(a.byClip().keySet()), List.copyOf(b.byClip().keySet()), "sorted by name");
        CompoundTag tag = a.toTag();
        assertEquals(b.toTag(), tag);
        assertEquals(a, SourceClipSettings.fromTag(tag));
        assertFalse(tag.getCompound("walk").contains("forceRootLock"), "a flag that is off writes no key");
        assertTrue(tag.getCompound("roll").getBoolean("forceRootLock"));
        assertTrue(SourceClipSettings.fromTag(new CompoundTag()).isEmpty());
    }
}
