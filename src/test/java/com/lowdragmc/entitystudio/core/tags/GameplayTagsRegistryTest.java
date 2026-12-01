package com.lowdragmc.entitystudio.core.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link GameplayTags}: declaring, redirects, and the network table. */
class GameplayTagsRegistryTest {

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void definingATagDefinesItsParents() {
        GameplayTag heavy = GameplayTags.define("ability.attack.heavy", "the big one", "test");
        assertTrue(heavy.isRegistered());
        assertTrue(GameplayTag.of("ability.attack").isRegistered());
        assertTrue(GameplayTag.of("ability").isRegistered());
        assertEquals("the big one", heavy.comment());
        assertEquals("", heavy.parent().comment(), "a parent gets no comment it was not given");
        assertEquals("test", heavy.source());
        assertEquals("test", heavy.parent().source(), "the parent is attributed to whoever implied it");
        assertEquals(
                List.of(GameplayTag.of("ability"), GameplayTag.of("ability.attack"), heavy),
                GameplayTags.registered(),
                "sorted by name");
    }

    @Test
    void definingTwiceKeepsTheFirstSourceAndTakesANonEmptyComment() {
        GameplayTags.define("state.dead", "", "mod_a");
        GameplayTags.define("state.dead", "gone", "mod_b");
        GameplayTag dead = GameplayTag.of("state.dead");
        assertEquals("mod_a", dead.source());
        assertEquals("gone", dead.comment());
        assertEquals(2, GameplayTags.registered().size(), "state, state.dead — no duplicate");
    }

    /** The editor's library reads a table without its path, the start-up read with it: either order, the path shows. */
    @Test
    void aTablesPathTakesThePlaceOfTheLibrarySourceInEitherOrder() {
        GameplayTags.define("state.read.editor_first", "", GameplayTags.LIBRARY_SOURCE);
        GameplayTags.define("state.read.editor_first", "", "es/tags/base.es_tag_table");
        GameplayTags.define("state.read.path_first", "", "es/tags/base.es_tag_table");
        GameplayTags.define("state.read.path_first", "", GameplayTags.LIBRARY_SOURCE);
        assertEquals(
                "es/tags/base.es_tag_table",
                GameplayTag.of("state.read.editor_first").source());
        assertEquals(
                "es/tags/base.es_tag_table",
                GameplayTag.of("state.read.path_first").source());
        assertEquals("es/tags/base.es_tag_table", GameplayTag.of("state.read").source(), "and its parent's");
    }

    @Test
    void theEmptyTagCannotBeDefined() {
        assertThrows(IllegalArgumentException.class, () -> GameplayTags.define(""));
    }

    @Test
    void childrenAndDescendants() {
        GameplayTags.define("ability.attack.heavy");
        GameplayTags.define("ability.attack.light");
        GameplayTags.define("ability.dodge");
        GameplayTags.define("state.dead");
        GameplayTag ability = GameplayTag.of("ability");
        assertEquals(
                List.of(GameplayTag.of("ability.attack"), GameplayTag.of("ability.dodge")),
                GameplayTags.children(ability));
        assertEquals(
                List.of(ability, GameplayTag.of("state")),
                GameplayTags.children(GameplayTag.NONE),
                "NONE's children are the roots");
        assertEquals(
                List.of(
                        GameplayTag.of("ability.attack"),
                        GameplayTag.of("ability.attack.heavy"),
                        GameplayTag.of("ability.attack.light"),
                        GameplayTag.of("ability.dodge")),
                GameplayTags.descendants(ability));
        assertTrue(GameplayTags.descendants(GameplayTag.of("state.dead")).isEmpty());
    }

    @Test
    void lookupDoesNotCreate() {
        assertNull(GameplayTags.lookup("never.named"));
        GameplayTag tag = GameplayTag.of("named.once");
        assertSame(tag, GameplayTags.lookup("Named.Once"));
        assertNull(GameplayTags.lookup(""));
    }

