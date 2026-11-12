package com.lowdragmc.entitystudio.core.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link GameplayTagContainer}: the closure, the four has-methods, and the empty-argument rules. */
class GameplayTagContainerTest {

    private static final GameplayTag STATE = GameplayTag.of("state");
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag DEAD = GameplayTag.of("state.dead");
    private static final GameplayTag ABILITY = GameplayTag.of("ability");
    private static final GameplayTag HEAVY = GameplayTag.of("ability.attack.heavy");

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void addingATagAddsItsAncestorsToTheClosureOnly() {
        GameplayTagContainer tags = GameplayTagContainer.of(HEAVY);
        assertEquals(List.of(HEAVY), tags.explicit());
        assertTrue(tags.hasTag(HEAVY));
        assertTrue(tags.hasTag(GameplayTag.of("ability.attack")));
        assertTrue(tags.hasTag(ABILITY));
        assertTrue(tags.hasTagExact(HEAVY));
        assertFalse(tags.hasTagExact(ABILITY), "the parent was not added, it is only implied");
        assertEquals(3, tags.withParents().size());
    }

    @Test
    void addIsIdempotentAndIgnoresNone() {
        GameplayTagContainer tags = new GameplayTagContainer();
        assertTrue(tags.add(STUNNED));
        assertFalse(tags.add(STUNNED));
        assertFalse(tags.add(GameplayTag.NONE));
        assertFalse(tags.add(null));
        assertEquals(1, tags.size());
    }

