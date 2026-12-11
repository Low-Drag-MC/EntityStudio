package com.lowdragmc.entitystudio.runtime.script;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Which Inspector rows {@link EsMovementTypeHandles#pickModes} turns into the mode list: every authored mode a
 * character carries, and nothing else. A row left out is a text box an author has to know the ids for. And what the
 * list offers there: the mover's own modes, not every mover's.
 */
class ModeFieldRowsTest {

    @Test
    void theModeRowsAreTheModeFields() {
        assertEquals(
                Set.of("groundMovementMode", "airMovementMode", "swimmingMovementMode"),
                modeFields(new CharacterMovementSettings()),
                "the modes a character hands over to");
        assertEquals(
                Set.of("startingMovementMode"),
                modeFields(new CharacterMovementComponent()),
                "and the one it starts in");
    }

    @Test
    void aMoversRowsOfferItsOwnModesOnly() {
        List<String> own = new CharacterMovementComponent().declaredModeIds();
        List<String> offered = new ArrayList<>();
        EsMovementTypeHandles.search("", offered::add, own);
        List<String> expected = new ArrayList<>();
        expected.add("");
        expected.addAll(own);
        assertEquals(expected, offered, "nothing chosen, then the character's modes, in its order");

        List<String> typed = new ArrayList<>();
        EsMovementTypeHandles.search("mymod:hovering", typed::add, own);
        assertEquals(List.of("mymod:hovering"), typed, "and a mode added at run time, named by hand");
    }

    private static Set<String> modeFields(Object owner) {
        Set<String> names = new TreeSet<>();
        for (Class<?> type = owner.getClass(); type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (EsMovementTypeHandles.isModeField(field, owner)) {
                    names.add(field.getName());
                }
            }
        }
        return names;
    }
}
