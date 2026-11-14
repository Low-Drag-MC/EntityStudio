package com.lowdragmc.entitystudio.core.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link GameplayTag}: identity, folding, the hierarchy, and Unreal's matching rules. */
class GameplayTagTest {

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void oneObjectPerNameWhateverTheCase() {
        GameplayTag a = GameplayTag.of("State.Stunned");
        GameplayTag b = GameplayTag.of("state.stunned");
        GameplayTag c = GameplayTag.of("  STATE.STUNNED ");
        assertSame(a, b);
        assertSame(b, c);
        assertEquals("state.stunned", a.name());
    }

    @Test
    void theHierarchyIsMadeWithTheTag() {
        GameplayTag heavy = GameplayTag.of("ability.attack.heavy");
        assertEquals(3, heavy.depth());
        assertEquals("heavy", heavy.leaf());
        assertSame(GameplayTag.of("ability.attack"), heavy.parent());
        assertSame(GameplayTag.of("ability"), heavy.parent().parent());
        assertNull(heavy.parent().parent().parent());
        assertSame(GameplayTag.of("ability"), heavy.root());
        assertEquals(1, GameplayTag.of("ability").depth());
    }

    @Test
    void theEmptyNameIsNone() {
        assertSame(GameplayTag.NONE, GameplayTag.of(""));
        assertSame(GameplayTag.NONE, GameplayTag.of("   "));
        assertSame(GameplayTag.NONE, GameplayTag.of(null));
        assertTrue(GameplayTag.NONE.isNone());
        assertFalse(GameplayTag.NONE.isValid());
        assertEquals(0, GameplayTag.NONE.depth());
        assertSame(GameplayTag.NONE, GameplayTag.NONE.root());
    }

    @Test
    void aMalformedNameIsRefusedNotRewritten() {
        assertThrows(IllegalArgumentException.class, () -> GameplayTag.of("state..stunned"));
        assertThrows(IllegalArgumentException.class, () -> GameplayTag.of(".state"));
        assertThrows(IllegalArgumentException.class, () -> GameplayTag.of("state."));
        assertThrows(IllegalArgumentException.class, () -> GameplayTag.of("state stunned"));
        assertThrows(IllegalArgumentException.class, () -> GameplayTag.of("state:stunned"));
        assertThrows(IllegalArgumentException.class, () -> GameplayTag.of("état"));
        assertNull(GameplayTag.tryOf("state..stunned"));
        assertFalse(GameplayTag.isWellFormed("a..b"));
        assertTrue(GameplayTag.isWellFormed("a.b-c_d.e9"));
        assertTrue(GameplayTag.isWellFormed(""));
        assertFalse(GameplayTag.isWellFormed(null));
    }

    @Test
    void underscoreDashAndDigitsAreSegments() {
        GameplayTag tag = GameplayTag.of("cooldown.my-mod.fire_ball2");
        assertEquals("fire_ball2", tag.leaf());
        assertEquals("my-mod", tag.parent().leaf());
    }

    /** Unreal's {@code FGameplayTag::MatchesTag} doc: "A.1".MatchesTag("A") is true, "A".MatchesTag("A.1") is false. */
    @Test
    void matchesIsHierarchicalAndOneWay() {
        GameplayTag a = GameplayTag.of("a");
        GameplayTag a1 = GameplayTag.of("a.1");
        GameplayTag a1x = GameplayTag.of("a.1.x");
        GameplayTag b = GameplayTag.of("b");
        assertTrue(a1.matches(a));
        assertTrue(a1x.matches(a));
        assertTrue(a1x.matches(a1));
        assertTrue(a.matches(a), "a tag matches itself");
        assertFalse(a.matches(a1), "a parent does not match its child");
        assertFalse(a1.matches(a1x));
        assertFalse(a1.matches(b));
        assertFalse(a.matches(null));
    }

    @Test
    void noneMatchesNothingAndNothingMatchesNone() {
        GameplayTag a = GameplayTag.of("a");
        assertFalse(GameplayTag.NONE.matches(a));
        assertFalse(a.matches(GameplayTag.NONE));
        assertFalse(GameplayTag.NONE.matches(GameplayTag.NONE));
        assertFalse(GameplayTag.NONE.matchesExact(GameplayTag.NONE));
    }

    @Test
    void exactIsIdentity() {
        GameplayTag a = GameplayTag.of("a");
        GameplayTag a1 = GameplayTag.of("a.1");
        assertTrue(a.matchesExact(a));
        assertFalse(a1.matchesExact(a));
        assertFalse(a.matchesExact(a1));
        assertTrue(a1.isChildOf(a));
        assertFalse(a.isChildOf(a), "isChildOf is strict");
        assertFalse(a.isChildOf(a1));
    }

    @Test
    void commonAncestor() {
        GameplayTag heavy = GameplayTag.of("ability.attack.heavy");
        GameplayTag light = GameplayTag.of("ability.attack.light");
        GameplayTag dodge = GameplayTag.of("ability.dodge");
        GameplayTag state = GameplayTag.of("state");
        assertSame(GameplayTag.of("ability.attack"), heavy.commonAncestor(light));
        assertSame(GameplayTag.of("ability"), heavy.commonAncestor(dodge));
        assertSame(GameplayTag.of("ability.attack"), heavy.commonAncestor(GameplayTag.of("ability.attack")));
        assertSame(GameplayTag.NONE, heavy.commonAncestor(state));
    }

    @Test
    void ordersByName() {
        assertTrue(GameplayTag.of("a.b").compareTo(GameplayTag.of("a.c")) < 0);
        assertTrue(GameplayTag.of("a").compareTo(GameplayTag.of("a.b")) < 0);
    }

    @Test
    void codecIsTheBareName() {
        GameplayTag tag = GameplayTag.of("state.stunned");
        var encoded = GameplayTag.CODEC.encodeStart(JsonOps.INSTANCE, tag).getOrThrow();
        assertEquals(new JsonPrimitive("state.stunned"), encoded);
        assertSame(tag, GameplayTag.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
        // a file written when the field was a String reads as the tag, folded
        assertSame(
                tag,
                GameplayTag.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive("State.Stunned"))
                        .getOrThrow());
        assertTrue(
                GameplayTag.CODEC
                        .parse(JsonOps.INSTANCE, new JsonPrimitive("bad..name"))
                        .isError(),
                "a malformed name is a decode error, not NONE");
    }

    @Test
    void unregisteredTagsExistAndMatch() {
        GameplayTag tag = GameplayTag.of("mymod.something.nobody.declared");
        assertFalse(tag.isRegistered());
        assertTrue(tag.matches(GameplayTag.of("mymod.something")));
        assertNotSame(GameplayTag.NONE, tag);
        assertEquals(-1, tag.netIndex());
    }
}
