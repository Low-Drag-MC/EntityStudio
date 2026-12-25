package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.*;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A body that stands on a wall, in a real world (doc 43, R9.4): pulled toward +x, it falls
 * against a wall of stone, lands on it, walks along it and walks off its edge — swept by its own box
 * stood along its up, against the blocks {@code Entity.move} would have collided with.
 *
 * <p>The sweep itself is pinned in {@code OrientedMoverTest}, in all six frames; what only a world can
 * say is that the blocks are gathered, the body is put where the sweep says, and the modes read the
 * answer as the ground it is.
 */
@GameTestHolder(EntityStudio.MODID)
public final class WallWalkGameTest {

    private WallWalkGameTest() {}

    /** The wall: stone at x = 4, five high and three wide, its face toward -x at x = 4. */
    private static void buildWall(GameTestHelper helper) {
        buildWall(helper, 4, 1, Blocks.STONE);
    }

    /**
     * A wall of {@code block} at {@code x}, from y = 3 to 7 and three wide about {@code z}.
     *
     * <p>Everything a wall test puts a body near starts at y = 3, above the barriers
     * GameTest rings every structure with at y = 1..2 — this test's own at x = ±1, z = ±1, and the
     * next row's, seven blocks on in z, at our z = 6..8. A soul sand wall about z = 6 whose body hung
     * down to y = 2.5 landed on the next row's barrier at x = 1, a block short of the wall, and read
     * that as the ground.
     */
    private static void buildWall(GameTestHelper helper, int x, int z, Block block) {
        for (int y = 3; y <= 7; y++) {
            for (int dz = -1; dz <= 1; dz++) {
                helper.setBlock(new BlockPos(x, y, z + dz), block);
            }
        }
    }

    /** A studio entity in the air before the wall, pulled toward it: its up is -x. */
    private static StudioEntity pulledAtTheWall(GameTestHelper helper) {
        return pulledAtAWallOf(helper, 1, Blocks.STONE);
    }

