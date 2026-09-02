package com.lowdragmc.entitystudio.runtime.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ScriptFile}: the three facts the server's script loading rests on — the {@code file(…)}
 * prefix, the {@code data} key and the {@code type} check — written and read through the same
 * class, so that LDLib2 changing its layout is a red test here rather than a server that quietly
 * resolves no scripts.
 *
 * <p>{@link ScriptFile#fileFor} itself needs the game directory and is exercised by the GameTest
 * that gives a server entity a script; here only its refusals, which need no directory.
 */
class ScriptFileTest {

    private static CompoundTag graph() {
        CompoundTag graph = new CompoundTag();
        graph.putString("nodes", "some");
        graph.putInt("count", 3);
        return graph;
    }

    @Test
    void aWrittenScriptReadsBackAsTheSameGraph(@TempDir Path dir) {
        File file = dir.resolve("Attack.es_script.nbt").toFile();
        assertTrue(ScriptFile.write(file, graph()));
        CompoundTag back = ScriptFile.read(file);
        assertNotNull(back);
        assertEquals(graph(), back);
    }

    /** The layout is LDLib2's: {@code {data, type}}. A file of another type is not a script. */
    @Test
    void theLayoutIsDataUnderAType(@TempDir Path dir) throws Exception {
        File file = dir.resolve("Attack.es_script.nbt").toFile();
        ScriptFile.write(file, graph());
        CompoundTag raw = NbtIo.read(file.toPath());
        assertNotNull(raw);
        assertEquals(ScriptFile.TYPE, raw.getString("type"));
        assertEquals(graph(), raw.getCompound("data"));

        CompoundTag other = new CompoundTag();
        other.put("data", graph());
        other.putString("type", "es_clip");
        File clip = dir.resolve("Walk.es_clip.nbt").toFile();
        NbtIo.write(other, clip.toPath());
        assertNull(ScriptFile.read(clip), "a clip file is not a script, whatever it holds");
    }

    @Test
    void aMissingOrBrokenFileReadsAsNothing(@TempDir Path dir) throws Exception {
        assertNull(ScriptFile.read(dir.resolve("nope.es_script.nbt").toFile()));
        File broken = dir.resolve("broken.es_script.nbt").toFile();
        java.nio.file.Files.writeString(broken.toPath(), "this is not nbt");
        assertNull(ScriptFile.read(broken));
    }

    /** Only a {@code file(./ldlib2/assets/…)} reference names a file; everything else is null. */
    @Test
    void onlyAFileReferenceUnderTheAssetsFolderNamesAFile() {
        assertNull(ScriptFile.fileFor(null));
        assertNull(ScriptFile.fileFor(""));
        assertNull(ScriptFile.fileFor("CharacterInput"));
        assertNull(ScriptFile.fileFor("estest:player_script"));
        assertNull(ScriptFile.fileFor("file(./somewhere/else/X.es_script.nbt)"));
        assertNull(ScriptFile.fileFor("file(./ldlib2/assets/../secrets.nbt)"), "no climbing out");
        assertNull(ScriptFile.fileFor("file(./ldlib2/assets/)"));
    }
}
