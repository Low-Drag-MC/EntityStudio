package com.lowdragmc.entitystudio.core.tags;

import static com.lowdragmc.entitystudio.core.tags.GameplayTagLibrary.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link GameplayTagLibrary}: each function answering as Unreal's {@code UBlueprintGameplayTagLibrary} does
 * ({@code BlueprintGameplayTagLibrary.cpp}) — the hierarchy one way only, the empty-argument rules, the empty tag
 * matching nothing — but where it says otherwise: the three that change a container hand back a new one, and a
 * container made from a list is a set.
 */
class GameplayTagLibraryTest {

    private static final GameplayTag STATE = GameplayTag.of("state");
    private static final GameplayTag ARMED = GameplayTag.of("state.armed");
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag HEAVY = GameplayTag.of("ability.attack.heavy");
    private static final GameplayTag ATTACK = GameplayTag.of("ability.attack");

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    private static GameplayTagContainer held(GameplayTag... tags) {
        return GameplayTagContainer.of(tags);
    }

    /** {@code MatchesTag}: Tag One under Tag Two, never the other way; exact is the very tag; the empty tag, nothing. */
    @Test
    void oneTagMatchesAnotherDownwardOnly() {
        assertTrue(matchesTag(HEAVY, ATTACK, false));
        assertFalse(matchesTag(ATTACK, HEAVY, false), "a parent does not match its child");
        assertFalse(matchesTag(HEAVY, ATTACK, true), "exact wants the very tag");
        assertTrue(matchesTag(HEAVY, HEAVY, true));
        assertFalse(matchesTag(GameplayTag.NONE, GameplayTag.NONE, false), "the empty tag matches nothing");
        assertFalse(matchesTag(GameplayTag.NONE, GameplayTag.NONE, true), "not even itself, exactly");
    }

    /** {@code MatchesAnyTags}: Tag One under any tag of the container; exact wants one of them itself. */
    @Test
    void oneTagMatchesAnyOfAContainer() {
        assertTrue(matchesAnyTags(ARMED, held(HEAVY, STATE), false));
        assertFalse(matchesAnyTags(STATE, held(ARMED), false), "a parent is not under its child");
        assertFalse(matchesAnyTags(ARMED, held(STATE), true));
        assertTrue(matchesAnyTags(ARMED, held(STUNNED, ARMED), true));
        assertFalse(matchesAnyTags(ARMED, held(), false), "nothing to match");
    }

    /** {@code EqualEqual_GameplayTag}: the same tag; two empty tags are equal though neither matches the other. */
    @Test
    void equalityIsTheTag() {
        assertTrue(equalGameplayTag(ARMED, GameplayTag.of("State.Armed")), "one tag per name, whatever its case");
        assertFalse(equalGameplayTag(ARMED, STATE));
        assertTrue(equalGameplayTag(GameplayTag.NONE, GameplayTag.NONE), "Unreal's == compares names: both empty");
        assertTrue(notEqualGameplayTag(ARMED, STATE));
        assertFalse(notEqualGameplayTag(GameplayTag.NONE, GameplayTag.NONE));
    }

    @Test
    void aTagSaysWhatItIs() {
        assertTrue(isGameplayTagValid(ARMED));
        assertFalse(isGameplayTagValid(GameplayTag.NONE));
        assertEquals("state.armed", getTagName(ARMED));
        assertEquals("", getTagName(GameplayTag.NONE));
        assertSame(ARMED, makeLiteralGameplayTag(ARMED));
        assertSame(ATTACK, getTagDirectParent(HEAVY));
        assertSame(GameplayTag.NONE, getTagDirectParent(STATE), "a root's parent is the empty tag");
        assertEquals(3, getTagDepth(HEAVY));
        assertEquals(0, getTagDepth(GameplayTag.NONE));
        assertEquals("state.armed", getDebugStringFromGameplayTag(ARMED));
    }

    /** {@code HasTag} / {@code HasAnyTags} / {@code HasAllTags}: hierarchical from the container's side; any of none is false, all of none true. */
    @Test
    void aContainerHasTags() {
        GameplayTagContainer tags = held(ARMED, HEAVY);
        assertEquals(2, getNumGameplayTagsInContainer(tags));
        assertTrue(hasTag(tags, STATE, false), "a container holding state.armed has state");
        assertFalse(hasTag(tags, STATE, true));
        assertFalse(hasTag(held(STATE), ARMED, false), "one holding state does not have state.armed");
        assertFalse(hasTag(tags, GameplayTag.NONE, false));
        assertTrue(hasAnyTags(tags, held(STUNNED, ATTACK), false));
        assertFalse(hasAnyTags(tags, held(STUNNED, ATTACK), true));
        assertFalse(hasAnyTags(tags, held(), false), "any of none is false");
        assertTrue(hasAllTags(tags, held(STATE, ATTACK), false));
        assertFalse(hasAllTags(tags, held(STATE, ATTACK), true));
        assertTrue(hasAllTags(tags, held(), true), "all of none is true");
    }

