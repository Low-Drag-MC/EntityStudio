package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The two things {@code copyFrom} has to get right</b>, neither of which shows up as a failure
 * anywhere near the place it goes wrong.
 *
 * <p>Every tick derives a copy of the authored settings and lets the modifiers change the copy, so
 * a field the copy forgets silently reverts to its default for every modified tick, and a vector
 * the copy <i>shares</i> hands a modifier a pointer into the author's own data.
 */
class MoveSettingsTest {

    /** Every field a fresh instance has, with a value nothing would produce by accident. */
    private static MoveSettings distinctive() {
        MoveSettings settings = new MoveSettings();
        settings.maxWalkSpeed = 11.5f;
        settings.acceleration = 12.5f;
        settings.braking = 13.5f;
        settings.jumpVelocity = 14.5f;
        settings.maxJumps = 7;
        settings.stopThreshold = 0.625f;
        settings.turnBody = false;
        settings.orientToMovement = false;
        settings.maintainLastOrientation = false;
        settings.turnRate = 123.5f;
        settings.allowTurnDuringRootMotion = true;
        settings.planarConstraint = true;
        settings.planarConstraintNormal.set(0.25f, 0.5f, 0.75f);
        settings.planarConstraintOffset = 10_875_603.5;
        return settings;
    }

    /**
     * ⭐⭐⭐ <b>Every field is carried.</b>
     *
     * <p>Read off the class rather than listed here, because a list is the thing being checked. The
     * field-by-field copy is the exact shape that lost {@code angularIsRootMotion} in the layered
     * move group — added later, never added to the copy, and nothing failed until a rollback
     * produced a body that turned when the original had not.
     */
    @Test
    void copyFromCarriesEveryField() throws IllegalAccessException {
        MoveSettings source = distinctive();
        MoveSettings copy = new MoveSettings();
        copy.copyFrom(source);

        List<String> dropped = new ArrayList<>();
        for (Field field : MoveSettings.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            field.setAccessible(true);
            if (!field.get(source).equals(field.get(copy))) {
                dropped.add(field.getName() + " (" + field.get(source) + " -> " + field.get(copy) + ")");
            }
        }
        assertTrue(dropped.isEmpty(), "MoveSettings.copyFrom does not carry: " + dropped);
    }

    /**
     * ⚠️⚠️⚠️ <b>A vector is copied into, never assigned.</b>
     *
     * <p>Assigning leaves the derived settings and the author's sharing one object, so the first
     * modifier that sets a plane writes it into the author's own settings — permanently, and
     * invisibly, because everything goes on reading the value it expected until the modifier
     * expires and the plane stays behind.
     */
    @Test
    void copyFromDoesNotShareItsVectors() {
        MoveSettings authored = distinctive();
        MoveSettings derived = new MoveSettings();
        derived.copyFrom(authored);

        assertNotSame(authored.planarConstraintNormal, derived.planarConstraintNormal);

        derived.planarConstraintNormal.set(9f, 9f, 9f);
        assertEquals(new Vector3f(0.25f, 0.5f, 0.75f), authored.planarConstraintNormal,
                "editing a derived copy must not reach the author's settings");
    }

    /**
     * ⚠️⚠️⚠️ And the plane's offset survives the copy <b>as a double</b>.
     *
     * <p>A field-by-field copy that narrowed it to float would lose half a block at ten million,
     * which is where this feature's first version broke — and a copy is taken every single tick, so
     * the loss would be silent and permanent rather than a one-off rounding.
     */
    @Test
    void copyFromKeepsThePlaneOffsetAtFullPrecision() {
        MoveSettings authored = distinctive();
        MoveSettings derived = new MoveSettings();
        derived.copyFrom(authored);
        assertEquals(10_875_603.5, derived.planarConstraintOffset, 1e-9);
    }

    /** And deriving twice does not accumulate: the second copy is the author's, not the first's. */
    @Test
    void derivingTwiceStartsFromTheAuthorEachTime() {
        MoveSettings authored = new MoveSettings();
        MoveSettings derived = new MoveSettings();

        derived.copyFrom(authored);
        derived.maxWalkSpeed *= 0.5f;
        derived.planarConstraint = true;

        derived.copyFrom(authored);
        assertEquals(authored.maxWalkSpeed, derived.maxWalkSpeed, 1e-4f);
        assertTrue(!derived.planarConstraint, "a plane set last tick is not still set this tick");
    }
}
