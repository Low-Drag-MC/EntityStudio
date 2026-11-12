package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.ExactDampedTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.LinearTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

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
        assertInstanceOf(ExactDampedTurnGenerator.class, mode.turnGenerator(), "and choosing another replaces it");
    }

    @Test
    void choosingNothingGoesBackToTheDefaultRule() {
        WalkingMode mode = walking();
        TurnGeneratorRows.choose(mode, LinearTurnGenerator.ID);
        TurnGeneratorRows.choose(mode, "");
        assertNull(mode.turnGenerator(), "empty is the mover's own turn rate — Unreal's \"pass in none\"");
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

        TurnGeneratorRows.choose(mode, LinearTurnGenerator.ID); // the rebuild

        assertEquals(
                42f,
                ((LinearTurnGenerator) mode.turnGenerator()).headingRate,
                1e-4f,
                "the same kind chosen again must not replace the object being edited");
    }

    @Test
    void anUnknownKindLeavesTheModeOnItsDefaultRuleRatherThanBroken() {
        WalkingMode mode = walking();
        TurnGeneratorRows.choose(mode, "nosuchmod:whatever");
        assertNull(mode.turnGenerator());
    }

    /**
     * ⭐⭐⭐ <b>A caller outside this package can reach the mode it wants to tune</b> — Unreal's
     * {@code FindMode_Mutable(FName)}, and the reason it is public there too.
     *
     * <p>⚠️ Written after the example that fills the slot would not compile: {@code modes()} is
     * protected, so the Java API this whole feature rests on was reachable from inside the movement
     * package and nowhere else. A plug-point only its own package can plug into is the failure this
     * project keeps repeating, one level up from the usual place.
     */
    @Test
    void aModeCanBeFoundAndTunedFromOutsideTheMovementPackage() {
        CharacterMovementComponent mover = new CharacterMovementComponent();

        WalkingMode found = mover.findMode(MovementModes.WALKING, WalkingMode.class);
        assertNotNull(found, "walking is one of the modes a character movement component builds");
        found.setTurnGenerator(new LinearTurnGenerator());
        assertInstanceOf(
                LinearTurnGenerator.class,
                mover.findMode(MovementModes.WALKING, WalkingMode.class).turnGenerator(),
                "and what was set is what the next lookup finds — the same object, not a copy");

        assertNull(mover.findMode("nosuchmod:whatever"), "a mode this body does not have is null");
        assertNull(
                mover.findMode(MovementModes.WALKING, FallingMode.class),
                "and so is one that is there but is not the type the caller asked for");
    }

    /**
     * ⚠️⚠️ <b>Every kind in the picker has a name somebody can read.</b>
     *
     * <p>The label key is <b>built from the id</b> — {@code es:linear} → {@code es.movement.turn.es_linear}
     * — so a generator another mod registers gets one without an edit to {@code TurnGeneratorRows}.
     * The price is that {@code LangCoverageTest} cannot see these at all: it scans string literals,
     * and a concatenated key is invisible to it. A shipped kind with no entry would draw its raw id
     * in the dropdown, which reads as a broken build rather than a missing translation.
     */
    @Test
    void everyKindInThePickerHasALabel() throws IOException {
        String lang = Files.readString(
                Path.of("src/main/resources/assets/entitystudio/lang/en_us.json"), StandardCharsets.UTF_8);

        List<String> unnamed = new ArrayList<>();
        for (String id : TurnGenerators.ids()) {
            String key = TurnGeneratorRows.label(id);
            if (!lang.contains('"' + key + '"')) {
                unnamed.add(id + " wants " + key);
            }
        }
        assertTrue(
                lang.contains("\"" + TurnGeneratorRows.label("") + "\""),
                "and the empty choice, which is the default rule rather than a kind");
        assertTrue(unnamed.isEmpty(), "turn generator(s) with no label: " + unnamed);
    }
}
