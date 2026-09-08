package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pure half of doc 28 §4: which box a stance means, which pose draws it, and — the part with
 * a rule in it — when a body may grow into a bigger one.
 *
 * <p>{@link BodyShapes#settle} takes the world as a predicate so it can be handed a ceiling here.
 * The GameTest beside this one puts a real ceiling over a real pig; this pins the decision table
 * itself, one row at a time, where a wrong row is a wrong assertion rather than a pig stuck in a block.
 */
class BodyShapesTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** A dragon-ish body: tall standing, a much lower crouch, and a prone that is lower still. */
    private static BodyShapeComponent dragon() {
        return new BodyShapeComponent()
                .set(Stance.STANDING, 1.2f, 2.4f, 2.0f)
                .set(Stance.CROUCHING, 1.2f, 1.5f, 1.2f)
                .set(Stance.PRONE, 1.2f, 0.8f, 0.5f);
    }

    /** A world whose ceiling admits boxes up to {@code clearance} blocks tall. */
    private static Predicate<EntityDimensions> ceilingAt(float clearance) {
        return dims -> dims.height() <= clearance;
    }

    // ---- the box a stance means ----

    @Test
    void eachStanceHasItsOwnBoxAndTheDefaultsAreThePlayers() {
        BodyShapeComponent untouched = new BodyShapeComponent();
        EntityDimensions standing = untouched.dimensions(Stance.STANDING);
        assertEquals(0.6f, standing.width(), 1e-6f);
        assertEquals(1.8f, standing.height(), 1e-6f);
        assertEquals(1.62f, standing.eyeHeight(), 1e-6f);
        assertEquals(1.5f, untouched.dimensions(Stance.CROUCHING).height(), 1e-6f);
        assertEquals(0.6f, untouched.dimensions(Stance.SWIMMING).height(), 1e-6f);
        assertFalse(standing.fixed(), "scalable, so the SCALE attribute still applies");

        BodyShapeComponent dragon = dragon();
        assertEquals(2.4f, dragon.dimensions(Stance.STANDING).height(), 1e-6f);
        assertEquals(2.0f, dragon.dimensions(Stance.STANDING).eyeHeight(), 1e-6f);
        // a stance nobody authored keeps its default rather than borrowing standing's
        assertEquals(0.6f, dragon.dimensions(Stance.GLIDING).height(), 1e-6f);
    }

    @Test
    void theBoxesSurviveTheRoundTrip() {
        BodyShapeComponent authored = dragon();
        authored.setStepHeight(1.25f, true);
        CompoundTag tag = authored.serialize();

        BodyShapeComponent loaded = new BodyShapeComponent();
        loaded.deserialize(tag);
        assertEquals(2.4f, loaded.dimensions(Stance.STANDING).height(), 1e-6f);
        assertEquals(1.5f, loaded.dimensions(Stance.CROUCHING).height(), 1e-6f);
        assertEquals(0.5f, loaded.dimensions(Stance.PRONE).eyeHeight(), 1e-6f);
        assertTrue(loaded.overridesStepHeight());
        assertEquals(1.25f, loaded.stepHeight(), 1e-6f);
    }

    // ---- the pose that draws a stance ----

    @Test
    void movementPosesAreTheFourAStanceDecidesAndNothingElse() {
        assertTrue(BodyShapes.isMovementPose(Pose.STANDING));
        assertTrue(BodyShapes.isMovementPose(Pose.CROUCHING));
        assertTrue(BodyShapes.isMovementPose(Pose.SWIMMING));
        assertTrue(BodyShapes.isMovementPose(Pose.FALL_FLYING));
        // vanilla's, on a driven body as on any other: taking these would take the bed with them
        assertFalse(BodyShapes.isMovementPose(Pose.SLEEPING));
        assertFalse(BodyShapes.isMovementPose(Pose.DYING));
        assertFalse(BodyShapes.isMovementPose(Pose.SPIN_ATTACK));
    }

    @Test
    void everyStanceDrawsAsAMovementPose() {
        for (Stance stance : Stance.values()) {
            assertTrue(BodyShapes.isMovementPose(BodyShapes.poseOf(stance)),
                    stance + " must map onto a pose the stance owns, or the re-assert would fight vanilla");
        }
        assertEquals(Pose.SWIMMING, BodyShapes.poseOf(Stance.PRONE), "vanilla crawls in the swimming pose");
        assertEquals(Pose.FALL_FLYING, BodyShapes.poseOf(Stance.GLIDING));
    }

    // ---- growing needs room ----

    @Test
    void whatWasAskedForIsTakenWhenItFits() {
        assertEquals(Stance.STANDING,
                BodyShapes.settle(Stance.STANDING, Stance.CROUCHING, dragon(), ceilingAt(3f)));
        assertEquals(Stance.CROUCHING,
                BodyShapes.settle(Stance.CROUCHING, Stance.STANDING, dragon(), ceilingAt(3f)));
    }

    @Test
    void standingUpUnderALowCeilingWaits() {
        // 2.0 of clearance: the 1.5 crouch fits, the 2.4 stand does not
        assertEquals(Stance.CROUCHING,
                BodyShapes.settle(Stance.STANDING, Stance.CROUCHING, dragon(), ceilingAt(2f)),
                "held at the smaller stance until there is room — Mover's CanExpand");
    }

    @Test
    void shrinkingNeverWaitsEvenWhereNothingFits() {
        // a ceiling so low that even the crouch does not fit: shrinking is still allowed, because
        // refusing it would hold the body in the LARGER box, which is the wrong way round
        assertEquals(Stance.CROUCHING,
                BodyShapes.settle(Stance.CROUCHING, Stance.STANDING, dragon(), ceilingAt(1f)));
    }

    @Test
    void theFirstSettleUnderACeilingTakesTheLargestStanceThatFits() {
        // no current stance: the body is still wearing whatever it had before the shape arrived
        assertEquals(Stance.CROUCHING,
                BodyShapes.settle(Stance.STANDING, null, dragon(), ceilingAt(2f)));
        assertEquals(Stance.PRONE,
                BodyShapes.settle(Stance.STANDING, null, dragon(), ceilingAt(1f)));
    }

    @Test
    void whenNothingFitsTheRequestStandsAsVanillaWould() {
        assertEquals(Stance.STANDING,
                BodyShapes.settle(Stance.STANDING, null, dragon(), ceilingAt(0.5f)),
                "stuck exactly as vanilla is — not a silent refusal to have a stance at all");
    }

    @Test
    void settlingIsFreeWhenNothingChanged() {
        List<EntityDimensions> asked = new ArrayList<>();
        Predicate<EntityDimensions> counting = dims -> {
            asked.add(dims);
            return true;
        };
        assertEquals(Stance.STANDING, BodyShapes.settle(Stance.STANDING, Stance.STANDING, dragon(), counting));
        assertTrue(asked.isEmpty(), "same stance as last tick: the world is not asked, this runs every tick");
    }

    @Test
    void growsComparesBothDimensions() {
        BodyShapeComponent shape = new BodyShapeComponent()
                .set(Stance.STANDING, 0.6f, 1.8f, 1.6f)
                .set(Stance.CROUCHING, 0.9f, 1.5f, 1.2f);   // lower but wider
        assertTrue(BodyShapes.grows(shape, Stance.STANDING, Stance.CROUCHING), "wider is growing too");
        assertTrue(BodyShapes.grows(shape, Stance.CROUCHING, Stance.STANDING), "taller is growing");
        assertFalse(BodyShapes.grows(shape, Stance.STANDING, Stance.STANDING));
    }
}
