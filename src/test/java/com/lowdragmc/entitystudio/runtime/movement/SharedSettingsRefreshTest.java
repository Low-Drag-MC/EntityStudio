package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.testsupport.ExtendedSettings.Grappling;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Which settings bundles a mover ends up carrying</b> — Unreal's {@code RefreshSharedSettings},
 * and the whole reason settings are a collection rather than one struct.
 *
 * <p>The claim being pinned is not "the numbers are right", it is <b>"a mover carries exactly what
 * its modes asked for"</b>. Get it wrong in one direction and a mode reads null and silently does
 * nothing; get it wrong in the other and a flying sword ships a swim speed in its Inspector, on
 * disk, and in every prefab anybody makes from it — which is the eighty-property struct this design
 * exists to avoid, arrived at one field at a time.
 */
class SharedSettingsRefreshTest {

    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    /** A mover with only the two ground modes: no swimming numbers anywhere. */
    private static final class Grounded extends MovementComponent {
        @Override
        public String type() {
            return "es:test_grounded";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new WalkingMode()).put(new FallingMode()).starting("es:walking");
        }

        /** {@code refreshSharedSettings} is protected; a subclass is how a test reaches it. */
        void refreshAgain() {
            refreshSharedSettings();
        }
    }

    // ---- a project extending the character bundle ----

    /**
     * A body whose <b>component</b> asks for the extension — installed before the modes, which then
     * ask for the base and must be handed the extension rather than a second, plain bundle.
     */
    private static final class ExtendedByTheBody extends MovementComponent {
        @Override
        public String type() {
            return "es:test_extended_by_body";
        }

        @Override
        protected List<MovementSettingsType<?>> sharedSettingsClasses() {
            return List.of(PlanarConstraintSettings.TYPE, Grappling.TYPE);
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new WalkingMode()).put(new FallingMode()).starting("es:walking");
        }
    }

    /**
     * A body where a <b>mode added after walking</b> asks for the extension — installed after the
     * base, which it has to replace rather than sit beside.
     */
    private static final class ExtendedByALaterMode extends MovementComponent {
        @Override
        public String type() {
            return "es:test_extended_by_mode";
        }

        @Override
        protected ModeTable buildModes(ModeTable table) {
            return table.put(new WalkingMode())
                    .put(new FallingMode())
                    .put(new GrapplingMode())
                    .starting("es:walking");
        }
    }

    /** The mode a project would add: it reads its own number and declares the bundle holding it. */
    private record GrapplingMode(String id) implements MovementMode {
        GrapplingMode() {
            this("test:grappling");
        }

        @Override
        public List<MovementSettingsType<?>> sharedSettingsClasses() {
            return List.of(Grappling.TYPE);
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {}
    }

    private static long characterBundles(MovementComponent mover) {
        return mover.settings().all().stream()
                .filter(bundle -> bundle instanceof CharacterMovementSettings)
                .count();
    }

    private static CompoundTag settingTags(CompoundTag componentTag) {
        return componentTag.getCompound("_additional").getCompound(MovementComponent.SETTINGS_KEY);
    }

    /**
     * ⭐⭐⭐ <b>One character bundle, of the project's class</b>, when the body declared it before
     * its modes declared the base.
     */
    @Test
    void anExtensionTheBodyDeclaresIsItsOneCharacterBundle() {
        ExtendedByTheBody body = new ExtendedByTheBody();

        assertInstanceOf(Grappling.class, body.settings().characterMovement());
        assertEquals(1, characterBundles(body), "not a plain one beside it for walking to read");
    }

    /** ⭐⭐ And when a mode added <i>after</i> walking declared it — the order Unreal gets wrong. */
    @Test
    void anExtensionALaterModeDeclaresReplacesTheBase() {
        ExtendedByALaterMode body = new ExtendedByALaterMode();

        assertInstanceOf(Grappling.class, body.settings().characterMovement());
        assertEquals(1, characterBundles(body));
    }

    /**
     * ⭐⭐⭐ <b>The shipped modes read the base's numbers off the project's instance.</b> The whole
     * point of the extension: walking never heard of {@code Grappling}, asks for the character
     * bundle, and walks at the speed set on the project's.
     */
    @Test
    void theShippedModesReadTheBaseNumbersOffTheExtension() {
        ExtendedByTheBody body = new ExtendedByTheBody();
        Grappling mine = body.settings().get(Grappling.TYPE);
        mine.maxSpeed = 7f;
        body.state().modeId = "es:walking";

        assertEquals(7f, body.maxSpeed(), 1e-4f, "walking read the extension's walk speed");
    }

    /**
     * ⭐⭐ <b>Saved under the bundle's own id, with the extension's number in the same place.</b>
     *
     * <p>Under {@code es:character_movement}, the slot, and not under the class's id: see the next
     * two, which is what that buys.
     */
    @Test
    void anExtensionSavesUnderTheBundlesIdAndComesBackWhole() {
        ExtendedByTheBody authored = new ExtendedByTheBody();
        Grappling mine = authored.settings().get(Grappling.TYPE);
        mine.grappleRange = 33f;
        mine.maxSpeed = 5.5f;

        CompoundTag tag = authored.serialize();
        CompoundTag saved = settingTags(tag).getCompound(CharacterMovementSettings.TYPE.id());
        assertTrue(
                saved.contains("grappleRange"),
                "the extension's own number is saved beside the base's: " + settingTags(tag));
        assertFalse(settingTags(tag).contains(Grappling.TYPE.id()), "and not under a key of its own");

        ExtendedByTheBody loaded = new ExtendedByTheBody();
        loaded.deserialize(tag);
        Grappling back = loaded.settings().get(Grappling.TYPE);
        assertEquals(33f, back.grappleRange, 1e-4f);
        assertEquals(5.5f, back.maxSpeed, 1e-4f);
    }

    /**
     * ⚠️⚠️ <b>A prefab saved before the extension existed still loads into a mover that has it.</b>
     * Keyed by the class, the author's walk speed would be silently back at its default.
     */
    @Test
    void aPlainPrefabLoadsIntoAnExtendedMover() {
        Grounded plain = new Grounded();
        plain.settings().characterMovement().maxSpeed = 5.5f;

        ExtendedByTheBody extended = new ExtendedByTheBody();
        extended.deserialize(plain.serialize());

        assertEquals(5.5f, extended.settings().characterMovement().maxSpeed, 1e-4f);
        assertEquals(
                12f,
                extended.settings().get(Grappling.TYPE).grappleRange,
                1e-4f,
                "and the number the old prefab never had starts at its default");
    }

    /** ⚠️ And the other way: taking the extension away keeps every base number the author set. */
    @Test
    void anExtendedPrefabLoadsIntoAPlainMover() {
        ExtendedByTheBody extended = new ExtendedByTheBody();
        extended.settings().characterMovement().maxSpeed = 5.5f;
        extended.settings().get(Grappling.TYPE).grappleRange = 33f;

        Grounded plain = new Grounded();
        plain.deserialize(extended.serialize());

        assertEquals(5.5f, plain.settings().characterMovement().maxSpeed, 1e-4f);
    }

    @Test
    void aCharacterCarriesEveryBundleItsModesAskedFor() {
        CharacterMovementComponent character = new CharacterMovementComponent();

        List<String> ids =
                character.settings().all().stream().map(s -> s.type().id()).toList();
        assertEquals(
                List.of(
                        "es:character_movement",
                        "es:climbing",
                        "es:falling",
                        "es:flight",
                        "es:planar_constraint",
                        "es:stance",
                        "es:swimming"),
                ids);
    }

    /**
     * ⭐⭐⭐ <b>And a mover that cannot swim carries no swimming numbers at all.</b>
     *
     * <p>Not in memory, not in the Inspector, not on disk, and not in a prefab an author makes from
     * it. This is the line a single shared struct cannot draw.
     */
    @Test
    void aMoverWithNoWaterModeCarriesNoWaterNumbers() {
        Grounded grounded = new Grounded();

        assertNotNull(grounded.settings().characterMovement(), "walking and falling both declared it");
        assertNotNull(grounded.settings().get(StanceSettings.TYPE), "walking declared it");
        assertNull(grounded.settings().get(SwimmingSettings.TYPE));
        assertNull(grounded.settings().get(FlightSettings.TYPE));
    }

    /**
     * ⚠️ The planar constraint comes from the <b>component</b>, not from any mode — Unreal keeps it
     * on the component too. A mover with no ground mode at all still has one.
     */
    @Test
    void thePlanarConstraintIsTheBodysRatherThanAnyModes() {
        Grounded grounded = new Grounded();
        assertNotNull(grounded.settings().get(PlanarConstraintSettings.TYPE));
        assertFalse(
                grounded.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane,
                "and it is off until something turns it on");
    }

    /**
     * ⚠️ <b>A refresh starts from nothing</b>, so a bundle nothing declares any more is gone —
     * rather than lingering with numbers an author cannot see and the simulation still reads.
     *
     * <p>Nothing calls it twice today: the mode table is built once and cached, so the clear is
     * unobservable in shipped code. It is asserted anyway because the method is a
     * {@code protected} extension point named <i>refresh</i>, and a refresh that accumulated
     * would be a trap laid for whoever first calls it a second time — which is what R5 and R10
     * both eventually will.
     */
    @Test
    void refreshingStartsFromNothing() {
        Grounded grounded = new Grounded();
        grounded.settings().install(SwimmingSettings.TYPE);
        assertNotNull(grounded.settings().get(SwimmingSettings.TYPE));

        grounded.refreshAgain();

        assertNull(
                grounded.settings().get(SwimmingSettings.TYPE),
                "nothing on this mover declares swimming numbers any more");
        assertNotNull(grounded.settings().characterMovement(), "and what is still declared survived");
    }

    /**
     * ⚠️⚠️ <b>Every bundle a mover carries can say what it is called</b>, because the Inspector
     * draws a group per bundle and a display name nobody set is a group headed by a blank.
     */
    @Test
    void everyBundleHasADisplayName() {
        for (MovementSettings bundle :
                new CharacterMovementComponent().settings().all()) {
            assertTrue(
                    bundle.displayName() != null && !bundle.displayName().isBlank(),
                    bundle.type().id() + " has no display name");
        }
    }

    /**
     * ⚠️ Asking for the settings <b>builds the table first</b>. Without that, a caller that reached
     * for a walk speed on a freshly constructed component would be answered null — and "the
     * settings are empty until something else happens to touch the modes" is not a rule anybody
     * would guess, or find, or report as anything other than "movement does nothing".
     */
    @Test
    void theSettingsAreThereBeforeAnythingElseTouchesTheMover() {
        CharacterMovementComponent fresh = new CharacterMovementComponent();
        assertEquals(4.317f, fresh.settings().characterMovement().maxSpeed, 1e-4f);
        assertNotNull(fresh.settings().get(CharacterMovementSettings.TYPE));
    }
}
