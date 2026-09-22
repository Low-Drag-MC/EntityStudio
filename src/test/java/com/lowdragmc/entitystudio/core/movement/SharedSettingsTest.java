package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.CommonLegacySettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The collection of settings bundles a mover carries</b>, and the two things {@code copyFrom}
 * has to get right — neither of which shows up as a failure anywhere near where it goes wrong.
 *
 * <p>Every tick derives a copy of the authored settings and lets the modifiers change the copy, so a
 * field the copy forgets silently reverts to its default for every modified tick, and a vector the
 * copy <i>shares</i> hands a modifier a pointer into the author's own data.
 */
class SharedSettingsTest {

    /** Every field of every shipped bundle, with values nothing would produce by accident. */
    private static SharedSettings distinctive() {
        SharedSettings settings = SharedSettings.defaults();
        CommonLegacySettings common = settings.common();
        common.groundMovementMode = "test:ground";
        common.airMovementMode = "test:air";
        common.swimmingMovementMode = "test:swim";
        common.maxSpeed = 11.5f;
        common.acceleration = 12.5f;
        common.deceleration = 13.5f;
        common.jumpUpwardsSpeed = 14.5f;
        common.maxJumps = 7;
        common.stopThreshold = 0.625f;
        common.turnBody = false;
        common.orientToMovement = false;
        common.maintainLastOrientation = false;
        common.turningRate = 123.5f;
        common.allowTurnDuringRootMotion = true;
        common.ignoreBaseRotation = true;

        StanceSettings stance = settings.get(StanceSettings.TYPE);
        stance.sprintMultiplier = 2.25f;
        stance.crouchMultiplier = 0.125f;
        stance.proneMultiplier = 0.0625f;

        PlanarConstraintSettings plane = settings.get(PlanarConstraintSettings.TYPE);
        plane.constrainToPlane = true;
        plane.planeConstraintNormal.set(0.25f, 0.5f, 0.75f);
        plane.planeConstraintOffset = 10_875_603.5;

        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        water.swimSpeed = 3.25f;
        water.verticalSwimSpeed = 4.25f;
        water.sinkSpeed = 5.25f;
        water.waterDrag = 6.25f;
        water.lavaFactor = 0.125f;
        water.startImmersionDepth = 1.125f;

        FlightSettings flight = settings.get(FlightSettings.TYPE);
        flight.flySpeed = 21.5f;
        flight.sprintMultiplier = 3.5f;
        flight.verticalSpeed = 22.5f;
        flight.drag = 23.5f;
        flight.verticalDrag = 24.5f;
        return settings;
    }

    // ---- the collection ----

    /** Nothing declared, nothing carried — Unreal's {@code FindSharedSettings} returning nullptr. */
    @Test
    void aFreshCollectionCarriesNothing() {
        SharedSettings empty = new SharedSettings();
        assertNull(empty.common());
        assertNull(empty.get(StanceSettings.TYPE));
        assertFalse(empty.has(PlanarConstraintSettings.TYPE));
        assertTrue(empty.all().isEmpty());
    }

    /**
     * ⚠️ <b>Installing twice keeps the first one.</b> A refresh happens whenever the modes are
     * rebuilt, and an install that replaced the bundle would throw away every number the author had
     * set on it — silently, because the defaults look like perfectly reasonable numbers.
     */
    @Test
    void installingIsIdempotentAndKeepsWhatWasSet() {
        SharedSettings settings = new SharedSettings();
        CommonLegacySettings first = settings.install(CommonLegacySettings.TYPE);
        first.maxSpeed = 9.25f;

        CommonLegacySettings again = settings.install(CommonLegacySettings.TYPE);

        assertSame(first, again);
        assertEquals(9.25f, again.maxSpeed, 1e-4f);
    }

    /** Every bundle, in id order, whichever order they were installed in. */
    @Test
    void theBundlesComeBackInIdOrder() {
        SharedSettings settings = new SharedSettings();
        settings.install(SwimmingSettings.TYPE);
        settings.install(CommonLegacySettings.TYPE);
        settings.install(PlanarConstraintSettings.TYPE);

        List<String> ids = settings.all().stream().map(s -> s.type().id()).toList();
        assertEquals(List.of("es:common_legacy", "es:planar_constraint", "es:swimming"), ids,
                "sorted by id, because registration order is not portable between installations");
    }

