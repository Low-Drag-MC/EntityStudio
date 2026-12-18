package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipSettings.ClipFlags;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/** What a source keeps for its clips (doc 95): only what is on, the same bytes for the same settings, laid on as OR. */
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
        Clip alreadyOn = clip("walk").withForceRootLock(true);
        assertTrue(set.apply("walk", alreadyOn).forceRootLock(), "an import's own flag is not taken away");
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
