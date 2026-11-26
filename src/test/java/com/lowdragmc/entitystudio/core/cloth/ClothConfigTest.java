package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Every field of a cloth's configuration is copied by {@link ClothConfig#set} and {@link ClothConfig#copy} and told
 * apart by {@link ClothConfig#equals}: a field one of them forgets is an edit the editor's undo, the asset's save or the
 * running cloth's "did it change" silently drops. Found by reflection, so a field added later is checked too.
 */
public class ClothConfigTest {

    @Test
    void setCopyAndEqualsCoverEveryField() throws IllegalAccessException {
        int checked = 0;
        for (Field field : ClothConfig.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || !Modifier.isPublic(field.getModifiers())) {
                continue;
            }
            ClothConfig moved = new ClothConfig();
            move(field, moved);
            String name = field.getName();
            assertNotEquals(new ClothConfig(), moved, name + ": equals does not see it");
            assertEquals(moved, moved.copy(), name + ": copy loses it");
            assertEquals(moved, new ClothConfig().set(moved), name + ": set loses it");
            checked++;
        }
        assertTrue(checked > 50, "the fields were found: " + checked);
    }

    /** Moves {@code field} of {@code config} off its default, whatever its type. Shared with the codec's test. */
    public static void move(Field field, ClothConfig config) throws IllegalAccessException {
        Class<?> type = field.getType();
        Object value = field.get(config);
        if (type == float.class) {
            field.setFloat(config, field.getFloat(config) + 0.375f);
        } else if (type == int.class) {
            field.setInt(config, field.getInt(config) + 3);
        } else if (type == boolean.class) {
            field.setBoolean(config, !field.getBoolean(config));
        } else if (type.isEnum()) {
            Object[] constants = type.getEnumConstants();
            field.set(config, constants[(((Enum<?>) value).ordinal() + 1) % constants.length]);
        } else if (value instanceof Vector3f vector) {
            vector.add(0.25f, -0.5f, 0.75f);
        } else if (value instanceof ClothWeightedValue weighted) {
            weighted.set(weighted.low + 0.125f, weighted.high + 0.25f);
        } else {
            throw new AssertionError(field.getName() + ": a field of a type this test does not know, " + type);
        }
    }
}
