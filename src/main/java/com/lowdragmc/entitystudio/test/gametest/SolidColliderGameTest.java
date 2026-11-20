package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * A collider with physics on (doc 56 §21.7 #3–#4): with no rigid body over it, a solid that follows its object —
 * what it blocks bumps into it, both sides must block, an entity it blocks walks into it as a wall and its own does not,
 * and no query finds a Physics Only one.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SolidColliderGameTest {

    private static final String BATCH = "es_solid_collider";
    private static final double FLOOR = 2;
    /** The table top over a pig's feet */
    private static final float TOP = 1.2f;

    private SolidColliderGameTest() {}

    /** A pig carrying a table top, 2.4 across, its collision as {@code setup} says. */
    private static ColliderComponent table(GameTestHelper helper, int x, Consumer<ColliderComponent> setup) {
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(x, 2, 3));
        return ColliderGameTest.mounted(helper, pig, c -> {
            c.shape().kind = EsShape.Kind.BOX;
            c.shape().halfExtents.set(1.2f, 0.1f, 1.2f);
            c.offset().set(0f, TOP, 0f);
            setup.accept(c);
        });
    }

    /** A ragdoll lying flat over the middle of the pig at {@code x}. */
    private static PoseSourcePhysicsGameTest.Rig lyingOver(GameTestHelper helper, LevelPhysicsScene scene, int x) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        Vec3 at = helper.absoluteVec(new Vec3(x + 0.5, FLOOR + TOP + 0.5, 3.5 - 0.75));
        PoseSourcePhysicsGameTest.Rig rig = new PoseSourcePhysicsGameTest.Rig(model, at.x, at.y, at.z);
        rig.place.rotateX((float) Math.toRadians(90));
        rig.physics.setScene(scene);
        rig.physics.setPhysicsAsset(PoseSourcePhysicsGameTest.assetOf(model));
        return rig;
    }

    /**
     * Three tables, three ragdolls dropped on them: the Physics Actor's holds its ragdoll up; one that only overlaps
     * the ragdoll's object type, and a query-only one, let theirs through to the floor.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSolidColliderHoldsUpWhatBothSidesBlock(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        LevelPhysicsScene scene = LevelPhysicsScene.of(helper.getLevel());
        if (scene == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        ColliderComponent solid = table(helper, 1, c -> c.setProfile(CollisionProfiles.PHYSICS_ACTOR));
        ColliderComponent overlapping = table(helper, 4, c -> {
            c.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            c.setResponse(CollisionChannels.PHYSICS_BODY_ID, ChannelResponse.OVERLAP);
        });
        ColliderComponent queryOnly = table(helper, 7, c -> c.setProfile(CollisionProfiles.HURT_BOX));
        PoseSourcePhysicsGameTest.Rig held = lyingOver(helper, scene, 1);
        PoseSourcePhysicsGameTest.Rig through = lyingOver(helper, scene, 4);
        PoseSourcePhysicsGameTest.Rig alsoThrough = lyingOver(helper, scene, 7);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(held, through, alsoThrough);
        helper.onEachTick(() -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate));
        double top = helper.absoluteVec(new Vec3(0, FLOOR + TOP + 0.1, 0)).y;
        helper.runAfterDelay(2, () -> {
            assertTrue(
                    helper,
                    "the Physics Actor's table is solid, the others are not: " + solid.hasSolid() + " "
                            + overlapping.hasSolid() + " " + queryOnly.hasSolid(),
                    solid.hasSolid() && overlapping.hasSolid() && !queryOnly.hasSolid());
            rigs.forEach(rig -> rig.physics.setSimulatePhysics(true));
        });
        helper.runAfterDelay(60, () -> {
            try {
                double heldAt = held.boneInWorld("body").y;
                double throughAt = through.boneInWorld("body").y;
                double alsoAt = alsoThrough.boneInWorld("body").y;
                assertTrue(
                        helper,
                        "held up on the table top at " + top + ": " + heldAt,
                        heldAt > top - 0.05 && heldAt < top + 0.6);
                assertTrue(
                        helper,
                        "both sides must block: through the one that overlaps physics bodies: " + throughAt,
                        throughAt < top - 0.5);
                assertTrue(helper, "and through the query-only one: " + alsoAt, alsoAt < top - 0.5);
            } finally {
                rigs.forEach(rig -> rig.physics.term());
            }
            helper.succeed();
        });
    }

    /** A solid blocking bodies is a wall to another entity's move, and none to its own entity's. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSolidColliderWallsOtherEntitiesButNotItsOwn(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig own = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        ColliderComponent wall = ColliderGameTest.mounted(helper, own, c -> {
            c.shape().kind = EsShape.Kind.BOX;
            c.shape().halfExtents.set(0.2f, 1f, 1.5f);
            c.offset().set(1.5f, 1f, 0f);
            c.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        });
        Pig other = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 3));
        helper.runAfterDelay(3, () -> {
            assertTrue(helper, "the wall is in the physics", wall.hasSolid());
            // along wherever the pig faces: the wall is 1.5 ahead of it, 0.4 thick
            Vec3 middle = wall.worldPositionAbsolute();
            Vec3 ahead = new Vec3(middle.x - own.getX(), 0, middle.z - own.getZ()).normalize();
            other.moveTo(middle.x + ahead.x * 2.5, own.getY(), middle.z + ahead.z * 2.5);
            other.move(MoverType.SELF, ahead.scale(-3));
            double past = other.position().subtract(middle).dot(ahead);
            assertTrue(helper, "the other pig stops at the wall's face, half a pig out: " + past, past > 0.6);
            Vec3 from = own.position();
            own.move(MoverType.SELF, ahead.scale(2));
            double went = own.position().subtract(from).dot(ahead);
            assertTrue(helper, "its own pig walks through it: " + went, went > 1.9);
            helper.succeed();
        });
    }

    /**
     * Physics Only is solid and found by no query; Query and Physics is both; Query Only drops the solid at once; a
     * lease adds queries to a Physics Only one; a hurt box made solid blocks nothing, so is no solid at all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void physicsOnlyIsSolidAndFoundByNoQuery(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent collider = ColliderGameTest.mounted(helper, pig, c -> {
            c.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            c.setCollisionEnabled(CollisionEnabled.PHYSICS_ONLY);
        });
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "solid", collider.hasSolid() && collider.isPhysicsCollisionEnabled());
        assertTrue(helper, "and found by no query", !collider.isInWorld() && !found(pig, collider));

        collider.setCollisionEnabled(CollisionEnabled.QUERY_AND_PHYSICS);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "both: solid and found", collider.hasSolid() && found(pig, collider));

        collider.setCollisionEnabled(CollisionEnabled.QUERY_ONLY);
        assertTrue(helper, "query only: no solid, at once", !collider.hasSolid());

        collider.setCollisionEnabled(CollisionEnabled.PHYSICS_ONLY);
        CollisionLease lease = collider.lease();
        assertTrue(
                helper,
                "a lease adds queries: " + collider.collisionMode(),
                collider.collisionMode() == CollisionEnabled.QUERY_AND_PHYSICS);
        ESGameTestHelpers.tick(pig);
        assertTrue(helper, "found while leased, and still solid", found(pig, collider) && collider.hasSolid());
        lease.close();
        assertTrue(
                helper,
                "and its return takes them away: " + collider.collisionMode(),
                collider.collisionMode() == CollisionEnabled.PHYSICS_ONLY);

        collider.setProfile(CollisionProfiles.HURT_BOX);
        collider.setCollisionEnabled(CollisionEnabled.PHYSICS_ONLY);
        ESGameTestHelpers.tick(pig);
        assertTrue(
                helper,
                "a hurt box blocks nothing: solid, it would bump into nothing, so it is none",
                !collider.hasSolid());
        helper.succeed();
    }

    /**
     * Driven by velocity, a solid whose collider stops driving it — its component no longer ticking, as when its entity
     * is out of the ticking range — stops where it is rather than carrying on at the last tick's velocity for good.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSolidNobodyDrivesStopsWhereItIs(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 3));
        ColliderComponent collider =
                ColliderGameTest.mounted(helper, pig, c -> c.setProfile(CollisionProfiles.PHYSICS_ACTOR));
        Vec3 start = pig.position();
        // carried along at 6 blocks a second
        for (int t = 1; t <= 6; t++) {
            int step = t;
            helper.runAfterDelay(t, () -> pig.setPos(start.add(0.3 * step, 0, 0)));
        }
        Vector3d[] stoppedAt = new Vector3d[1];
        helper.runAfterDelay(7, () -> {
            assertTrue(
                    helper,
                    "it was carried along",
                    collider.hasSolid() && collider.solidPosition(new Vector3d()).x > start.x + 1);
            collider.setTickEnabled(false);
        });
        helper.runAfterDelay(9, () -> stoppedAt[0] = collider.solidPosition(new Vector3d()));
        helper.runAfterDelay(19, () -> {
            Vector3d now = collider.solidPosition(new Vector3d());
            assertTrue(
                    helper,
                    "ten ticks undriven, it has not moved: " + stoppedAt[0] + " → " + now,
                    now.distance(stoppedAt[0]) < 1e-3);
            collider.setTickEnabled(true);
            helper.succeed();
        });
    }

    /**
     * Whether a short ray through the pig's collider meets {@code collider}. Only it: tests run side by side, and another's
     * mob walking past the ray is no answer about this one.
     */
    private static boolean found(Pig pig, ColliderComponent collider) {
        CollisionWorld world = CollisionWorld.existing(pig.level());
        if (world == null) {
            return false;
        }
        boolean[] met = {false};
        world.castAll(
                null,
                new Vec3(pig.getX() - 1.2, pig.getY() + 1, pig.getZ()),
                Collision.NO_TURN,
                new Vec3(pig.getX() + 1.2, pig.getY() + 1, pig.getZ()),
                ~0L,
                ~0L,
                (owner, point, normal, fraction) -> {
                    met[0] |= owner == collider;
                    // on past it: stopped at another's first, this one would never be told
                    return false;
                });
        return met[0];
    }
}
