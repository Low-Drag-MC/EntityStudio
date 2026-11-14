package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.MineBox3DBackend;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.CastResult;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** EntityStudio on MineBox3D (doc 56 §16, §19): its collision volumes in the level's own physics world. */
@GameTestHolder(EntityStudio.MODID)
public final class MineBox3DGameTest {

    private MineBox3DGameTest() {}

    /**
     * A hurt box is a sensor in the level's physics: a box falling onto it goes through, where one falling onto a
     * solid box of its size stays on it; and MineBox3D's own questions for terrain do not meet it, while one in its
     * category does.
     *
     * <p>Its category is one MineBox3D handed out, not ES's own bit: ES numbers its channels from bit 0, MineBox3D's
     * terrain is bit 1, and a hurt box made with ES's bits was terrain to anyone asking MineBox3D for terrain.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aVolumeIsASensorInTheLevelsPhysics(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        long hurt = MineBox3DBackend.nativeBits(CollisionChannels.bit(CollisionChannels.HURT_ID));
        assertTrue(
                helper,
                "a hurt box has a category of its own, not terrain's or the proxies'",
                hurt != 0 && (hurt & (CollisionCategories.TERRAIN | CollisionCategories.ENTITY)) == 0);

        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        assertTrue(helper, "the level has physics", physics != null);
        // high in the air: no terrain near either drop
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 120, 0.5));
        CollisionWorld.Volume volume = CollisionWorld.of(helper.getLevel())
                .add(EsShape.sphere(0.5f), CollisionChannels.bit(CollisionChannels.HURT_ID), ~0L, "probe");
        volume.setTransform(at.x, at.y, at.z, new Quaternionf());

        CastResult hit = new CastResult();
        assertTrue(
                helper,
                "MineBox3D asking for terrain does not meet it",
                !physics.world()
                        .castRayClosest(
                                at.x - 3, at.y, at.z, 6, 0, 0, QueryFilter.only(CollisionCategories.TERRAIN), hit));
        assertTrue(
                helper,
                "asking in its category does, and it is a kinematic sensor",
                physics.world().castRayClosest(at.x - 3, at.y, at.z, 6, 0, 0, QueryFilter.only(hurt), hit)
                        && hit.shape() != null
                        && hit.shape().isSensor()
                        && hit.body().type() == BodyType.KINEMATIC);

        Body solid = physics.createBody(new BodyDef().position(at.x + 3, at.y, at.z));
        solid.createShape(new ShapeDef(), Geometry.Box.of(0.5f, 0.5f, 0.5f));
        Body throughVolume = drop(physics, at.x, at.y + 1.5, at.z);
        Body ontoSolid = drop(physics, at.x + 3, at.y + 1.5, at.z);
        helper.runAfterDelay(30, () -> {
            try {
                Vector3d p = new Vector3d();
                assertTrue(
                        helper,
                        "the box over the solid one rests on it: " + ontoSolid.position(p).y,
                        ontoSolid.position(p).y > at.y + 0.5);
                assertTrue(
                        helper,
                        "the box over the hurt box fell through it: " + throughVolume.position(p).y,
                        throughVolume.position(p).y < at.y - 1);
            } finally {
                volume.close();
                throughVolume.destroy();
                ontoSolid.destroy();
                solid.destroy();
            }
            helper.succeed();
        });
    }

    /**
     * A volume sleeps, moved or not (doc 56 §19.9): written each tick it moves without being woken, and switched back
     * on asleep (awake, every volume that moved was stepped three times a tick for nothing a query needs), while a
     * query meets it where it was last put all the same.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aVolumeSleepsWhereverItIsMovedAndIsMetThere(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        long hurt = MineBox3DBackend.nativeBits(CollisionChannels.bit(CollisionChannels.HURT_ID));
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 120, 0.5));
        CollisionWorld.Volume volume = CollisionWorld.of(helper.getLevel())
                .add(EsShape.sphere(0.5f), CollisionChannels.bit(CollisionChannels.HURT_ID), ~0L, "probe");
        Quaternionf upright = new Quaternionf();
        volume.setTransform(at.x, at.y, at.z, upright);
        helper.runAfterDelay(1, () -> {
            volume.setTransform(at.x + 0.3, at.y, at.z, upright);
            closingIfNot(
                    volume, () -> assertMetAsleep(helper, physics, hurt, at, at.x - 0.2, "made, stepped and moved"));
        });
        helper.runAfterDelay(2, () -> volume.setEnabled(false));
        helper.runAfterDelay(3, () -> {
            // ColliderComponent's order: placed, then switched on
            volume.setTransform(at.x + 0.6, at.y, at.z, upright);
            volume.setEnabled(true);
        });
        helper.runAfterDelay(5, () -> {
            try {
                assertMetAsleep(helper, physics, hurt, at, at.x + 0.1, "switched off, moved and on again");
            } finally {
                volume.close();
            }
            helper.succeed();
        });
    }

    private static void assertMetAsleep(
            GameTestHelper helper, LevelPhysics physics, long category, Vec3 at, double surfaceX, String after) {
        CastResult hit = new CastResult();
        assertTrue(
                helper,
                after + ": met where it was last put",
                physics.world().castRayClosest(at.x - 3, at.y, at.z, 6, 0, 0, QueryFilter.only(category), hit)
                        && Math.abs(hit.x() - surfaceX) < 1.0E-3);
        assertTrue(helper, after + ": asleep", !hit.body().isAwake());
    }

    private static void closingIfNot(CollisionWorld.Volume volume, Runnable check) {
        try {
            check.run();
        } catch (RuntimeException failed) {
            volume.close();
            throw failed;
        }
    }

    private static Body drop(LevelPhysics physics, double x, double y, double z) {
        Body box = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(x, y, z));
        box.createShape(new ShapeDef().density(500), Geometry.Box.of(0.25f, 0.25f, 0.25f));
        return box;
    }
}