    // ---- deriving a tick's settings ----

    /**
     * ⭐⭐⭐ <b>Every field of every bundle is carried.</b>
     *
     * <p>Read off the classes rather than listed here, because a list is the thing being checked.
     * The field-by-field copy is the exact shape that lost {@code angularIsRootMotion} in the
     * layered move group — added later, never added to the copy, and nothing failed until a
     * rollback produced a body that turned when the original had not.
     */
    @Test
    void copyFromCarriesEveryFieldOfEveryBundle() throws IllegalAccessException {
        SharedSettings source = distinctive();
        SharedSettings copy = SharedSettings.defaults();
        copy.copyFrom(source);

        List<String> dropped = new ArrayList<>();
        for (MovementSettings bundle : source.all()) {
            MovementSettings mine = copy.all().stream()
                    .filter(other -> other.type() == bundle.type()).findFirst().orElse(null);
            assertTrue(mine != null, "the copy is missing the whole of " + bundle.type().id());
            for (Field field : bundle.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                if (!field.get(bundle).equals(field.get(mine))) {
                    dropped.add(bundle.type().id() + "." + field.getName()
                            + " (" + field.get(bundle) + " -> " + field.get(mine) + ")");
                }
            }
        }
        assertTrue(dropped.isEmpty(), "copyFrom does not carry: " + dropped);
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
        SharedSettings authored = distinctive();
        SharedSettings derived = SharedSettings.defaults();
        derived.copyFrom(authored);

        Vector3f theirs = authored.get(PlanarConstraintSettings.TYPE).planeConstraintNormal;
        Vector3f ours = derived.get(PlanarConstraintSettings.TYPE).planeConstraintNormal;
        assertNotSame(theirs, ours);

        ours.set(9f, 9f, 9f);
        assertEquals(new Vector3f(0.25f, 0.5f, 0.75f), theirs,
                "editing a derived copy must not reach the author's settings");
    }

    /**
     * ⚠️⚠️ <b>And the bundles themselves are not shared</b>, which is the same trap one level up: a
     * derived collection holding the author's objects would have every modifier write straight into
     * the prefab.
     */
    @Test
    void copyFromDoesNotShareItsBundles() {
        SharedSettings authored = distinctive();
        SharedSettings derived = SharedSettings.defaults();
        derived.copyFrom(authored);

        assertNotSame(authored.common(), derived.common());
        derived.common().maxSpeed = 99f;
        assertEquals(11.5f, authored.common().maxSpeed, 1e-4f);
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
        SharedSettings derived = SharedSettings.defaults();
        derived.copyFrom(distinctive());
        assertEquals(10_875_603.5,
                derived.get(PlanarConstraintSettings.TYPE).planeConstraintOffset, 1e-9);
    }

    /** And deriving twice does not accumulate: the second copy is the author's, not the first's. */
    @Test
    void derivingTwiceStartsFromTheAuthorEachTime() {
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = new SharedSettings();

        derived.copyFrom(authored);
        derived.common().maxSpeed *= 0.5f;
        derived.get(PlanarConstraintSettings.TYPE).constrainToPlane = true;

        derived.copyFrom(authored);
        assertEquals(authored.common().maxSpeed, derived.common().maxSpeed, 1e-4f);
        assertFalse(derived.get(PlanarConstraintSettings.TYPE).constrainToPlane,
                "a plane set last tick is not still set this tick");
    }

    /**
     * ⚠️⚠️ <b>A bundle the author does not carry must not survive in the derived copy.</b> The
     * derived collection is rebuilt from the author's every tick; one that kept a bundle from an
     * earlier shape would be a mode reading numbers nobody set.
     */
    @Test
    void copyFromDropsBundlesTheSourceDoesNotHave()  {
        SharedSettings authored = new SharedSettings();
        authored.install(CommonLegacySettings.TYPE);
        SharedSettings derived = SharedSettings.defaults();

        derived.copyFrom(authored);

        assertNull(derived.get(SwimmingSettings.TYPE));
        assertEquals(1, derived.all().size());
    }
}
