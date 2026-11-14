package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.ClimbingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FallingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.testsupport.ExtendedSettings.Grappling;
import com.lowdragmc.entitystudio.testsupport.ExtendedSettings.Rival;
import com.lowdragmc.entitystudio.testsupport.ExtendedSettings.Unregistered;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The collection of settings bundles a mover carries, the two things {@code copyFrom} has to get right, and the
 * {@code IsA} rule that makes a bundle extensible.
 *
 * <p>Every tick derives a copy of the authored settings and lets the modifiers change the copy, so a field the copy
 * forgets silently reverts to its default for every modified tick, and a vector the copy shares hands a modifier a
 * pointer into the author's own data.
 */
class SharedSettingsTest {

    /** The shipped bundles, with values nothing would produce by accident in the fields set here. */
    private static SharedSettings distinctive() {
        SharedSettings settings = SharedSettings.defaults();
        CharacterMovementSettings character = settings.characterMovement();
        character.groundMovementMode = "test:ground";
        character.airMovementMode = "test:air";
        character.swimmingMovementMode = "test:swim";
        character.maxSpeed = 11.5f;
        character.acceleration = 12.5f;
        character.deceleration = 13.5f;
        character.jumpUpwardsSpeed = 14.5f;
        character.stopThreshold = 0.625f;
        character.shouldRemainVertical = false;
        character.turningRate = 123.5f;
        character.allowTurnDuringRootMotion = true;
        character.ignoreBaseRotation = true;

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

        FallingSettings air = settings.get(FallingSettings.TYPE);
        air.airControl = 0.375f;
        air.terminalVelocity = 31.5f;

        ClimbingSettings ladder = settings.get(ClimbingSettings.TYPE);
        ladder.climbSpeed = 1.75f;
        ladder.climbUpSpeed = 2.75f;
        ladder.slideSpeed = 3.75f;
        return settings;
    }

    // ---- the collection ----

    /** Nothing declared, nothing carried — Unreal's {@code FindSharedSettings} returning nullptr. */
    @Test
    void aFreshCollectionCarriesNothing() {
        SharedSettings empty = new SharedSettings();
        assertNull(empty.characterMovement());
        assertNull(empty.get(StanceSettings.TYPE));
        assertFalse(empty.has(PlanarConstraintSettings.TYPE));
        assertTrue(empty.all().isEmpty());
    }

    /**
     * Installing twice keeps the first one. A refresh happens whenever the modes are
     * rebuilt, and an install that replaced the bundle would throw away every number the author had
     * set on it — silently, because the defaults look like perfectly reasonable numbers.
     */
    @Test
    void installingIsIdempotentAndKeepsWhatWasSet() {
        SharedSettings settings = new SharedSettings();
        CharacterMovementSettings first = settings.install(CharacterMovementSettings.TYPE);
        first.maxSpeed = 9.25f;

        CharacterMovementSettings again = settings.install(CharacterMovementSettings.TYPE);

        assertSame(first, again);
        assertEquals(9.25f, again.maxSpeed, 1e-4f);
    }

    /** Every bundle, in id order, whichever order they were installed in. */
    @Test
    void theBundlesComeBackInIdOrder() {
        SharedSettings settings = new SharedSettings();
        settings.install(SwimmingSettings.TYPE);
        settings.install(CharacterMovementSettings.TYPE);
        settings.install(PlanarConstraintSettings.TYPE);

        List<String> ids = settings.all().stream().map(s -> s.type().id()).toList();
        assertEquals(
                List.of("es:character_movement", "es:planar_constraint", "es:swimming"),
                ids,
                "sorted by id, because registration order is not portable between installations");
    }

    // ---- extended by subclassing: Unreal's IsA ----

    /** The type knows its line, worked out from the Java classes rather than wired by hand. */
    @Test
    void aSubclassTypeKnowsItsParentAndItsRoot() {
        assertSame(CharacterMovementSettings.TYPE, Grappling.TYPE.parent());
        assertSame(CharacterMovementSettings.TYPE, Grappling.TYPE.root());
        assertFalse(Grappling.TYPE.isRoot());
        assertTrue(CharacterMovementSettings.TYPE.isRoot());
        assertSame(CharacterMovementSettings.TYPE, CharacterMovementSettings.TYPE.root());
    }