    /** {@link #pulledAtTheWall}, at a wall of {@code block} about {@code z}. */
    private static StudioEntity pulledAtAWallOf(GameTestHelper helper, int z, Block block) {
        buildWall(helper, 4, z, block);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 4, z));
        MoverPrefabs.give(entity);
        entity.movement().setGravityOverride(true, new Vector3f(MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        return entity;
    }

    /**
     * A body pulled at a wall of {@code block} on the -x side, about {@code z}: its up is +x and its
     * feet land on the wall's face at x = 1.
     *
     * <p>The side the tests about the ground under a turned body have to use. On the +x wall the feet are on its face
     * at x = 4, and flooring 4.0 lands in the wall — so whatever reads "the block under the feet" the world's way up
     * finds the wall there by accident, and a mover that never told its sampler which way was up passed every such
     * test. Here flooring lands in the air beside the wall, and only the body's own down reaches it.
     */
    private static StudioEntity pulledWestAtAWallOf(GameTestHelper helper, int z, Block block) {
        buildWall(helper, 0, z, block);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 4, z));
        MoverPrefabs.give(entity);
        entity.movement().setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        return entity;
    }

    private static void tick(StudioEntity entity, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    private static double wallFace(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(4, 0, 0)).getX();
    }

    /** It falls against the wall and stands there: feet on the face, walking. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyPulledAtAWallStandsOnIt(GameTestHelper helper) {
        StudioEntity entity = pulledAtTheWall(helper);
        tick(entity, 40);

        MovementComponent mover = entity.movement();
        assertEq(helper, "standing on it", MovementModes.WALKING, mover.state().modeId);
        assertEq(helper, "feet on the wall's face", wallFace(helper), entity.getX(), 1e-4);
        assertTrue(helper, "and the entity says it is on the ground", entity.onGround());
        assertEq(helper, "not falling along its up any more", 0f, mover.verticalSpeed(), 1e-3f);
        helper.succeed();
    }

    /**
     * Its box stands along its up: as long along x as the body is tall, and as wide as the body in y
     * and z — what anything asking the entity for its box finds.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAWallIsBoxedAlongItsUp(GameTestHelper helper) {
        StudioEntity entity = pulledAtTheWall(helper);
        tick(entity, 40);

        AABB box = entity.getBoundingBox();
        assertEq(helper, "as long along x as it is tall", entity.getBbHeight(), box.getXsize(), 1e-4);
        assertEq(helper, "as wide along y", entity.getBbWidth(), box.getYsize(), 1e-4);
        assertEq(helper, "and along z", entity.getBbWidth(), box.getZsize(), 1e-4);
        assertEq(helper, "reaching back from its feet", entity.getX(), box.maxX, 1e-4);
        helper.succeed();
    }

    /** Walking along the wall keeps it on the wall. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyWalksAlongAWall(GameTestHelper helper) {
        StudioEntity entity = pulledAtTheWall(helper);
        tick(entity, 40);
        MovementComponent mover = entity.movement();
        double startY = entity.getY();

        // up the wall: world +y, which is across the body's up
        for (int i = 0; i < 10; i++) {
            mover.addInputVector(new Vector3f(0f, 1f, 0f));
            ESGameTestHelpers.tick(entity);
        }

        assertTrue(helper, "walked up the wall, got " + (entity.getY() - startY), entity.getY() - startY > 0.5);
        assertEq(helper, "still on it", MovementModes.WALKING, mover.state().modeId);
        assertEq(helper, "feet still on its face", wallFace(helper), entity.getX(), 1e-4);
        helper.succeed();
    }

    /**
     * A long fall onto the ceiling hurts on landing, as a long fall onto a floor does — the
     * distance counted along the body's down, which is up (doc 43, R9.5).
     *
     * <p>Up at a ceiling rather than across at a wall: a fall long enough to hurt needs room, and
     * the tests either side of this one are a few blocks away — straight up is the room nobody shares.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aLongFallOntoTheCeilingHurts(GameTestHelper helper) {
        float lost = fallOntoACeiling(helper, 12);
        assertTrue(helper, "nine blocks onto the ceiling hurt, lost " + lost, lost >= 3f);
        helper.succeed();
    }

    /** And a short one does not. */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aShortFallOntoTheCeilingDoesNot(GameTestHelper helper) {
        assertEq(helper, "two blocks did not hurt", 0f, fallOntoACeiling(helper, 5), 1e-4f);
        helper.succeed();
    }

    /** Health a pig pulled up at a ceiling whose underside is at {@code ceilingY} loses by landing on it. */
    private static float fallOntoACeiling(GameTestHelper helper, int ceilingY) {
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 2; z++) {
                helper.setBlock(new BlockPos(x, ceilingY, z), Blocks.STONE);
            }
        }
        var pig = helper.spawn(EntityType.PIG, new BlockPos(1, 3, 1));
        MovementComponent mover = MoverPrefabs.give(pig);
        mover.setGravityOverride(true, new Vector3f(0f, MoveEnv.VANILLA_GRAVITY, 0f));
        float before = pig.getHealth();
        // Off the ground first: a pig spawned on the world's floor starts out walking, and "walking"
        // is only the answer once it has fallen and landed again
        boolean fell = false;
        for (int i = 0; i < 100; i++) {
            ESGameTestHelpers.tick(pig);
            fell |= MovementModes.FALLING.equals(mover.state().modeId);
            if (fell && MovementModes.WALKING.equals(mover.state().modeId)) {
                break;
            }
        }
        assertTrue(helper, "it fell", fell);
        assertEq(helper, "and landed on the ceiling", MovementModes.WALKING, mover.state().modeId);
        assertEq(
                helper,
                "feet on its underside",
                (double) helper.absolutePos(new BlockPos(0, ceilingY, 0)).getY(),
                pig.getY(),
                1e-4);
        return before - pig.getHealth();
    }

    /**
     * A cobweb on the wall slows a body walking through it, per axis of the body's frame, as it
     * slows a body walking through one on the floor.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aCobwebOnAWallSlowsTheWalk(GameTestHelper helper) {
        StudioEntity entity = pulledAtTheWall(helper);
        tick(entity, 40);
        MovementComponent mover = entity.movement();
        double free = walkUp(entity, mover, 5);

        // cobwebs filling the space the body stands in, against the wall
        for (int y = 2; y <= 6; y++) {
            for (int x = 1; x <= 3; x++) {
                helper.setBlock(new BlockPos(x, y, 1), Blocks.COBWEB);
            }
        }
        double stuck = walkUp(entity, mover, 5);
        assertTrue(helper, "slowed in the web: " + stuck + " against " + free, stuck < free * 0.5);
        assertEq(helper, "and still on the wall", wallFace(helper), entity.getX(), 1e-3);
        helper.succeed();
    }

    /**
     * What a body on a wall walks on is the wall (doc 43, R9.5): the block its friction and its
     * speed come from is the one under its feet along its down, and the block it stands in is the
     * one up its up from them — which on a ceiling is not the block {@code blockPosition()} floors
     * its feet to, the ceiling itself.
     *
     * <p>The sampler with the up handed to it; that a mover hands it the body's own is
     * {@link #aSoulSandWallSlowsAWalkAlongIt}'s.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theSamplerReadsATurnedBodysGroundAlongItsDown(GameTestHelper helper) {
        // walls on the -x side, their faces toward +x at x = 1: an up of +x, whose feet floor to the
        // air beside the wall rather than into it
        helper.setBlock(new BlockPos(0, 3, 1), Blocks.ICE);
        helper.setBlock(new BlockPos(0, 3, 3), Blocks.SOUL_SAND);
        // a ceiling, and a ladder hung under it on a block of its own
        helper.setBlock(new BlockPos(5, 6, 5), Blocks.STONE);
        helper.setBlock(new BlockPos(6, 5, 5), Blocks.STONE);
        helper.setBlock(
                new BlockPos(5, 5, 5), Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 3, 1));
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(3, 3, 5));
        MoveEnv env = new MoveEnv();
        SharedSettings settings = SharedSettings.defaults();
        Vector3f east = new Vector3f(1f, 0f, 0f);

        body.setPos(helper.absoluteVec(new Vec3(1.0, 3.5, 1.5)));
        MoveEnvSampler.sample(body, env, settings, east);
        assertEq(helper, "the ice under its feet", Blocks.ICE.getFriction(), env.groundFriction, 1e-6f);

        body.setPos(helper.absoluteVec(new Vec3(1.0, 3.5, 3.5)));
        MoveEnvSampler.sample(body, env, settings, east);
        assertEq(helper, "the soul sand under its feet", 0.4f, env.blockSpeedFactor, 1e-6f);

        Vector3f down = new Vector3f(0f, -1f, 0f);
        body.setPos(helper.absoluteVec(new Vec3(5.5, 6.0, 5.5)));
        MoveEnvSampler.sample(body, env, settings, down);
        assertTrue(helper, "on the ceiling, standing in the ladder under it", env.climbable);
        pig.setPos(helper.absoluteVec(new Vec3(5.5, 6.0, 5.5)));
        MoveEnvSampler.sample(pig, env, settings, down);
        assertTrue(helper, "a pig on the ceiling as well", env.climbable);

        // And a living body through NeoForge's ladder hook, which is more than the climbable tag:
        // an open trapdoor over a ladder facing its way is a ladder there (TrapDoorBlock.isLadder), and
        // is not in the tag — so only the hook, asked about the block the feet are in, can say so
        helper.setBlock(new BlockPos(5, 6, 3), Blocks.STONE);
        helper.setBlock(new BlockPos(6, 4, 3), Blocks.STONE);
        helper.setBlock(
                new BlockPos(5, 4, 3), Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        helper.setBlock(
                new BlockPos(5, 5, 3),
                Blocks.OAK_TRAPDOOR
                        .defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.WEST)
                        .setValue(TrapDoorBlock.OPEN, true));
        pig.setPos(helper.absoluteVec(new Vec3(5.5, 6.0, 3.5)));
        MoveEnvSampler.sample(pig, env, settings, down);
        assertTrue(helper, "on the ceiling, in an open trapdoor over a ladder", env.climbable);
        helper.succeed();
    }

    /**
     * A soul sand wall slows a body walking along it as soul sand underfoot does, against the same
     * body on stone — the mover sampling what is under the feet along the body's down.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSoulSandWallSlowsAWalkAlongIt(GameTestHelper helper) {
        StudioEntity onStone = pulledWestAtAWallOf(helper, 3, Blocks.STONE);
        StudioEntity onSoulSand = pulledWestAtAWallOf(helper, 6, Blocks.SOUL_SAND);
        tick(onStone, 40);
        tick(onSoulSand, 40);

        double free = walkUp(onStone, onStone.movement(), 8);
        double slowed = walkUp(onSoulSand, onSoulSand.movement(), 8);
        assertTrue(
                helper, "slowed on the soul sand: " + slowed + " against " + free, slowed < free * 0.6 && slowed > 0.1);
        helper.succeed();
    }

    /** And an ice wall is slippery: let go, and a body on it slides on where one on stone stops. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anIceWallIsSlippery(GameTestHelper helper) {
        StudioEntity onStone = pulledWestAtAWallOf(helper, 3, Blocks.STONE);
        StudioEntity onIce = pulledWestAtAWallOf(helper, 6, Blocks.ICE);
        tick(onStone, 40);
        tick(onIce, 40);

        float onStoneAfter = speedAfterLettingGo(onStone);
        float onIceAfter = speedAfterLettingGo(onIce);
        assertTrue(helper, "stopped on stone, " + onStoneAfter + " blocks/s", onStoneAfter < 0.3f);
        assertTrue(helper, "still sliding on ice, " + onIceAfter + " blocks/s", onIceAfter > 1.0f);
        helper.succeed();
    }

    /** Its speed along the wall three ticks after six ticks of walking up it. */
    private static float speedAfterLettingGo(StudioEntity entity) {
        walkUp(entity, entity.movement(), 6);
        tick(entity, 3);
        return entity.movement().horizontalSpeed();
    }

    /**
     * And the entity says so to vanilla: what it stands on ({@code getOnPos}, behind every "what is
     * under this entity" question) is the wall.
     *
     * <p>On the -x wall ({@link #pulledWestAtAWallOf}), and about z = 5, clear of the barriers
     * GameTest rings the structure with at x = ±1, z = ±1 and y = 1..2 — at z = 1 the body landed on
     * the one at x = 1 instead.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAWallStandsOnTheWall(GameTestHelper helper) {
        StudioEntity entity = pulledWestAtAWallOf(helper, 5, Blocks.GOLD_BLOCK);
        tick(entity, 40);

        assertEq(
                helper,
                "standing on it",
                MovementModes.WALKING,
                entity.movement().state().modeId);
        assertEq(
                helper,
                "feet on its face",
                helper.absolutePos(new BlockPos(1, 0, 0)).getX(),
                entity.getX(),
                1e-4);
        assertTrue(
                helper,
                "and on the wall, says the entity: " + entity.getBlockStateOn(),
                entity.getBlockStateOn().is(Blocks.GOLD_BLOCK));
        helper.succeed();
    }

    /**
     * A slime wall bounces a body that falls onto it back the way it came — along its up, which is
     * the way it fell, not up the world ({@code SlimeBlock.updateEntityAfterFallOn} turns round the
     * world's y).
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSlimeWallBouncesABodyBackOffIt(GameTestHelper helper) {
        StudioEntity entity = pulledAtAWallOf(helper, 5, Blocks.SLIME_BLOCK);
        double face = wallFace(helper);

        double rose = VanillaMovementGameTest.riseAfterLanding(entity, () -> face - entity.getX());
        assertTrue(helper, "back off the wall after landing on it: " + rose, rose > 1.0);
        helper.succeed();
    }

    /**
     * A body on a wall jumps off it as high as a body on the floor jumps off that — not one tick of
     * its jump and then nothing. Its sweep used to leave it a skin inside the wall it had landed on,
     * and the push back out read as a head meeting a ceiling ({@code BoxCast}).
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyJumpsOffAWallAsHighAsOffTheFloor(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity onTheWall = pulledAtAWallOf(helper, 3, Blocks.STONE);
        // Clear of every barrier ring at y = 1..2 — (6, 2, 6) is inside the diagonal neighbour's
        StudioEntity onTheFloor = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 5));
        MoverPrefabs.give(onTheFloor);
        tick(onTheWall, 40);
        tick(onTheFloor, 40);
        double face = wallFace(helper);
        double floor = helper.absolutePos(new BlockPos(3, 2, 5)).getY();

        double offTheWall = jumpHeight(onTheWall, () -> face - onTheWall.getX());
        double offTheFloor = jumpHeight(onTheFloor, () -> onTheFloor.getY() - floor);
        assertTrue(helper, "it jumped off the floor at all: " + offTheFloor, offTheFloor > 0.8);
        assertEq(helper, "as high off the wall as off the floor", offTheFloor, offTheWall, 0.02);
        helper.succeed();
    }

    /** The highest {@code height} reaches in the second and a half after a jump is asked for. */
    private static double jumpHeight(StudioEntity body, DoubleSupplier height) {
        double highest = 0.0;
        for (int i = 0; i < 30; i++) {
            body.movement().setIntentFlag(MoveFlags.JUMP, i < 2);
            ESGameTestHelpers.tick(body);
            highest = Math.max(highest, height.getAsDouble());
        }
        return highest;
    }

    /**
     * A body walking up a wall is heard as one walking along a floor is: the same walk makes the
     * same footsteps and the same vibrations a sculk sensor hears ({@code GameEvent.STEP}), because
     * the distance they are counted by is measured across the body's up.
     *
     * <p>Up the wall, which is up the world: a walk along the wall's length would be
     * horizontal the world's way too, and would be heard even if the steps were still counted by it.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyWalkingUpAWallIsHeard(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity onTheWall = pulledWestAtAWallOf(helper, 3, Blocks.STONE);
        StudioEntity onTheFloor = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 2));
        MoverPrefabs.give(onTheFloor);
        tick(onTheWall, 40);
        tick(onTheFloor, 40);
        // From here, not from the start: the body on the wall was turned while it fell, and carried
        // the start of its fall across its new up into the wall — a tenth of a block it did walk
        float wallWalked = onTheWall.walkDist;
        float floorWalked = onTheFloor.walkDist;

        int[] steps = new int[2];
        Consumer<VanillaGameEvent> listener = event -> {
            if (event.getVanillaEvent().is(GameEvent.STEP.key())) {
                if (event.getCause() == onTheWall) {
                    steps[0]++;
                } else if (event.getCause() == onTheFloor) {
                    steps[1]++;
                }
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VanillaGameEvent.class, listener);
        try {
            for (int i = 0; i < 16; i++) {
                onTheWall.movement().addInputVector(new Vector3f(0f, 1f, 0f));
                onTheFloor.movement().addInputVector(new Vector3f(0f, 0f, 1f));
                ESGameTestHelpers.tick(onTheWall);
                ESGameTestHelpers.tick(onTheFloor);
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }

        assertTrue(helper, "the walk along the floor was heard at all: " + steps[1], steps[1] >= 2);
        assertTrue(
                helper,
                "and the same walk along the wall as often: " + steps[0] + " against " + steps[1],
                Math.abs(steps[0] - steps[1]) <= 1);
        assertEq(
                helper,
                "the walked distance vanilla bobs a view by, the same",
                onTheFloor.walkDist - floorWalked,
                onTheWall.walkDist - wallWalked,
                1e-3f);
        helper.succeed();
    }

    /**
     * A burning body on a wall is put out by powder snow, as on a floor — the fire checks that close
     * {@code Entity.move}, which a turned body's sweep runs itself.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void powderSnowPutsOutABurningBodyOnAWall(GameTestHelper helper) {
        StudioEntity entity = pulledWestAtAWallOf(helper, 3, Blocks.STONE);
        tick(entity, 40);
        // powder snow filling the space the body stands in, against the wall
        for (int x = 1; x <= 3; x++) {
            for (int y = 3; y <= 5; y++) {
                helper.setBlock(new BlockPos(x, y, 3), Blocks.POWDER_SNOW);
            }
        }
        entity.setRemainingFireTicks(100);
        assertTrue(helper, "it is burning", entity.isOnFire());

        tick(entity, 2);
        assertTrue(helper, "and put out: " + entity.getRemainingFireTicks(), !entity.isOnFire());
        helper.succeed();
    }

    /**
     * A move of a block or more that passes through water forgives the fall so far, along the body's
     * down as along the world's — {@code Entity.move}'s one clip. The sweep asked for directly, since
     * a body that ended a tick in the water would be forgiven by its own tick anyway.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aFastFallThroughWaterIsForgiven(GameTestHelper helper) {
        helper.setBlock(new BlockPos(2, 4, 5), Blocks.WATER);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 4, 5));
        entity.setPos(helper.absoluteVec(new Vec3(4.5, 4.5, 5.5)));
        entity.fallDistance = 10f;

        // down its down, which is -x: three blocks through the water, in one move
        new EntityMovementTarget(entity)
                .sweep(new Vector3f(-3f, 0f, 0f), new Vector3f(1f, 0f, 0f), new MoveExecutor.SweepResult());
        // and gone again before a tick lets it flow into the tests beside this one
        helper.setBlock(new BlockPos(2, 4, 5), Blocks.AIR);

        assertEq(
                helper,
                "the fall before the water forgiven, and only this move's counted",
                3f,
                entity.fallDistance,
                1e-3f);
        helper.succeed();
    }

    /**
     * A sneaking player on a wall does not walk off its edge — {@code Player.maybeBackOffFromEdge}
     * along the body's down: walking at the edge it stops with its feet still over the wall, where
     * one that is not sneaking walks off and falls ({@link #aBodyWalksOffTheWallsEdge}).
     *
     * <p>A mock player and a standalone mover, as {@code VanillaMovementGameTest} drives its players,
     * and for the same reason: a mock player cannot carry a prefab.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSneakingPlayerStopsAtAWallsEdge(GameTestHelper helper) {
        buildWall(helper, 0, 3, Blocks.STONE); // x = 0, z 2..4: its edge is at z = 5
        var player = helper.makeMockServerPlayerInLevel();
        try {
            player.setPos(helper.absoluteVec(new Vec3(3.5, 4.0, 3.5)));
            var mover = new CharacterMovementComponent();
            mover.setTarget(new EntityMovementTarget(player));
            mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
            for (int i = 0; i < 40; i++) {
                mover.tickMovement();
            }
            double face = helper.absolutePos(new BlockPos(1, 0, 0)).getX();
            assertEq(helper, "standing on the wall", MovementModes.WALKING, mover.modeId());
            assertEq(helper, "feet on its face", face, player.getX(), 1e-4);

            mover.setIntentFlag(MoveFlags.SNEAK, true);
            for (int i = 0; i < 5; i++) {
                mover.tickMovement();
            }
            assertTrue(helper, "sneaking", player.isShiftKeyDown());
            for (int i = 0; i < 40; i++) {
                mover.addInputVector(new Vector3f(0f, 0f, 1f)); // along the wall, at its edge
                mover.tickMovement();
            }

            double edge = helper.absolutePos(new BlockPos(0, 0, 5)).getZ();
            assertEq(helper, "still on the wall", MovementModes.WALKING, mover.modeId());
            assertEq(helper, "feet still on its face", face, player.getX(), 1e-4);
            assertTrue(
                    helper,
                    "stopped at the edge, the feet over the wall: " + (player.getZ() - edge),
                    player.getZ() - edge < player.getBbWidth() * 0.5 && player.getZ() - edge > 0.0);

            // and standing up again, the same walk goes off it
            mover.setIntentFlag(MoveFlags.SNEAK, false);
            boolean fell = false;
            for (int i = 0; i < 40 && !fell; i++) {
                mover.addInputVector(new Vector3f(0f, 0f, 1f));
                mover.tickMovement();
                fell = MovementModes.FALLING.equals(mover.modeId());
            }
            assertTrue(helper, "not sneaking, it walks off", fell);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A body on a wall teleported into the wall comes out of the wall's face — the resolve lifts a
     * blocked destination along the body's up, and tries its box stood along that. Lifted up the
     * world instead, it stayed in the wall for every try and the teleport was refused.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyTeleportedIntoItsWallComesOutOfTheFace(GameTestHelper helper) {
        StudioEntity entity = pulledWestAtAWallOf(helper, 3, Blocks.STONE);
        tick(entity, 40);
        MovementComponent mover = entity.movement();

        // a spot a little way into the wall, further up it
        Vec3 into = helper.absoluteVec(new Vec3(0.6, 6.0, 3.5));
        mover.queueInstantEffect(TeleportEffect.to(into.x, into.y, into.z));
        tick(entity, 10);

        assertEq(helper, "moved up the wall to where it was sent", into.y, entity.getY(), 1e-3);
        assertEq(
                helper,
                "and standing on the face, out of the wall",
                helper.absoluteVec(new Vec3(1.0, 0.0, 0.0)).x,
                entity.getX(),
                1e-4);
        assertEq(helper, "on it", MovementModes.WALKING, mover.state().modeId);
        helper.succeed();
    }

    /**
     * Put on a floor by the server, as a command puts a player there, a body falling upwards is over the floor, and stands
     * there once it has the world's gravity back.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyFallingUpIsPutOverTheFloor(GameTestHelper helper) {
        putOnAFloor(helper, 3.5);
    }

    /** Hanging from the place it was given, it was in the floor, and pushed out of its side. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyFallingUpIsPutOverTheFloorsEdge(GameTestHelper helper) {
        putOnAFloor(helper, 4.5);
    }

    /** A body falling upwards put at {@code x} on a floor of x = 2 to 4, one block thick. */
    private static void putOnAFloor(GameTestHelper helper, double x) {
        for (int blockX = 2; blockX <= 4; blockX++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(blockX, 4, z), Blocks.STONE);
            }
        }
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 7, 3));
        MoverPrefabs.give(entity);
        MovementComponent mover = entity.movement();
        Vec3 there = helper.absoluteVec(new Vec3(x, 5.0, 3.5));
        // the world's gravity comes back at once, or a moment later
        for (int hanging : new int[] {1, 4}) {
            mover.setGravityOverride(true, new Vector3f(0f, MoveEnv.VANILLA_GRAVITY, 0f));
            tick(entity, 3);
            assertTrue(helper, "upside down", mover.upDirection(new Vector3f()).y < -0.999f);
            entity.setPos(there);
            mover.teleportedByTheServer(false, false, false);
            tick(entity, hanging);
            mover.setGravityOverride(false, new Vector3f());
            tick(entity, 30);

            Vec3 off = entity.position().subtract(there);
            assertTrue(helper, "standing where it was put, off by " + off, off.length() < 1e-3);
        }
        entity.discard();
        helper.succeed();
    }

    /**
     * Given the world's gravity back on a wall, a body stands up beside it, not in it: its box turns about its feet, at
     * the wall's face, and is put where it fits, as vanilla pushes a body out of blocks when its pose changes size. Stood
     * up where it was, half its width was in the wall.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void givenGravityBackABodyOnAWallStandsBesideIt(GameTestHelper helper) {
        StudioEntity entity = pulledWestAtAWallOf(helper, 3, Blocks.STONE);
        tick(entity, 40);
        MovementComponent mover = entity.movement();
        double face = helper.absoluteVec(new Vec3(1.0, 0.0, 0.0)).x;
        assertEq(helper, "on the wall's face", face, entity.getX(), 1e-4);
        double feetY = entity.getY();

        mover.setGravityOverride(false, new Vector3f());
        tick(entity, 1);

        AABB box = entity.getBoundingBox();
        assertEq(helper, "upright", entity.getBbHeight(), box.getYsize(), 1e-4);
        assertEq(helper, "its side against the face, not in the wall", face, box.minX, 1e-4);
        assertTrue(helper, "touching no block", entity.level().noCollision(entity, box.deflate(1.0E-7)));
        assertTrue(helper, "and no higher than it stood, got " + entity.getY(), entity.getY() <= feetY + 1e-4);
        helper.succeed();
    }

    /**
     * A body standing on a prefab's solid is not turned through it: flipped to fall up, its box would hang from its feet
     * down through the floor it stood on.
     */
    @GameTest(template = "empty", batch = "es_turn_on_a_solid", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyFlippedOffAPrefabsFloorStaysOverIt(GameTestHelper helper) {
        turnedOver(helper, prefabFloor(helper), 3.5, new Vector3f(0f, 1f, 0f));
    }

    /** Pulled along the floor instead, it lies down on it, not half in it. */
    @GameTest(template = "empty", batch = "es_turn_on_a_solid", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyPulledAlongAPrefabsFloorLiesOnIt(GameTestHelper helper) {
        turnedOver(helper, prefabFloor(helper), 3.5, new Vector3f(0f, 0f, 1f));
    }

    @GameTest(template = "empty", batch = "es_turn_on_a_solid", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyFlippedOffARigidBodyStaysOverIt(GameTestHelper helper) {
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 4.5, 3.5));
        Body deck = LevelPhysics.of(helper.getLevel())
                .createBody(new BodyDef().type(BodyType.STATIC).position(at.x, at.y, at.z));
        deck.createShape(new ShapeDef(), Geometry.Box.of(2f, 0.25f, 2f));
        turnedOver(helper, new Floor(() -> at.y + 0.25, deck::destroy), 3.5, new Vector3f(0f, 1f, 0f));
    }

    /** A boat on the ground: out of the ground under it, the body would still be in the boat. */
    @GameTest(template = "empty", batch = "es_turn_on_a_solid", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyFlippedOffABoatStaysOverIt(GameTestHelper helper) {
        for (int x = 2; x <= 4; x++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(x, 3, z), Blocks.STONE);
            }
        }
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 4, 3));
        Floor floor = new Floor(() -> boat.getBoundingBox().maxY, boat::discard);
        turnedOver(helper, floor, 3.5, new Vector3f(0f, 1f, 0f));
    }

    /** Laid down where a wall is in the way, it comes out of the wall as well as off the floor. */
    @GameTest(template = "empty", batch = "es_turn_on_a_solid", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyLaidDownBesideAWallComesOutOfIt(GameTestHelper helper) {
        for (int y = 5; y <= 7; y++) {
            for (int z = 2; z <= 4; z++) {
                helper.setBlock(new BlockPos(2, y, z), Blocks.STONE);
            }
        }
        // pulled away from the wall, it reaches back from its feet into it
        turnedOver(helper, prefabFloor(helper), 3.31, new Vector3f(1f, 0f, 0f));
    }

    /** What passes through everything is turned where it is. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyWithoutPhysicsTurnsInPlace(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 3, 3), Blocks.STONE);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 4, 3));
        MoverPrefabs.give(entity); // which gives it its size
        Vec3 at = entity.position();
        var target = new EntityMovementTarget(entity);
        Vector3f up = new Vector3f(0f, 1f, 0f);
        Vector3f down = new Vector3f(0f, -1f, 0f);

        entity.noPhysics = true;
        assertTrue(helper, "not moved", !target.fitAfterTurn(up, down));
        assertEq(helper, "where it was", at.y, entity.getY(), 0.0);

        entity.noPhysics = false;
        assertTrue(helper, "with physics it is moved out of the block", target.fitAfterTurn(up, down));
        assertTrue(helper, "higher, got " + (entity.getY() - at.y), entity.getY() > at.y + 1.0);
        entity.discard();
        helper.succeed();
    }

    /** A floor that is no block: how high its top is, and what takes it away. */
    private record Floor(DoubleSupplier top, Runnable remove) {}

    /** A slab four blocks wide whose top is at y = 4.75, a collider on a pig. */
    private static Floor prefabFloor(GameTestHelper helper) {
        Pig carrier = ESGameTestHelpers.pig(helper, new BlockPos(3, 3, 3));
        ColliderComponent slab = ColliderGameTest.mounted(helper, carrier, c -> {
            c.setProfile(CollisionProfiles.BLOCK_ALL);
            c.shape().kind = EsShape.Kind.BOX;
            c.shape().halfExtents.set(2f, 0.25f, 2f);
            c.offset().set(0f, 1.5f, 0f);
        });
        return new Floor(() -> slab.worldPositionAbsolute().y + 0.25, carrier::discard);
    }

    /**
     * A body standing on {@code floor} at {@code x}, its gravity turned to {@code pull}: in the five ticks after, no part
     * of it is under the floor's top or in a block.
     */
    private static void turnedOver(GameTestHelper helper, Floor floor, double x, Vector3f pull) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 5, 3));
        entity.setPos(helper.absoluteVec(new Vec3(x, 5.0, 3.5)));
        MoverPrefabs.give(entity);
        DoubleSupplier over = () -> entity.getBoundingBox().minY - floor.top().getAsDouble();
        double[] lowest = {Double.POSITIVE_INFINITY};
        boolean[] clear = {true};
        helper.onEachTick(() -> {
            if (entity.movement().upDirection(new Vector3f()).dot(pull) < -0.999f) {
                lowest[0] = Math.min(lowest[0], over.getAsDouble());
                clear[0] &= entity.level()
                        .noCollision(entity, entity.getBoundingBox().deflate(1.0E-6));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "standing on the floor, " + over.getAsDouble() + " over it",
                        entity.onGround() && Math.abs(over.getAsDouble()) < 1e-2))
                .thenExecute(() ->
                        entity.movement().setGravityOverride(true, new Vector3f(pull).mul(MoveEnv.VANILLA_GRAVITY)))
                .thenExecuteAfter(6, () -> {
                    entity.discard();
                    floor.remove().run();
                    assertTrue(helper, "turned", lowest[0] < Double.POSITIVE_INFINITY);
                    assertTrue(helper, "over the floor's top, its lowest at " + lowest[0], lowest[0] > -1e-2);
                    assertTrue(helper, "in no block", clear[0]);
                })
                .thenSucceed();
    }

    /** Set to push, a body on a wall pushes the crate it walks into as far as one on the floor does. */
    @GameTest(template = "empty", batch = PUSH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCrateOnAWallIsPushedAsOnTheFloor(GameTestHelper helper) {
        for (int x = -1; x <= 7; x++) {
            for (int z = 5; z <= 6; z++) {
                helper.setBlock(new BlockPos(x, 3, z), Blocks.STONE);
            }
        }
        StudioEntity onTheFloor = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(0, 4, 5));
        MoverPrefabs.give(onTheFloor);
        Shove floor = new Shove(onTheFloor, new Vector3f(0f, 1f, 0f), new Vector3f(1f, 0f, 0f));
        Shove wall = downTheWall(helper);
        shove(helper, RigidBodyInteraction.PUSHES, List.of(floor, wall), () -> {
            assertTrue(helper, "the crate went ahead of it, got " + wall.crateWent(), wall.crateWent() > 0.5);
            assertTrue(helper, "and it went on behind the crate, got " + wall.walkerWent(), wall.walkerWent() > 0.5);
            assertEq(helper, "the crate as far as on the floor", floor.crateWent(), wall.crateWent(), 0.1);
            assertEq(helper, "the body as far as on the floor", floor.walkerWent(), wall.walkerWent(), 0.1);
            assertTrue(helper, "what gives way is no collision", !wall.walker.horizontalCollision);
        });
    }

    /** By default the crate stops it. */
    @GameTest(template = "empty", batch = PUSH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAWallIsStoppedByACrate(GameTestHelper helper) {
        Shove wall = downTheWall(helper);
        shove(helper, RigidBodyInteraction.WALLS, List.of(wall), () -> stopped(helper, wall));
    }

    /** One held from behind would only be squeezed out sideways: a wall, as it is on the floor. */
    @GameTest(template = "empty", batch = PUSH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCrateHeldFromBehindStopsABodyOnAWall(GameTestHelper helper) {
        Shove wall = downTheWall(helper);
        wall.setup = () -> wall.body(BodyType.STATIC, new Vec3(0, -2 * Shove.HALF, 0), Shove.HALF, 0f);
        shove(helper, RigidBodyInteraction.PUSHES, List.of(wall), () -> stopped(helper, wall));
    }

    @GameTest(template = "empty", batch = PUSH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCrateEntitiesDoNotPushStopsABodyOnAWall(GameTestHelper helper) {
        Shove wall = downTheWall(helper);
        wall.setup = () -> LevelBodies.setPushedByEntities(wall.crate, false);
        shove(helper, RigidBodyInteraction.PUSHES, List.of(wall), () -> stopped(helper, wall));
    }

    /** A block it meets no later than the crate stops it: it cannot come on, so it pushes nothing. */
    @GameTest(template = "empty", batch = PUSH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBlockBesideACrateStopsABodyOnAWall(GameTestHelper helper) {
        Shove wall = downTheWall(helper);
        helper.setBlock(new BlockPos(3, 5, 1), Blocks.STONE);
        // half of it over the block, half beside
        wall.walker.setPos(helper.absoluteVec(new Vec3(3.9, 7.0, 2.0)));
        wall.setup = () -> {
            wall.from = helper.absoluteVec(new Vec3(3.5, 5.99 - Shove.HALF, 2.02 + Shove.HALF));
            wall.crate.setTransform(wall.from.x, wall.from.y, wall.from.z, new Quaternionf());
        };
        shove(helper, RigidBodyInteraction.PUSHES, List.of(wall), () -> stopped(helper, wall));
    }

    /** What it steps up onto it does not push. */
    @GameTest(template = "empty", batch = PUSH_BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyOnAWallStepsOverALowCrate(GameTestHelper helper) {
        // along the wall, over a crate lower than its middle: clear of the stand-in for it as it goes over, see below
        Shove wall = new Shove(pulledAtTheWall(helper), new Vector3f(-1f, 0f, 0f), new Vector3f(0f, 0f, 1f));
        for (int z = 3; z <= 5; z++) {
            for (int y = 3; y <= 5; y++) {
                helper.setBlock(new BlockPos(4, y, z), Blocks.STONE);
            }
        }
        wall.setup = () -> {
            wall.crate.destroy();
            // its top 0.45 off the wall: touching the wall, it would be thrown off it
            wall.crate = wall.body(BodyType.DYNAMIC, new Vec3(0.25, -0.25, 0), 0.2f, 2000f);
        };
        shove(helper, RigidBodyInteraction.PUSHES, List.of(wall), () -> {
            assertTrue(helper, "the crate stayed, got " + wall.crateWent(), Math.abs(wall.crateWent()) < 0.05);
            assertTrue(helper, "the body went over it, got " + wall.walkerWent(), wall.walkerWent() > 1.0);
        });
    }

    private static final String PUSH_BATCH = "es_push_on_a_wall";

    /** The crate stayed where it was, the body behind it, and says it is against something. */
    private static void stopped(GameTestHelper helper, Shove shove) {
        assertTrue(helper, "the crate stayed, got " + shove.crateWent(), Math.abs(shove.crateWent()) < 0.05);
        assertTrue(helper, "and the body behind it, got " + shove.walkerWent(), shove.walkerWent() < 0.05);
        assertTrue(helper, "a collision", shove.walker.horizontalCollision);
    }

    /**
     * Down it, not up: MineBox3D's stand-in for the body in the physics stands upright whichever way the body does, so
     * going up it would be in the crate before the body is there.
     */
    private static Shove downTheWall(GameTestHelper helper) {
        StudioEntity walker = pulledAtTheWall(helper);
        walker.setPos(walker.position().add(0.0, 3.0, 0.0));
        return new Shove(walker, new Vector3f(-1f, 0f, 0f), new Vector3f(0f, -1f, 0f));
    }

    /** A body that walks {@code way}, standing along {@code up}, into a weightless crate a quarter of a block ahead. */
    private static final class Shove {
        /** Half the crate's size. */
        static final float HALF = 0.4f;

        final StudioEntity walker;
        final Vector3f up;
        final Vector3f way;
        /** Run once the crate is there. */
        Runnable setup = () -> {};

        Body crate;
        /** Where the crate began. */
        Vec3 from;

        private final List<Body> bodies = new ArrayList<>();

        Shove(StudioEntity walker, Vector3f up, Vector3f way) {
            this.walker = walker;
            this.up = up;
            this.way = way;
        }

        void place() {
            double ahead = walker.getBbWidth() / 2 + 0.25 + HALF;
            from = walker.position().add(new Vec3(new Vector3f(up).mul(0.5f))).add(new Vec3(way).scale(ahead));
            crate = body(BodyType.DYNAMIC, Vec3.ZERO, HALF, 20f);
            setup.run();
        }

        /** A cube, {@code off} from where the crate began. */
        Body body(BodyType type, Vec3 off, float half, float density) {
            Vec3 at = from.add(off);
            Body body = LevelPhysics.of(walker.level())
                    .createBody(new BodyDef().type(type).gravityScale(0f).position(at.x, at.y, at.z));
            body.createShape(new ShapeDef().density(density), Geometry.Box.of(half, half, half));
            bodies.add(body);
            return body;
        }

        double crateWent() {
            return crate.position(new Vector3d()).sub(from.x, from.y, from.z).dot(way.x, way.y, way.z);
        }

        /** How far its front is past where the crate's near face began. */
        double walkerWent() {
            return walker.position().subtract(from).dot(new Vec3(way)) + walker.getBbWidth() / 2 + HALF;
        }

        void remove() {
            for (Body body : bodies) {
                if (body.isValid()) {
                    body.destroy();
                }
            }
            walker.discard();
        }
    }

    /** Once they all stand, they walk side by side for 15 ticks, and then {@code check}. */
    private static void shove(
            GameTestHelper helper, RigidBodyInteraction interaction, List<Shove> shoves, Runnable check) {
        shoves.forEach(shove -> shove.walker.movement().setRigidBodies(interaction));
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                shoves.forEach(shove -> shove.walker.movement().addInputVector(new Vector3f(shove.way)));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() ->
                        assertTrue(helper, "standing", shoves.stream().allMatch(shove -> shove.walker.onGround())))
                .thenExecute(() -> shoves.forEach(Shove::place))
                .thenExecuteAfter(5, () -> walking[0] = true)
                .thenExecuteAfter(15, () -> {
                    walking[0] = false;
                    try {
                        for (Shove shove : shoves) {
                            EntityStudio.LOGGER.info(
                                    "[es] a body with its up {} set to {}: the crate went {}, the body {}",
                                    shove.up,
                                    interaction,
                                    shove.crateWent(),
                                    shove.walkerWent());
                        }
                        check.run();
                    } finally {
                        shoves.forEach(Shove::remove);
                    }
                })
                .thenSucceed();
    }

    /**
     * A pig walking up a wall swings its legs as it would on a floor: its vanilla stride is measured
     * across its up, and up the wall is no way at all the world's horizontal way. Real ticks, as
     * {@code VanillaMovementGameTest.aDrivenBodysLegsSwingAsItWalks} explains.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPigWalkingUpAWallSwingsItsLegs(GameTestHelper helper) {
        buildWall(helper, 0, 3, Blocks.STONE);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(3, 4, 3));
        MovementComponent mover = MoverPrefabs.give(pig);
        mover.setGravityOverride(true, new Vector3f(-MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        boolean[] walking = new boolean[1];
        double[] from = new double[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(new Vector3f(0f, 1f, 0f));
            }
        });
        helper.runAfterDelay(40, () -> {
            assertEq(helper, "on the wall", MovementModes.WALKING, mover.state().modeId);
            from[0] = pig.getY();
            walking[0] = true;
        });
        helper.runAfterDelay(52, () -> {
            float speed = pig.walkAnimation.speed();
            assertTrue(helper, "it walked up the wall, " + (pig.getY() - from[0]), pig.getY() - from[0] > 1.0);
            assertTrue(helper, "and its legs swing, at " + speed, speed > 0.3f);
            helper.succeed();
        });
    }

    /** How far up the wall a body walks in {@code ticks}, from wherever it is. */
    private static double walkUp(StudioEntity entity, MovementComponent mover, int ticks) {
        double start = entity.getY();
        for (int i = 0; i < ticks; i++) {
            mover.addInputVector(new Vector3f(0f, 1f, 0f));
            ESGameTestHelpers.tick(entity);
        }
        return entity.getY() - start;
    }

    /** Off the wall's edge there is nothing along -up: it falls, toward +x, past where the wall ends. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyWalksOffTheWallsEdge(GameTestHelper helper) {
        StudioEntity entity = pulledAtTheWall(helper);
        tick(entity, 40);
        MovementComponent mover = entity.movement();

        boolean fell = false;
        for (int i = 0; i < 60 && !fell; i++) {
            mover.addInputVector(new Vector3f(0f, 0f, 1f)); // along the wall, to its edge at z = 3
            ESGameTestHelpers.tick(entity);
            fell = MovementModes.FALLING.equals(mover.state().modeId);
        }

        assertTrue(helper, "walked off it into falling", fell);
        Vec3 before = entity.position();
        tick(entity, 5);
        assertTrue(
                helper,
                "and falls along its down, which is +x: " + before + " -> " + entity.position(),
                entity.getX() > before.x + 0.1);
        helper.succeed();
    }
}
