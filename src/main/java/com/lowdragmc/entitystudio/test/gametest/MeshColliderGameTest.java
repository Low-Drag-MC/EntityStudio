package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.PhysicsCategories;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.CastResult;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A collider made of a hull or of a mesh's triangles, as the collider generator makes them for an imported scene:
 * solid with no rigid body over it, found by traces, a wall to an entity's move, and a mesh's triangles one-sided unless
 * asked otherwise. The triangles come from the library under {@link ESAssetKinds#COLLISION_MESH} — what a dedicated
 * server reads of a mesh file — here from a source of this test's own.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MeshColliderGameTest {

    /**
     * Each test that builds in the level has a batch of its own: the template is one block and a batch's tests stand six
     * apart, so a neighbour's tables, pigs and ragdolls at x = 7 stood on this one's at x = 1.
     */
    private static final String BATCH = "es_mesh_collider";

    private static final double FLOOR = 2;
    private static final float TOP = 1.2f;

    /** A closed slab 2.4 across and 0.2 thick, every triangle counter-clockwise from outside. */
    private static final String SLAB = "estest:mesh_collider_slab";
    /** A wall 0.4 thick, 2 tall and 3 wide, closed. */
    private static final String WALL = "estest:mesh_collider_wall";
    /** One open sheet 3 wide and 2 tall in its own XY plane, facing +Z. */
    private static final String SHEET = "estest:mesh_collider_sheet";

    static {
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.COLLISION_MESH, ref -> switch (ref) {
            case SLAB -> box(1.2f, 0.1f, 1.2f);
            case WALL -> box(0.2f, 1f, 1.5f);
            case SHEET ->
                CollisionMesh.of(
                        new float[] {-1.5f, -1f, 0, 1.5f, -1f, 0, 1.5f, 1f, 0, -1.5f, 1f, 0},
                        new int[] {0, 1, 2, 0, 2, 3});
            default -> null;
        }));
    }

    private MeshColliderGameTest() {}

    /** A box as a closed mesh: eight corners, twelve triangles facing out. */
    private static CollisionMesh box(float hx, float hy, float hz) {
        float[] points = new float[24];
        int i = 0;
        for (int x = -1; x <= 1; x += 2) {
            for (int y = -1; y <= 1; y += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    points[i++] = x * hx;
                    points[i++] = y * hy;
                    points[i++] = z * hz;
                }
            }
        }
        return CollisionMesh.of(points, CUBE_FACES);
    }

    /** A cube's faces over corners numbered 4·(x > 0) + 2·(y > 0) + (z > 0), counter-clockwise from outside. */
    private static final int[] CUBE_FACES = {
        0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7, 3
    };

    private static EsShape hullBox(float hx, float hy, float hz) {
        float[] points = new float[24];
        int i = 0;
        for (int x = -1; x <= 1; x += 2) {
            for (int y = -1; y <= 1; y += 2) {
                for (int z = -1; z <= 1; z += 2) {
                    points[i++] = x * hx;
                    points[i++] = y * hy;
                    points[i++] = z * hz;
                }
            }
        }
        return EsShape.convex(points, CUBE_FACES.clone());
    }

    private static void meshShape(ColliderComponent collider, String mesh) {
        collider.shape().kind = EsShape.Kind.MESH;
        collider.shape().mesh = AssetRef.of(mesh);
    }

    private static void hullShape(ColliderComponent collider, EsShape hull) {
        collider.shape().kind = EsShape.Kind.CONVEX;
        collider.shape().convexPoints = hull.convexPoints;
        collider.shape().convexTriangles = hull.convexTriangles;
    }

    private static ColliderComponent table(GameTestHelper helper, int x, Consumer<ColliderComponent> shape) {
        return tableOn(helper, ESGameTestHelpers.pig(helper, new BlockPos(x, 2, 3)), shape);
    }

    private static ColliderComponent tableOn(GameTestHelper helper, Pig pig, Consumer<ColliderComponent> shape) {
        return ColliderGameTest.mounted(helper, pig, c -> {
            shape.accept(c);
            c.offset().set(0f, TOP, 0f);
            c.setProfile(CollisionProfiles.BLOCK_ALL);
        });
    }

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
     * A mesh table top and a hull one, each a Block All collider with no rigid body over it, hold up the ragdoll
     * dropped on them; a mesh naming triangles nobody has stands nowhere, and its ragdoll falls to the floor.
     */
    @GameTest(template = "empty", batch = BATCH + "_hold", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aMeshAndAHullAreSolidsThatHoldUpARagdoll(GameTestHelper helper) {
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
        ColliderComponent mesh = table(helper, 1, c -> meshShape(c, SLAB));
        ColliderComponent hull = table(helper, 4, c -> hullShape(c, hullBox(1.2f, 0.1f, 1.2f)));
        ColliderComponent missing = table(helper, 7, c -> meshShape(c, "estest:mesh_collider_nobody_has"));
        PoseSourcePhysicsGameTest.Rig onMesh = lyingOver(helper, scene, 1);
        PoseSourcePhysicsGameTest.Rig onHull = lyingOver(helper, scene, 4);
        PoseSourcePhysicsGameTest.Rig through = lyingOver(helper, scene, 7);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(onMesh, onHull, through);
        helper.onEachTick(() -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate));
        double top = helper.absoluteVec(new Vec3(0, FLOOR + TOP + 0.1, 0)).y;
        helper.runAfterDelay(2, () -> {
            assertTrue(
                    helper,
                    "the mesh and the hull are solids, the missing mesh is not: " + mesh.hasSolid() + " "
                            + hull.hasSolid() + " " + missing.hasSolid() + " (" + missing.outOfWorld() + ")",
                    mesh.hasSolid() && hull.hasSolid() && !missing.hasSolid());
            rigs.forEach(rig -> rig.physics.setSimulatePhysics(true));
        });
        helper.runAfterDelay(60, () -> {
            try {
                double meshAt = onMesh.boneInWorld("body").y;
                double hullAt = onHull.boneInWorld("body").y;
                double throughAt = through.boneInWorld("body").y;
                assertTrue(
                        helper,
                        "held up on the mesh top at " + top + ": " + meshAt,
                        meshAt > top - 0.05 && meshAt < top + 0.6);
                assertTrue(
                        helper,
                        "held up on the hull top at " + top + ": " + hullAt,
                        hullAt > top - 0.05 && hullAt < top + 0.6);
                assertTrue(helper, "and through where no triangles are: " + throughAt, throughAt < top - 0.5);
            } finally {
                rigs.forEach(rig -> rig.physics.term());
            }
            helper.succeed();
        });
    }

    /** A wall of triangles and one hull are walls to another entity's move, and both are found by a trace. */
    @GameTest(template = "empty", batch = BATCH + "_walls", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aMeshWallAndAHullWallStopAnotherEntityAndAreTraced(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig meshOwner = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        ColliderComponent meshWall = wallOn(helper, meshOwner, c -> meshShape(c, WALL));
        Pig hullOwner = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 6));
        ColliderComponent hullWall = wallOn(helper, hullOwner, c -> hullShape(c, hullBox(0.2f, 1f, 1.5f)));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(7, 2, 3));
        helper.runAfterDelay(3, () -> {
            assertTrue(helper, "both walls are in the physics", meshWall.hasSolid() && hullWall.hasSolid());
            assertTrue(
                    helper,
                    "a ray through each finds it",
                    crossedBy(meshOwner, meshWall) && crossedBy(hullOwner, hullWall));
            for (ColliderComponent wall : List.of(meshWall, hullWall)) {
                Vec3 middle = wall.worldPositionAbsolute();
                Vector3f across = wall.worldRotation().transform(new Vector3f(1f, 0f, 0f));
                Vec3 ahead = new Vec3(across.x, 0, across.z).normalize();
                walker.moveTo(middle.x + ahead.x * 2.5, meshOwner.getY(), middle.z + ahead.z * 2.5);
                walker.move(MoverType.SELF, ahead.scale(-3));
                double past = walker.position().subtract(middle).dot(ahead);
                assertTrue(helper, "the walker stops at the wall's face, half a pig out: " + past, past > 0.5);
            }
            helper.succeed();
        });
    }

    /**
     * A hull naming a mesh, with no corners of its own, wraps the mesh: the wall mesh's hull stops a walker at the
     * wall's face and is traced. One naming the flat sheet has no hull, and stands nowhere.
     */
    @GameTest(template = "empty", batch = BATCH + "_hull_of_mesh", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aHullNamingAMeshWrapsItAndAFlatOneStandsNowhere(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig owner = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        ColliderComponent wall = wallOn(helper, owner, c -> hullOf(c, WALL));
        ColliderComponent flat =
                wallOn(helper, ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 6)), c -> hullOf(c, SHEET));
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(7, 2, 3));
        helper.runAfterDelay(3, () -> {
            assertTrue(
                    helper,
                    "the wall's hull is in the physics, the sheet's is not: " + wall.hasSolid() + " " + flat.hasSolid()
                            + " (" + flat.outOfWorld() + ")",
                    wall.hasSolid() && !flat.hasSolid());
            assertTrue(
                    helper,
                    "the hull is the wall mesh's eight corners: " + wall.shape().hullPoints().length / 3,
                    wall.shape().hullPoints().length == 24);
            assertTrue(helper, "a ray through the wall finds it", crossedBy(owner, wall));
            Vec3 middle = wall.worldPositionAbsolute();
            Vector3f across = wall.worldRotation().transform(new Vector3f(1f, 0f, 0f));
            Vec3 ahead = new Vec3(across.x, 0, across.z).normalize();
            walker.moveTo(middle.x + ahead.x * 2.5, owner.getY(), middle.z + ahead.z * 2.5);
            walker.move(MoverType.SELF, ahead.scale(-3));
            double past = walker.position().subtract(middle).dot(ahead);
            assertTrue(helper, "the walker stops at the wall's face, half a pig out: " + past, past > 0.5);
            helper.succeed();
        });
    }

    private static void hullOf(ColliderComponent collider, String mesh) {
        collider.shape().kind = EsShape.Kind.CONVEX;
        collider.shape().mesh = AssetRef.of(mesh);
    }

    /**
     * Under a rigid body, a hull naming the wall mesh is the body's shape — on an object stretched twice over, the
     * wall's hull at twice its size, weighing what that box weighs. One naming the flat sheet is no shape at all: the
     * body is not made, rather than made of a small box around no corners, or of the corners it had before.
     */
    @GameTest(template = "empty", batch = BATCH + "_hull_of_mesh_body", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aHullNamingAMeshIsItsBodysShapeAndAFlatOneIsNone(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity wall = bodyOf(helper, new BlockPos(1, 4, 1), WALL);
        StudioEntity sheet = bodyOf(helper, new BlockPos(5, 4, 5), SHEET);
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent wallBody = rigidBody(helper, wall);
            RigidBodyComponent sheetBody = rigidBody(helper, sheet);
            // the wall is 0.4 × 2 × 3, twice over 0.8 × 4 × 6
            float kg = (float) Math.pow(0.8 * 4 * 6 * 1000, 0.75);
            assertTrue(
                    helper,
                    "the stretched wall's hull weighs " + kg + ", not " + wallBody.getMass(),
                    wallBody.currentBody() != null && Math.abs(wallBody.getMass() - kg) < 0.5f);
            assertTrue(
                    helper,
                    "the sheet's hull is no body: " + sheetBody.currentBody() + ", " + sheetBody.getMass() + " kg",
                    sheetBody.currentBody() == null && sheetBody.getMass() == 0f);
            helper.succeed();
        });
    }

    /** An entity whose body is a rigid body over a child stretched twice, whose collider is the hull of {@code mesh}. */
    private static StudioEntity bodyOf(GameTestHelper helper, BlockPos at, String mesh) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        PrefabInstance tree = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Crate");
            root.addComponent(new RigidBodyComponent());
            // given corners of its own first: a hull naming a mesh is the mesh's hull or nothing, never these
            ColliderComponent collider = new ColliderComponent();
            hullShape(collider, hullBox(0.5f, 0.5f, 0.5f));
            hullOf(collider, mesh);
            collider.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            ESObject child = new ESObject("Hull");
            child.transform().localScale().set(2f, 2f, 2f);
            child.addComponent(collider);
            root.addChild(child);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        return entity;
    }

    private static RigidBodyComponent rigidBody(GameTestHelper helper, StudioEntity entity) {
        PrefabInstance tree = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT);
        assertTrue(helper, "the tree is there", tree != null);
        return tree.root().getComponentInChildren(RigidBodyComponent.class);
    }

    private static ColliderComponent wallOn(GameTestHelper helper, Pig pig, Consumer<ColliderComponent> shape) {
        return ColliderGameTest.mounted(helper, pig, c -> {
            shape.accept(c);
            c.offset().set(1.5f, 1f, 0f);
            c.setProfile(CollisionProfiles.BLOCK_ALL);
        });
    }

    /**
     * An open sheet stops an entity walking at its front and lets one walking at its back through — the triangles are
     * one sided; set two-sided, it stops both.
     */
    @GameTest(template = "empty", batch = BATCH + "_sheet_walls", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSheetStopsFromItsFrontAndTwoSidedFromBoth(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Pig oneOwner = facingSouth(ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 0)));
        ColliderComponent one = sheetOn(helper, oneOwner, false);
        Pig bothOwner = facingSouth(ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 0)));
        ColliderComponent both = sheetOn(helper, bothOwner, true);
        Pig walker = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 7));
        helper.runAfterDelay(3, () -> {
            assertTrue(helper, "both sheets are in the physics", one.hasSolid() && both.hasSolid());
            double oneFront = approach(walker, one, 1);
            double oneBack = approach(walker, one, -1);
            double bothFront = approach(walker, both, 1);
            double bothBack = approach(walker, both, -1);
            assertTrue(helper, "met at the front, the walker stops short: " + oneFront, oneFront > 0.3);
            assertTrue(helper, "met at the back, it walks through: " + oneBack, oneBack < -0.3);
            assertTrue(helper, "two-sided, its front stops it: " + bothFront, bothFront > 0.3);
            assertTrue(helper, "and so does its back: " + bothBack, bothBack > 0.3);
            helper.succeed();
        });
    }

    /**
     * Upright, 3.5 ahead of its pig: a walker started 2.5 behind it is clear of the pig, which a sheet only 2 ahead put
     * it inside.
     */
    private static ColliderComponent sheetOn(GameTestHelper helper, Pig pig, boolean twoSided) {
        return ColliderGameTest.mounted(helper, pig, c -> {
            meshShape(c, SHEET);
            c.shape().meshTwoSided = twoSided;
            c.offset().set(0f, 1f, 3.5f);
            c.setProfile(CollisionProfiles.BLOCK_ALL);
        });
    }

    private static Pig facingSouth(Pig pig) {
        pig.setYRot(0f);
        pig.setYBodyRot(0f);
        pig.setYHeadRot(0f);
        return pig;
    }

    /**
     * What a ragdoll lands on: a sheet facing up holds it, one facing down lets it through — a body meets the front of
     * a triangle only — and the same facing down but two-sided holds it.
     */
    @GameTest(template = "empty", batch = BATCH + "_sheet_land", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollLandsOnASheetsFrontOnlyUnlessItIsTwoSided(GameTestHelper helper) {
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
        // the sheet faces +Z; turned about X it faces up (-90) or down (90)
        ColliderComponent up = table(helper, 1, c -> {
            meshShape(c, SHEET);
            c.rotationDegrees().set(-90f, 0f, 0f);
        });
        ColliderComponent down = table(helper, 4, c -> {
            meshShape(c, SHEET);
            c.rotationDegrees().set(90f, 0f, 0f);
        });
        ColliderComponent downBoth = table(helper, 7, c -> {
            meshShape(c, SHEET);
            c.shape().meshTwoSided = true;
            c.rotationDegrees().set(90f, 0f, 0f);
        });
        PoseSourcePhysicsGameTest.Rig onUp = lyingOver(helper, scene, 1);
        PoseSourcePhysicsGameTest.Rig onDown = lyingOver(helper, scene, 4);
        PoseSourcePhysicsGameTest.Rig onDownBoth = lyingOver(helper, scene, 7);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(onUp, onDown, onDownBoth);
        helper.onEachTick(() -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate));
        double top = helper.absoluteVec(new Vec3(0, FLOOR + TOP, 0)).y;
        helper.runAfterDelay(2, () -> {
            assertTrue(helper, "all three are solids", up.hasSolid() && down.hasSolid() && downBoth.hasSolid());
            rigs.forEach(rig -> rig.physics.setSimulatePhysics(true));
        });
        helper.runAfterDelay(60, () -> {
            try {
                double upAt = onUp.boneInWorld("body").y;
                double downAt = onDown.boneInWorld("body").y;
                double bothAt = onDownBoth.boneInWorld("body").y;
                assertTrue(helper, "held on the front at " + top + ": " + upAt, upAt > top - 0.05 && upAt < top + 0.6);
                assertTrue(helper, "through the back: " + downAt, downAt < top - 0.5);
                assertTrue(helper, "held on a two-sided back: " + bothAt, bothAt > top - 0.05 && bothAt < top + 0.6);
            } finally {
                rigs.forEach(rig -> rig.physics.term());
            }
            helper.succeed();
        });
    }

    /**
     * A solid that stood still — told nothing for those ticks (doc 81 §6.7) — goes where its object goes the tick it
     * moves, and nothing is left where it stood.
     */
    @GameTest(template = "empty", batch = BATCH + "_still_moved", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aSolidThatStoodStillFollowsItsObjectWhenItMoves(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        Pig owner = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 3));
        ColliderComponent table = tableOn(helper, owner, c -> hullShape(c, hullBox(1.2f, 0.1f, 1.2f)));
        long category = PhysicsCategories.category(table.objectType());
        Vec3[] first = new Vec3[1];
        helper.runAfterDelay(5, () -> {
            first[0] = table.worldPositionAbsolute();
            assertTrue(helper, "in the physics", table.hasSolid());
            BodyType type = bodyTypeAt(physics, first[0], category);
            assertTrue(helper, "a kinematic body: " + type, type == BodyType.KINEMATIC);
            owner.moveTo(owner.getX() + 3, owner.getY(), owner.getZ());
        });
        helper.runAfterDelay(8, () -> {
            Vec3 now = table.worldPositionAbsolute();
            assertTrue(
                    helper,
                    "its object moved 3 along: " + now.subtract(first[0]),
                    Math.abs(now.x - first[0].x - 3) < 1e-3);
            Vector3d at = table.solidPosition(new Vector3d());
            assertTrue(helper, "its solid went there: " + at + " " + now, at.distance(now.x, now.y, now.z) < 1e-3);
            assertTrue(helper, "found there", bodyTypeAt(physics, now, category) == BodyType.KINEMATIC);
            assertTrue(helper, "and gone from where it stood", bodyTypeAt(physics, first[0], category) == null);
            helper.succeed();
        });
    }

    /** The type of the body a ray down through {@code middle} meets first in {@code category}; null for none. */
    @Nullable
    private static BodyType bodyTypeAt(LevelPhysics physics, Vec3 middle, long category) {
        CastResult hit = new CastResult();
        return physics.world()
                                .castRayClosest(
                                        middle.x, middle.y + 1, middle.z, 0, -2, 0, QueryFilter.only(category), hit)
                        && hit.body() != null
                ? hit.body().type()
                : null;
    }

    /**
     * Starts the walker 2.5 out on {@code side} of the sheet (1 its front, -1 its back) and walks it 3 toward the
     * other: how far it ended up on its own side, along the sheet's normal — positive stopped short, negative through.
     */
    private static double approach(Pig walker, ColliderComponent sheet, int side) {
        Vec3 middle = sheet.worldPositionAbsolute();
        Vector3f normal = sheet.worldRotation().transform(new Vector3f(0f, 0f, 1f));
        Vec3 out = new Vec3(normal.x, 0, normal.z).normalize().scale(side);
        walker.moveTo(middle.x + out.x * 2.5, middle.y - 1, middle.z + out.z * 2.5);
        walker.move(MoverType.SELF, out.scale(-3));
        return walker.position().subtract(middle).dot(out);
    }

    /** Whether a short ray across the pig's collider meets {@code collider}, and only it is asked about. */
    private static boolean crossedBy(Pig pig, ColliderComponent collider) {
        CollisionWorld world = CollisionWorld.existing(pig.level());
        if (world == null) {
            return false;
        }
        Vec3 middle = collider.worldPositionAbsolute();
        Vector3f across = collider.worldRotation().transform(new Vector3f(1f, 0f, 0f));
        boolean[] met = {false};
        world.castAll(
                null,
                middle.add(across.x * 2, 0, across.z * 2),
                Collision.NO_TURN,
                middle.subtract(across.x * 2, 0, across.z * 2),
                ~0L,
                ~0L,
                (owner, point, normal, fraction) -> {
                    met[0] |= owner == collider;
                    return false;
                });
        return met[0];
    }

    /** A hull's corners and faces and a mesh's reference and sides come back from the object's file as they went in. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aHullAndAMeshComeBackFromTheirFile(GameTestHelper helper) {
        EsShape hull = hullBox(0.5f, 0.25f, 1f);
        ESObject root = new ESObject("scenery");
        ColliderComponent hullCollider = ColliderComponent.solid(hull);
        ESObject hullObject = new ESObject("rock");
        hullObject.addComponent(hullCollider);
        root.addChild(hullObject);
        ColliderComponent meshCollider = ColliderComponent.solid(EsShape.mesh(AssetRef.of(SHEET)));
        meshCollider.shape().meshTwoSided = true;
        ESObject meshObject = new ESObject("fence");
        meshObject.addComponent(meshCollider);
        root.addChild(meshObject);

        CompoundTag file = root.serialize();
        ESObject read = ESObject.deserialize(file);

        ColliderComponent hullBack = read.findByName("rock").getComponent(ColliderComponent.class);
        ColliderComponent meshBack = read.findByName("fence").getComponent(ColliderComponent.class);
        assertTrue(helper, "a hull", hullBack.shape().kind == EsShape.Kind.CONVEX);
        assertTrue(
                helper,
                "its corners: " + Arrays.toString(hullBack.shape().convexPoints),
                Arrays.equals(hull.convexPoints, hullBack.shape().convexPoints));
        assertTrue(
                helper,
                "its faces: " + Arrays.toString(hullBack.shape().convexTriangles),
                Arrays.equals(hull.convexTriangles, hullBack.shape().convexTriangles));
        assertTrue(helper, "a mesh", meshBack.shape().kind == EsShape.Kind.MESH);
        assertTrue(
                helper,
                "its reference: " + meshBack.shape().mesh,
                meshBack.shape().mesh.ref().equals(SHEET));
        assertTrue(helper, "two-sided", meshBack.shape().meshTwoSided);
        assertTrue(
                helper,
                "on the solid preset's profile: " + meshBack.profile(),
                CollisionProfiles.BLOCK_ALL.equals(meshBack.profile()));
        helper.succeed();
    }
}
