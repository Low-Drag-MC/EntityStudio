package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.ExactDampedTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.LinearTurnGenerator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * <b>The Inspector's side of the turn generator slot</b> — that an author can reach it at all.
 *
 * <p>⚠️⚠️⚠️ This exists because of the failure this project keeps repeating: the mechanism built
 * and the way to reach it left out. {@code Is Finished} compiled, was documented and was tested,
 * and no author could place it because it was registered for the wrong graph type; the mixer's
 * rules were transcribed and the mixer itself was hardcoded. A picker nothing can call is the same
 * shape, and no scenario proves otherwise — opening the editor draws whatever rows exist without
 * anybody asserting which.
 */
class TurnGeneratorRowsTest {

    private static WalkingMode walking() {
        return (WalkingMode) new CharacterMovementComponent().modes().get(MovementModes.WALKING);
    }

    @Test
    void choosingAKindInstallsThatKind() {
        WalkingMode mode = walking();
        assertNull(mode.turnGenerator(), "a fresh mode turns by the mover's rate");

        TurnGeneratorRows.choose(mode, LinearTurnGenerator.ID);
        assertInstanceOf(LinearTurnGenerator.class, mode.turnGenerator());

        TurnGeneratorRows.choose(mode, ExactDampedTurnGenerator.ID);
        assertInstanceOf(ExactDampedTurnGenerator.class, mode.turnGenerator(),
                "and choosing another replaces it");
    }

    @Test
    void choosingNothingGoesBackToTheDefaultRule() {
        WalkingMode mode = walking();
        TurnGeneratorRows.choose(mode, LinearTurnGenerator.ID);
        TurnGeneratorRows.choose(mode, "");
        assertNull(mode.turnGenerator(),
                "empty is the mover's own turn rate — Unreal's \"pass in none\"");
    }

    /**
     * ⭐⭐⭐ The one that is easy to get wrong and hard to see. The selector calls its setter every
     * time the group is rebuilt, and editing one of the nested dials <b>is</b> a rebuild — so a
     * setter that installs a fresh generator unconditionally throws away the number just typed, and
     * the symptom is a field that will not hold a value.
     */
    @Test
    void rebuildingWithTheSameKindKeepsTheDialsThatWereEdited() {
        WalkingMode mode = walking();
        TurnGeneratorRows.choose(mode, LinearTurnGenerator.ID);
        ((LinearTurnGenerator) mode.turnGenerator()).headingRate = 42f;

        TurnGeneratorRows.choose(mode, LinearTurnGenerator.ID);   // the rebuild

        assertEquals(42f, ((LinearTurnGenerator) mode.turnGenerator()).headingRate, 1e-4f,
                "the same kind chosen again must not replace the object being edited");
    }

    @Test
    void anUnknownKindLeavesTheModeOnItsDefaultRuleRatherThanBroken() {
        WalkingMode mode = walking();
        TurnGeneratorRows.choose(mode, "nosuchmod:whatever");
        assertNull(mode.turnGenerator());
    }
}
