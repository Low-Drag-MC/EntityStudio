package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.Box3DBackend;
import com.lowdragmc.entitystudio.runtime.collision.CollisionBackend;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.CastResult;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.WorldDef;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/** EntityStudio on MineBox3D (doc 56 §16). */
@GameTestHolder(EntityStudio.MODID)
public final class MineBox3DGameTest {

    private MineBox3DGameTest() {
    }

    /**
     * Both Box3D libraries in one process — ES's jBox3D queries and MineBox3D's simulation, each its own native
     * library with its own world table (MineBox3D doc 04 §8.2 #9) — answer correctly, used in turn.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void bothBox3DLibrariesWorkSideBySide(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.create(helper.getLevel(), new WorldDef().gravity(0, LevelPhysics.GRAVITY, 0));
        assertTrue(helper, "MineBox3D's natives load", physics != null);
        CollisionBackend backend = new Box3DBackend();
        assertTrue(helper, "and jBox3D's beside them", backend.isAvailable());
        CollisionChannels.bootstrap();
        long hurt = CollisionChannels.bit(CollisionChannels.HURT_ID);
        try (physics; CollisionBackend.World queries = backend.createWorld()) {
            // high in the air: nothing of the level's terrain is near either
            Vec3 at = helper.absoluteVec(new Vec3(0.5, 200, 0.5));
            Body ball = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
            ball.createShape(new ShapeDef(), new Geometry.Sphere(0, 0, 0, 0.5f));
            CollisionBackend.Body volume = queries.add(EsShape.sphere(0.5f), hurt, hurt, "volume");
            volume.setTransform(new Vector3f(), new Quaternionf());
            CastResult hit = new CastResult();
            Vector3d p = new Vector3d();
            for (int round = 0; round < 3; round++) {
                physics.world().step(1 / 20f, 4);
                ball.position(p);
                assertTrue(helper, "MineBox3D's ball falls, round " + round, p.y < at.y);
                assertTrue(helper, "and its ray finds it", physics.world().castRayClosest(p.x - 5, p.y, p.z, 10, 0, 0,
                        QueryFilter.ALL, hit) && hit.body() == ball);
                CollisionBackend.Hit found = queries.castRay(new Vector3f(-5, 0, 0), new Vector3f(10, 0, 0), ~0L, hurt);
                assertTrue(helper, "jBox3D's ray finds its volume, round " + round,
                        found != null && "volume".equals(found.owner()));
            }
            volume.close();
        }
        helper.succeed();
    }
}
