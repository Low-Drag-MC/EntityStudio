package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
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
}