    /** {@code Filter}: the container's own tags that are under one of the other's; exact, those the other has itself. */
    @Test
    void aContainerIsFiltered() {
        GameplayTagContainer tags = held(ARMED, STUNNED, HEAVY);
        assertEquals(held(ARMED, STUNNED), filter(tags, held(STATE), false));
        assertEquals(held(), filter(tags, held(STATE), true));
        assertEquals(held(HEAVY), filter(tags, held(HEAVY, STATE), true));
    }

    /**
     * {@code EqualEqual_GameplayTagContainer}: the same tags, in any order ({@code FGameplayTagContainer::operator==}).
     */
    @Test
    void containersAreEqualByTheirTags() {
        assertTrue(equalGameplayTagContainer(held(ARMED, HEAVY), held(HEAVY, ARMED)));
        assertFalse(equalGameplayTagContainer(held(ARMED), held(STATE)));
        assertTrue(notEqualGameplayTagContainer(held(ARMED), held(ARMED, HEAVY)));
    }

    /** Add, remove and append hand back a new container and leave the one given as it was. */
    @Test
    void theChangesHandBackANewContainer() {
        GameplayTagContainer tags = held(ARMED);
        GameplayTagContainer added = addGameplayTag(tags, HEAVY);
        assertEquals(held(ARMED, HEAVY), added);
        assertEquals(held(ARMED), tags, "the container given is untouched");
        assertEquals(held(ARMED), addGameplayTag(tags, GameplayTag.NONE), "the empty tag is not added");
        GameplayTagContainer removed = removeGameplayTag(added, ARMED);
        assertEquals(held(HEAVY), removed);
        assertEquals(held(ARMED, HEAVY), added);
        assertEquals(held(ARMED), removeGameplayTag(held(ARMED), STATE), "a parent is not its children");
        assertEquals(held(ARMED, HEAVY, STUNNED), appendGameplayTagContainers(tags, held(HEAVY, STUNNED, ARMED)));
        assertEquals(held(ARMED), tags);
        assertNotSame(tags, addGameplayTag(tags, ARMED), "a new one even when nothing changed");
    }

    @Test
    void containersAreMadeAndTakenApart() {
        GameplayTagContainer tags = held(ARMED, HEAVY);
        assertSame(tags, makeLiteralGameplayTagContainer(tags));
        assertEquals(
                tags,
                makeGameplayTagContainerFromArray(List.of(ARMED, HEAVY, ARMED, GameplayTag.NONE)),
                "each tag once and no empty one: a container here is a set, where Unreal's CreateFromArray appends "
                        + "the list as it is");
        assertEquals(held(ARMED), makeGameplayTagContainerFromTag(ARMED));
        assertEquals(held(), makeGameplayTagContainerFromTag(GameplayTag.NONE), "the empty tag makes an empty one");
        assertEquals(List.of(HEAVY, ARMED), breakGameplayTagContainer(held(HEAVY, ARMED)), "in the order they went in");
        assertEquals(
                "state.armed, ability.attack.heavy",
                getDebugStringFromGameplayTagContainer(tags),
                "Unreal's ToStringSimple");
    }

    /** Queries: the empty one matches nothing; the three shortcuts are queries even over no tags. */
    @Test
    void queriesMatchAsUnrealsDo() {
        GameplayTagContainer tags = held(ARMED);
        assertTrue(isTagQueryEmpty(GameplayTagQuery.EMPTY));
        assertFalse(doesContainerMatchTagQuery(tags, GameplayTagQuery.EMPTY), "the empty query matches nothing");
        GameplayTagQuery written = GameplayTagQuery.parse("allOf(any(state), none(state.stunned))");
        assertSame(written, makeGameplayTagQuery(written));
        assertTrue(doesContainerMatchTagQuery(tags, written));
        assertFalse(doesContainerMatchTagQuery(held(ARMED, STUNNED), written));
        assertTrue(doesContainerMatchTagQuery(tags, makeGameplayTagQueryMatchAnyTags(held(STATE, HEAVY))));
        assertFalse(doesContainerMatchTagQuery(tags, makeGameplayTagQueryMatchAllTags(held(STATE, HEAVY))));
        assertTrue(doesContainerMatchTagQuery(tags, makeGameplayTagQueryMatchNoTags(held(STUNNED))));
        assertFalse(isTagQueryEmpty(makeGameplayTagQueryMatchAnyTags(held())), "over no tags, still a query");
        assertFalse(doesContainerMatchTagQuery(tags, makeGameplayTagQueryMatchAnyTags(held())), "any of none");
        assertTrue(doesContainerMatchTagQuery(tags, makeGameplayTagQueryMatchAllTags(held())), "all of none");
        assertTrue(doesContainerMatchTagQuery(tags, makeGameplayTagQueryMatchNoTags(held())), "none of none");
    }
}
