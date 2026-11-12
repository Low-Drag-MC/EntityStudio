package com.lowdragmc.entitystudio.runtime.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.runtime.asset.TagTableCodec;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The tag table: its file form, and the walk that reads every one of them into the registry. */
class TagTablesTest {

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void theCodecRoundTripsAndOmitsWhatIsEmpty() {
        GameplayTagTable table = new GameplayTagTable(
                List.of(
                        new GameplayTagTable.Entry("State.Stunned", "cannot act"),
                        new GameplayTagTable.Entry("ability.attack.heavy", "")),
                List.of(new GameplayTagTable.Redirect("state.stun", "state.stunned")));
        CompoundTag tag = TagTableCodec.write(table);
        assertEquals(2, tag.getList("tags", 10).size());
        assertFalse(tag.getList("tags", 10).getCompound(1).contains("comment"), "an empty comment costs nothing");
        assertEquals(table, TagTableCodec.read(tag));
        assertEquals("state.stunned", table.entries().get(0).name(), "folded on the way in");

        CompoundTag empty = TagTableCodec.write(GameplayTagTable.EMPTY);
        assertTrue(empty.isEmpty());
        assertTrue(TagTableCodec.read(empty).isEmpty());
    }

    @Test
    void aMalformedRowIsDroppedNotFatal() {
        CompoundTag tag = TagTableCodec.write(
                new GameplayTagTable(List.of(new GameplayTagTable.Entry("good.tag", "")), List.of()));
        CompoundTag bad = new CompoundTag();
        bad.putString("name", "bad..tag");
        tag.getList("tags", 10).add(bad);
        GameplayTagTable read = TagTableCodec.read(tag);
        assertEquals(1, read.entries().size());
        assertEquals("good.tag", read.entries().get(0).name());
    }

    @Test
    void theTableRefusesEmptyAndSelfRedirects() {
        GameplayTagTable table = new GameplayTagTable(
                List.of(new GameplayTagTable.Entry("", "nothing")),
                List.of(new GameplayTagTable.Redirect("a", "a"), new GameplayTagTable.Redirect("", "b")));
        assertTrue(table.isEmpty());
    }

    @Test
    void applyingDeclaresRedirectsFirstThenEntries() {
        GameplayTagTable table = new GameplayTagTable(
                List.of(new GameplayTagTable.Entry("state.stun", "old spelling")),
                List.of(new GameplayTagTable.Redirect("state.stun", "state.stunned")));
        table.applyTo("test-table");
        GameplayTag stunned = GameplayTag.of("state.stunned");
        assertTrue(stunned.isRegistered(), "the entry was declared under the redirected name");
        assertEquals("old spelling", stunned.comment());
        assertEquals("test-table", stunned.source());
        assertSame(stunned, GameplayTag.of("state.stun"));
    }

    @Test
    void loadReadsEveryTableUnderTheLibraryAndSkipsTheCache(@TempDir Path root) throws Exception {
        File ns = root.resolve("mymod").toFile();
        assertTrue(TagTables.write(
                new File(ns, "tags/combat.es_tags.nbt"),
                new GameplayTagTable(List.of(new GameplayTagTable.Entry("ability.slash", "a slash")), List.of())));
        assertTrue(TagTables.write(
                new File(ns, "deeper/folder/more.es_tags.nbt"),
                new GameplayTagTable(List.of(new GameplayTagTable.Entry("state.burning", "")), List.of())));
        // a table in the derived cache is not read, nor one that is not a table
        assertTrue(TagTables.write(
                root.resolve("entitystudio/cache/abc/hidden.es_tags.nbt").toFile(),
                new GameplayTagTable(List.of(new GameplayTagTable.Entry("should.not.load", "")), List.of())));
        // ⚠️ but a folder of the author's own that is only CALLED cache is theirs, and read
        assertTrue(TagTables.write(
                new File(ns, "cache/own.es_tags.nbt"),
                new GameplayTagTable(List.of(new GameplayTagTable.Entry("state.own_cache", "")), List.of())));
        Files.writeString(root.resolve("mymod/tags/notes.txt"), "not a table");
        assertNull(TagTables.read(root.resolve("mymod/tags/notes.txt").toFile()));

        assertEquals(3, TagTables.load(root.toFile()));
        assertTrue(GameplayTag.of("ability.slash").isRegistered());
        assertEquals("a slash", GameplayTag.of("ability.slash").comment());
        assertTrue(GameplayTag.of("state.burning").isRegistered());
        assertTrue(GameplayTag.of("state.own_cache").isRegistered());
        assertFalse(GameplayTag.of("should.not.load").isRegistered());
        assertEquals(0, TagTables.load(root.resolve("does-not-exist").toFile()));
        assertEquals(0, TagTables.load((File) null));
    }

    @Test
    void readGivesTheTableBack(@TempDir Path root) {
        File file = root.resolve("mymod/tags/t.es_tags.nbt").toFile();
        GameplayTagTable table = new GameplayTagTable(List.of(new GameplayTagTable.Entry("a.b", "c")), List.of());
        assertTrue(TagTables.write(file, table));
        assertEquals(table, TagTables.read(file));
        TagTables.declare(file, table);
        assertTrue(GameplayTag.of("a.b").isRegistered());
    }
}
