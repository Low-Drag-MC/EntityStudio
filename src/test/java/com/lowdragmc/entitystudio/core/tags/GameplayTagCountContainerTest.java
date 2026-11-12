package com.lowdragmc.entitystudio.core.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link GameplayTagCountContainer}: counts up the hierarchy, and the two event flavours. */
class GameplayTagCountContainerTest {

    private static final GameplayTag STATE = GameplayTag.of("state");
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag DEAD = GameplayTag.of("state.dead");
    private static final GameplayTag HEAVY = GameplayTag.of("ability.attack.heavy");

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void countsAccumulateUpTheChain() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        assertTrue(counts.updateCount(STUNNED, 1), "0 → 1 crosses zero");
        assertFalse(counts.updateCount(STUNNED, 1), "1 → 2 does not");
        assertTrue(counts.updateCount(DEAD, 1));
        assertEquals(2, counts.explicitCount(STUNNED));
        assertEquals(2, counts.count(STUNNED));
        assertEquals(3, counts.count(STATE), "state holds both children's counts");
        assertEquals(0, counts.explicitCount(STATE), "state itself was never added");
        assertTrue(counts.hasTag(STATE));
        assertFalse(counts.hasTagExact(STATE));
        assertTrue(counts.hasTagExact(STUNNED));
    }

    @Test
    void removingNeverGoesBelowZero() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        assertFalse(counts.updateCount(STUNNED, -1), "removing what was never added is nothing");
        assertEquals(0, counts.count(STUNNED));
        counts.updateCount(STUNNED, 1);
        assertTrue(counts.updateCount(STUNNED, -5));
        assertEquals(0, counts.count(STUNNED));
        assertEquals(0, counts.count(STATE));
        assertTrue(counts.isEmpty());
    }

    @Test
    void setCountReplacesTheExplicitCountAndFixesTheChain() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        counts.updateCount(STUNNED, 3);
        counts.updateCount(DEAD, 1);
        assertTrue(counts.setCount(STUNNED, 0));
        assertEquals(1, counts.count(STATE));
        assertFalse(counts.setCount(STUNNED, 0));
        assertTrue(counts.setCount(STUNNED, 2));
        assertEquals(3, counts.count(STATE));
        assertFalse(counts.setCount(STUNNED, 5), "2 → 5 does not cross zero");
        assertEquals(6, counts.count(STATE));
    }

    @Test
    void theHasMethodsFollowTheContainerRules() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        counts.updateCount(STUNNED, 1);
        counts.updateCount(HEAVY, 1);
        GameplayTagContainer none = new GameplayTagContainer();
        assertFalse(counts.hasAny(none));
        assertTrue(counts.hasAll(none));
        assertFalse(counts.hasAnyExact(none));
        assertTrue(counts.hasAllExact(none));
        assertTrue(counts.hasAny(GameplayTagContainer.of(STATE)));
        assertTrue(counts.hasAll(GameplayTagContainer.of(STATE, GameplayTag.of("ability"))));
        assertFalse(counts.hasAll(GameplayTagContainer.of(STATE, DEAD)));
        assertFalse(counts.hasAnyExact(GameplayTagContainer.of(STATE)));
        assertTrue(counts.hasAllExact(GameplayTagContainer.of(STUNNED, HEAVY)));
    }

    @Test
    void newOrRemovedFiresOnlyAtZeroCrossings() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<String> heard = new ArrayList<>();
        counts.addListener(
                STUNNED,
                GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, count, was) -> heard.add(tag.name() + "=" + count));
        counts.updateCount(STUNNED, 1);
        counts.updateCount(STUNNED, 1);
        counts.updateCount(STUNNED, -1);
        counts.updateCount(STUNNED, -1);
        assertEquals(List.of("state.stunned=1", "state.stunned=0"), heard);
    }

    @Test
    void anyCountChangeFiresOnEveryChange() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<Integer> heard = new ArrayList<>();
        counts.addListener(
                STUNNED, GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE, (tag, count, was) -> heard.add(count));
        counts.updateCount(STUNNED, 1);
        counts.updateCount(STUNNED, 1);
        counts.updateCount(STUNNED, -2);
        counts.updateCount(STUNNED, -1); // no change: nothing to hear
        assertEquals(List.of(1, 2, 0), heard);
    }

    @Test
    void aListenerOnTheParentHearsTheChildAndGetsTheParentsCount() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<String> heard = new ArrayList<>();
        counts.addListener(
                STATE,
                GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                (tag, count, was) -> heard.add(tag.name() + "=" + count));
        counts.updateCount(STUNNED, 1);
        counts.updateCount(DEAD, 1);
        counts.updateCount(STUNNED, -1);
        assertEquals(List.of("state=1", "state=2", "state=1"), heard);
    }

    @Test
    void aParentListenerOnNewOrRemovedHearsOnlyTheParentsOwnCrossings() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<String> heard = new ArrayList<>();
        counts.addListener(
                STATE,
                GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, count, was) -> heard.add(tag.name() + "=" + count));
        counts.updateCount(STUNNED, 1); // state 0→1: significant
        counts.updateCount(DEAD, 1); // state 1→2: not
        counts.updateCount(STUNNED, -1); // state 2→1: not
        counts.updateCount(DEAD, -1); // state 1→0: significant
        assertEquals(List.of("state=1", "state=0"), heard);
    }

    @Test
    void theGenericListenerHearsEveryTagInTheChain() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<String> heard = new ArrayList<>();
        counts.addListener(
                GameplayTagCountContainer.EventType.NEW_OR_REMOVED, (tag, count, was) -> heard.add(tag.name()));
        counts.updateCount(HEAVY, 1);
        assertEquals(List.of("ability.attack.heavy", "ability.attack", "ability"), heard);
    }

    @Test
    void aListenerIsToldTheCountBeforeAsWell() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<String> heard = new ArrayList<>();
        counts.addListener(
                STATE,
                GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                (tag, count, was) -> heard.add(was + "->" + count));
        counts.updateCount(STUNNED, 2);
        counts.updateCount(DEAD, 1);
        counts.setCount(STUNNED, 0);
        assertEquals(List.of("0->2", "2->3", "3->1"), heard);
    }

    @Test
    void aListenerSeesTheWholeChangeApplied() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<Integer> parentCountWhenChildFired = new ArrayList<>();
        counts.addListener(
                STUNNED,
                GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE,
                (tag, count, was) -> parentCountWhenChildFired.add(counts.count(STATE)));
        counts.updateCount(STUNNED, 1);
        assertEquals(List.of(1), parentCountWhenChildFired, "the parent was already updated when the child fired");
    }

    @Test
    void aListenerMayRemoveItselfWhileFiring() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<Integer> heard = new ArrayList<>();
        GameplayTagCountContainer.Registration[] self = new GameplayTagCountContainer.Registration[1];
        self[0] =
                counts.addListener(STUNNED, GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE, (tag, count, was) -> {
                    heard.add(count);
                    counts.removeListener(self[0]);
                });
        counts.updateCount(STUNNED, 1);
        counts.updateCount(STUNNED, 1);
        assertEquals(List.of(1), heard);
        assertFalse(counts.hasListeners(STUNNED));
    }

    @Test
    void removingAListener() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        List<Integer> heard = new ArrayList<>();
        var registration = counts.addListener(
                STUNNED, GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE, (tag, count, was) -> heard.add(count));
        var generic = counts.addListener(
                GameplayTagCountContainer.EventType.ANY_COUNT_CHANGE, (tag, count, was) -> heard.add(-count));
        counts.removeListener(registration);
        counts.removeListener(generic);
        counts.removeListener(null);
        counts.updateCount(STUNNED, 1);
        assertTrue(heard.isEmpty());
    }

    @Test
    void clearTellsEveryListenerTheTagIsGone() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        counts.updateCount(STUNNED, 2);
        counts.updateCount(HEAVY, 1);
        List<String> heard = new ArrayList<>();
        counts.addListener(
                GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, count, was) -> heard.add(tag.name() + "=" + count));
        counts.clear();
        assertTrue(counts.isEmpty());
        assertEquals(0, counts.count(STATE));
        assertTrue(heard.contains("state.stunned=0"));
        assertTrue(heard.contains("state=0"));
        assertTrue(heard.contains("ability=0"));
        counts.clear(); // nothing held: nothing said
    }

    @Test
    void explicitTagsIsALiveView() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        GameplayTagContainer view = counts.explicitTags();
        assertTrue(view.isEmpty());
        counts.updateCount(STUNNED, 1);
        assertTrue(view.hasTagExact(STUNNED));
        assertTrue(view.hasTag(STATE));
        counts.updateCount(STUNNED, -1);
        assertTrue(view.isEmpty());
        assertEquals(1, counts.size() + 1);
    }

    @Test
    void updateCountsAppliesToEveryTagOfAContainer() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        counts.updateCounts(GameplayTagContainer.of(STUNNED, DEAD), 1);
        assertEquals(2, counts.count(STATE));
        counts.updateCounts(GameplayTagContainer.of(STUNNED, DEAD), -1);
        assertTrue(counts.isEmpty());
    }

    @Test
    void forEachExplicitAndToString() {
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        counts.updateCount(STUNNED, 2);
        List<String> seen = new ArrayList<>();
        counts.forEachExplicit((tag, count) -> seen.add(tag.name() + count));
        assertEquals(List.of("state.stunned2"), seen);
        assertEquals("{state.stunned=2}", counts.toString());
    }
}
