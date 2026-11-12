package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>A turned body, as the rest of the game asks about it</b> (doc 43, R9.6): where its eyes are and
 * which way it looks are vanilla questions, asked of the entity by code that has never heard of a
 * mover — the crosshair's ray, reach, what a projectile is fired along. They are answered from the
 * frame the mover publishes on the entity, and only while it does.
 */
@GameTestHolder(EntityStudio.MODID)
public final class GravityBodyGameTest {

    private GravityBodyGameTest() {}

    private static final Vector3f WALL = new Vector3f(1f, 0f, 0f);

    /** A studio entity with a mover, standing on the +x wall — its up is +x. */
    private static StudioEntity onTheWall(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        MovementComponent mover = entity.movement();
        assertTrue(helper, "the mover took the up", mover.setUpDirectionOverride(true, WALL));
        ESGameTestHelpers.tick(entity);
        return entity;
    }

    private static void assertVec(GameTestHelper helper, String what, double x, double y, double z, Vec3 actual) {
        assertEq(helper, what + " x, got " + actual, (float) x, (float) actual.x, 1e-4f);
        assertEq(helper, what + " y, got " + actual, (float) y, (float) actual.y, 1e-4f);
        assertEq(helper, what + " z, got " + actual, (float) z, (float) actual.z, 1e-4f);
    }

    /** ⭐ The eyes are up the body's up: on the +x wall, beside the feet along +x. */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTurnedBodysEyesAreUpItsUp(GameTestHelper helper) {
        StudioEntity entity = onTheWall(helper);
        assertTrue(helper, "the body says it is turned", IESEntity.of(entity).esBodyFrame() == entity.movement());

        double eye = entity.getEyeHeight();
        assertTrue(helper, "a body with eyes somewhere above its feet, got " + eye, eye > 0.1);
        assertVec(helper, "eyes", entity.getX() + eye, entity.getY(), entity.getZ(), entity.getEyePosition());
        assertVec(
                helper,
                "eyes between ticks",
                entity.getX() + eye,
                entity.getY(),
                entity.getZ(),
                entity.getEyePosition(1f));
        helper.succeed();
    }

    /**
     * ⭐ A look is measured in the body's frame: looking straight up, as its own up sees it, is
     * looking along +x — for everything that asks the entity which way it looks.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aTurnedBodyLooksOutOfItsFrame(GameTestHelper helper) {
        StudioEntity entity = onTheWall(helper);
        entity.setXRot(-90f);
        entity.setYRot(0f);

        assertVec(helper, "the look", 1, 0, 0, entity.getLookAngle());
        assertVec(helper, "the view", 1, 0, 0, entity.getViewVector(1f));

        entity.setXRot(0f); // level, facing its own +z: across the wall, which +z still is
        assertVec(helper, "a level look", 0, 0, 1, entity.getLookAngle());
        helper.succeed();
    }

    /** Back upright, the entity is the world's again — eyes, look and all. */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBodyBackUprightIsTheWorldsAgain(GameTestHelper helper) {
        StudioEntity entity = onTheWall(helper);
        MovementComponent mover = entity.movement();
        mover.setUpDirectionOverride(false, new Vector3f());
        ESGameTestHelpers.tick(entity);
        ESGameTestHelpers.tick(entity); // a server draws a change in the tick it lands

        assertTrue(helper, "no frame left on the entity", IESEntity.of(entity).esBodyFrame() == null);
        assertVec(
                helper,
                "eyes",
                entity.getX(),
                entity.getY() + entity.getEyeHeight(),
                entity.getZ(),
                entity.getEyePosition());
        entity.setXRot(-90f);
        assertVec(helper, "the look", 0, 1, 0, entity.getLookAngle());
        helper.succeed();
    }

    /**
     * ⚠️ A mover that stops takes its frame with it — or a body whose prefab was taken off would go
     * on looking out of a wall it no longer stands on, with nothing left to clear it.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aStoppedMoverLeavesNoFrameBehind(GameTestHelper helper) {
        StudioEntity entity = onTheWall(helper);
        entity.movement().setEnabled(false);

        assertTrue(helper, "no frame left on the entity", IESEntity.of(entity).esBodyFrame() == null);
        assertVec(
                helper,
                "eyes",
                entity.getX(),
                entity.getY() + entity.getEyeHeight(),
                entity.getZ(),
                entity.getEyePosition());
        helper.succeed();
    }

    /**
     * On a server the frame is the simulation's at the end of every tick — a collider or an attack
     * placed from the body does not wait for a drawing to catch up.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void onAServerTheFrameIsTheSimulations(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        // ⚠️ Upright for a tick first: the first up a body has is taken as it is on any side, and
        // this is about a flip — the thing a client takes its time to draw
        ESGameTestHelpers.tick(entity);
        entity.movement().setUpDirectionOverride(true, WALL);
        ESGameTestHelpers.tick(entity);

        Vector3f up = IESEntity.of(entity)
                .esOrientation(1f, new org.joml.Quaternionf())
                .transform(new Vector3f(0f, 1f, 0f));
        assertEq(helper, "on the wall at the end of the tick it flipped in, got " + up, 1f, up.x, 1e-4f);
        helper.succeed();
    }
}
