package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The movement component's Inspector titles a group per mode and per rule by name. The keys are built from the ids
 * ({@link MovementModes#labelKey}, {@link MoveTransition#labelKey}), which {@code LangCoverageTest} cannot see, so a
 * shipped one with no entry would be titled {@code es:walking > es:leave_ground} again.
 */
class MovementInspectorNamesTest {

    @Test
    void everyModeAndRuleACharacterHasIsNamed() throws IOException {
        String lang = Files.readString(Path.of("src/main/resources/assets/es/lang/en_us.json"), StandardCharsets.UTF_8);
        ModeTable table = new CharacterMovementComponent().modes();
        List<String> unnamed = new ArrayList<>();
        for (MovementMode mode : table.all()) {
            need(lang, MovementModes.labelKey(mode.id()), unnamed);
        }
        for (MoveTransition transition : table.allTransitions()) {
            need(lang, MoveTransition.labelKey(transition.id()), unnamed);
        }
        assertTrue(unnamed.isEmpty(), "with no name: " + unnamed);
    }

    private static void need(String lang, String key, List<String> unnamed) {
        if (!lang.contains('"' + key + '"')) {
            unnamed.add(key);
        }
    }
}
