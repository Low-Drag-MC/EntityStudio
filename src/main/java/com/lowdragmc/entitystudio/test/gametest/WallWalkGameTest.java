package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>A body that stands on a wall, in a real world</b> (doc 43, R9.4): pulled toward +x, it falls
 * against a wall of stone, lands on it, walks along it and walks off its edge — swept by its own box
 * stood along its up, against the blocks {@code Entity.move} would have collided with.
 *
 * <p>The sweep itself is pinned in {@code OrientedMoverTest}, in all six frames; what only a world can
 * say is that the blocks are gathered, the body is put where the sweep says, and the modes read the
 * answer as the ground it is.
 */
@GameTestHolder(EntityStudio.MODID)
public final class WallWalkGameTest {

    private WallWalkGameTest() {
    }

    /** The wall: stone at x = 4, three high and three wide, its face toward -x at x = 4. */
    private static void buildWall(GameTestHelper helper) {
        for (int y = 2; y <= 5; y++) {
            for (int z = 0; z <= 2; z++) {
                helper.setBlock(new BlockPos(4, y, z), Blocks.STONE);
            }
        }
    }

    /** A studio entity in the air before the wall, pulled toward it: its up is -x. */
    private static StudioEntity pulledAtTheWall(GameTestHelper helper) {
        buildWall(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        entity.movement().setGravityOverride(true, new Vector3f(MoveEnv.VANILLA_GRAVITY, 0f, 0f));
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

    /** ⭐ It falls against the wall and stands there: feet on the face, walking. */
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
     * ⭐ A long fall onto the ceiling hurts on landing, as a long fall onto a floor does — the
     * distance counted along the body's down, which is up (doc 43, R9.5).
     *
     * <p>⚠️ Up at a ceiling rather than across at a wall: a fall long enough to hurt needs room, and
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
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(1, 3, 1));
        MovementComponent mover = MoverPrefabs.give(pig);
        mover.setGravityOverride(true, new Vector3f(0f, MoveEnv.VANILLA_GRAVITY, 0f));
        float before = pig.getHealth();
        // ⚠️ Off the ground first: a pig spawned on the world's floor starts out walking, and "walking"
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
        assertEq(helper, "feet on its underside", (double) helper.absolutePos(new BlockPos(0, ceilingY, 0)).getY(),
                pig.getY(), 1e-4);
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
            mover.addInputVector(new Vector3f(0f, 0f, 1f));   // along the wall, to its edge at z = 3
            ESGameTestHelpers.tick(entity);
            fell = MovementModes.FALLING.equals(mover.state().modeId);
        }

        assertTrue(helper, "walked off it into falling", fell);
        Vec3 before = entity.position();
        tick(entity, 5);
        assertTrue(helper, "and falls along its down, which is +x: " + before + " -> " + entity.position(),
                entity.getX() > before.x + 0.1);
        helper.succeed();
    }
}
