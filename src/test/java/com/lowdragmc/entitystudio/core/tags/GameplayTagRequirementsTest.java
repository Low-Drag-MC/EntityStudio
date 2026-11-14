package com.lowdragmc.entitystudio.core.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link GameplayTagRequirements}: Unreal's {@code FGameplayTagRequirements::RequirementsMet}, all three parts. */
class GameplayTagRequirementsTest {

    private static final GameplayTag ARMED = GameplayTag.of("state.armed");
    private static final GameplayTag STUNNED = GameplayTag.of("state.stunned");
    private static final GameplayTag DEAD = GameplayTag.of("state.dead");
    private static final GameplayTag STATE = GameplayTag.of("state");

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void emptyRequirementsPassEverything() {
        GameplayTagRequirements none = new GameplayTagRequirements();
        assertTrue(none.isEmpty());
        assertTrue(none.met(new GameplayTagContainer()));
        assertTrue(none.met(GameplayTagContainer.of(DEAD)));
        assertTrue(none.met(new GameplayTagCountContainer()));
    }

    @Test
    void requireIsHasAllAndIgnoreIsNotHasAny() {
        GameplayTagRequirements gate = new GameplayTagRequirements(
                GameplayTagContainer.of(ARMED), GameplayTagContainer.of(STUNNED, DEAD), null);
        assertFalse(gate.isEmpty());
        assertTrue(gate.met(GameplayTagContainer.of(ARMED)));
        assertFalse(gate.met(new GameplayTagContainer()), "armed is required");
        assertFalse(gate.met(GameplayTagContainer.of(ARMED, DEAD)), "dead is ignored");
        // hierarchical on both sides
        GameplayTagRequirements anyState =
                new GameplayTagRequirements(GameplayTagContainer.of(STATE), new GameplayTagContainer(), null);
        assertTrue(anyState.met(GameplayTagContainer.of(DEAD)));
        GameplayTagRequirements noState =
                new GameplayTagRequirements(new GameplayTagContainer(), GameplayTagContainer.of(STATE), null);
        assertFalse(noState.met(GameplayTagContainer.of(DEAD)));
    }

    @Test
    void theQueryOnlyCountsWhenWritten() {
        GameplayTagRequirements gate = new GameplayTagRequirements(
                new GameplayTagContainer(), new GameplayTagContainer(), GameplayTagQuery.parse("none(state.dead)"));
        assertFalse(gate.isEmpty());
        assertTrue(gate.met(GameplayTagContainer.of(ARMED)));
        assertFalse(gate.met(GameplayTagContainer.of(DEAD)));
        gate.setQuery(null);
        assertTrue(gate.isEmpty());
        assertTrue(gate.met(GameplayTagContainer.of(DEAD)), "an empty query is no requirement, not 'matches nothing'");
    }

    @Test
    void againstCounts() {
        GameplayTagRequirements gate = new GameplayTagRequirements(
                GameplayTagContainer.of(ARMED),
                GameplayTagContainer.of(STUNNED),
                GameplayTagQuery.parse("none(state.dead)"));
        GameplayTagCountContainer counts = new GameplayTagCountContainer();
        assertFalse(gate.met(counts));
        counts.updateCount(ARMED, 1);
        assertTrue(gate.met(counts));
        counts.updateCount(STUNNED, 1);
        assertFalse(gate.met(counts));
        counts.updateCount(STUNNED, -1);
        counts.updateCount(DEAD, 1);
        assertFalse(gate.met(counts));
    }

    @Test
    void copyAndEquality() {
        GameplayTagRequirements gate = new GameplayTagRequirements(
                GameplayTagContainer.of(ARMED),
                GameplayTagContainer.of(STUNNED),
                GameplayTagQuery.parse("none(state.dead)"));
        GameplayTagRequirements copy = gate.copy();
        assertEquals(gate, copy);
        assertEquals(gate.hashCode(), copy.hashCode());
        copy.require().add(DEAD);
        assertNotEquals(gate, copy);
        assertEquals(1, gate.require().size(), "the copy has its own containers");
        assertTrue(gate.toString().contains("query none(state.dead)"));
    }
}