    @Test
    void removingRebuildsTheClosure() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED, DEAD);
        assertTrue(tags.remove(STUNNED));
        assertFalse(tags.hasTag(STUNNED));
        assertTrue(tags.hasTag(STATE), "state is still implied by state.dead");
        assertTrue(tags.remove(DEAD));
        assertFalse(tags.hasTag(STATE));
        assertTrue(tags.isEmpty());
        assertFalse(tags.remove(DEAD));
    }

    @Test
    void removingAParentDoesNotRemoveItsChildren() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED);
        assertFalse(tags.remove(STATE), "state was never explicit");
        assertTrue(tags.hasTag(STUNNED));
    }

    @Test
    void hasAnyOfEmptyIsFalseAndHasAllOfEmptyIsTrue() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED);
        GameplayTagContainer none = new GameplayTagContainer();
        assertFalse(tags.hasAny(none));
        assertTrue(tags.hasAll(none));
        assertFalse(tags.hasAnyExact(none));
        assertTrue(tags.hasAllExact(none));
        assertFalse(tags.hasAny(null));
        assertTrue(tags.hasAll(null));
        // and an empty container against a non-empty one
        assertFalse(none.hasAny(tags));
        assertFalse(none.hasAll(tags));
    }

    @Test
    void hasAnyAndHasAllAreHierarchical() {
        GameplayTagContainer held = GameplayTagContainer.of(STUNNED, HEAVY);
        assertTrue(held.hasAny(GameplayTagContainer.of(STATE)));
        assertTrue(held.hasAll(GameplayTagContainer.of(STATE, ABILITY)));
        assertFalse(held.hasAll(GameplayTagContainer.of(STATE, DEAD)));
        assertFalse(held.hasAnyExact(GameplayTagContainer.of(STATE)));
        assertTrue(held.hasAnyExact(GameplayTagContainer.of(STATE, STUNNED)));
        assertTrue(held.hasAllExact(GameplayTagContainer.of(STUNNED, HEAVY)));
        assertFalse(held.hasAllExact(GameplayTagContainer.of(STUNNED, ABILITY)));
    }

    @Test
    void filterKeepsWhatIsUnderTheOther() {
        GameplayTagContainer held = GameplayTagContainer.of(STUNNED, DEAD, HEAVY);
        assertEquals(GameplayTagContainer.of(STUNNED, DEAD), held.filter(GameplayTagContainer.of(STATE)));
        assertEquals(GameplayTagContainer.of(STUNNED), held.filterExact(GameplayTagContainer.of(STUNNED, STATE)));
        assertTrue(held.filter(new GameplayTagContainer()).isEmpty());
    }

    @Test
    void equalityIgnoresOrder() {
        assertEquals(GameplayTagContainer.of(STUNNED, DEAD), GameplayTagContainer.of(DEAD, STUNNED));
        assertEquals(
                GameplayTagContainer.of(STUNNED, DEAD).hashCode(),
                GameplayTagContainer.of(DEAD, STUNNED).hashCode());
        assertNotEquals(GameplayTagContainer.of(STUNNED), GameplayTagContainer.of(STATE));
        assertNotEquals(GameplayTagContainer.of(STUNNED), GameplayTagContainer.of(STUNNED, DEAD));
    }

    @Test
    void firstAndSet() {
        GameplayTagContainer tags = GameplayTagContainer.of(DEAD, STUNNED);
        assertSame(DEAD, tags.first());
        assertSame(GameplayTag.NONE, new GameplayTagContainer().first());
        tags.set(GameplayTagContainer.of(HEAVY));
        assertEquals(List.of(HEAVY), tags.explicit());
        tags.set(tags);
        assertEquals(List.of(HEAVY), tags.explicit(), "setting to itself is a no-op");
        tags.set(null);
        assertTrue(tags.isEmpty());
    }

    @Test
    void addAllAndRemoveAll() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED);
        assertTrue(tags.addAll(GameplayTagContainer.of(STUNNED, DEAD)));
        assertFalse(tags.addAll(GameplayTagContainer.of(STUNNED)));
        assertEquals(2, tags.size());
        assertTrue(tags.removeAll(GameplayTagContainer.of(DEAD, HEAVY)));
        assertEquals(List.of(STUNNED), tags.explicit());
        assertFalse(tags.removeAll(new GameplayTagContainer()));
    }

    @Test
    void codecIsAListOfNamesAsTheMontageWroteThem() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED, HEAVY);
        var encoded =
                GameplayTagContainer.CODEC.encodeStart(JsonOps.INSTANCE, tags).getOrThrow();
        JsonArray expected = new JsonArray();
        expected.add(new JsonPrimitive("state.stunned"));
        expected.add(new JsonPrimitive("ability.attack.heavy"));
        assertEquals(expected, encoded);
        assertEquals(
                tags,
                GameplayTagContainer.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
        // the pre-tag montage file: a list of arbitrary-case strings
        JsonArray old = new JsonArray();
        old.add(new JsonPrimitive("Attack"));
        assertEquals(
                GameplayTagContainer.of(GameplayTag.of("attack")),
                GameplayTagContainer.CODEC.parse(JsonOps.INSTANCE, old).getOrThrow());
    }

    @Test
    void textFormRoundTripsAndSkipsWhatIsNotATag() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED, HEAVY);
        assertEquals("state.stunned, ability.attack.heavy", tags.write());
        assertEquals(tags, GameplayTagContainer.parse("state.stunned, ability.attack.heavy"));
        assertEquals(tags, GameplayTagContainer.parse(" State.Stunned ;ability.attack.heavy  "));
        assertEquals(GameplayTagContainer.of(STUNNED), GameplayTagContainer.parse("state.stunned, bad..name"));
        assertTrue(GameplayTagContainer.parse("").isEmpty());
        assertTrue(GameplayTagContainer.parse(null).isEmpty());
        assertEquals("[state.stunned]", GameplayTagContainer.of(STUNNED).toString());
    }

    @Test
    void theImmutableViewRefusesWritesAndFollowsTheOriginal() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED);
        GameplayTagContainer view = tags.immutable();
        assertThrows(UnsupportedOperationException.class, () -> view.add(DEAD));
        assertThrows(UnsupportedOperationException.class, () -> view.remove(STUNNED));
        assertThrows(UnsupportedOperationException.class, view::clear);
        assertThrows(UnsupportedOperationException.class, () -> GameplayTagContainer.EMPTY.add(DEAD));
        assertSame(view, view.immutable());
        assertTrue(view.hasTag(STUNNED));
        assertTrue(GameplayTagContainer.EMPTY.isEmpty());
        // a view, not a copy: what is added to the original afterwards shows through it
        tags.add(DEAD);
        assertTrue(view.hasTag(DEAD), "the view follows the original");
        assertEquals(2, view.size());
        tags.remove(STUNNED);
        assertFalse(view.hasTag(STUNNED));
    }

    @Test
    void copyIsIndependent() {
        GameplayTagContainer tags = GameplayTagContainer.of(STUNNED);
        GameplayTagContainer copy = tags.copy();
        copy.add(DEAD);
        assertEquals(1, tags.size());
        assertEquals(2, copy.size());
    }

    @Test
    void ofNames() {
        assertEquals(
                GameplayTagContainer.of(STUNNED, DEAD),
                GameplayTagContainer.ofNames(List.of("State.Stunned", "state.dead", "")));
    }
}
