package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * The vanilla that measures from a body's feet or its eyes the world's way up, turned (doc 43): where its eyes are
 * under water, which way what it shoots goes and where it leaves from, what it can see and be seen from.
 *
 * <p>Everything above y = 3, clear of the barriers GameTest rings every structure with at y = 1..2
 * (see {@code WallWalkGameTest.buildWall}).
 */
@GameTestHolder(EntityStudio.MODID)
public final class TurnedBodyVanillaGameTest {

    private TurnedBodyVanillaGameTest() {}

    /** A pig pulled up to a ceiling whose underside is y = 7 over x 3..5, z 3..5, and standing on it. */
    private static Pig onTheCeiling(GameTestHelper helper) {
        for (int x = 3; x <= 5; x++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 7, z), Blocks.STONE);
            }
        }
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 4, 4));
        MovementComponent mover = MoverPrefabs.give(pig);
        mover.setGravityOverride(true, new Vector3f(0f, MoveEnv.VANILLA_GRAVITY, 0f));
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertEq(helper, "standing on the ceiling", MovementModes.WALKING, mover.state().modeId);
        assertEq(
                helper,
                "feet on its underside",
                (double) helper.absolutePos(new BlockPos(0, 7, 0)).getY(),
                pig.getY(),
                1e-4);
        return pig;
    }

    /** Where damage came from is an angle off the way the body faces, about its own up: what a guard and a flinch go by. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void damageComesFromASideOfABodyOnACeiling(GameTestHelper helper) {
        Pig pig = onTheCeiling(helper);
        for (float yaw : new float[] {0f, 30f, 120f}) {
            pig.setYRot(yaw);
            pig.setXRot(0f);
            pig.yBodyRot = yaw;
            Vec3 ahead = pig.getLookAngle();
            Vec3 right = ahead.cross(new Vec3(0, -1, 0));
            assertEq(helper, "⭐ from ahead, at " + yaw, 0f, hitFrom(pig, ahead), 0.5f);
            assertEq(helper, "⭐ from its right, at " + yaw, 90f, hitFrom(pig, right), 0.5f);
            assertEq(helper, "⭐ from its left, at " + yaw, -90f, hitFrom(pig, right.reverse()), 0.5f);
        }
        helper.succeed();
    }

    private static float hitFrom(Pig pig, Vec3 offset) {
        Vec3 from = pig.position().add(offset.scale(2));
        return EsDamage.angleFrom(new DamageSource(pig.damageSources().generic().typeHolder(), from), pig);
    }

    /**
     * A body on a ceiling has its eyes in the water that is at its eyes — a hand's breadth under
     * the ceiling, where the world's way up would look inside the ceiling and find it dry. What
     * drowning, a swimmer's breath and the fog under water read.
     *
     * <p>Real ticks, since that is where the eyes are looked for ({@code Entity.baseTick}); the water
     * a sealed pocket round the head, so none of it runs off into the tests beside this one.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnACeilingHasItsEyesInTheWaterAtThem(GameTestHelper helper) {
        Pig pig = onTheCeiling(helper);
        BlockPos head = new BlockPos(4, 6, 4);
        for (BlockPos side : new BlockPos[] {head.below(), head.east(), head.west(), head.north(), head.south()}) {
            helper.setBlock(side, Blocks.STONE);
        }
        helper.setBlock(head, Blocks.WATER);
        int placed = pig.tickCount;
        helper.succeedWhen(() -> {
            tickedSince(pig, placed);
            assertTrue(helper, "its eyes are in the water", pig.isEyeInFluid(FluidTags.WATER));
            helper.setBlock(head, Blocks.AIR);
        });
    }

    /**
     * Waits for the body's tick, not the test's: {@code isEyeInFluid} is only looked up in {@code baseTick},
     * which the level runs on its own schedule. Three test ticks once read a body the level had not ticked yet, and
     * went red wherever the batch's layout put the test.
     */
    private static void tickedSince(Entity body, int placed) {
        if (body.tickCount <= placed) {
            throw new GameTestAssertException("the level has not ticked the body since the water went in");
        }
    }

    /**
     * And on a wall, where its eyes are a body's length out from where its feet are: a body whose
     * head is in a pool beside the wall has its eyes in the water, though under its feet the world's
     * way up is dry.
     *
     * <p>The pocket is sealed on the body's side by a sign, which water will not flow into and a
     * body walks through: the body lies across two blocks, and the one at its feet has to stay dry.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAWallHasItsEyesInTheWaterAtThem(GameTestHelper helper) {
        for (int y = 3; y <= 7; y++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(0, y, z), Blocks.STONE);
            }
        }
        var body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 4, 3));
        MovementComponent mover = MoverPrefabs.give(body);
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(body);
        }
        assertEq(helper, "standing on the wall", MovementModes.WALKING, mover.state().modeId);
        BlockPos head = BlockPos.containing(body.getEyePosition());
        BlockPos feet = body.blockPosition();
        assertTrue(
                helper,
                "the eyes are a block out from the feet: " + helper.relativePos(head),
                head.equals(feet.east()));

        // water flows sideways and down, never up — so nothing over the head, where the body is
        for (BlockPos side : new BlockPos[] {head.below(), head.east(), head.north(), head.south(), feet.below()}) {
            helper.getLevel().setBlockAndUpdate(side, Blocks.STONE.defaultBlockState());
        }
        helper.getLevel().setBlockAndUpdate(feet, Blocks.OAK_SIGN.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(head, Blocks.WATER.defaultBlockState());
        int placed = body.tickCount;
        helper.succeedWhen(() -> {
            tickedSince(body, placed);
            assertTrue(
                    helper,
                    "the block at its feet is still dry",
                    helper.getLevel().getFluidState(feet).isEmpty());
            assertTrue(helper, "and its eyes are in the water", body.isEyeInFluid(FluidTags.WATER));
            helper.getLevel().setBlockAndUpdate(head, Blocks.AIR.defaultBlockState());
        });
    }

    /**
     * What a body on a wall throws or shoots leaves from its eyes and goes where it looks — a
     * snowball's and an arrow's start, and {@code shootFromRotation}'s direction, which vanilla works
     * out with its own trigonometry the world's way up.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void whatABodyOnAWallShootsGoesWhereItLooks(GameTestHelper helper) {
        for (int y = 3; y <= 7; y++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(0, y, z), Blocks.STONE);
            }
        }
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(3, 4, 3));
        MovementComponent mover = MoverPrefabs.give(pig);
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertEq(helper, "standing on the wall", MovementModes.WALKING, mover.state().modeId);
        pig.setYRot(35f);
        pig.setXRot(-20f);
        Vec3 eye = pig.getEyePosition();
        Vec3 look = pig.getLookAngle();

        Snowball snowball = new Snowball(helper.getLevel(), pig);
        assertEq(
                helper,
                "the snowball leaves from the eyes, a tenth down the body's down",
                eye.x - 0.1,
                snowball.getX(),
                1e-6);
        assertEq(helper, "on the level of the eyes", eye.y, snowball.getY(), 1e-6);
        // moving along the wall and pushing off it: what a body on the ground lends a shot is its
        // motion across its up, and none of it along — vanilla's rule, about the body's up
        pig.setDeltaMovement(0.5, 0.0, 0.2);
        snowball.shootFromRotation(pig, pig.getXRot(), pig.getYRot(), 0f, 1.5f, 0f);
        Vec3 expected = look.scale(1.5).add(0.0, 0.0, 0.2);
        assertTrue(
                helper,
                "and goes where the pig looks, carried along the wall: " + snowball.getDeltaMovement() + " against "
                        + expected,
                snowball.getDeltaMovement().distanceTo(expected) < 1e-3);

        Arrow arrow = new Arrow(helper.getLevel(), pig, new ItemStack(Items.ARROW), null);
        assertEq(helper, "an arrow leaves from the eyes too", eye.x - 0.1, arrow.getX(), 1e-6);
        helper.succeed();
    }

    /**
     * What a player on a wall drops leaves from its eyes toward where it looks — vanilla's throw,
     * worked out from the player's angles, turned out of the frame they are measured in.
     *
     * <p>A mock player and a standalone mover, as {@code VanillaMovementGameTest} drives its players.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void whatAPlayerOnAWallDropsGoesWhereItLooks(GameTestHelper helper) {
        for (int y = 3; y <= 7; y++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(0, y, z), Blocks.STONE);
            }
        }
        var player = helper.makeMockServerPlayerInLevel();
        try {
            player.setPos(helper.absoluteVec(new Vec3(3.5, 4.0, 3.5)));
            var mover = new CharacterMovementComponent();
            mover.setTarget(new EntityMovementTarget(player));
            mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
            for (int i = 0; i < 40; i++) {
                mover.tickMovement();
            }
            assertEq(helper, "standing on the wall", MovementModes.WALKING, mover.modeId());
            player.setYRot(30f);
            player.setXRot(-10f);
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle();

            var item = player.drop(new ItemStack(Items.STONE), false, false);
            assertTrue(helper, "it dropped", item != null);
            assertEq(helper, "from a little down its down from the eyes", eye.x - 0.3, item.getX(), 1e-6);
            assertEq(helper, "on the level of the eyes", eye.y, item.getY(), 1e-6);
            // vanilla's throw: 0.3 along the look, a tenth either way up and a pinch of noise
            double along = item.getDeltaMovement().dot(look);
            assertTrue(
                    helper,
                    "thrown the way it looks: " + along + " of " + item.getDeltaMovement(),
                    along > 0.25 && along < 0.4);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A rider on a mount standing on a wall sits along the mount's up, and is in the mount's frame
     * — its eyes and its box the mount's way up, where vanilla would seat it the world's way up,
     * floating beside the wall.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRiderOnAMountOnAWallSitsAlongItsUp(GameTestHelper helper) {
        for (int y = 3; y <= 7; y++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(0, y, z), Blocks.STONE);
            }
        }
        Pig mount = ESGameTestHelpers.pig(helper, new BlockPos(3, 4, 3));
        MovementComponent mover = MoverPrefabs.give(mount);
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        for (int i = 0; i < 40; i++) {
            ESGameTestHelpers.tick(mount);
        }
        assertEq(helper, "the mount stands on the wall", MovementModes.WALKING, mover.state().modeId);

        // a body with eyes of its own — a studio entity nothing moves has no box, and so no eyes above its feet
        Pig rider = ESGameTestHelpers.pig(helper, new BlockPos(5, 4, 3));
        assertTrue(helper, "it gets on", rider.startRiding(mount, true));
        mount.positionRider(rider);

        Vec3 seat = rider.position().subtract(mount.position());
        assertTrue(helper, "seated up the mount's up, out from the wall: " + seat, seat.x > 0.5);
        assertEq(helper, "and not up the world", 0.0, seat.y, 1e-6);
        assertEq(helper, "nor along the wall", 0.0, seat.z, 1e-6);
        assertTrue(helper, "in the mount's frame", IESEntity.of(rider).esBodyFrame() == mover);
        Vec3 eyes = rider.getEyePosition().subtract(rider.position());
        assertTrue(
                helper,
                "its eyes up the mount's up too, its own eye height out: " + eyes + " for " + rider.getEyeHeight(),
                Math.abs(eyes.x - rider.getEyeHeight()) < 0.01 && Math.abs(eyes.y) < 0.01);
        helper.succeed();
    }

    /**
     * A body on a ceiling is seen from the floor under it, and sees it: line of sight runs eyes to
     * eyes, where the world's way up put the ceiling body's eyes inside the ceiling.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnACeilingIsSeenFromTheFloor(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig onTheCeiling = onTheCeiling(helper);
        Pig onTheFloor = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));

        assertTrue(helper, "seen from the floor", onTheFloor.hasLineOfSight(onTheCeiling));
        assertTrue(helper, "and seeing it", onTheCeiling.hasLineOfSight(onTheFloor));
        helper.succeed();
    }
}
