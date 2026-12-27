package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.MassData;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A rigid body made of colliders (doc 56 §21.7, 6b): a crate falls and its entity goes with it, weighing what
 * Unreal weighs it; not simulating it follows its object and pushes; on a child object it leaves its parent behind and
 * is not synced; saved, it comes back where it was and turned as it was. A batch each: the prefab a body is given is
 * the server's one test prefab.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RigidBodyComponentGameTest {

    private static final String BATCH = "es_rigid_body_component";
    /** Unreal's mass of a block of 1 g/cm³ — (1000 kg)^0.75 */
    private static final float CRATE_KG = (float) Math.pow(1000, 0.75);

    private RigidBodyComponentGameTest() {}

    /** A crate: a block-wide Physics Actor box standing on the root's origin, and the root's rigid body. */
    private static ESObject crate() {
        ESObject root = new ESObject("Crate");
        root.addComponent(box(0.5f, 0.5f));
        root.addComponent(new RigidBodyComponent());
        return root;
    }

    /** The crate with its box on the body's origin, which a position lock pins: gravity does not swing it about the pin. */
    private static ESObject centredCrate() {
        ESObject root = new ESObject("Crate");
        root.addComponent(box(0.5f, 0f));
        root.addComponent(new RigidBodyComponent());
        return root;
    }

    private static ColliderComponent box(float half, float up) {
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(half, half, half);
        box.offset().set(0f, up, 0f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        return box;
    }

    private static StudioEntity carrying(GameTestHelper helper, BlockPos at, Supplier<ESObject> prefab) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        PrefabInstance tree = MoverPrefabs.giveBody(entity, prefab);
        assertTrue(helper, "the tree built", tree != null);
        return entity;
    }

    private static RigidBodyComponent rigidBody(StudioEntity entity) {
        PrefabInstance tree = ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT);
        return tree == null ? null : tree.root().getComponentInChildren(RigidBodyComponent.class);
    }

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return false;
        }
        return true;
    }

    /**
     * Dropped four blocks, it lands on the floor and its entity is where it is; it weighs Unreal's mass of its box, it is
     * the level's synced body, its collider is a shape of it and not a solid of its own, and the collider's volume went
     * down with it.
     */
    @GameTest(template = "empty", batch = BATCH + "_fall", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCrateFallsAndItsEntityGoesWithIt(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 6, 3), RigidBodyComponentGameTest::crate);
        double floor = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        Body[] first = new Body[1];
        helper.runAfterDelay(2, () -> {
            RigidBodyComponent body = rigidBody(crate);
            first[0] = body.currentBody();
            assertTrue(
                    helper,
                    "a body, simulating",
                    body != null
                            && body.currentBody() != null
                            && body.currentBody().type() == BodyType.DYNAMIC
                            && body.isSimulatingPhysics());
            assertTrue(helper, "the root's is the level's synced body", LevelBodies.synced(body.currentBody()));
            assertTrue(
                    helper,
                    "Unreal's mass of a block at 1 g/cm³: " + body.getMass(),
                    Math.abs(body.getMass() - CRATE_KG) < 0.01f);
            ColliderComponent collider =
                    crate.level() == null ? null : rigidBody(crate).owner().getComponent(ColliderComponent.class);
            assertTrue(
                    helper,
                    "its collider is a shape of the body, not a solid of its own",
                    collider != null && !collider.hasSolid() && RigidBodyComponent.holding(collider) == body);
        });
        helper.runAfterDelay(60, () -> {
            RigidBodyComponent body = rigidBody(crate);
            Vector3d at = body.currentBody().position(new Vector3d());
            assertTrue(helper, "landed on the floor at " + floor + ": " + at.y, Math.abs(at.y - floor) < 0.05);
            assertTrue(
                    helper,
                    "and the entity is where the body is: " + crate.position() + " / " + at,
                    crate.position().distanceToSqr(at.x, at.y, at.z) < 1e-6);
            Vec3 volume = body.owner().getComponent(ColliderComponent.class).worldPositionAbsolute();
            assertTrue(
                    helper,
                    "its volume went down with it, half a block up: " + volume.y,
                    Math.abs(volume.y - (at.y + 0.5)) < 0.05);
            // made once, then left alone: made again every tick, it never slept and its copies were sent anew to every
            // client every tick
            // waited for, not read at a tick: when it settles enough to sleep depends on how it landed
            helper.succeedWhen(() -> {
                assertTrue(helper, "the same body it was made as", body.currentBody() == first[0]);
                assertTrue(
                        helper,
                        "lying still it sleeps: moving at " + body.currentBody().linearVelocity(new Vector3f()),
                        !body.currentBody().isAwake());
            });
        });
    }

    /**
     * Not simulating, it follows its object — the entity, moved — and pushes a crate that is in the way; simulating
     * again, it starts where it was carried to, weighing what it did.
     */
    @GameTest(template = "empty", batch = BATCH + "_follow", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void notSimulatingItFollowsAndPushes(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity pusher = carrying(helper, new BlockPos(1, 2, 3), RigidBodyComponentGameTest::crate);
        StudioEntity pushed = carrying(helper, new BlockPos(3, 2, 3), RigidBodyComponentGameTest::crate);
        Vec3 start = pusher.position();
        double[] pushedFrom = new double[1];
        Vector3d[] carried = new Vector3d[1];
        helper.runAfterDelay(2, () -> {
            rigidBody(pusher).setSimulatePhysics(false);
            assertTrue(helper, "it follows now", rigidBody(pusher).currentBody().type() == BodyType.KINEMATIC);
            pushedFrom[0] = pushed.getX();
        });
        for (int t = 3; t <= 22; t++) {
            int step = t - 2;
            helper.runAfterDelay(t, () -> pusher.setPos(start.x + 0.1 * step, start.y, start.z));
        }
        helper.runAfterDelay(25, () -> {
            Vector3d at = rigidBody(pusher).currentBody().position(new Vector3d());
            assertTrue(
                    helper,
                    "the body went where the entity was moved: " + at + " / " + pusher.position(),
                    pusher.position().distanceToSqr(at.x, at.y, at.z) < 1e-4);
            assertTrue(
                    helper,
                    "and pushed the crate in the way: " + pushedFrom[0] + " → " + pushed.getX(),
                    pushed.getX() > pushedFrom[0] + 0.5);
            // simulating again where it was carried to
            carried[0] = at;
            rigidBody(pusher).setSimulatePhysics(true);
        });
        helper.runAfterDelay(28, () -> {
            RigidBodyComponent body = rigidBody(pusher);
            Vector3d at = body.currentBody().position(new Vector3d());
            assertTrue(
                    helper,
                    "it stays where it was carried, not moved by the carry a second time: " + at + " / " + carried[0],
                    Math.abs(at.x - carried[0].x) < 0.3);
            // weighed again as it turned to moving: Box3D weighs a body's shapes afresh then
            body.setEnableGravity(false);
            body.addImpulse(new Vector3f(0, body.getMass() * 2, 0), false);
            float up = body.getPhysicsLinearVelocity().y;
            assertTrue(helper, "pushed up by its own mass times two, at two a second: " + up, Math.abs(up - 2) < 0.1f);
            helper.succeed();
        });
    }

    /**
     * A body on a child object leaves its parent: the lid falls to the floor while the entity hangs where it was; it is
     * this side's own, not synced.
     */
    @GameTest(template = "empty", batch = BATCH + "_child", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aChildsBodyLeavesItsParentAndIsNotSynced(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 6, 3), () -> {
            ESObject root = new ESObject("Holder");
            ESObject lid = new ESObject("Lid");
            lid.addComponent(box(0.3f, 0f));
            lid.addComponent(new RigidBodyComponent());
            root.addChild(lid);
            return root;
        });
        Vec3 hung = holder.position();
        double floor = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        helper.runAfterDelay(
                2,
                () -> assertTrue(
                        helper,
                        "the lid's body is its own, not synced",
                        rigidBody(holder).currentBody() != null
                                && !LevelBodies.synced(rigidBody(holder).currentBody())
                                && !rigidBody(holder).isRoot()));
        helper.runAfterDelay(60, () -> {
            RigidBodyComponent lid = rigidBody(holder);
            double y = lid.owner().transform().levelPosition().y;
            assertTrue(
                    helper, "the lid lies on the floor, its middle 0.3 up: " + y, Math.abs(y - (floor + 0.3)) < 0.05);
            assertTrue(
                    helper,
                    "and the entity hangs where it was: " + hung + " / " + holder.position(),
                    holder.position().distanceToSqr(hung) < 1e-6);
            helper.succeed();
        });
    }

    /** Its collider resized as it runs: the same body, its shape made again, weighing what the new box weighs. */
    @GameTest(template = "empty", batch = BATCH + "_reshape", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void resizedItsShapeIsMadeAgainAndItWeighsIt(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), RigidBodyComponentGameTest::crate);
        Body[] first = new Body[1];
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = rigidBody(crate);
            first[0] = body.currentBody();
            assertTrue(helper, "a block weighs " + body.getMass(), Math.abs(body.getMass() - CRATE_KG) < 0.01f);
            body.owner()
                    .getComponent(ColliderComponent.class)
                    .shape()
                    .halfExtents
                    .set(0.25f, 0.25f, 0.25f);
        });
        helper.runAfterDelay(6, () -> {
            RigidBodyComponent body = rigidBody(crate);
            float eighth = (float) Math.pow(125, 0.75);
            assertTrue(helper, "the same body", body.currentBody() == first[0]);
            assertTrue(
                    helper,
                    "weighing a half-block box, Unreal's way: " + body.getMass(),
                    Math.abs(body.getMass() - eighth) < 0.01f);
            assertTrue(
                    helper, "of the one new shape", body.currentBody().shapes().size() == 1);
            helper.succeed();
        });
    }

    /**
     * A hull on a child object stretched twice over is the body's shape at twice its size — a two-block cube, weighing
     * what a box of that size weighs — and not stretched a second time by the place it is put at.
     */
    @GameTest(template = "empty", batch = BATCH + "_scaled_hull", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aHullOnAStretchedObjectIsItsBodysShapeAtThatSize(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 3, 3), () -> {
            ESObject root = new ESObject("Crate");
            root.addComponent(new RigidBodyComponent());
            ESObject hull = new ESObject("Hull");
            hull.transform().localScale().set(2f, 2f, 2f);
            ColliderComponent collider = new ColliderComponent();
            float[] corners = new float[24];
            int i = 0;
            for (int x = -1; x <= 1; x += 2) {
                for (int y = -1; y <= 1; y += 2) {
                    for (int z = -1; z <= 1; z += 2) {
                        corners[i++] = x * 0.5f;
                        corners[i++] = y * 0.5f;
                        corners[i++] = z * 0.5f;
                    }
                }
            }
            collider.shape().kind = EsShape.Kind.CONVEX;
            collider.shape().convexPoints = corners;
            collider.shape().convexTriangles = new int[] {
                0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7,
                3
            };
            collider.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            hull.addComponent(collider);
            root.addChild(hull);
            return root;
        });
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = rigidBody(crate);
            float twoBlocks = (float) Math.pow(8000, 0.75);
            assertTrue(
                    helper,
                    "a two-block cube weighs " + twoBlocks + ", not " + body.getMass(),
                    Math.abs(body.getMass() - twoBlocks) < 0.5f);
            helper.succeed();
        });
    }

    /**
     * A hull weighed without a body — as a client weighs a root body whose body is the server's — weighs what Box3D
     * weighs its body of it: a wedge whose centre is off its object's origin, the object moved and turned.
     */
    @GameTest(template = "empty", batch = BATCH + "_hull_mass", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aHullWeighedWithoutABodyWeighsWhatItsBodyDoes(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 3, 3), () -> {
            ESObject root = new ESObject("Crate");
            root.addComponent(new RigidBodyComponent());
            ESObject wedge = new ESObject("Wedge");
            wedge.transform().localPosition().set(0.3f, 0.1f, -0.2f);
            wedge.transform().localRotation().rotationXYZ(0.4f, 0.7f, -0.3f);
            ColliderComponent collider = new ColliderComponent();
            collider.shape().kind = EsShape.Kind.CONVEX;
            collider.shape().convexPoints =
                    new float[] {0, 0, 0, 1, 0, 0, 0, 0.6f, 0, 0, 0, 0.8f, 1, 0, 0.8f, 0, 0.6f, 0.8f};
            collider.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            wedge.addComponent(collider);
            root.addChild(wedge);
            return root;
        });
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = rigidBody(crate);
            MassData box3d = body.currentBody().massData(new MassData());
            MassData worked = body.massProperties(new MassData());
            float off = 0;
            for (int i = 0; i < 9; i++) {
                off = Math.max(off, Math.abs(worked.inertia.get(i / 3, i % 3) - box3d.inertia.get(i / 3, i % 3)));
            }
            assertTrue(
                    helper,
                    "⭐ weighed as its body: " + worked.mass + " at " + worked.centerX + ", " + worked.centerY + ", "
                            + worked.centerZ + " / " + box3d.mass + " at " + box3d.centerX + ", " + box3d.centerY + ", "
                            + box3d.centerZ + "; inertia off by " + off,
                    Math.abs(worked.mass - box3d.mass) < 1.0E-3f * box3d.mass
                            && Math.abs(worked.centerX - box3d.centerX) < 1.0E-4f
                            && Math.abs(worked.centerY - box3d.centerY) < 1.0E-4f
                            && Math.abs(worked.centerZ - box3d.centerZ) < 1.0E-4f
                            && off < 1.0E-3f * box3d.inertia.m00);
            assertTrue(
                    helper,
                    "and its centre not its object's origin: " + box3d.centerX,
                    Math.abs(box3d.centerX - 0.3f) > 0.05f);
            helper.succeed();
        });
    }

    /** The Inspector's mass rows on a running body: the mass given weighs it at once, and off again its box does. */
    @GameTest(template = "empty", batch = BATCH + "_mass_rows", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void itsMassRowsReachItsRunningBody(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), RigidBodyComponentGameTest::crate);
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = rigidBody(crate);
            body.setMassKg(40);
            body.setOverrideMass(true);
            MassData data = body.currentBody().massData(new MassData());
            assertTrue(
                    helper,
                    "weighing what it is given: " + body.getMass() + ", its body " + data.mass,
                    Math.abs(body.getMass() - 40) < 0.01f && Math.abs(data.mass - 40) < 0.01f);
            body.setOverrideMass(false);
            assertTrue(helper, "and its box again: " + body.getMass(), Math.abs(body.getMass() - CRATE_KG) < 0.01f);
            helper.succeed();
        });
    }

    /** Saved turned and moving, read back into a new entity: its body starts where it was, turned as it was. */
    @GameTest(template = "empty", batch = BATCH + "_save", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSavedCrateComesBackAsItWas(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), RigidBodyComponentGameTest::crate);
        Quaternionf[] turn = new Quaternionf[1];
        StudioEntity[] loaded = new StudioEntity[1];
        Vec3[] moved = new Vec3[1];
        helper.runAfterDelay(3, () -> {
            Body body = rigidBody(crate).currentBody();
            Vector3d at = body.position(new Vector3d());
            // lifted and turned a quarter about Y, held there for the save
            turn[0] = new Quaternionf().rotationY((float) Math.toRadians(90));
            rigidBody(crate).setEnableGravity(false);
            body.setTransform(at.x, at.y + 2, at.z, turn[0], false);
            body.setLinearVelocity(0, 0, 3);
            CompoundTag saved = crate.saveWithoutId(new CompoundTag());
            crate.discard();
            StudioEntity copy = ESEntities.STUDIO_ENTITY.get().create(helper.getLevel());
            copy.load(saved);
            // read back somewhere else, as vanilla does through a portal: it comes back where its entity is
            copy.setPos(copy.getX() + 2, copy.getY(), copy.getZ());
            helper.getLevel().addFreshEntity(copy);
            loaded[0] = copy;
            moved[0] = copy.position();
        });
        // two ticks on: two blocks above where its entity was read back, as saved, less two ticks' fall; still moving
        // sideways as it was
        helper.runAfterDelay(5, () -> {
            RigidBodyComponent body = rigidBody(loaded[0]);
            assertTrue(helper, "read back, it has a body", body != null && body.currentBody() != null);
            double up = body.currentBody().position(new Vector3d()).y - moved[0].y;
            assertTrue(helper, "two blocks above its entity, as saved: " + up, up > 1.5 && up < 2.05);
            float speed = body.getPhysicsLinearVelocity().z;
            assertTrue(helper, "moving as it was saved: " + speed, Math.abs(speed - 3) < 0.1f);
        });
        helper.runAfterDelay(8, () -> {
            RigidBodyComponent body = rigidBody(loaded[0]);
            assertTrue(helper, "read back, it has a body", body != null && body.currentBody() != null);
            Quaternionf now = body.currentBody().rotation(new Quaternionf());
            assertTrue(
                    helper,
                    "turned as it was saved: " + now + " / " + turn[0],
                    Math.abs(Math.abs(now.dot(turn[0])) - 1) < 1e-3);
            Vector3d at = body.currentBody().position(new Vector3d());
            // along X, which it is not moving along
            assertTrue(
                    helper,
                    "where its entity was read back to, not where it was saved: " + at + " / " + moved[0],
                    Math.abs(at.x - moved[0].x) < 1e-3);
            assertTrue(
                    helper,
                    "and its entity is where the body is",
                    loaded[0].position().distanceToSqr(at.x, at.y, at.z) < 1e-4);
            helper.succeed();
        });
    }

    /**
     * Teleported, its body goes along (Unreal's teleport of a simulating root); and a rigid body with no collider that
     * has physics makes no body — a shapeless one fell through the world.
     */
    @GameTest(template = "empty", batch = BATCH + "_teleport", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void teleportedItsBodyGoesAlongAndWithNoShapeThereIsNone(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(1, 2, 3), () -> {
            ESObject root = crate();
            // a hurt box beside it: query only, no shape of the body
            ESObject side = new ESObject("Side");
            ColliderComponent hurt = box(0.3f, 0f);
            hurt.setProfile(CollisionProfiles.HURT_BOX);
            side.addComponent(hurt);
            ESObject shapeless = new ESObject("Shapeless");
            shapeless.addChild(side);
            shapeless.addComponent(new RigidBodyComponent());
            root.addChild(shapeless);
            return root;
        });
        Vec3[] to = new Vec3[1];
        helper.runAfterDelay(5, () -> {
            PrefabInstance tree = ESEntityRuntime.instance(crate, MoverPrefabs.MOUNT);
            RigidBodyComponent none = tree.root().childObjects().getFirst().getComponent(RigidBodyComponent.class);
            assertTrue(helper, "no collider with physics, no body", none != null && none.currentBody() == null);
            to[0] = crate.position().add(4, 0, 0);
            crate.teleportTo(to[0].x, to[0].y, to[0].z);
        });
        helper.runAfterDelay(10, () -> {
            Vector3d at = rigidBody(crate).currentBody().position(new Vector3d());
            assertTrue(
                    helper,
                    "its body went with it: " + at + " / " + to[0],
                    Math.abs(at.x - to[0].x) < 0.05 && Math.abs(at.z - to[0].z) < 0.05);
            assertTrue(
                    helper,
                    "and the entity stayed there: " + crate.position(),
                    crate.position().distanceToSqr(to[0]) < 0.01);
            helper.succeed();
        });
    }

    /**
     * Moved after its tick and before the steps (a piston's push comes after the entities' ticks), it stays where it
     * was moved rather than put back where its body is, and its next tick takes the body along, as a mover's is.
     */
    @GameTest(template = "empty", batch = BATCH + "_shoved", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aMoveAfterItsTickBeforeTheStepsStands(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(1, 2, 3), RigidBodyComponentGameTest::crate);
        boolean[] put = new boolean[2];
        Vec3[] to = new Vec3[1];
        // the entity off where it was moved, after that tick's steps; its body a tick later
        double[] off = {Double.NaN, Double.NaN};
        AfterEachTick afterItsTick = new AfterEachTick(helper, crate, event -> {
            if (event.getEntity() == crate && put[0] && !put[1]) {
                put[1] = true;
                to[0] = crate.position().add(2, 0, 0);
                crate.setPos(to[0]);
            }
        });
        helper.onEachTick(() -> {
            if (!put[1]) {
                return;
            }
            if (Double.isNaN(off[0])) {
                off[0] = crate.position().distanceTo(to[0]);
            } else if (Double.isNaN(off[1])) {
                afterItsTick.stop();
                Vector3d at = rigidBody(crate).currentBody().position(new Vector3d());
                off[1] = Math.hypot(at.x - to[0].x, at.z - to[0].z);
            }
        });
        helper.runAfterDelay(10, () -> put[0] = true);
        helper.succeedWhen(() -> {
            assertTrue(helper, "a tick after", !Double.isNaN(off[1]));
            assertTrue(helper, "where it was moved, after the steps: " + off[0] + " off it", off[0] < 1.0E-9);
            assertTrue(helper, "its body taken there: " + off[1] + " off it", off[1] < 0.05);
        });
    }

    /**
     * Riding something held up in the air, it is carried on its seat, its body put there each tick moving as the seat
     * does: held still, it gathers no more than a tick's fall while it rides, and gets off with no more; the seat sent
     * off sideways, its body goes as fast. What it rides meets no body, or that would hold it up instead.
     */
    @GameTest(template = "empty", batch = BATCH + "_seated", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void ridingItIsCarriedOnItsSeat(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        ArmorStand seat = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(2, 6, 2));
        seat.setNoGravity(true);
        EntityShapes.setPhysicsCollision(seat, false);
        StudioEntity crate = carrying(helper, new BlockPos(2, 9, 2), RigidBodyComponentGameTest::crate);
        int[] tick = {0};
        // with the seat still: the fastest its body went and how far it stood off its entity across; then how far its
        // body's sideways speed was off the seat's once that moved, and how fast it fell two ticks after getting off
        double[] seen = {0, 0, Double.NaN, Double.NaN};
        double[] seatWas = new double[1];
        String[] sideways = {""};
        helper.onEachTick(() -> {
            int t = ++tick[0];
            if (t == 5) {
                assertTrue(helper, "riding", crate.startRiding(seat, true));
                return;
            }
            Body body = rigidBody(crate).currentBody();
            Vector3f velocity = body.linearVelocity(new Vector3f());
            if (t > 10 && t <= 30) {
                Vector3d at = body.position(new Vector3d());
                seen[0] = Math.max(seen[0], velocity.length());
                seen[1] = Math.max(seen[1], Math.hypot(at.x - crate.getX(), at.z - crate.getZ()));
            } else if (t > 30 && t < 50) {
                if (t == 35) {
                    double went = (seat.getX() - seatWas[0]) * 20;
                    seen[2] = Math.hypot(velocity.x - went, velocity.z) / went;
                    sideways[0] = velocity.x + ", " + velocity.z + " m/s, the seat " + went;
                }
                // the seat moved a fifth of a block a tick, as its motion says
                seatWas[0] = seat.getX();
                seat.setPos(seat.getX() + 0.2, seat.getY(), seat.getZ());
                seat.setDeltaMovement(0.2, 0, 0);
            } else if (t == 50) {
                assertTrue(helper, "still riding", crate.getVehicle() == seat);
                crate.stopRiding();
            } else if (t == 52) {
                seen[3] = -velocity.y;
            }
        });
        // what a tick's fall gives: the steps after it was put on its seat
        double aTick = -LevelPhysics.GRAVITY / 20.0;
        helper.succeedWhen(() -> {
            assertTrue(helper, "got off", !Double.isNaN(seen[3]));
            assertTrue(
                    helper,
                    "no more than a tick's fall as it rode: at most " + seen[0] + " m/s",
                    seen[0] < aTick * 1.5);
            assertTrue(helper, "its body on its seat: at most " + seen[1] + " off", seen[1] < 0.1);
            // what it takes is what the seat says it moves by, which a living seat wears down a little each tick
            assertTrue(helper, "as fast as its seat went, within a tenth: " + sideways[0], seen[2] < 0.1);
            assertTrue(helper, "off with that, falling two ticks: " + seen[3] + " m/s", seen[3] < aTick * 3.5);
        });
    }

    /**
     * Turned, then locked along Y and about X — one turn, which only a constraint to the level holds: it hangs in the
     * air and slides on sideways, turning about the level's Y and not about its X, from the turn it was locked at rather
     * than snapped to its own axes. Its shapes made again as it runs, it is held by the same lock. Unlocked it falls;
     * locked again lower, it is held there, not pulled back up to where the first lock was put on. Gone, its lock goes.
     */
    @GameTest(template = "empty", batch = BATCH + "_locks", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void lockedItHoldsThoseAxesAndMovesOnTheOthers(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 8, 3), RigidBodyComponentGameTest::centredCrate);
        double[] held = new double[2];
        double[] fromX = new double[1];
        Quaternionf[] start = new Quaternionf[1];
        Body[] anchor = new Body[1];
        Vector3d[] near = new Vector3d[1];
        helper.runAfterDelay(2, () -> {
            RigidBodyComponent body = rigidBody(crate);
            Body running = body.currentBody();
            Vector3d at = running.position(new Vector3d());
            start[0] = new Quaternionf().rotationZ((float) Math.toRadians(30)).rotateX((float) Math.toRadians(20));
            running.setTransform(at.x, at.y, at.z, start[0], false);
            body.setLockPosition(false, true, false);
            body.setLockRotation(true, false, false);
            assertTrue(helper, "one turn locked is no fixed rotation", !running.isFixedRotation());
            near[0] = at;
            List<Body> anchors = lockAnchors(helper, at);
            assertTrue(helper, "held by one lock: " + anchors.size(), anchors.size() == 1);
            anchor[0] = anchors.getFirst();
            held[0] = at.y;
            fromX[0] = at.x;
            running.setLinearVelocity(1.5f, 0, 0);
            running.setAngularVelocity(2, 2, 0);
        });
        helper.runAfterDelay(12, () -> rigidBody(crate)
                .owner()
                .getComponent(ColliderComponent.class)
                .shape()
                .halfExtents
                .set(0.45f, 0.45f, 0.45f));
        helper.runAfterDelay(22, () -> {
            Body running = rigidBody(crate).currentBody();
            Vector3d at = running.position(new Vector3d());
            assertTrue(helper, "held at its height: " + held[0] + " → " + at.y, Math.abs(at.y - held[0]) < 0.02);
            // a second at 1.5 a second, give or take the tick the push landed in
            assertTrue(
                    helper, "and slid on sideways: " + fromX[0] + " → " + at.x, Math.abs(at.x - fromX[0] - 1.5) < 0.15);
            // the lock's own measure: the turn since it was put on, its X part the twist it holds
            Quaternionf turned = running.rotation(new Quaternionf()).mul(new Quaternionf(start[0]).conjugate());
            assertTrue(helper, "not turned about X: " + turned, Math.abs(turned.x) < 0.02f);
            // about two radians: sin 1
            assertTrue(helper, "turned about Y: " + turned, Math.abs(turned.y) > 0.7f);
            assertTrue(
                    helper,
                    "its shapes made again, the same lock holds it",
                    anchor[0].isValid() && lockAnchors(helper, near[0]).equals(List.of(anchor[0])));
            rigidBody(crate).setLockPosition(false, false, false);
            running.setLinearVelocity(0, 0, 0);
        });
        helper.runAfterDelay(26, () -> {
            Body running = rigidBody(crate).currentBody();
            double y = running.position(new Vector3d()).y;
            assertTrue(helper, "unlocked it falls: " + held[0] + " → " + y, y < held[0] - 0.05);
            rigidBody(crate).setLockPosition(false, true, false);
            held[1] = running.position(new Vector3d()).y;
        });
        helper.runAfterDelay(46, () -> {
            double y = rigidBody(crate).currentBody().position(new Vector3d()).y;
            assertTrue(
                    helper,
                    "locked again, held where it was then: " + held[1] + " → " + y,
                    Math.abs(y - held[1]) < 0.02);
            crate.discard();
        });
        helper.runAfterDelay(49, () -> {
            assertTrue(
                    helper,
                    "gone, its lock went with it",
                    lockAnchors(helper, near[0]).isEmpty());
            helper.succeed();
        });
    }

    /** The static bodies a rigid body's locks hold it to, within four blocks of {@code at}. */
    private static List<Body> lockAnchors(GameTestHelper helper, Vector3d at) {
        List<Body> found = new ArrayList<>();
        for (Body body : LevelPhysicsScene.of(helper.getLevel()).world().bodies()) {
            if ((RigidBodyComponent.BODY_NAME + "_lock").equals(body.name())
                    && body.position(new Vector3d()).distanceSquared(at) < 16) {
                found.add(body);
            }
        }
        return found;
    }

    /**
     * All three turns locked is Box3D's fixed rotation: spun, it does not turn. Not simulating, its locks come off: its
     * object turned, it turns with it, and its lock joint is gone; simulating again, both are back.
     */
    @GameTest(template = "empty", batch = BATCH + "_fixed_rotation", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void allTurnsLockedItsRotationIsFixed(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 6, 3), RigidBodyComponentGameTest::centredCrate);
        Quaternionf[] start = new Quaternionf[1];
        Vector3d[] near = new Vector3d[1];
        helper.runAfterDelay(2, () -> {
            RigidBodyComponent body = rigidBody(crate);
            body.setLockRotation(true, true, true);
            body.setLockPosition(false, true, false);
            Body running = body.currentBody();
            near[0] = running.position(new Vector3d());
            assertTrue(helper, "a fixed rotation", running.isFixedRotation());
            assertTrue(
                    helper,
                    "and a joint for the height",
                    lockAnchors(helper, near[0]).size() == 1);
            start[0] = running.rotation(new Quaternionf());
            running.setAngularVelocity(3, 3, 3);
        });
        helper.runAfterDelay(12, () -> {
            RigidBodyComponent body = rigidBody(crate);
            Quaternionf now = body.currentBody().rotation(new Quaternionf());
            assertTrue(
                    helper,
                    "spun, it did not turn: " + start[0] + " → " + now,
                    Math.abs(Math.abs(now.dot(start[0])) - 1) < 1e-4);
            body.setSimulatePhysics(false);
            assertTrue(
                    helper,
                    "following its object, no fixed rotation",
                    !body.currentBody().isFixedRotation());
            assertTrue(helper, "and no joint", lockAnchors(helper, near[0]).isEmpty());
            body.owner().transform().localRotation(new Quaternionf().rotationY((float) Math.toRadians(90)));
        });
        helper.runAfterDelay(18, () -> {
            RigidBodyComponent body = rigidBody(crate);
            Quaternionf now = body.currentBody().rotation(new Quaternionf());
            // a quarter turn about Y away: cos 45°
            assertTrue(
                    helper,
                    "it turned with its object: " + start[0] + " → " + now,
                    Math.abs(Math.abs(now.dot(start[0])) - Math.sqrt(0.5)) < 0.02);
            body.setSimulatePhysics(true);
            assertTrue(helper, "simulating, fixed again", body.currentBody().isFixedRotation());
            assertTrue(
                    helper,
                    "and held by a joint again",
                    lockAnchors(helper, near[0]).size() == 1);
            helper.succeed();
        });
    }

    /**
     * Locked along Y and about X in its prefab, it hangs where it is made. Turned 30° about X while it follows its
     * object, then simulating again, it keeps that turn; teleported up, the locks are put on again there, not pulling
     * it back down; saved and read back into another entity, it hangs where it was saved, turned as it was — locked
     * from where it was read back to, not from where it was made — under that entity's locks alone.
     */
    @GameTest(template = "empty", batch = BATCH + "_locks_moved", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void lockedItIsHeldWhereItIsTeleportedOrReadBack(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 6, 3), () -> {
            ESObject root = centredCrate();
            root.getComponent(RigidBodyComponent.class).setLockPosition(false, true, false);
            root.getComponent(RigidBodyComponent.class).setLockRotation(true, false, false);
            return root;
        });
        double[] made = new double[1];
        Quaternionf[] flat = new Quaternionf[1];
        Quaternionf[] turn = new Quaternionf[1];
        StudioEntity[] loaded = new StudioEntity[1];
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = rigidBody(crate);
            made[0] = body.currentBody().position(new Vector3d()).y;
            flat[0] = body.currentBody().rotation(new Quaternionf());
            body.setSimulatePhysics(false);
            body.owner().transform().localRotation(new Quaternionf().rotationX((float) Math.toRadians(30)));
        });
        helper.runAfterDelay(7, () -> rigidBody(crate).setSimulatePhysics(true));
        helper.runAfterDelay(10, () -> crate.teleportTo(crate.getX(), crate.getY() + 3, crate.getZ()));
        helper.runAfterDelay(18, () -> {
            Body running = rigidBody(crate).currentBody();
            double y = running.position(new Vector3d()).y;
            assertTrue(helper, "held three blocks up: " + made[0] + " → " + y, Math.abs(y - made[0] - 3) < 0.05);
            turn[0] = running.rotation(new Quaternionf());
            // 30° from flat: cos 15°
            assertTrue(
                    helper,
                    "keeping the turn it was locked at: " + flat[0] + " → " + turn[0],
                    Math.abs(Math.abs(turn[0].dot(flat[0])) - Math.cos(Math.toRadians(15))) < 0.005);
            CompoundTag saved = crate.saveWithoutId(new CompoundTag());
            crate.discard();
            StudioEntity copy = ESEntities.STUDIO_ENTITY.get().create(helper.getLevel());
            copy.load(saved);
            copy.setPos(copy.getX() + 2, copy.getY(), copy.getZ());
            helper.getLevel().addFreshEntity(copy);
            loaded[0] = copy;
        });
        helper.runAfterDelay(28, () -> {
            RigidBodyComponent body = rigidBody(loaded[0]);
            assertTrue(helper, "read back, it has a body", body != null && body.currentBody() != null);
            Vector3d at = body.currentBody().position(new Vector3d());
            assertTrue(
                    helper,
                    "held where it was saved: " + (made[0] + 3) + " → " + at.y,
                    Math.abs(at.y - made[0] - 3) < 0.05);
            Quaternionf now = body.currentBody().rotation(new Quaternionf());
            assertTrue(
                    helper,
                    "turned as it was saved: " + turn[0] + " → " + now,
                    Math.abs(Math.abs(now.dot(turn[0])) - 1) < 1e-4);
            assertTrue(
                    helper,
                    "by one lock, the first one gone",
                    lockAnchors(helper, at).size() == 1);
            helper.succeed();
        });
    }

    /** A script's push moves it; its velocity reads back. */
    @GameTest(template = "empty", batch = BATCH + "_push", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anImpulseMovesIt(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), RigidBodyComponentGameTest::crate);
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = rigidBody(crate);
            body.setEnableGravity(false);
            body.addImpulse(new Vector3f(0, 0, 4), true);
            // what settling on the floor left it moving by is in it too: measured once 4.001
            assertTrue(
                    helper,
                    "a velocity change of 4: " + body.getPhysicsLinearVelocity(),
                    Math.abs(body.getPhysicsLinearVelocity().z - 4) < 1e-2);
        });
        helper.runAfterDelay(13, () -> {
            assertTrue(
                    helper,
                    "and it moved on: " + crate.position(),
                    crate.getZ() > helper.absoluteVec(new Vec3(3.5, 2, 3.5)).z + 1);
            helper.succeed();
        });
    }

    /** Boxes at places no float has exactly, up to nine blocks out: what a turn makes of those differs in the last bits. */
    private static ESObject raft() {
        ESObject root = new ESObject("Raft");
        for (int i = 0; i < 60; i++) {
            ColliderComponent plank = box(0.3f + i * 0.00137f, i % 7 / 3f);
            plank.offset().add((i % 10 - 5) * 1.7331f, 0f, (i / 10 - 3) * 2.1117f);
            root.addComponent(plank);
        }
        root.addComponent(new RigidBodyComponent()).setSimulatePhysics(false);
        return root;
    }

    /** One made large, a plank of it thirty blocks out: what a float loses there is more. */
    private static ESObject largeRaft() {
        ESObject root = new ESObject("Large");
        for (int i = 0; i < 12; i++) {
            ColliderComponent plank = box(0.3f + i * 0.00137f, i % 7 / 3f);
            plank.offset().add(i * 0.2331f + 1.3f, 0f, 0.7117f);
            root.addComponent(plank);
        }
        root.addComponent(new RigidBodyComponent()).setSimulatePhysics(false);
        root.transform().localScale(8f, 8f, 8f);
        return root;
    }

    /**
     * Its shapes are made once and not again as it goes along and turns: each time they are, its clients are sent it
     * anew and whoever stands on it is left behind for a moment.
     */
    @GameTest(template = "empty", batch = BATCH + "_turning", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void turningItsShapesStayAsTheyWereMade(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        StudioEntity raft = carrying(helper, new BlockPos(3, 12, 3), RigidBodyComponentGameTest::raft);
        StudioEntity large = carrying(helper, new BlockPos(3, 40, 3), RigidBodyComponentGameTest::largeRaft);
        int[] made = new int[2];
        helper.runAfterDelay(2, () -> {
            made[0] = rigidBody(raft).currentBody().shapesRevision();
            made[1] = rigidBody(large).currentBody().shapesRevision();
        });
        helper.onEachTick(() -> {
            long tick = helper.getTick();
            if (tick < 3 || tick > 150) {
                return;
            }
            for (StudioEntity one : List.of(raft, large)) {
                one.setPos(one.getX() + 0.0123, one.getY(), one.getZ() - 0.0071);
                rigidBody(one)
                        .owner()
                        .transform()
                        .localRotation(new Quaternionf().rotationYXZ(tick * 0.0331f, tick * 0.0017f, tick * 0.0009f));
                assertTrue(
                        helper,
                        (one == raft ? "" : "the large one is ") + "made once, not again by tick " + tick,
                        rigidBody(one).currentBody().shapesRevision() == made[one == raft ? 0 : 1]);
            }
        });
        helper.runAfterDelay(155, () -> {
            ColliderComponent plank = rigidBody(raft).owner().getComponent(ColliderComponent.class);
            plank.offset().add(0.001f, 0f, 0f);
        });
        helper.runAfterDelay(158, () -> {
            assertTrue(
                    helper,
                    "and again for a millimetre one of them was moved",
                    rigidBody(raft).currentBody().shapesRevision() != made[0]);
            helper.succeed();
        });
    }
}
