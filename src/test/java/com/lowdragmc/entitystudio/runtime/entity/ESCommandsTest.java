package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import org.junit.jupiter.api.Test;

/**
 * What {@code /es status} says the body faces. It runs on the server, which never knows the perspective its player
 * looks through, and it once named the third-person rule alone: wrong for a player in first person whenever the two
 * rules differ.
 */
class ESCommandsTest {

    @Test
    void theFacingLineNamesBothRulesWhenTheyDiffer() {
        PlayerInputComponent input = new PlayerInputComponent();
        input.setOrientRotationToMovement(true);
        input.setOrientRotationToMovementFirstPerson(false);
        assertEquals("the travel in third person, the camera in first", ESCommands.facingRule(input));

        input.setOrientRotationToMovementFirstPerson(true);
        assertEquals("the travel", ESCommands.facingRule(input), "one rule when both perspectives follow it");

        assertEquals("whatever its producer asks for", ESCommands.facingRule(null));
    }

    /** The mode by its name, which the player's client reads in their language, where it once printed the id. */
    @Test
    void theMoverLineNamesTheMode() {
        EsEnglish.speak();
        try {
            String speed = String.format("%.2f", 1.5f);
            assertEquals(
                    "character_movement (Walking, " + speed + " b/s)",
                    ESCommands.moverLine("character_movement", MovementModes.WALKING, 1.5f)
                            .getString());
            assertEquals(
                    "character_movement (othermod:hover, " + speed + " b/s)",
                    ESCommands.moverLine("character_movement", "othermod:hover", 1.5f)
                            .getString(),
                    "a mode no language names, by its id");
        } finally {
            EsEnglish.restore();
        }
    }
}
