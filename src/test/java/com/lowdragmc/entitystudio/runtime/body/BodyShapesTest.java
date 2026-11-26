package com.lowdragmc.entitystudio.runtime.body;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Which box a body wears for the tags its mover holds, and when it may grow into a bigger one (doc 62 §10). */
class BodyShapesTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** Tall standing, a lower crouch, a prone lower still. */
    private static BodyShapeComponent dragon() {
        return new BodyShapeComponent()
                .standing(1.2f, 2.4f, 2.0f)
                .when(MoverTags.IS_CROUCHING, 1.2f, 1.5f, 1.2f)
                .when(MoverTags.IS_PRONE, 1.2f, 0.8f, 0.5f);
    }

    private static BodyShapes.Settled standing() {
        return new BodyShapes.Settled(Stance.STANDING, null);
    }

    private static BodyShapes.Settled crouched(BodyShapeComponent shape) {
        return new BodyShapes.Settled(Stance.CROUCHING, shape.rowOf(MoverTags.IS_CROUCHING));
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

        assertNull(untouched.rowFor(tag -> false), "holding nothing: the standing box");
        TaggedShape crouch = untouched.rowFor(Set.of(MoverTags.IS_CROUCHING)::contains);
        assertEquals(1.5f, untouched.dimensionsOf(crouch).height(), 1e-6f);
        assertEquals(1.27f, untouched.dimensionsOf(crouch).eyeHeight(), 1e-6f);
        TaggedShape swimming = untouched.rowFor(Set.of(MoverTags.IS_SWIMMING_STANCE, MoverTags.IS_CROUCHING)::contains);
        assertSame(untouched.rowOf(MoverTags.IS_SWIMMING_STANCE), swimming, "the stroke's row is above the crouch's");
        assertEquals(0.6f, untouched.dimensionsOf(swimming).height(), 1e-6f);
        assertNull(
                untouched.rowFor(Set.of(MoverTags.IS_SWIMMING)::contains),
                "the swimming mode alone is no row: a body wading or treading water stands");
        assertEquals(1.8f, untouched.dimensionsOf(null).height(), 1e-6f);
    }

    @Test
    void aRowIsHeldByItsTagOrOneUnderIt() {
        BodyShapeComponent shape = new BodyShapeComponent();
        shape.shapes().clear();
        shape.when(GameplayTag.of("estest.stance"), 0.6f, 1.0f, 0.8f);
        GameplayTag child = GameplayTag.of("estest.stance.low");
        assertSame(shape.shapes().getFirst(), shape.rowFor(child::matches), "a body holding a tag under the row's");
        assertNull(shape.rowFor(held -> false));
    }

    @Test
    void aRowWithNoTagIsNeverWorn() {
        BodyShapeComponent shape = new BodyShapeComponent();
        shape.shapes().addFirst(new TaggedShape(GameplayTag.NONE, 0.6f, 0.3f, 0.2f));
        assertSame(shape.rowOf(MoverTags.IS_CROUCHING), shape.rowFor(Set.of(MoverTags.IS_CROUCHING)::contains));
        assertNull(shape.rowOf(GameplayTag.NONE));
    }

    @Test
    void noTagAuthorsTheStandingBoxRatherThanADeadRow() {
        BodyShapeComponent shape = new BodyShapeComponent();
        int rows = shape.shapes().size();
        shape.when(GameplayTag.NONE, 1f, 2f, 1.5f).when(null, 1f, 2.2f, 1.5f);
        assertEquals(rows, shape.shapes().size());
        assertEquals(2.2f, shape.standing().height, 1e-6f);
        shape.when(GameplayTag.of("estest.new"), 1f, 1f, 1f);
        assertEquals(rows + 1, shape.shapes().size(), "a tag with no row gets a new last one");
    }

    @Test
    void aScriptNamingATagWithNoRowChangesNothingAndReadsZero() {
        BodyShapeComponent shape = dragon();
        GameplayTag missing = GameplayTag.of("estest.no_such_row");
        int rows = shape.shapes().size();
        shape.setBodySize(missing, 3f, 3f, 3f);
        shape.setBodyHeight(missing, 3f);
        assertEquals(rows, shape.shapes().size(), "rows are added in the Inspector, not by a script");
        assertEquals(2.4f, shape.standing().height, 1e-6f);
        assertEquals(0f, shape.getBodyHeight(missing), 1e-6f);
        assertEquals(0f, shape.getScaledBodyWidth(missing), 1e-6f);

        shape.setBodyHeight(GameplayTag.NONE, 2f);
        assertEquals(2f, shape.getBodyHeight(GameplayTag.NONE), 1e-6f, "no tag: the standing box");
        shape.setBodyHeight(MoverTags.IS_CROUCHING, 1.2f);
        assertEquals(1.2f, shape.getBodyHeight(MoverTags.IS_CROUCHING), 1e-6f);
        shape.setBodyHeight(MoverTags.IS_CROUCHING, Float.NaN);
        assertEquals(1.2f, shape.getBodyHeight(MoverTags.IS_CROUCHING), 1e-6f, "not a number: unchanged");
    }

    @Test
    void aRowTakenOutStillAnswersItsOwnBox() {
        BodyShapeComponent shape = dragon();
        TaggedShape crouch = shape.rowOf(MoverTags.IS_CROUCHING);
        shape.shapes().remove(crouch);
        assertEquals(
                1.5f,
                shape.dimensionsOf(crouch).height(),
                1e-6f,
                "a body wearing it keeps it until its mover settles again and asks for room");
    }

    @Test
    void theBoxesSurviveTheRoundTrip() {
        BodyShapeComponent authored = dragon().when(GameplayTag.of("estest.hovering"), 1.1f, 0.9f, 0.7f);
        authored.setStepHeight(1.25f, true);
        CompoundTag tag = authored.serialize();

        BodyShapeComponent loaded = new BodyShapeComponent();
        loaded.deserialize(tag);
        assertEquals(2.4f, loaded.standing().height, 1e-6f);
        assertEquals(
                1.5f, loaded.dimensionsOf(loaded.rowOf(MoverTags.IS_CROUCHING)).height(), 1e-6f);
        assertEquals(0.5f, loaded.dimensionsOf(loaded.rowOf(MoverTags.IS_PRONE)).eyeHeight(), 1e-6f);
        TaggedShape hovering = loaded.rowOf(GameplayTag.of("estest.hovering"));
        assertNotNull(hovering);
        assertEquals(1.1f, hovering.shape.width, 1e-6f);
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
        assertTrue(loaded.shapes().isEmpty(), "an empty list loads empty, not as the player's rows");
    }

    // ---- the pose that draws a stance ----

    @Test
    void movementPosesAreTheFourAStanceDecidesAndNothingElse() {
        assertTrue(BodyShapes.isMovementPose(Pose.STANDING));
        assertTrue(BodyShapes.isMovementPose(Pose.CROUCHING));
        assertTrue(BodyShapes.isMovementPose(Pose.SWIMMING));
        assertTrue(BodyShapes.isMovementPose(Pose.FALL_FLYING));
        assertFalse(BodyShapes.isMovementPose(Pose.SLEEPING));
        assertFalse(BodyShapes.isMovementPose(Pose.DYING));
        assertFalse(BodyShapes.isMovementPose(Pose.SPIN_ATTACK));
    }

    @Test
    void everyStanceDrawsAsAMovementPose() {
        for (Stance stance : Stance.values()) {
            assertTrue(BodyShapes.isMovementPose(BodyShapes.poseOf(stance)), stance.name());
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
        BodyShapeComponent dragon = dragon();
        assertEquals(
                crouched(dragon),
                BodyShapes.settle(standing(), crouched(dragon), dragon, ceilingAt(2f)),
                "held at the smaller box — and pose — until there is room");
    }

    @Test
    void shrinkingNeverWaitsEvenWhereNothingFits() {
        BodyShapeComponent dragon = dragon();
        assertEquals(crouched(dragon), BodyShapes.settle(crouched(dragon), standing(), dragon, ceilingAt(1f)));
    }

    @Test
    void rowsReorderedOrRemovedDoNotChangeTheBoxHeldUnderACeiling() {
        BodyShapeComponent dragon = dragon();
        BodyShapes.Settled held = crouched(dragon);
        Collections.reverse(dragon.shapes());
        dragon.shapes().remove(dragon.rowOf(MoverTags.IS_PRONE));
        assertEquals(
                held,
                BodyShapes.settle(standing(), held, dragon, ceilingAt(2f)),
                "still the crouch's box, not whichever row now sits where it was");
    }

    @Test
    void theFirstSettleUnderACeilingTakesTheLargestOfACrouchAndLyingFlatThatFits() {
        BodyShapeComponent dragon = dragon();
        assertEquals(crouched(dragon), BodyShapes.settle(standing(), null, dragon, ceilingAt(2f)));
        assertEquals(
                new BodyShapes.Settled(Stance.PRONE, dragon.rowOf(MoverTags.IS_PRONE)),
                BodyShapes.settle(standing(), null, dragon, ceilingAt(1f)));
    }

    @Test
    void theFirstSettleOfABoxTallerThanStandingFallsBackToStanding() {
        BodyShapeComponent shape = dragon().when(GameplayTag.of("estest.giant"), 1.2f, 4f, 3.5f);
        var giant = new BodyShapes.Settled(Stance.STANDING, shape.rowOf(GameplayTag.of("estest.giant")));
        assertEquals(standing(), BodyShapes.settle(giant, null, shape, ceilingAt(3f)));
    }

    @Test
    void whenNothingFitsTheRequestStandsAsVanillaWould() {
        assertEquals(
                standing(),
                BodyShapes.settle(standing(), null, dragon(), ceilingAt(0.5f)),
                "stuck exactly as vanilla is, not a silent refusal to have a box at all");
    }

    @Test
    void aBodyWithNoCrouchRowFallsBackToNothing() {
        BodyShapeComponent dragon = dragon();
        dragon.shapes().clear();
        assertEquals(standing(), BodyShapes.settle(standing(), null, dragon, ceilingAt(2f)));
    }

    @Test
    void settlingIsFreeWhenNothingChanged() {
        List<EntityDimensions> asked = new ArrayList<>();
        Predicate<EntityDimensions> counting = dims -> {
            asked.add(dims);
            return true;
        };
        assertEquals(standing(), BodyShapes.settle(standing(), standing(), dragon(), counting));
        assertTrue(asked.isEmpty(), "same box as last tick: the world is not asked");
    }

    @Test
    void growsComparesBothDimensions() {
        StanceShape standing = new StanceShape(0.6f, 1.8f, 1.6f);
        StanceShape crouch = new StanceShape(0.9f, 1.5f, 1.2f);
        assertTrue(BodyShapes.grows(standing, crouch), "wider is growing too");
        assertTrue(BodyShapes.grows(crouch, standing), "taller is growing");
        assertFalse(BodyShapes.grows(standing, standing));
    }
}