    /**
     * A subclass answers a lookup for its base.
     *
     * <p>Unreal's {@code SettingsObj->IsA(ByType)} ({@code UMoverComponent::FindSharedSettings_Mutable}), and the
     * whole of how a project extends a bundle: every shipped mode asks for the character bundle, is handed the
     * project's instance, and reads the base fields off it.
     */
    @Test
    void aSubclassIsFoundByItsBase() {
        SharedSettings settings = new SharedSettings();
        Grappling grappling = settings.install(Grappling.TYPE);

        assertSame(grappling, settings.get(CharacterMovementSettings.TYPE));
        assertSame(grappling, settings.characterMovement());
        assertSame(grappling, settings.get(Grappling.TYPE));
    }

    /** And the reverse is not true: a plain base is not a {@code Grappling}. */
    @Test
    void askingForASubclassOfAPlainBaseFindsNothing() {
        SharedSettings settings = new SharedSettings();
        settings.install(CharacterMovementSettings.TYPE);

        assertNull(settings.get(Grappling.TYPE));
        assertFalse(settings.has(Grappling.TYPE));
    }

    /**
     * The most derived class wins the slot, whichever was declared first.
     *
     * <p>Stricter than Unreal, whose refresh keeps the first instance that {@code IsA} the declared class and creates
     * another otherwise — so a base declared before its subclass leaves two bundles, and which one a mode is handed
     * depends on the order its modes were added in. Here there is one, of the subclass, both ways round.
     */
    @Test
    void theMostDerivedClassWinsWhicheverOrderTheyAreDeclaredIn() {
        SharedSettings baseFirst = new SharedSettings();
        baseFirst.install(CharacterMovementSettings.TYPE);
        baseFirst.install(Grappling.TYPE);

        SharedSettings subclassFirst = new SharedSettings();
        subclassFirst.install(Grappling.TYPE);
        subclassFirst.install(CharacterMovementSettings.TYPE);

        assertInstanceOf(Grappling.class, baseFirst.characterMovement());
        assertInstanceOf(Grappling.class, subclassFirst.characterMovement());
        assertEquals(1, baseFirst.all().size(), "one character bundle, not one of each");
        assertEquals(1, subclassFirst.all().size());
    }

    /**
     * A subclass installed over its base keeps what was set on the base. That is the one
     * path where {@code copyFrom} is handed an ancestor, and why a subclass copies its own fields
     * only {@code instanceof} itself.
     */
    @Test
    void aSubclassInstalledOverItsBaseKeepsTheBasesValues() {
        SharedSettings settings = new SharedSettings();
        settings.install(CharacterMovementSettings.TYPE).maxSpeed = 9.5f;

        Grappling grappling = settings.install(Grappling.TYPE);

        assertEquals(9.5f, grappling.maxSpeed, 1e-4f, "the base's number survived the promotion");
        assertEquals(12f, grappling.grappleRange, 1e-4f, "and its own starts at its default");
    }

    /**
     * Two unrelated extensions of one bundle are an error, on the spot. Two mods each
     * claiming to be this mover's one character bundle cannot both be — and picking one would hand
     * half the modes numbers the other half never sees, which is exactly the divergence Unreal's
     * first-come refresh can produce.
     */
    @Test
    void twoUnrelatedSubclassesOfOneBundleAreRefused() {
        SharedSettings settings = new SharedSettings();
        settings.install(Grappling.TYPE);

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> settings.install(Rival.TYPE));

