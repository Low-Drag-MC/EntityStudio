package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pure half of doc 28 §4 and doc 62 §10: which box a body wears for the tags its mover holds, which pose draws a
 * stance, and — the part with a rule in it — when a body may grow into a bigger box.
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
                .standing(1.2f, 2.4f, 2.0f)
                .when(MoverTags.IS_CROUCHING, 1.2f, 1.5f, 1.2f)
                .when(MoverTags.IS_PRONE, 1.2f, 0.8f, 0.5f);
    }

    private static int crouch(BodyShapeComponent shape) {
        return shape.rowOf(MoverTags.IS_CROUCHING);
    }

    private static int prone(BodyShapeComponent shape) {
        return shape.rowOf(MoverTags.IS_PRONE);
    }

    private static BodyShapes.Settled standing() {
        return new BodyShapes.Settled(Stance.STANDING, -1);
    }

    private static BodyShapes.Settled crouched(BodyShapeComponent shape) {
        return new BodyShapes.Settled(Stance.CROUCHING, crouch(shape));
    }

    /** A world whose ceiling admits boxes up to {@code clearance} blocks tall. */
    private static Predicate<EntityDimensions> ceilingAt(float clearance) {
        return dims -> dims.height() <= clearance;
    }

    // ---- the box the tags mean ----

    @Test
    void theDefaultsAreThePlayersAndTheFirstHeldRowWins() {
        BodyShapeComponent untouched = new BodyShapeComponent();
        EntityDimensions standing = untouched.standing().dimensions();
        assertEquals(0.6f, standing.width(), 1e-6f);
        assertEquals(1.8f, standing.height(), 1e-6f);
        assertEquals(1.62f, standing.eyeHeight(), 1e-6f);
        assertFalse(standing.fixed(), "scalable, so the SCALE attribute still applies");

        assertEquals(-1, untouched.rowFor(tag -> false), "holding nothing: the standing box");
        int crouch = untouched.rowFor(Set.of(MoverTags.IS_CROUCHING)::contains);
        assertEquals(1.5f, untouched.dimensionsAt(crouch).height(), 1e-6f);
        assertEquals(1.27f, untouched.dimensionsAt(crouch).eyeHeight(), 1e-6f);
        int swimming = untouched.rowFor(Set.of(MoverTags.IS_SWIMMING, MoverTags.IS_CROUCHING)::contains);
        assertEquals(untouched.rowOf(MoverTags.IS_SWIMMING), swimming, "swimming's row is above the crouch's");
        assertEquals(0.6f, untouched.dimensionsAt(swimming).height(), 1e-6f);
        assertEquals(1.8f, untouched.dimensionsAt(-1).height(), 1e-6f);
        assertEquals(1.8f, untouched.dimensionsAt(99).height(), 1e-6f, "a row since taken out: standing");
    }

    @Test
    void aRowIsHeldByItsTagOrOneUnderIt() {
        BodyShapeComponent shape = new BodyShapeComponent();
        shape.shapes().clear();
        shape.when(GameplayTag.of("estest.stance"), 0.6f, 1.0f, 0.8f);
        GameplayTag child = GameplayTag.of("estest.stance.low");
        assertEquals(0, shape.rowFor(held -> child.matches(held)), "a body holding a tag under the row's");
        assertEquals(-1, shape.rowFor(held -> false));
    }

    @Test
    void aRowWithNoTagIsNeverWorn() {
        BodyShapeComponent shape = new BodyShapeComponent();
        shape.shapes().add(0, new TaggedShape(GameplayTag.NONE, 0.6f, 0.3f, 0.2f));
        assertEquals(shape.rowOf(MoverTags.IS_CROUCHING), shape.rowFor(Set.of(MoverTags.IS_CROUCHING)::contains));
    }

    @Test
    void theBoxesSurviveTheRoundTrip() {
        BodyShapeComponent authored = dragon().when(GameplayTag.of("estest.hovering"), 1.1f, 0.9f, 0.7f);
        authored.setStepHeight(1.25f, true);
        CompoundTag tag = authored.serialize();

        BodyShapeComponent loaded = new BodyShapeComponent();
        loaded.deserialize(tag);
        assertEquals(2.4f, loaded.standing().height, 1e-6f);
        assertEquals(1.5f, loaded.dimensionsAt(crouch(loaded)).height(), 1e-6f);
        assertEquals(0.5f, loaded.dimensionsAt(prone(loaded)).eyeHeight(), 1e-6f);
        int hovering = loaded.rowOf(GameplayTag.of("estest.hovering"));
        assertTrue(hovering >= 0, "a row of a tag of its own");
        assertEquals(1.1f, loaded.shapeAt(hovering).width, 1e-6f);
        assertEquals(authored.shapes().size(), loaded.shapes().size(), "no row lost, none doubled");
        assertTrue(loaded.overridesStepHeight());
        assertEquals(1.25f, loaded.stepHeight(), 1e-6f);
    }

    @Test
    void noRowsSurviveTheRoundTripAsNone() {
        BodyShapeComponent spider = new BodyShapeComponent().standing(1.4f, 0.9f, 0.7f);
        spider.shapes().clear();
        BodyShapeComponent loaded = new BodyShapeComponent();
        loaded.deserialize(spider.serialize());
        assertTrue(loaded.shapes().isEmpty(), "an empty list loads empty, not as the player's rows: " + loaded.shapes().size());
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
        BodyShapeComponent dragon = dragon();
        assertEquals(standing(), BodyShapes.settle(standing(), crouched(dragon), dragon, ceilingAt(3f)));
        assertEquals(crouched(dragon), BodyShapes.settle(crouched(dragon), standing(), dragon, ceilingAt(3f)));
    }

    @Test
    void standingUpUnderALowCeilingWaits() {
        // 2.0 of clearance: the 1.5 crouch fits, the 2.4 stand does not
        BodyShapeComponent dragon = dragon();
        assertEquals(crouched(dragon), BodyShapes.settle(standing(), crouched(dragon), dragon, ceilingAt(2f)),
                "held at the smaller box — and pose — until there is room: Mover's CanExpand");
    }

    @Test
    void shrinkingNeverWaitsEvenWhereNothingFits() {
        // a ceiling so low that even the crouch does not fit: shrinking is still allowed, because
        // refusing it would hold the body in the LARGER box, which is the wrong way round
        BodyShapeComponent dragon = dragon();
        assertEquals(crouched(dragon), BodyShapes.settle(crouched(dragon), standing(), dragon, ceilingAt(1f)));
    }

    @Test
    void theFirstSettleUnderACeilingTakesTheLargestOfACrouchAndLyingFlatThatFits() {
        // no current box: the body is still wearing whatever it had before the shape arrived
        BodyShapeComponent dragon = dragon();
        assertEquals(crouched(dragon), BodyShapes.settle(standing(), null, dragon, ceilingAt(2f)));
        assertEquals(new BodyShapes.Settled(Stance.PRONE, prone(dragon)),
                BodyShapes.settle(standing(), null, dragon, ceilingAt(1f)));
    }

    @Test
    void whenNothingFitsTheRequestStandsAsVanillaWould() {
        assertEquals(standing(), BodyShapes.settle(standing(), null, dragon(), ceilingAt(0.5f)),
                "stuck exactly as vanilla is — not a silent refusal to have a box at all");
    }

    @Test
    void aBodyWithNoCrouchRowFallsBackToNothing() {
        BodyShapeComponent dragon = dragon();
        dragon.shapes().clear();
        assertEquals(standing(), BodyShapes.settle(standing(), null, dragon, ceilingAt(2f)),
                "no row to fall back to: the standing box, stuck");
    }

    @Test
    void settlingIsFreeWhenNothingChanged() {
        List<EntityDimensions> asked = new ArrayList<>();
        Predicate<EntityDimensions> counting = dims -> {
            asked.add(dims);
            return true;
        };
        assertEquals(standing(), BodyShapes.settle(standing(), standing(), dragon(), counting));
        assertTrue(asked.isEmpty(), "same box as last tick: the world is not asked, this runs every tick");
    }

    @Test
    void growsComparesBothDimensions() {
        BodyShapeComponent shape = new BodyShapeComponent()
                .standing(0.6f, 1.8f, 1.6f)
                .when(MoverTags.IS_CROUCHING, 0.9f, 1.5f, 1.2f);   // lower but wider
        int crouch = crouch(shape);
        assertTrue(BodyShapes.grows(shape, -1, crouch), "wider is growing too");
        assertTrue(BodyShapes.grows(shape, crouch, -1), "taller is growing");
        assertFalse(BodyShapes.grows(shape, -1, -1));
    }
}
