package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.settings.CommonLegacySettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void aCharacterCarriesEveryBundleItsModesAskedFor() {
        CharacterMovementComponent character = new CharacterMovementComponent();

        List<String> ids = character.settings().all().stream().map(s -> s.type().id()).toList();
        assertEquals(List.of("es:common_legacy", "es:flight", "es:planar_constraint", "es:stance",
                "es:swimming"), ids);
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

        assertNotNull(grounded.settings().common(), "walking and falling both declared it");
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
        assertFalse(grounded.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane,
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

        assertNull(grounded.settings().get(SwimmingSettings.TYPE),
                "nothing on this mover declares swimming numbers any more");
        assertNotNull(grounded.settings().common(), "and what is still declared survived");
    }

    /**
     * ⚠️⚠️ <b>Every bundle a mover carries can say what it is called</b>, because the Inspector
     * draws a group per bundle and a display name nobody set is a group headed by a blank.
     */
    @Test
    void everyBundleHasADisplayName() {
        for (MovementSettings bundle : new CharacterMovementComponent().settings().all()) {
            assertTrue(bundle.displayName() != null && !bundle.displayName().isBlank(),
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
        assertEquals(4.317f, fresh.settings().common().maxSpeed, 1e-4f);
        assertNotNull(fresh.settings().get(CommonLegacySettings.TYPE));
    }
}
