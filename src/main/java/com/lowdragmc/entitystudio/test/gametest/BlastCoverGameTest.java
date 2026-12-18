package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.TriangleTree;
import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.collision.RayShape;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A blast's rays met by the colliders worked out in Java (doc 83 §14.4) answer as the collision world does: each shape
 * kind, turned and scaled, against Box3D's own ray cast; the whole cover — with a crate, a collider sight goes through
 * and the struck body's own — against the world's, and so a cover toward a blast's middle; a blast's seen share against
 * vanilla's loop asking the blocks and then the world, as it did before. A cover kept past the shapes leaving the world
 * still hides the rays through them: it worked them out, it did not ask. One made while a mesh's tree is being built
 * asks the world.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BlastCoverGameTest {

    private static final String BATCH = "es_blast_cover";

    private static final ResourceLocation SHAPES =
            ResourceLocation.fromNamespaceAndPath("estest", "blast_cover_shapes");

    /** A closed box 1 by 0.8 by 1.4, every triangle counter-clockwise from outside. */
    private static final String BOX_MESH = "estest:blast_cover_box";
    /** An open sheet 2 by 1.4 in its own XY plane, facing +Z. */
    private static final String SHEET = "estest:blast_cover_sheet";
    /** {@link #BOX_MESH}'s box under a name of its own: no other test has asked for its tree. */
    private static final String BUILDING_MESH = "estest:blast_cover_building";

    private static final ResourceLocation BUILDING =
            ResourceLocation.fromNamespaceAndPath("estest", "blast_cover_building");

    /** Where the shapes stand round their entity, relative to it: what the rays are asked across. */
    private static final AABB AROUND = new AABB(-3.5, -0.5, -3.5, 3.5, 4.5, 4);

    /** A cube's faces over corners numbered 4·(x > 0) + 2·(y > 0) + (z > 0), counter-clockwise from outside. */
    private static final int[] CUBE_FACES = {
        0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7, 3
    };

    private static final float[] HULL_POINTS = {
        -0.5f, -0.4f, -0.3f, 0.6f, -0.5f, -0.2f, 0.1f, 0.6f, -0.4f, -0.3f, 0.2f, 0.5f, 0.5f, 0.4f, 0.45f, 0f, -0.6f,
        0.5f, 0.2f, 0f, 0f, -0.6f, 0.5f, 0.1f
    };

    static {
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.COLLISION_MESH, ref -> switch (ref) {
            case BOX_MESH, BUILDING_MESH -> box(0.5f, 0.4f, 0.7f);
            case SHEET ->
                CollisionMesh.of(
                        new float[] {-1f, -0.7f, 0, 1f, -0.7f, 0, 1f, 0.7f, 0, -1f, 0.7f, 0},
                        new int[] {0, 1, 2, 0, 2, 3});
            default -> null;
        }));
        Prefabs.register(SHAPES, () -> {
            ESObject root = new ESObject("shapes");
            piece(root, "box", -2, 1.5f, -2, 20, 35, -15, new Vector3f(1.3f, 0.8f, 1.1f), c -> {
                c.shape().kind = EsShape.Kind.BOX;
                c.shape().halfExtents.set(0.6f, 0.3f, 0.9f);
            });
            piece(root, "sphere", 0, 1.5f, -2, 0, 0, 0, new Vector3f(1.4f), c -> {
                c.shape().kind = EsShape.Kind.SPHERE;
                c.shape().radius = 0.5f;
            });
            piece(root, "capsule", 2, 1.5f, -2, 60, 0, 30, new Vector3f(1f, 1.5f, 1f), c -> {
                c.shape().kind = EsShape.Kind.CAPSULE;
                c.shape().radius = 0.3f;
                c.shape().halfHeight = 0.6f;
            });
            piece(root, "hull", -2, 1.5f, 0.5f, 10, 70, 25, new Vector3f(1.2f, 0.9f, 1f), c -> {
                QuickHull.Hull hull = QuickHull.build(HULL_POINTS, HULL_POINTS.length / 3, 128);
                EsShape shape = EsShape.convex(hull.vertices(), hull.triangles());
                c.shape().kind = EsShape.Kind.CONVEX;
                c.shape().convexPoints = shape.convexPoints;
                c.shape().convexTriangles = shape.convexTriangles;
            });
            piece(root, "mesh", 0, 1.5f, 0.5f, -30, 15, 45, new Vector3f(1.5f, 0.7f, 1.2f), c -> {
                c.shape().kind = EsShape.Kind.MESH;
                c.shape().mesh = AssetRef.of(BOX_MESH);
            });
            piece(root, "sheet", 2, 1.5f, 0.5f, 0, 40, 20, new Vector3f(1f), c -> {
                c.shape().kind = EsShape.Kind.MESH;
                c.shape().mesh = AssetRef.of(SHEET);
            });
            piece(root, "two_sided", -1, 1.5f, 2.5f, 70, 0, 0, new Vector3f(1.2f, 1f, 1f), c -> {
                c.shape().kind = EsShape.Kind.MESH;
                c.shape().mesh = AssetRef.of(SHEET);
                c.shape().meshTwoSided = true;
            });
            piece(root, "glass", 1.5f, 1.5f, 2.5f, 0, 0, 0, new Vector3f(1f), c -> {
                c.shape().kind = EsShape.Kind.BOX;
                c.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
                c.setResponse(CollisionChannels.VISIBILITY_ID, ChannelResponse.IGNORE);
            });
            return root;
        });
        Prefabs.register(BUILDING, () -> {
            ESObject root = new ESObject("building");
            piece(root, "mesh", 0, 1.5f, 0, 0, 0, 0, new Vector3f(1f), c -> {
                c.shape().kind = EsShape.Kind.MESH;
                c.shape().mesh = AssetRef.of(BUILDING_MESH);
            });
            return root;
        });
    }

    private BlastCoverGameTest() {}

    private static void piece(
            ESObject root,
            String name,
            float x,
            float y,
            float z,
            float pitch,
            float yaw,
            float roll,
            Vector3f scale,
            Consumer<ColliderComponent> shape) {
        ESObject piece = new ESObject(name);
        piece.transform().localPosition(new Vector3f(x, y, z));
        piece.transform()
                .localRotation(new Quaternionf()
                        .rotateXYZ(pitch * Mth.DEG_TO_RAD, yaw * Mth.DEG_TO_RAD, roll * Mth.DEG_TO_RAD));
        piece.transform().localScale(scale);
        ColliderComponent collider = new ColliderComponent();
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        shape.accept(collider);
        piece.addComponent(collider);
        root.addChild(piece);
    }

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

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aBlastsRaysMeetCollidersAsTheCollisionWorldDoes(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("no level physics: Box3D did not start");
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(4.5, 2.0, 4.5));
        // blocks too, for vanilla's part of the seen share
        helper.setBlock(new BlockPos(7, 2, 7), Blocks.STONE);
        helper.setBlock(new BlockPos(7, 3, 7), Blocks.STONE);
        helper.setBlock(new BlockPos(1, 4, 7), Blocks.GLASS);
        List<ColliderComponent> colliders = new ArrayList<>();
        StudioEntity shapes = StudioEntities.spawn(
                level, SHAPES, at, new Quaternionf().rotateY(0.5f), StudioEntities.Options.DEFAULT, tree -> tree.root()
                        .getComponentsInChildren(ColliderComponent.class, colliders));
        assertTrue(helper, "the shapes are in", shapes != null && colliders.size() == 8);
        Pig looked = ESGameTestHelpers.pig(helper, new BlockPos(5, 2, 7));
        ColliderComponent own =
                ColliderGameTest.mounted(helper, looked, c -> c.setProfile(CollisionProfiles.BLOCK_ALL));
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 7));
        Vec3 cratePlace = at.add(2.6, 3.4, 2.5);
        Body crate = physics.createBody(new BodyDef()
                .type(BodyType.DYNAMIC)
                .gravityScale(0)
                .enableSleep(false)
                .position(cratePlace.x, cratePlace.y, cratePlace.z)
                .name("es_test:crate"));
        crate.createShape(new ShapeDef().density(200), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        AABB around = AROUND.move(at);
        LineOfSight.Cover[] kept = new LineOfSight.Cover[1];
        List<Vec3[]> rays = new ArrayList<>();
        List<String> names = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    inTheWorld(helper, colliders);
                    assertTrue(helper, "the pig's own is in the world", own.isInWorld());
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    try {
                        Random random = new Random(83_144L);
                        for (ColliderComponent collider : colliders) {
                            if (!collider.owner().name().equals("glass")) {
                                eachShapeAsBox3D(helper, level, collider, random);
                            }
                        }
                        theCoverAsTheWorld(helper, level, around, null, looked, random, 500);
                        // the crate alone left to hide anything
                        theCoverAsTheWorld(helper, level, around, shapes, looked, random, 20);
                        theCoverAsTheWorld(helper, level, around, null, zombie, random, 500);
                        theCoverTowardAsTheWorld(helper, level, around, looked, random);
                        seenAsBefore(helper, level, around, zombie, random);
                        seenAsBefore(helper, level, around, looked, random);
                        kept[0] = LineOfSight.cover(level, around.inflate(2), null, looked);
                        assertTrue(helper, "a cover kept", kept[0] != null);
                        for (ColliderComponent collider : colliders) {
                            if (!collider.owner().name().equals("glass")) {
                                Vec3[] ray = through(collider);
                                assertTrue(
                                        helper,
                                        collider.owner().name() + " hides a ray through it",
                                        kept[0].hides(ray[0], ray[1], 1.0E-3));
                                rays.add(ray);
                                names.add(collider.owner().name());
                            }
                        }
                    } finally {
                        shapes.discard();
                        crate.destroy();
                    }
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    // gone from the world: what the kept cover still says hidden it worked out itself
                    for (int i = 0; i < rays.size(); i++) {
                        Vec3[] ray = rays.get(i);
                        assertTrue(
                                helper,
                                names.get(i) + " gone, the world is clear",
                                LineOfSight.nothingBetween(level, ray[0], ray[1], null, looked, 1.0E-3));
                        assertTrue(
                                helper,
                                names.get(i) + ": the kept cover answers of its own",
                                kept[0].hides(ray[0], ray[1], 1.0E-3));
                    }
                })
                .thenSucceed();
    }

    /**
     * A volume made again — its size changed, its scale changed — is worked out as it is now, not as it was; and a ray
     * from outside the box the cover was found in is asked of the world.
     */
    @GameTest(template = "empty", batch = BATCH + "_remade", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aVolumeMadeAgainIsMetAsMadeAgain(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(4.5, 2.0, 4.5));
        List<ColliderComponent> colliders = new ArrayList<>();
        StudioEntity shapes = StudioEntities.spawn(
                level, SHAPES, at, new Quaternionf().rotateY(0.5f), StudioEntities.Options.DEFAULT, tree -> tree.root()
                        .getComponentsInChildren(ColliderComponent.class, colliders));
        assertTrue(helper, "the shapes are in", shapes != null && colliders.size() == 8);
        ColliderComponent box = named(colliders, "box");
        ColliderComponent hull = named(colliders, "hull");
        AABB around = AROUND.move(at);
        Pig looked = ESGameTestHelpers.pig(helper, new BlockPos(9, 2, 9));
        Random random = new Random(83_147L);
        helper.startSequence()
                .thenWaitUntil(() -> inTheWorld(helper, colliders))
                .thenIdle(1)
                .thenExecute(() -> {
                    theCoverAsTheWorld(helper, level, around, null, looked, random, 500);
                    box.shape().halfExtents.set(1.0f, 0.5f, 1.2f);
                    hull.owner().transform().localScale(new Vector3f(2.2f, 1.6f, 1.8f));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "made again",
                        box.placedShape().halfExtents.x > 1.2f && box.isInWorld() && hull.isInWorld()))
                .thenIdle(1)
                .thenExecute(() -> {
                    try {
                        theCoverAsTheWorld(helper, level, around, null, looked, random, 500);
                        LineOfSight.Cover cover = LineOfSight.cover(level, around, null, looked);
                        Vec3[] ray = through(box);
                        Vec3 from = ray[0].add(0, 30, 0);
                        assertTrue(
                                helper,
                                "a ray from outside the box is asked",
                                cover != null && cover.answer(from, ray[1], 1.0E-3) == LineOfSight.Cover.Answer.ASK);
                        assertTrue(
                                helper,
                                "and answered as the world does",
                                cover.hides(from, ray[1], 1.0E-3)
                                        && !LineOfSight.nothingBetween(level, from, ray[1], null, looked, 1.0E-3));
                    } finally {
                        shapes.discard();
                    }
                })
                .thenSucceed();
    }

    /**
     * A mesh whose tree is still being built has nothing worked out to answer with: every ray in the box is asked of the
     * world, through it or not. Built, it answers of its own. Its build is held here, where the background thread would
     * have run it.
     */
    @GameTest(template = "empty", batch = BATCH + "_building", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aMeshWhoseTreeIsBeingBuiltIsAskedOfTheWorld(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(4.5, 2.0, 4.5));
        ColliderComponent[] mesh = new ColliderComponent[1];
        StudioEntity body = StudioEntities.spawn(
                level,
                BUILDING,
                at,
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> mesh[0] = tree.root().getComponentInChildren(ColliderComponent.class));
        assertTrue(helper, "it is in", body != null && mesh[0] != null);
        AABB around = AROUND.move(at);
        List<Runnable> held = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its volume is in the world", mesh[0].isInWorld()))
                .thenExecute(() -> {
                    try {
                        CollisionMesh triangles = mesh[0].placedShape().collisionMesh;
                        assertTrue(
                                helper,
                                "nothing asked for its tree before",
                                triangles != null
                                        && TriangleTree.ready(triangles, held::add) == null
                                        && held.size() == 1);
                        Vec3[] through = through(mesh[0]);
                        Vec3 over = new Vec3(0, 2.5, 0);
                        Vec3[] past = {through[0].add(over), through[1].add(over)};
                        LineOfSight.Cover building = LineOfSight.cover(level, around, null, null);
                        assertTrue(helper, "a cover while it is built", building != null);
                        assertTrue(
                                helper,
                                "a ray through it asked of the world, which says hidden",
                                building.answer(through[0], through[1], 1.0E-3) == LineOfSight.Cover.Answer.ASK
                                        && building.hides(through[0], through[1], 1.0E-3));
                        assertTrue(
                                helper,
                                "one over it asked too, and clear",
                                building.answer(past[0], past[1], 1.0E-3) == LineOfSight.Cover.Answer.ASK
                                        && !building.hides(past[0], past[1], 1.0E-3));
                        held.removeFirst().run();
                        assertTrue(helper, "built", TriangleTree.ready(triangles, Util.backgroundExecutor()) != null);
                        LineOfSight.Cover built = LineOfSight.cover(level, around, null, null);
                        assertTrue(
                                helper,
                                "then the one through it worked out hidden",
                                built != null
                                        && built.answer(through[0], through[1], 1.0E-3)
                                                == LineOfSight.Cover.Answer.HIDDEN);
                        assertTrue(
                                helper,
                                "and the one over it clear, unasked",
                                built.answer(past[0], past[1], 1.0E-3) == LineOfSight.Cover.Answer.CLEAR);
                    } finally {
                        held.forEach(Runnable::run);
                        body.discard();
                    }
                })
                .thenSucceed();
    }

    private static ColliderComponent named(List<ColliderComponent> colliders, String name) {
        return colliders.stream()
                .filter(c -> c.owner().name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static void inTheWorld(GameTestHelper helper, List<ColliderComponent> colliders) {
        for (ColliderComponent collider : colliders) {
            assertTrue(helper, collider.owner().name() + " is in the world", collider.isInWorld());
            CollisionMesh mesh = collider.placedShape().collisionMesh;
            assertTrue(
                    helper,
                    collider.owner().name() + "'s tree is built",
                    mesh == null || TriangleTree.ready(mesh, Util.backgroundExecutor()) != null);
        }
    }

    /** From a little way out in front of a collider — its local +z, a sheet's front — to just past its middle. */
    private static Vec3[] through(ColliderComponent collider) {
        Vector3d middle = collider.worldPositionAbsolute(new Vector3d());
        Vector3d out = collider.worldRotation().transform(new Vector3d(0, 0, 1));
        Vector3d from = new Vector3d(middle).fma(1.2, out);
        Vector3d to = new Vector3d(middle).fma(-0.5, out);
        return new Vec3[] {new Vec3(from.x, from.y, from.z), new Vec3(to.x, to.y, to.z)};
    }

    /** One collider's shape where it stands, from its public face, against Box3D's ray cast of it alone. */
    private static void eachShapeAsBox3D(
            GameTestHelper helper, ServerLevel level, ColliderComponent collider, Random random) {
        String name = collider.owner().name();
        RayShape shape = RayShape.of(collider.placedShape());
        assertTrue(helper, name + " has a shape to ask", shape != null && shape.ready());
        RayShape.Placed placed =
                RayShape.at(shape, collider.worldPositionAbsolute(new Vector3d()), collider.worldRotation());
        Vec3 middle = collider.worldPositionAbsolute();
        CollisionWorld world = CollisionWorld.of(level);
        long visibility = CollisionChannels.bit(CollisionChannels.VISIBILITY_ID);
        long objects = CollisionChannels.mask(CollisionChannels.Kind.OBJECT);
        int met = 0, missed = 0, unsure = 0;
        for (int i = 0; i < 4000; i++) {
            Vec3 from =
                    middle.add(random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2);
            Vec3 to = middle.add(random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2);
            double before = 0.05 + random.nextDouble() * 0.95;
            boolean[] box3d = {false};
            world.castAll(null, from, Collision.NO_TURN, to, visibility, objects, (owner, point, normal, fraction) -> {
                box3d[0] |= owner == collider && fraction < before;
                return false;
            });
            Vec3 d = to.subtract(from);
            boolean ours = placed.meets(from.x, from.y, from.z, d.x, d.y, d.z, before);
            if (ours != box3d[0]) {
                assertTrue(
                        helper,
                        name + ": ray " + i + " from " + from + " to " + to + " before " + before + ": ours " + ours
                                + ", Box3D " + box3d[0],
                        onAnEdge(placed, from, d, before, ours));
                unsure++;
            } else if (ours) {
                met++;
            } else {
                missed++;
            }
        }
        assertTrue(
                helper,
                name + ": met " + met + ", missed " + missed + ", on an edge " + unsure,
                met > 100 && missed > 100 && unsure <= 8);
    }

    /** Whether a hair's move of the ray's start or end changes what {@code placed} says: too close to tell. */
    private static boolean onAnEdge(RayShape.Placed placed, Vec3 from, Vec3 d, double before, boolean said) {
        double hair = 1.0E-4;
        for (int axis = 0; axis < 6; axis++) {
            double step = axis < 3 ? hair : -hair;
            double sx = axis % 3 == 0 ? step : 0, sy = axis % 3 == 1 ? step : 0, sz = axis % 3 == 2 ? step : 0;
            if (placed.meets(from.x + sx, from.y + sy, from.z + sz, d.x, d.y, d.z, before) != said
                    || placed.meets(from.x, from.y, from.z, d.x + sx, d.y + sy, d.z + sz, before) != said) {
                return true;
            }
        }
        double length = d.length();
        return placed.meets(from.x, from.y, from.z, d.x, d.y, d.z, before + hair / length) != said
                || placed.meets(from.x, from.y, from.z, d.x, d.y, d.z, before - hair / length) != said;
    }

    /**
     * The cover of the whole box, rays inside it, against what the world answers ray by ray: a crate's rays asked of
     * the world, the glass and {@code looked}'s own collider hiding nothing, {@code looker}'s nothing either.
     */
    private static void theCoverAsTheWorld(
            GameTestHelper helper,
            ServerLevel level,
            AABB around,
            @Nullable Entity looker,
            Entity looked,
            Random random,
            int leastHidden) {
        LineOfSight.Cover cover = LineOfSight.cover(level, around, looker, looked);
        String who = (looker == null ? "no looker" : "the shapes looking") + " at a " + looked.getType();
        assertTrue(helper, who + ": a cover", cover != null);
        int hidden = 0, seen = 0, unsure = 0;
        double[] slacks = {1.0E-3, LineOfSight.SLACK, 0.6};
        for (int i = 0; i < 6000; i++) {
            Vec3 from = inside(around, random);
            Vec3 to = inside(around, random);
            double slack = slacks[i % slacks.length];
            boolean ours = cover.hides(from, to, slack);
            boolean world = !LineOfSight.nothingBetween(level, from, to, looker, looked, slack);
            if (ours != world) {
                boolean edge = false;
                for (int k = 0; k < 6 && !edge; k++) {
                    Vec3 nudge = new Vec3(k % 3 == 0 ? 1 : 0, k % 3 == 1 ? 1 : 0, k % 3 == 2 ? 1 : 0)
                            .scale(k < 3 ? 1.0E-4 : -1.0E-4);
                    edge = cover.hides(from.add(nudge), to, slack) != ours
                            || cover.hides(from, to.add(nudge), slack) != ours;
                }
                assertTrue(
                        helper,
                        who + ": ray " + i + " from " + from + " to " + to + ": ours " + ours + ", the world " + world,
                        edge);
                unsure++;
            } else if (ours) {
                hidden++;
            } else {
                seen++;
            }
        }
        assertTrue(
                helper,
                who + ": hidden " + hidden + ", seen " + seen + ", on an edge " + unsure,
                hidden > leastHidden && seen > 500 && unsure <= 12);
    }

    /**
     * Covers for a body's points toward a blast's middle, each box and middle about {@code around}, against the world
     * ray by ray: what they leave out as off the way between never stood in it. A ray to another end is asked.
     */
    private static void theCoverTowardAsTheWorld(
            GameTestHelper helper, ServerLevel level, AABB around, Entity looked, Random random) {
        int hidden = 0, seen = 0, unsure = 0;
        for (int i = 0; i < 300; i++) {
            Vec3 corner = inside(around, random);
            AABB points = new AABB(corner, corner)
                    .expandTowards(
                            0.3 + random.nextDouble(), 0.5 + random.nextDouble() * 1.5, 0.3 + random.nextDouble());
            Vec3 apex = inside(around, random);
            LineOfSight.Cover cover = LineOfSight.coverToward(level, points, apex, null, looked);
            for (int k = 0; k < 20; k++) {
                Vec3 from = inside(points, random);
                boolean ours = cover != null && cover.hides(from, apex, 1.0E-3);
                boolean world = !LineOfSight.nothingBetween(level, from, apex, null, looked, 1.0E-3);
                if (ours != world) {
                    boolean edge = false;
                    for (int n = 0; n < 6 && !edge && cover != null; n++) {
                        Vec3 nudge = new Vec3(n % 3 == 0 ? 1 : 0, n % 3 == 1 ? 1 : 0, n % 3 == 2 ? 1 : 0)
                                .scale(n < 3 ? 1.0E-4 : -1.0E-4);
                        edge = cover.hides(from.add(nudge), apex, 1.0E-3) != ours;
                    }
                    assertTrue(
                            helper,
                            "toward " + apex + ": ray " + i + "." + k + " from " + from + ": ours " + ours
                                    + ", the world " + world,
                            edge);
                    unsure++;
                } else if (ours) {
                    hidden++;
                } else {
                    seen++;
                }
            }
            if (cover != null) {
                Vec3 from = inside(points, random);
                assertTrue(
                        helper,
                        "a ray to another end is asked",
                        cover.answer(from, apex.add(0.25, 0, 0), 1.0E-3) == LineOfSight.Cover.Answer.ASK);
            }
        }
        assertTrue(
                helper,
                "toward a middle: hidden " + hidden + ", seen " + seen + ", on an edge " + unsure,
                hidden > 300 && seen > 1000 && unsure <= 12);
    }

    /**
     * {@code struck}, moved about the box, seen from blasts about it: the share vanilla's loop gave before, ray for ray
     * but for one ray now and then on a shape's very edge.
     */
    private static void seenAsBefore(
            GameTestHelper helper, ServerLevel level, AABB around, Entity struck, Random random) {
        int partly = 0, off = 0;
        for (int i = 0; i < 80; i++) {
            Vec3 place = inside(around.deflate(1, 0, 1), random);
            struck.setPos(place.x, Math.floor(place.y), place.z);
            Vec3 blast = inside(around, random);
            float now = Explosion.getSeenPercent(blast, struck);
            int[] before = vanillaThenTheWorld(level, blast, struck);
            int open = Math.round(now * before[1]);
            String said = "a " + struck.getType() + " at " + struck.position() + " from " + blast + ": " + open + " of "
                    + before[1] + " open, before " + before[0];
            assertTrue(helper, said, Math.abs(open - before[0]) <= 1);
            off += open != before[0] ? 1 : 0;
            partly += open > 0 && open < before[1] ? 1 : 0;
        }
        assertTrue(helper, "a " + struck.getType() + " off by a ray " + off + " times", off <= 2);
        assertTrue(helper, "a " + struck.getType() + " seen only in part " + partly + " times", partly > 5);
    }

    /**
     * Vanilla's {@code getSeenPercent}, with each ray no block stops asked of the world, as before doc 83 §14.4: the rays
     * open, and all of them.
     */
    private static int[] vanillaThenTheWorld(ServerLevel level, Vec3 blast, Entity entity) {
        AABB aabb = entity.getBoundingBox();
        double d0 = 1.0 / ((aabb.maxX - aabb.minX) * 2.0 + 1.0);
        double d1 = 1.0 / ((aabb.maxY - aabb.minY) * 2.0 + 1.0);
        double d2 = 1.0 / ((aabb.maxZ - aabb.minZ) * 2.0 + 1.0);
        double d3 = (1.0 - Math.floor(1.0 / d0) * d0) / 2.0;
        double d4 = (1.0 - Math.floor(1.0 / d2) * d2) / 2.0;
        int open = 0, all = 0;
        for (double d5 = 0.0; d5 <= 1.0; d5 += d0) {
            for (double d6 = 0.0; d6 <= 1.0; d6 += d1) {
                for (double d7 = 0.0; d7 <= 1.0; d7 += d2) {
                    Vec3 from = new Vec3(
                            Mth.lerp(d5, aabb.minX, aabb.maxX) + d3,
                            Mth.lerp(d6, aabb.minY, aabb.maxY),
                            Mth.lerp(d7, aabb.minZ, aabb.maxZ) + d4);
                    boolean blocks = level.clip(new ClipContext(
                                            from, blast, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity))
                                    .getType()
                            != HitResult.Type.MISS;
                    if (!blocks && LineOfSight.nothingBetween(level, from, blast, null, entity, 1.0E-3)) {
                        open++;
                    }
                    all++;
                }
            }
        }
        return new int[] {open, all};
    }

    private static Vec3 inside(AABB box, Random random) {
        return new Vec3(
                box.minX + random.nextDouble() * box.getXsize(),
                box.minY + random.nextDouble() * box.getYsize(),
                box.minZ + random.nextDouble() * box.getZsize());
    }
}