        assertTrue(
                refused.getMessage().contains(Grappling.class.getName())
                        && refused.getMessage().contains(Rival.class.getName()),
                "and it names both, or nobody can find the other half: " + refused.getMessage());
    }

    /**
     * A tick's derived copy is of the subclass, with the subclass's own numbers.
     *
     * <p>Made from the slot's type it would be the base class: every base field still there, every field the project
     * added missing from every tick — so the project's mode would read its defaults for ever and nothing would look
     * wrong.
     */
    @Test
    void theDerivedCopyKeepsTheSubclassAndItsOwnFields() {
        SharedSettings authored = new SharedSettings();
        Grappling mine = authored.install(Grappling.TYPE);
        mine.grappleRange = 30f;
        mine.maxSpeed = 6f;

        SharedSettings derived = new SharedSettings();
        derived.copyFrom(authored);

        Grappling copy = derived.get(Grappling.TYPE);
        assertInstanceOf(Grappling.class, copy);
        assertNotSame(mine, copy, "a copy, not the author's object");
        assertEquals(30f, copy.grappleRange, 1e-4f);
        assertEquals(6f, copy.maxSpeed, 1e-4f);

        copy.grappleRange = 1f;
        assertEquals(30f, mine.grappleRange, 1e-4f, "and editing it does not reach the author");
    }

    /**
     * And a derived collection already holding the base is re-made in the subclass when
     * the author's changes class — a mover whose modes were rebuilt with an extension.
     */
    @Test
    void theDerivedCopyChangesClassWhenTheAuthorsDoes() {
        SharedSettings derived = SharedSettings.defaults();
        SharedSettings authored = new SharedSettings();
        authored.install(Grappling.TYPE).grappleRange = 40f;

        derived.copyFrom(authored);

        assertInstanceOf(Grappling.class, derived.characterMovement());
        assertEquals(40f, derived.get(Grappling.TYPE).grappleRange, 1e-4f);
    }

    /**
     * A registration whose factory makes something other than the class it names is refused —
     * otherwise a slot's type would claim to know what is in it and be wrong.
     */
    @Test
    void aFactoryThatMakesTheWrongClassIsRefused() {
        assertThrows(
                IllegalStateException.class,
                () -> MovementSettingsTypes.register("test:liar", Grappling.class, Unregistered::new));
    }

    // ---- deriving a tick's settings ----

    /**
     * Every field of every bundle is carried.
     *
     * <p>Read off the classes rather than listed here, because a list is the thing being checked. A field-by-field
     * copy is the shape that lost {@code angularIsRootMotion} in the layered move group — added later, never added to
     * the copy, and nothing failed until a rollback produced a body that turned when the original had not.
     *
     * <p>The source is filled by reflection too, not from {@link #distinctive()}: a field that fixture does not set
     * keeps its default on both sides, and a copy that dropped it would compare equal.
     */
    @Test
    void copyFromCarriesEveryFieldOfEveryBundle() throws IllegalAccessException {
        SharedSettings source = SharedSettings.defaults();
        SharedSettings defaults = SharedSettings.defaults();
        int n = 0;
        for (MovementSettings bundle : source.all()) {
            for (Field field : instanceFields(bundle.getClass())) {
                setDistinct(bundle, field, ++n);
            }
        }
        // the filling itself, checked: a value that happened to equal its default would prove nothing
        for (MovementSettings bundle : source.all()) {
            MovementSettings fresh = sameType(defaults, bundle);
            for (Field field : instanceFields(bundle.getClass())) {
                assertFalse(
                        field.get(bundle).equals(field.get(fresh)),
                        bundle.type().id() + "." + field.getName() + " was not given a value of its own");
            }
        }
        SharedSettings copy = SharedSettings.defaults();
        copy.copyFrom(source);

        List<String> dropped = new ArrayList<>();
        for (MovementSettings bundle : source.all()) {
            MovementSettings mine = sameType(copy, bundle);
            assertTrue(
                    mine != null,
                    "the copy is missing the whole of " + bundle.type().id());
            for (Field field : instanceFields(bundle.getClass())) {
                if (!field.get(bundle).equals(field.get(mine))) {
                    dropped.add(bundle.type().id() + "." + field.getName() + " (" + field.get(bundle) + " -> "
                            + field.get(mine) + ")");
                }
            }
        }
        assertTrue(dropped.isEmpty(), "copyFrom does not carry: " + dropped);
    }

    /** Every instance field of {@code type} and of its ancestors, made accessible. */
    private static List<Field> instanceFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                field.setAccessible(true);
                fields.add(field);
            }
        }
        return fields;
    }

    /**
     * Gives {@code field} a value unlike its default and unlike every other field's ({@code n} is one per field). A
     * field of a type not handled here fails the test, so a new kind of field cannot slip past unchecked.
     */
    private static void setDistinct(Object bundle, Field field, int n) throws IllegalAccessException {
        Class<?> type = field.getType();
        if (type == float.class) {
            field.setFloat(bundle, 1000.5f + n);
        } else if (type == double.class) {
            field.setDouble(bundle, 10_000_000.5 + n);
        } else if (type == int.class) {
            field.setInt(bundle, 1000 + n);
        } else if (type == boolean.class) {
            field.setBoolean(bundle, !field.getBoolean(bundle));
        } else if (type == String.class) {
            field.set(bundle, "test:field_" + n);
        } else if (type == Vector3f.class) {
            ((Vector3f) field.get(bundle)).set(n + 0.25f, n + 0.5f, n + 0.75f);
        } else if (type.isEnum() && type.getEnumConstants().length > 1) {
            Object[] constants = type.getEnumConstants();
            field.set(bundle, field.get(bundle) == constants[0] ? constants[1] : constants[0]);
        } else {
            fail("no distinct value for " + field.getDeclaringClass().getSimpleName() + "." + field.getName() + " ("
                    + type.getName() + "); add a case here");
        }
    }

    @Nullable
    private static MovementSettings sameType(SharedSettings in, MovementSettings like) {
        return in.all().stream()
                .filter(other -> other.type() == like.type())
                .findFirst()
                .orElse(null);
    }

    /**
     * A vector is copied into, never assigned.
     *
     * <p>Assigning leaves the derived settings and the author's sharing one object, so the first modifier that sets a
     * plane writes it into the author's own settings — permanently, and invisibly, because everything goes on reading
     * the value it expected until the modifier expires and the plane stays behind.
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
        assertEquals(
                new Vector3f(0.25f, 0.5f, 0.75f),
                theirs,
                "editing a derived copy must not reach the author's settings");
    }

    /**
     * And the bundles themselves are not shared, which is the same trap one level up: a
     * derived collection holding the author's objects would have every modifier write straight into
     * the prefab.
     */
    @Test
    void copyFromDoesNotShareItsBundles() {
        SharedSettings authored = distinctive();
        SharedSettings derived = SharedSettings.defaults();
        derived.copyFrom(authored);

        assertNotSame(authored.characterMovement(), derived.characterMovement());
        derived.characterMovement().maxSpeed = 99f;
        assertEquals(11.5f, authored.characterMovement().maxSpeed, 1e-4f);
    }

    /**
     * And the plane's offset survives the copy as a double.
     *
     * <p>A copy that narrowed it to float would lose half a block at ten million, where a float-stored plane once
     * broke — and a copy is taken every tick, so the loss would be silent and permanent rather than a one-off
     * rounding.
     */
    @Test
    void copyFromKeepsThePlaneOffsetAtFullPrecision() {
        SharedSettings derived = SharedSettings.defaults();
        derived.copyFrom(distinctive());
        assertEquals(10_875_603.5, derived.get(PlanarConstraintSettings.TYPE).planeConstraintOffset, 1e-9);
    }

    /** And deriving twice does not accumulate: the second copy is the author's, not the first's. */
    @Test
    void derivingTwiceStartsFromTheAuthorEachTime() {
        SharedSettings authored = SharedSettings.defaults();
        SharedSettings derived = new SharedSettings();

        derived.copyFrom(authored);
        derived.characterMovement().maxSpeed *= 0.5f;
        derived.get(PlanarConstraintSettings.TYPE).constrainToPlane = true;

        derived.copyFrom(authored);
        assertEquals(authored.characterMovement().maxSpeed, derived.characterMovement().maxSpeed, 1e-4f);
        assertFalse(
                derived.get(PlanarConstraintSettings.TYPE).constrainToPlane,
                "a plane set last tick is not still set this tick");
    }

    /**
     * A bundle the author does not carry must not survive in the derived copy. The
     * derived collection is rebuilt from the author's every tick; one that kept a bundle from an
     * earlier shape would be a mode reading numbers nobody set.
     */
    @Test
    void copyFromDropsBundlesTheSourceDoesNotHave() {
        SharedSettings authored = new SharedSettings();
        authored.install(CharacterMovementSettings.TYPE);
        SharedSettings derived = SharedSettings.defaults();

        derived.copyFrom(authored);

        assertNull(derived.get(SwimmingSettings.TYPE));
        assertEquals(1, derived.all().size());
    }
}