    @Test
    void aRedirectResolvesTheOldNameToTheNew() {
        GameplayTags.redirect("state.stun", "state.stunned");
        assertSame(GameplayTag.of("state.stunned"), GameplayTag.of("state.stun"));
        assertSame(GameplayTag.of("state.stunned"), GameplayTags.lookup("state.stun"));
        assertEquals("state.stunned", GameplayTags.redirectOf("State.Stun"));
        assertNull(GameplayTags.redirectOf("state.stunned"));
        assertThrows(IllegalArgumentException.class, () -> GameplayTags.redirect("a", "a"));
        assertThrows(IllegalArgumentException.class, () -> GameplayTags.redirect("", "a"));
    }

    @Test
    void theVersionMovesOnEveryDeclarationAndRedirect() {
        int before = GameplayTags.version();
        GameplayTags.define("a.b");
        int afterDefine = GameplayTags.version();
        assertNotEquals(before, afterDefine);
        GameplayTags.define("a.b");
        assertEquals(afterDefine, GameplayTags.version(), "a repeat declaration changes nothing");
        GameplayTags.redirect("old.name", "a.b");
        assertNotEquals(afterDefine, GameplayTags.version());
    }

    @Test
    void theNetTableIsTheSortedRegisteredTags() {
        GameplayTags.define("state.dead");
        GameplayTags.define("ability.attack");
        GameplayTag named = GameplayTag.of("only.named");
        int digest = GameplayTags.buildNetTable();
        List<GameplayTag> table = GameplayTags.netTable();
        assertEquals(
                List.of(
                        GameplayTag.of("ability"),
                        GameplayTag.of("ability.attack"),
                        GameplayTag.of("state"),
                        GameplayTag.of("state.dead")),
                table);
        for (int i = 0; i < table.size(); i++) {
            assertEquals(i, table.get(i).netIndex());
            assertSame(table.get(i), GameplayTags.byNetIndex(i));
        }
        assertEquals(-1, named.netIndex(), "a tag nobody declared is not in the table");
        assertNull(GameplayTags.byNetIndex(table.size()));
        assertNull(GameplayTags.byNetIndex(-1));
        assertEquals(digest, GameplayTags.netDigest());
        assertNotEquals(0, digest);
    }

    @Test
    void applyingATableRegistersItsNamesAndNumbersThemInItsOrder() {
        // a client that declared nothing takes the server's table as given, in the server's order
        GameplayTag mine = GameplayTag.of("client.only");
        GameplayTags.applyNetTable(List.of("state", "state.dead", "ability"));
        assertEquals(0, GameplayTag.of("state").netIndex());
        assertEquals(1, GameplayTag.of("state.dead").netIndex());
        assertEquals(2, GameplayTag.of("ability").netIndex());
        assertTrue(GameplayTag.of("state.dead").isRegistered());
        assertEquals("server", GameplayTag.of("state.dead").source());
        assertEquals(-1, mine.netIndex());
    }

    @Test
    void rebuildingForgetsOldIndices() {
        GameplayTags.define("b");
        GameplayTags.define("a");
        GameplayTags.buildNetTable();
        assertEquals(1, GameplayTag.of("b").netIndex());
        GameplayTags.applyNetTable(List.of("c"));
        assertEquals(-1, GameplayTag.of("b").netIndex(), "a tag dropped from the table has no index");
        assertEquals(0, GameplayTag.of("c").netIndex());
    }

    @Test
    void twoEndsWithTheSameDeclarationsAgreeOnTheDigest() {
        GameplayTags.define("state.dead");
        GameplayTags.define("ability.attack.heavy");
        int server = GameplayTags.buildNetTable();
        List<String> names =
                GameplayTags.netTable().stream().map(GameplayTag::name).toList();
        GameplayTags.resetForTests();
        GameplayTags.applyNetTable(names);
        assertEquals(server, GameplayTags.netDigest());
        GameplayTags.define("something.else");
        GameplayTags.buildNetTable();
        assertNotEquals(server, GameplayTags.netDigest(), "one more tag is a different table");
    }

    @Test
    void resetKeepsIdentity() {
        GameplayTag tag = GameplayTags.define("keep.me", "note", "src");
        GameplayTags.resetForTests();
        assertFalse(tag.isRegistered());
        assertEquals("", tag.comment());
        assertSame(tag, GameplayTag.of("keep.me"));
    }
}
