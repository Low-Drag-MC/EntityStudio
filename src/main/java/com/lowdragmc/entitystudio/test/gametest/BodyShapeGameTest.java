package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapes;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The box a body wears is the prefab's, at the stance its mover is in — doc 28 §3–§4, on
 * a pig, because a mock player cannot carry a prefab here (see {@code VanillaMovementGameTest}).
 *
 * <p>A pig is the right subject for exactly this reason: it has no pose logic, no shift key and no
 * abilities, so every change to its box below came from us and nowhere else. What a player
 * wearing a shape does with the shift key and the bed is the client's half, in {@code es_body_shape}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BodyShapeGameTest {

    private BodyShapeGameTest() {}

    /** Vanilla's pig, for the assertions that say "back to normal". */
    private static final float PIG_SIZE = 0.9f;

    /**
     * Where the subject stands: away from the template's footprint. The {@code empty} template is two blocks square,
     * and the test framework encases a structure in barrier blocks, which puts an invisible lid over
     * {@code (0..1, 2, 0..1)} — exactly where {@code BlockPos(1, 2, 1)} spawns a body. Vanilla lets an entity walk out
     * of a block it started inside, so every other test here gets away with it; a fit test asking "is there room here"
     * cannot, and answers no forever.
     */
    private static final BlockPos SPAWN = new BlockPos(4, 2, 4);

    /** A body taller than a pig, with a crouch that is a good deal lower — a small dragon. */
    private static BodyShapeComponent dragon() {
        return new BodyShapeComponent()
                .standing(1.2f, 2.4f, 2.0f)
                .when(MoverTags.IS_CROUCHING, 1.2f, 1.5f, 1.2f)
                .when(MoverTags.IS_PRONE, 1.2f, 0.8f, 0.5f);
    }

    private static EntityDimensions standingBox(BodyShapeComponent shape) {
        return shape.standing().dimensions();
    }

    private static EntityDimensions crouchBox(BodyShapeComponent shape) {
        return shape.dimensionsOf(shape.rowOf(MoverTags.IS_CROUCHING));
    }

    /** A prefab root carrying a mover and the given shape — what a dragon prefab's root would be. */
    private static ESObject body(BodyShapeComponent shape) {
        ESObject root = new ESObject("Dragon");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(shape);
        return root;
    }

    private static CharacterMovementComponent moverOf(LivingEntity entity) {
        return (CharacterMovementComponent) ESEntityRuntime.mover(entity);
    }

    /**
     * Mounting a prefab that carries a shape resizes the host — and its eyes — without touching the
     * host's class. Both sides of the "was it applied" question are asserted: the pig's own size
     * beforehand, so a shape that did nothing cannot pass on a coincidence.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyShapeSizesTheHost(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        assertEq(helper, "a pig is a pig before anything is mounted", PIG_SIZE, pig.getBbHeight(), 1e-4f);

        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        assertEq(helper, "height is the shape's", 2.4f, pig.getBbHeight(), 1e-4f);
        assertEq(helper, "and so is the width", 1.2f, pig.getBbWidth(), 1e-4f);
        assertEq(helper, "and the eyes moved with it", 2.0f, pig.getEyeHeight(), 1e-4f);
        assertEq(
                helper,
                "the bounding box itself is the new size",
                2.4f,
                (float) (pig.getBoundingBox().maxY - pig.getBoundingBox().minY),
                1e-4f);
        helper.succeed();
    }

    /**
     * The box's physics collision (doc 56 §20.9) reaches MineBox3D: off, the host meets no rigid body — Unreal's capsule
     * switched as a ragdoll takes over — on again when the shape switches off, and off again with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePhysicsCollisionSwitchReachesTheHost(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        var tree = MoverPrefabs.giveBody(pig, () -> body(dragon()));
        BodyShapeComponent shape = tree.root().getComponent(BodyShapeComponent.class);
        assertTrue(
                helper, "on to begin with", shape.isPhysicsCollisionEnabled() && EntityShapes.hasPhysicsCollision(pig));
        shape.setPhysicsCollisionEnabled(false);
        // what MineBox3D does with it (no proxy, its moves through the bodies) is MineBox3D's own GameTests'
        assertTrue(
                helper,
                "off: MineBox3D counts it out",
                !EntityShapes.hasPhysicsCollision(pig) && EntityShapes.isExcluded(pig));
        shape.setEnabled(false);
        assertTrue(helper, "the shape switched off, the pig's own again", EntityShapes.hasPhysicsCollision(pig));
        shape.setEnabled(true);
        assertTrue(helper, "and off again with it", !EntityShapes.hasPhysicsCollision(pig));
        shape.setPhysicsCollisionEnabled(true);
        assertTrue(helper, "on again", EntityShapes.hasPhysicsCollision(pig) && !EntityShapes.isExcluded(pig));
        helper.succeed();
    }

    /** The stance the mover is in picks the box; the request travels through the mover, not a key. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBoxFollowsTheStance(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        CharacterMovementComponent mover = moverOf(pig);

        mover.setSneaking(true);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "crouching takes the crouch box", 1.5f, pig.getBbHeight(), 1e-4f);
        assertEq(helper, "eyes too", 1.2f, pig.getEyeHeight(), 1e-4f);
        assertEq(helper, "and the mover says so", Stance.CROUCHING, mover.stance());

        mover.setSneaking(false);
        ESGameTestHelpers.tick(pig);
        assertEq(
                helper,
                "mover stands again (at " + pig.position() + ", standing fits="
                        + BodyShapes.fits(pig, standingBox(dragon()))
                        + ", crouch fits="
                        + BodyShapes.fits(pig, crouchBox(dragon()))
                        + ", legs crouching=" + mover.isCrouching() + ")",
                Stance.STANDING,
                mover.stance());
        assertEq(helper, "standing again", 2.4f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /**
     * A mode a mod adds is given its box by a row for its own tag (doc 62 §10) — no stance for it anywhere in the code,
     * its vanilla pose still standing — and leaving it gives the standing box back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aModeAModAddsIsShapedByARowForItsTag(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon().when(HOVERING, 1.2f, 0.9f, 0.7f)));
        CharacterMovementComponent mover = moverOf(pig);
        assertTrue(helper, "the mode is added", mover.addMovementMode(HOVER_MODE));

        mover.queueNextMode(HOVER);
        ESGameTestHelpers.tick(pig);
        assertEq(
                helper,
                "in the mode: holds its tag (mode " + mover.modeId() + ")",
                true,
                mover.hasGameplayTag(HOVERING, true));
        assertEq(helper, "and wears the row for it", 0.9f, pig.getBbHeight(), 1e-4f);
        assertEq(helper, "its eyes too", 0.7f, pig.getEyeHeight(), 1e-4f);
        assertEq(helper, "drawn standing: the tag is none of vanilla's poses", Stance.STANDING, mover.stance());

        mover.queueNextMode(MovementModes.WALKING);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "out of it: the standing box", 2.4f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /** A body with no row for a crouch keeps its standing box crouched — drawn crouched all the same. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithNoRowForItKeepsItsStandingBox(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        BodyShapeComponent shape = dragon();
        shape.shapes().clear();
        MoverPrefabs.giveBody(pig, () -> body(shape));
        CharacterMovementComponent mover = moverOf(pig);
        mover.setSneaking(true);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "crouching (legs " + mover.isCrouching() + ")", mover.isCrouching());
        assertEq(helper, "with no row for it, the standing box", 2.4f, pig.getBbHeight(), 1e-4f);
        assertEq(helper, "and drawn crouched", Stance.CROUCHING, mover.stance());
        helper.succeed();
    }

    /** A running modifier's tag picks a row as a mode's does, and the row goes when the modifier does. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aModifiersTagPicksARowWhileItRuns(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon().when(DUCKING, 1.2f, 1.1f, 0.9f)));
        CharacterMovementComponent mover = moverOf(pig);
        int handle = mover.queueModifier(ScaledSpeedModifier.of(1f, -1f).tagged(DUCKING));
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "the modifier running: its row's box", 1.1f, pig.getBbHeight(), 1e-4f);
        assertEq(helper, "drawn standing: the pose reads the mode and legs only", Stance.STANDING, mover.stance());

        assertTrue(helper, "cancelled", mover.cancelModifier(handle));
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "gone: the standing box", 2.4f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /**
     * Switched on under a ceiling, the shape does not put the body in its standing box unasked: what the mover settled
     * while it was off never saw its boxes, so it settles again from scratch, asking for room.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchingTheShapeOnUnderACeilingAsksForRoom(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
            }
        }
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        BodyShapeComponent live = moverOf(pig).bodyShape();
        assertTrue(helper, "the mover found the shape on its tree", live != null);

        live.setEnabled(false);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "off: the pig's own box", PIG_SIZE, pig.getBbHeight(), 1e-4f);

        live.setEnabled(true);
        assertTrue(
                helper,
                "on, before any tick: not the 2.4 standing box inside a 2-high gap (" + pig.getBbHeight() + ")",
                pig.getBbHeight() < 2f);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "settled with room asked for: the crouch box", 1.5f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    private static final GameplayTag DUCKING = GameplayTag.of("estest.body_ducking");

    private static final String HOVER = "estest:body_hover";
    private static final GameplayTag HOVERING = GameplayTag.of("estest.body_hovering");

    /** A mode of a mod's own, tagged with a tag of its own: the body floats as it is told */
    private static final MovementMode HOVER_MODE = new MovementMode() {
        @Override
        public String id() {
            return HOVER;
        }

        @Override
        public GameplayTagContainer gameplayTags() {
            return GameplayTagContainer.of(HOVERING);
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.zero();
            out.delta.zero();
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult sweep) {
            sweep.reset();
            state.velocity.zero();
        }
    };

    /**
     * What hangs off the host's own box stretches with the shape's box, through every stance change: a pig's riders sit
     * 0.86875 up its 0.9 (vanilla's own number, not a plain box's top), so 0.86875 × 2.4 / 0.9 up the dragon's standing box
     * — a player's seat (0.6 down into a vehicle) is the same kind of point, and was lost with it (it rode a boat high).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatHangsOffTheBoxStretchesWithIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        CharacterMovementComponent mover = moverOf(pig);
        float vanilla = 0.86875f;
        mover.setSneaking(true);
        ESGameTestHelpers.tick(pig);
        assertEq(
                helper, "crouching: its riders' seat up the crouch box", vanilla * 1.5f / PIG_SIZE, riders(pig), 1e-4f);
        mover.setSneaking(false);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "standing again: up the standing box", vanilla * 2.4f / PIG_SIZE, riders(pig), 1e-4f);
        helper.succeed();
    }

    private static float riders(LivingEntity entity) {
        return (float) entity.getAttachments().get(EntityAttachment.PASSENGER, 0, 0).y;
    }

    /**
     * The fit test itself, against a real ceiling: what {@code settle} is handed has to see blocks,
     * or every decision downstream of it is about an empty world.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFitTestSeesTheCeiling(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity open = ESGameTestHelpers.pig(helper, SPAWN);
        for (int x = 6; x <= 8; x++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
            }
        }
        LivingEntity covered = ESGameTestHelpers.pig(helper, new BlockPos(7, 2, 4));
        BodyShapeComponent shape = dragon();
        assertTrue(
                helper,
                "open air, standing fits: " + whyNoFit(open, standingBox(shape)),
                BodyShapes.fits(open, standingBox(shape)));
        assertTrue(
                helper,
                "under the ceiling, standing does not (pig at " + covered.position() + ", ceiling "
                        + helper.getBlockState(new BlockPos(7, 4, 4)) + ")",
                !BodyShapes.fits(covered, standingBox(shape)));
        assertTrue(helper, "but the crouch does", BodyShapes.fits(covered, crouchBox(shape)));
        helper.succeed();
    }

    /**
     * Growing waits for room — Mover 2.0's {@code CanExpand}. Vanilla would let a player stand up
     * into a ceiling and stay there ({@code refreshDimensions} does not push players out), so the
     * mover holds the smaller stance until the ceiling is gone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void standingUpWaitsForHeadroom(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // two blocks of clearance over the floor: the 1.5 crouch fits, the 2.4 stand does not
        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
            }
        }
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        CharacterMovementComponent mover = moverOf(pig);

        // the first settle: asked to stand, no room for it, takes the largest stance that fits
        assertEq(
                helper,
                "under the ceiling the body arrives crouched (pig at " + pig.position()
                        + ", height " + pig.getBbHeight() + ", shape on tree=" + (mover.bodyShape() != null)
                        + ", standing fits="
                        + BodyShapes.fits(pig, standingBox(dragon())) + ")",
                Stance.CROUCHING,
                mover.stance());
        assertEq(helper, "and wears the crouch box", 1.5f, pig.getBbHeight(), 1e-4f);

        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "and its legs hold the crouch it arrived in, tag and all", mover.isCrouching());

        mover.setSneaking(true);
        ESGameTestHelpers.tick(pig);
        mover.setSneaking(false);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "letting go of crouch under the ceiling changes nothing", Stance.CROUCHING, mover.stance());
        assertEq(helper, "still the crouch box", 1.5f, pig.getBbHeight(), 1e-4f);
        assertTrue(
                helper,
                "and still crouching to its speed and its tags, not only to its box",
                mover.isCrouching() && mover.state().peek(CharacterMoveBlock.TYPE).crouching);

        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 4, z), Blocks.AIR);
            }
        }
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "with the ceiling gone the body stands up on its own", Stance.STANDING, mover.stance());
        assertEq(helper, "and grows into the standing box", 2.4f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /**
     * The crouch held under a ceiling is the simulation's, so a replay reaches it again: a correction naming a tick
     * after the key was let go of must not stand the body up into the ceiling, nor walk it at full speed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReplayUnderTheCeilingHoldsTheSameCrouch(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
            }
        }
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        CharacterMovementComponent mover = moverOf(pig);
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);

        mover.setSneaking(true);
        ESGameTestHelpers.tick(pig);
        mover.setSneaking(false);
        ESGameTestHelpers.tick(pig);
        int mark = backend.latestTick();
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }
        MoveState expected = mover.state().copy();
        assertTrue(helper, "let go of under the ceiling: crouched", expected.peek(CharacterMoveBlock.TYPE).crouching);

        assertTrue(helper, "the tick was still in the ring", backend.replayFrom(mover, pig, mark));
        assertTrue(helper, "replayed to the same state", mover.state().matches(expected));
        assertTrue(helper, "crouched still", mover.isCrouching());
        helper.succeed();
    }

    /**
     * A flying body does not crouch: holding the key that is also flight's Descend left it in the crouch box, the
     * crouch's pose and tag and vanilla's sneaking flag. Put in flight by the game (Queue Next Mode), not by the toggle,
     * as flight is the mode's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFlyingBodyDoesNotCrouch(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        CharacterMovementComponent mover = moverOf(pig);

        mover.queueNextMode(MovementModes.FLYING);
        mover.setSneaking(true);
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "flying (mode " + mover.modeId() + ")", mover.isFlying());
        assertTrue(helper, "not crouching", !mover.isCrouching());
        assertEq(helper, "drawn standing", Stance.STANDING, mover.stance());
        assertEq(helper, "in the standing box", 2.4f, pig.getBbHeight(), 1e-4f);
        assertTrue(helper, "and vanilla is not told it sneaks", !pig.isShiftKeyDown());

        mover.queueNextMode(MovementModes.WALKING);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "on its feet (mode " + mover.modeId() + ") the same key crouches", mover.isCrouching());
        assertEq(helper, "into the crouch box", 1.5f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /**
     * Water deep enough to swim in stands a body that is not swimming: the swimming mode, upright, in its standing box.
     * The low box and the swimming pose are the stroke's ({@code mover.stance.is_swimming}), as vanilla's player
     * wades and treads water upright until it sprints with its head under.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void wadingInDeepWaterKeepsTheStandingBox(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (int y = 2; y <= 3; y++) {
            for (int x = 2; x <= 6; x++) {
                for (int z = 2; z <= 6; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.WATER);
                }
            }
        }
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(new BodyShapeComponent()));
        CharacterMovementComponent mover = moverOf(pig);
        for (int i = 0; i < 8; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(helper, "in the swimming mode (mode " + mover.modeId() + ")", mover.isSwimming());
        assertTrue(helper, "not lying down to swim", !mover.hasGameplayTag(MoverTags.IS_SWIMMING_STANCE, true));
        assertEq(helper, "drawn upright", Stance.STANDING, mover.stance());
        assertEq(helper, "in the standing box", 1.8f, pig.getBbHeight(), 1e-4f);
        assertTrue(helper, "and vanilla is not told it swims", !pig.isSwimming());
        helper.succeed();
    }

    /** Taking the mount off gives the host its own box back; nothing about the pig was rewritten. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingTheMountOffGivesTheBoxBack(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, () -> body(dragon()));
        assertEq(helper, "shaped", 2.4f, pig.getBbHeight(), 1e-4f);

        IESEntity.of(pig).removeESMount(MoverPrefabs.MOUNT);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "a pig again", PIG_SIZE, pig.getBbHeight(), 1e-4f);
        assertEq(helper, "width too", PIG_SIZE, pig.getBbWidth(), 1e-4f);
        helper.succeed();
    }

    /**
     * Switching the component off in place is the same as taking it away, and switching it back on
     * is the same as adding it — the Inspector's toggle, without a mount changing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchingTheShapeOffAndOnFollowsAtOnce(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        BodyShapeComponent shape = dragon();
        MoverPrefabs.giveBody(pig, () -> body(shape));
        // the tree copies the template, so reach the live one
        BodyShapeComponent live = moverOf(pig).bodyShape();
        assertTrue(helper, "the mover found the shape on its tree", live != null);

        live.setEnabled(false);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "off: the pig's own box", PIG_SIZE, pig.getBbHeight(), 1e-4f);

        live.setEnabled(true);
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "on: the shape's box", 2.4f, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /**
     * A shape on a mount that does not control the host says nothing about the host's box — the
     * same rule that keeps a pair of wings from taking a pig's movement over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObservingMountDoesNotResize(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LivingEntity pig = ESGameTestHelpers.pig(helper, SPAWN);
        MoverPrefabs.giveBody(pig, ESMountFlags.ADDITIVE, () -> body(dragon()));
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "still a pig", PIG_SIZE, pig.getBbHeight(), 1e-4f);
        helper.succeed();
    }

    /**
     * The shape's step height reaches the mover's environment — asserted by what it lets the body
     * do, because a number read back from a field can be right while nothing reads it. Two pigs
     * walk at the same full-block step: the one whose shape says 1.0 climbs it, the other stops.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTallerStepHeightClimbsAFullBlock(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        // a one-block step across the whole floor at z = 3, ahead of bodies facing +Z
        for (int x = -1; x <= 8; x++) {
            for (int z = 3; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
            }
        }
        LivingEntity climber = walker(helper, new BlockPos(3, 2, 1), 1.0f, true);
        LivingEntity stopped = walker(helper, new BlockPos(6, 2, 1), 1.0f, false);
        // absolute coordinates: a test structure sits wherever the batch put it
        double floor = climber.getY();
        double stepFace = stopped.getZ() + 1.5; // spawned at z + 0.5 of block 1; the step starts at block 3
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(climber);
            ESGameTestHelpers.tick(stopped);
        }
        assertTrue(
                helper,
                "the shape's step height climbs the block, rose " + (climber.getY() - floor),
                climber.getY() > floor + 0.9);
        assertTrue(
                helper,
                "the pig's own 0.6 does not, rose " + (stopped.getY() - floor) + " and stands at z=" + stopped.getZ()
                        + " against a step face at " + stepFace,
                stopped.getY() < floor + 0.1 && stopped.getZ() < stepFace);
        // Taken down again: the step runs well past this test's one-block structure, into the cells the batch gives its
        // neighbours, and a body a neighbour moves there walks into it (MovementBackendGameTest's corrected replay did,
        // and came out 0.026 short)
        for (int x = -1; x <= 8; x++) {
            for (int z = 3; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        }
        climber.discard();
        stopped.discard();
        helper.succeed();
    }

    /** Everything {@code noCollision} could have objected to, for one box, spelled out. */
    private static String whyNoFit(LivingEntity entity, EntityDimensions dims) {
        var box = dims.makeBoundingBox(entity.position()).deflate(1.0E-7);
        var level = entity.level();
        StringBuilder out = new StringBuilder("pig at ")
                .append(entity.position())
                .append(" box ")
                .append(box);
        int blocks = 0;
        for (var voxel : level.getBlockCollisions(entity, box)) {
            if (!voxel.isEmpty()) {
                blocks++;
                if (blocks <= 3) {
                    out.append(" block:").append(voxel.bounds());
                }
            }
        }
        out.append(" blocks=").append(blocks);
        var entities = level.getEntityCollisions(entity, box);
        out.append(" entities=").append(entities.size());
        for (var voxel : entities) {
            out.append(" e:").append(voxel.bounds());
        }
        out.append(" noCollision(entity)=")
                .append(level.noCollision(entity, box))
                .append(" noCollision(null)=")
                .append(level.noCollision(null, box))
                .append(" border=")
                .append(level.getWorldBorder().isInsideCloseToBorder(entity, box));
        // what the world actually holds around the feet, by absolute position
        BlockPos feet = BlockPos.containing(entity.position());
        for (BlockPos at : new BlockPos[] {
            feet, feet.west(), feet.north(), feet.west().north(), feet.below(), feet.above(), feet.east(), feet.south()
        }) {
            out.append(" ")
                    .append(at.subtract(feet))
                    .append('=')
                    .append(level.getBlockState(at).getBlock().getName().getString());
        }
        return out.toString();
    }

    /**
     * The same on a body with no attributes (doc 50 §4.10 ①). A living host takes the shape's step through
     * {@code STEP_HEIGHT}; a {@code StudioEntity} answered 0.6 whatever its shape said, so a spider-like body of
     * ours never climbed what its shape promised — and navigation, which builds its agent from the same number,
     * would have planned steps the mover then refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStudioEntityClimbsWithItsShapesStepHeightToo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        for (int x = -1; x <= 8; x++) {
            for (int z = 3; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
            }
        }
        StudioEntity climber = studioWalker(helper, new BlockPos(3, 2, 1), 1.0f, true);
        StudioEntity stopped = studioWalker(helper, new BlockPos(6, 2, 1), 1.0f, false);
        double floor = climber.getY();
        double stepFace = stopped.getZ() + 1.5;
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(climber);
            ESGameTestHelpers.tick(stopped);
        }
        assertTrue(
                helper,
                "the shape's step height climbs the block, rose " + (climber.getY() - floor),
                climber.getY() > floor + 0.9);
        assertTrue(
                helper,
                "without the shape's say, 0.6 does not, rose " + (stopped.getY() - floor) + " and stands at z="
                        + stopped.getZ() + " against a step face at " + stepFace,
                stopped.getY() < floor + 0.1 && stopped.getZ() < stepFace);
        for (int x = -1; x <= 8; x++) {
            for (int z = 3; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        }
        climber.discard();
        stopped.discard();
        helper.succeed();
    }

    /** {@link #walker}, on a {@code StudioEntity}. */
    private static StudioEntity studioWalker(GameTestHelper helper, BlockPos at, float stepHeight, boolean override) {
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        body.setYRot(0f);
        MoverPrefabs.giveBody(body, () -> {
            BodyShapeComponent shape = new BodyShapeComponent().standing(0.9f, 0.9f, 0.7f);
            shape.setStepHeight(stepHeight, override);
            ESObject root = body(shape);
            WalkForwardComponent walk = new WalkForwardComponent();
            walk.setSpeed(3f);
            root.addComponent(walk);
            return root;
        });
        return body;
    }

    /** A pig walking +Z under a mover, with a shape whose step height may or may not be its own. */
    private static LivingEntity walker(GameTestHelper helper, BlockPos at, float stepHeight, boolean override) {
        LivingEntity pig = ESGameTestHelpers.pig(helper, at);
        pig.setYRot(0f); // vanilla's yaw 0 faces +Z
        pig.yBodyRot = 0f;
        MoverPrefabs.giveBody(pig, () -> {
            BodyShapeComponent shape = new BodyShapeComponent().standing(0.9f, 0.9f, 0.7f);
            shape.setStepHeight(stepHeight, override);
            ESObject root = body(shape);
            WalkForwardComponent walk = new WalkForwardComponent();
            walk.setSpeed(3f);
            root.addComponent(walk);
            return root;
        });
        return pig;
    }
}
