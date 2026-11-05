package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Physics constraints, and the rest of a rigid body's functions</b> (doc 56 §21.7 #8, 6b-2): the example's lid turns
 * about its hinge alone; a joint to the world holds a pendulum at its length; a breakable one breaks and says so; a script
 * joins two entities' bodies; a radial push reaches every simulating body; and Unreal's setters do what they say. ⚠️ A batch
 * each: the prefab a body is given is the server's one test prefab.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsConstraintGameTest {

    private static final String BATCH = "es_physics_constraint";

    private PhysicsConstraintGameTest() {
    }

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.succeed();
            return false;
        }
        return true;
    }

    private static StudioEntity carrying(GameTestHelper helper, BlockPos at, Supplier<ESObject> prefab) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        PrefabInstance tree = MoverPrefabs.giveBody(entity, prefab);
        assertTrue(helper, "the tree built", tree != null);
        return entity;
    }

    private static ESObject root(StudioEntity entity) {
        return ESEntityRuntime.instance(entity, MoverPrefabs.MOUNT).root();
    }

    private static <T> T component(ESObject root, String object, Class<T> type) {
        ESObject found = object == null ? root : root.findAllByName(object).getFirst();
        return found.getComponent(type);
    }

    private static ColliderComponent box(float half) {
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(half, half, half);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        return box;
    }

    /**
     * Where a point in {@code body}'s frame is in the level, in doubles: ⚠️ a float level matrix is half a block out at a
     * game test's millions of blocks.
     */
    private static Vector3d place(RigidBodyComponent body, float x, float y, float z) {
        com.lowdragmc.minebox3d.physics.Body b = body.currentBody();
        Vector3f local = b.rotation(new org.joml.Quaternionf()).transform(new Vector3f(x, y, z));
        return b.position(new Vector3d()).add(local.x, local.y, local.z);
    }

    private static Vector3f axis(RigidBodyComponent body, float x, float y, float z) {
        return body.currentBody().rotation(new org.joml.Quaternionf()).transform(new Vector3f(x, y, z));
    }

    /**
     * ⭐ The example's barrel with a lid: its hinge made (the references found in the instance), the lid flung open turns
     * about the hinge's edge alone — the edge where the barrel's top edge is, its axis the barrel's.
     */
    @GameTest(template = "empty", batch = BATCH + "_lid", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void theLidTurnsAboutItsHingeAlone(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), () -> PhysicsAssetExample.lidCrate("LidCrate"));
        // ⚠️ each tick, over the whole swing: a lid flung open falls shut again within a fraction of a second, and
        // where it is at one tick says nothing
        float[] widest = {1};
        float[] lowestBarrelUp = {1};
        double[] widestGap = {0};
        float[] offAxis = {1};
        helper.onEachTick(() -> {
            ESObject root = root(crate);
            RigidBodyComponent barrel = component(root, null, RigidBodyComponent.class);
            RigidBodyComponent lid = component(root, "Lid", RigidBodyComponent.class);
            if (barrel == null || lid == null || barrel.currentBody() == null || lid.currentBody() == null) {
                return;
            }
            widestGap[0] = Math.max(widestGap[0],
                    place(lid, 0, -PhysicsAssetExample.LID_HALF, -0.5f).distance(place(barrel, 0, 1, -0.5f)));
            widest[0] = Math.min(widest[0], axis(lid, 0, 1, 0).dot(axis(barrel, 0, 1, 0)));
            offAxis[0] = Math.min(offAxis[0], Math.abs(axis(lid, 1, 0, 0).dot(axis(barrel, 1, 0, 0))));
            lowestBarrelUp[0] = Math.min(lowestBarrelUp[0], axis(barrel, 0, 1, 0).y);
        });
        helper.runAfterDelay(5, () -> {
            ESObject root = root(crate);
            PhysicsConstraintComponent hinge = component(root, "Hinge", PhysicsConstraintComponent.class);
            assertTrue(helper, "the hinge's joint is made, its references found in the instance",
                    hinge != null && hinge.joint() != null && !hinge.isBroken());
            // flicked open as a hand would: its far edge pushed up — ⚠️ not spun about its own middle, which drove its
            // back half into the barrel's top and lost most of it there; and its far edge in its own frame, not the
            // level's: the entity's turn is the tree's
            // ⚠️ the level's gravity is Minecraft's, some three times the Earth's (measured: a flick of 8 at the edge
            // opened it 20°): 16 swings it well past half open
            RigidBodyComponent lid = component(root, "Lid", RigidBodyComponent.class);
            Vector3d edge = place(lid, 0, 0, 0.5f);
            lid.getPhysicsBody().addImpulseAt(axis(component(root, null, RigidBodyComponent.class), 0, 16, 0),
                    edge.x, edge.y, edge.z);
        });
        helper.runAfterDelay(30, () -> {
            assertTrue(helper, "it swung open: up to " + Math.toDegrees(Math.acos(widest[0])) + "° from shut",
                    widest[0] < Math.cos(Math.toRadians(45)));
            assertTrue(helper, "its back edge never left the barrel's: at most " + widestGap[0], widestGap[0] < 0.05);
            assertTrue(helper, "about the hinge's axis only: its X never off the barrel's by more than "
                    + Math.toDegrees(Math.acos(offAxis[0])) + "°", offAxis[0] > 0.99f);
            // knocked over, hard enough for Minecraft's gravity
            RigidBodyComponent barrel = component(root(crate), null, RigidBodyComponent.class);
            barrel.setPhysicsAngularVelocityInDegrees(new Vector3f(0, 0, 900), false);
            barrel.addImpulse(new Vector3f(0, 4, 0), true);
        });
        helper.runAfterDelay(70, () -> {
            assertTrue(helper, "knocked over: its up down to " + lowestBarrelUp[0], lowestBarrelUp[0] < 0.5f);
            assertTrue(helper, "and its lid on its hinge throughout: at most " + widestGap[0], widestGap[0] < 0.05);
            helper.succeed();
        });
    }

    /** A bob hanging from the world (Component 1 empty) a block and a half from its pivot. */
    private static ESObject pendulum(boolean breakable) {
        ESObject root = new ESObject("Pendulum");
        ESObject bob = new ESObject("Bob");
        bob.transform().localPosition(1.5f, 0f, 0f);
        bob.addComponent(box(0.2f));
        RigidBodyComponent body = new RigidBodyComponent();
        bob.addComponent(body);
        root.addChild(bob);
        ESObject pivot = new ESObject("Pivot");
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(null, body);
        joint.profile().twistMotion = JointMotion.FREE;
        joint.profile().swing1Motion = JointMotion.FREE;
        joint.profile().swing2Motion = JointMotion.FREE;
        if (breakable) {
            joint.profile().linearBreakable = true;
            joint.profile().linearBreakThreshold = 1;
        }
        pivot.addComponent(joint);
        root.addChild(pivot);
        return root;
    }

    /** ⭐ Held to the world, the bob swings down and stays a block and a half from the pivot. */
    @GameTest(template = "empty", batch = BATCH + "_pendulum", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aJointToTheWorldHoldsAPendulumAtItsLength(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 6, 3), () -> pendulum(false));
        Vec3 pivot = holder.position();
        double[] lowest = {Double.MAX_VALUE};
        double[] furthest = {0};
        helper.onEachTick(() -> {
            RigidBodyComponent bob = component(root(holder), "Bob", RigidBodyComponent.class);
            if (bob != null && bob.currentBody() != null) {
                Vector3d at = bob.currentBody().position(new Vector3d());
                lowest[0] = Math.min(lowest[0], at.y - pivot.y);
                furthest[0] = Math.max(furthest[0], Math.abs(at.distance(pivot.x, pivot.y, pivot.z) - 1.5));
            }
        });
        // ⚠️ over a swing, not at a tick: where in its swing it is at one depends on how it started
        helper.runAfterDelay(40, () -> {
            assertTrue(helper, "it swung down through the bottom: " + lowest[0], lowest[0] < -1.3);
            assertTrue(helper, "never further than its length allows: off by " + furthest[0], furthest[0] < 0.05);
            helper.succeed();
        });
    }

    /** ⭐ Breakable at a newton, it breaks under the bob's weight: Constraint Broken is heard, and the bob falls. */
    @GameTest(template = "empty", batch = BATCH + "_break", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aBreakableJointBreaksAndSaysSo(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 6, 3), () -> pendulum(true));
        Vec3 pivot = holder.position();
        List<PhysicsConstraintComponent.ConstraintBroken> heard = new ArrayList<>();
        // ⚠️ at once: it breaks in the first step after it is made, which a listener a tick later missed
        PhysicsConstraintComponent.ON_CONSTRAINT_BROKEN.listen(
                component(root(holder), "Pivot", PhysicsConstraintComponent.class), heard::add);
        helper.runAfterDelay(40, () -> {
            PhysicsConstraintComponent joint = component(root(holder), "Pivot", PhysicsConstraintComponent.class);
            assertTrue(helper, "broken, and said so once: " + heard, joint.isBroken() && heard.size() == 1);
            Vector3d bob = component(root(holder), "Bob", RigidBodyComponent.class).currentBody().position(new Vector3d());
            assertTrue(helper, "the bob fell away from the pivot: " + bob.distance(pivot.x, pivot.y, pivot.z),
                    bob.distance(pivot.x, pivot.y, pivot.z) > 2);
            helper.succeed();
        });
    }

    /**
     * ⭐ A script joins two entities' crates (Set Constrained Components); one shoved, the other comes along. And a radial
     * push reaches each simulating body from where it is.
     */
    @GameTest(template = "empty", batch = BATCH + "_script", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aScriptJoinsTwoEntitiesAndARadialPushReachesEach(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Supplier<ESObject> crate = () -> {
            ESObject root = PhysicsAssetExample.crate("Crate");
            ESObject tie = new ESObject("Tie");
            tie.transform().localPosition(0.5f, 0.5f, 0f);
            tie.addComponent(new PhysicsConstraintComponent());
            root.addChild(tie);
            // a block beside the crate's middle; no force while enabled, only Fire Impulse — and nothing living
            // asked for (affectsNonLiving left off): a rigid body is reached anyway (review M5)
            ESObject blast = new ESObject("Blast");
            blast.transform().localPosition(-1f, 0.5f, 0f);
            blast.addComponent(new RadialForceComponent().setRadius(3).setForceStrength(0).setImpulseStrength(4));
            root.addChild(blast);
            return root;
        };
        StudioEntity a = carrying(helper, new BlockPos(2, 2, 3), crate);
        StudioEntity b = carrying(helper, new BlockPos(3, 2, 3), crate);
        StudioEntity loose = carrying(helper, new BlockPos(6, 2, 3), crate);
        double[] apart = new double[1];
        Vec3[] from = new Vec3[2];
        Vec3[] pushedFrom = new Vec3[1];
        Vector3f[] pushedAlong = new Vector3f[1];
        helper.runAfterDelay(3, () -> {
            from[0] = a.position();
            from[1] = b.position();
            RigidBodyComponent bodyA = component(root(a), null, RigidBodyComponent.class);
            RigidBodyComponent bodyB = component(root(b), null, RigidBodyComponent.class);
            // ⚠️ floating: nothing pressing them on the floor, no friction to say how far a shove goes
            bodyA.setEnableGravity(false);
            bodyB.setEnableGravity(false);
            component(root(a), "Tie", PhysicsConstraintComponent.class).setConstrainedComponents(bodyA, "", bodyB, "");
            apart[0] = a.position().distanceTo(b.position());
        });
        helper.runAfterDelay(5, () -> {
            assertTrue(helper, "joined", component(root(a), "Tie", PhysicsConstraintComponent.class).joint() != null);
            component(root(a), null, RigidBodyComponent.class).addImpulse(new Vector3f(0, 0, 2), true);
        });
        helper.runAfterDelay(20, () -> {
            double went = a.getZ() - from[0].z;
            double came = b.getZ() - from[1].z;
            assertTrue(helper, "shoved, it went " + went + " and the other came along " + came,
                    went > 0.3 && came > 0.3);
            assertTrue(helper, "kept as far apart: " + a.position().distanceTo(b.position()) + " / " + apart[0],
                    Math.abs(a.position().distanceTo(b.position()) - apart[0]) < 0.1);
            // the radial push: the loose crate's own Blast, told not to leave its own body alone
            RadialForceComponent blast = component(root(loose), "Blast", RadialForceComponent.class);
            blast.setIgnoreOwningActor(false);
            RigidBodyComponent body = component(root(loose), null, RigidBodyComponent.class);
            // from its centre of mass, half a block over its body's origin at the crate's feet
            com.lowdragmc.minebox3d.physics.Body made = body.currentBody();
            com.lowdragmc.minebox3d.physics.MassData mass = made.massData(new com.lowdragmc.minebox3d.physics.MassData());
            Vector3d centre = made.toWorld(mass.centerX, mass.centerY, mass.centerZ, new Vector3d());
            Vec3 middle = blast.centre();
            Vector3f away = new Vector3f((float) (centre.x - middle.x), (float) (centre.y - middle.y),
                    (float) (centre.z - middle.z)).normalize();
            List<net.minecraft.world.entity.Entity> reached = blast.fireImpulse();
            Vector3f velocity = body.getPhysicsLinearVelocity();
            assertTrue(helper, "Fire Impulse says it reached the crate: " + reached, reached.contains(loose));
            assertTrue(helper, "and sends it away from the middle at 4: " + velocity + " along " + away,
                    new Vector3f(velocity).normalize().dot(away) > 0.99f && Math.abs(velocity.length() - 4) < 0.1f);
            pushedFrom[0] = loose.position();
            pushedAlong[0] = away;
        });
        helper.runAfterDelay(30, () -> {
            Vec3 went = loose.position().subtract(pushedFrom[0]);
            double along = went.x * pushedAlong[0].x + went.z * pushedAlong[0].z;
            assertTrue(helper, "the crate, its entity with it, slid away from the blast: " + went, along > 0.15);
            helper.succeed();
        });
    }

    /** ⭐ Unreal's setters on a rigid body: a mass scale doubles its weight, its angular velocity reads back. */
    @GameTest(template = "empty", batch = BATCH + "_setters", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void unrealsSettersDoWhatTheySay(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), () -> {
            ESObject root = new ESObject("Plain");
            ColliderComponent box = box(0.5f);
            box.offset().set(0f, 0.5f, 0f);
            root.addComponent(box);
            root.addComponent(new RigidBodyComponent());
            return root;
        });
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent body = component(root(crate), null, RigidBodyComponent.class);
            float mass = body.getMass();
            body.setMassScale(2);
            assertTrue(helper, "twice the weight: " + mass + " → " + body.getMass(),
                    Math.abs(body.getMass() - 2 * mass) < 0.01f * mass);
            body.setEnableGravity(false);
            body.setPhysicsAngularVelocityInDegrees(new Vector3f(0, 90, 0), false);
            assertTrue(helper, "turning at 90° a second about Y: " + body.getPhysicsAngularVelocityInDegrees(),
                    Math.abs(body.getPhysicsAngularVelocityInDegrees().y - 90) < 0.5f);
            helper.succeed();
        });
    }
}
