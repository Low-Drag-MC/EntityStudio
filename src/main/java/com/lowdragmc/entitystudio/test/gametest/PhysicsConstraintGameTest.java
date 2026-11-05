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

    /** A bob hanging from the world (Component 2, the parent, empty) a block and a half from its pivot. */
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
        joint.setComponents(body, null);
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

    /**
     * A box floating where its entity is — no gravity — held to the world (Component 2 empty) at its middle by a
     * constraint on its own object, set up by {@code setUp}.
     */
    private static ESObject floating(java.util.function.Consumer<PhysicsConstraintComponent> setUp) {
        ESObject root = new ESObject("Float");
        root.addComponent(box(0.25f));
        RigidBodyComponent body = new RigidBodyComponent();
        body.setEnableGravity(false);
        root.addComponent(body);
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        setUp.accept(joint);
        root.addComponent(joint);
        return root;
    }

    private static PhysicsConstraintComponent constraint(StudioEntity entity) {
        return component(root(entity), null, PhysicsConstraintComponent.class);
    }

    /**
     * ⭐ The angular drives (Unreal's): SLERP toward a quarter turn about the twist axis gets there, and Get Current Twist
     * reads it; switched to Twist and Swing with those two off, nothing pulls — the SLERP drive's setter did not pick the
     * mode — until the twist and swing drives are turned on and pull it back.
     */
    @GameTest(template = "empty", batch = BATCH + "_drive", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theAngularDrivesTurnTheChildAndTheAnglesReadIt(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 4, 3), () -> floating(joint -> {
        }));
        // degrees, as Unreal's component gives them
        float quarter = 90;
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "made", joint.joint() != null);
            // ⚠️ both, as Unreal's: the damping acts through the velocity drive (toward no spin) — the position drive alone
            // is a spring without it, and swings about the target (measured: ±70° at 2.5 Hz, still going after two seconds)
            joint.setOrientationDriveSLERP(true);
            joint.setAngularVelocityDriveSLERP(true);
            joint.setAngularOrientationTarget(new Vector3f(90, 0, 0));
        });
        helper.runAfterDelay(43, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "SLERP turned it a quarter about the twist axis: twist " + joint.getCurrentTwist()
                            + ", swings " + joint.getCurrentSwing1() + " / " + joint.getCurrentSwing2(),
                    Math.abs(joint.getCurrentTwist() - quarter) < 6 && Math.abs(joint.getCurrentSwing1()) < 6
                            && Math.abs(joint.getCurrentSwing2()) < 6);
            joint.setAngularDriveMode(com.lowdragmc.entitystudio.core.physics.AngularDriveMode.TWIST_AND_SWING);
            joint.setAngularOrientationTarget(new Vector3f(0, 0, 0));
        });
        helper.runAfterDelay(63, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "nothing pulls in Twist and Swing with its drives off: twist " + joint.getCurrentTwist(),
                    Math.abs(joint.getCurrentTwist() - quarter) < 9);
            joint.setOrientationDriveTwistAndSwing(true, true);
            joint.setAngularVelocityDriveTwistAndSwing(true, true);
        });
        helper.runAfterDelay(103, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "the twist drive pulled it back: twist " + joint.getCurrentTwist(),
                    Math.abs(joint.getCurrentTwist()) < 6);
            helper.succeed();
        });
    }

    /**
     * ⭐ Set Constrained Components given the same two again joins them where they are now (Unreal's: it works the frames
     * out again) — a box let go and moved two blocks is held there, not pulled back to where it was first joined.
     */
    @GameTest(template = "empty", batch = BATCH + "_rejoin", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void joinedAgainItIsHeldWhereItIsNow(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 3, 3), () -> floating(joint -> {
        }));
        Vector3d[] moved = new Vector3d[1];
        // ⚠️ given by a script twice, the same two: the first call alone changes what it holds (references → given)
        helper.runAfterDelay(3, () -> constraint(holder).setConstrainedComponents(
                component(root(holder), null, RigidBodyComponent.class), "", null, ""));
        helper.runAfterDelay(6, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "made", joint.joint() != null);
            joint.breakConstraint();
            RigidBodyComponent rigid = component(root(holder), null, RigidBodyComponent.class);
            var body = rigid.currentBody();
            moved[0] = body.position(new Vector3d()).add(0, 2, 0);
            body.setTransform(moved[0].x, moved[0].y, moved[0].z, body.rotation(new org.joml.Quaternionf()));
            rigid.wakeRigidBody();
        });
        helper.runAfterDelay(9, () -> {
            RigidBodyComponent body = component(root(holder), null, RigidBodyComponent.class);
            constraint(holder).setConstrainedComponents(body, "", null, "");
        });
        helper.runAfterDelay(29, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            Vector3d now = component(root(holder), null, RigidBodyComponent.class).currentBody().position(new Vector3d());
            assertTrue(helper, "joined again, and held where it was put: " + now.distance(moved[0]) + " off",
                    joint.joint() != null && now.distance(moved[0]) < 0.05);
            helper.succeed();
        });
    }

    /**
     * ⭐ A linear velocity drive (Unreal's Set Linear Velocity Drive / Target) moves the child along the parent's X at the
     * target speed — the parent being the world, its frame where the constraint was when it was made.
     */
    @GameTest(template = "empty", batch = BATCH + "_linear", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aLinearVelocityDriveMovesTheChildAlongTheParentsAxis(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 4, 3), () -> floating(joint -> {
            joint.profile().linearXMotion = JointMotion.FREE;
            joint.profile().angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
        }));
        Vector3f[] along = new Vector3f[1];
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "made", joint.joint() != null);
            along[0] = axis(component(root(holder), null, RigidBodyComponent.class), 1, 0, 0);
            joint.setLinearVelocityTarget(new Vector3f(1, 0, 0));
            joint.setLinearVelocityDrive(true, false, false);
        });
        helper.runAfterDelay(13, () -> {
            Vector3f velocity = component(root(holder), null, RigidBodyComponent.class).getPhysicsLinearVelocity();
            assertTrue(helper, "a block a second along the parent's X: " + velocity + " along " + along[0],
                    Math.abs(velocity.dot(along[0]) - 1) < 0.1f
                            && new Vector3f(velocity).sub(new Vector3f(along[0]).mul(velocity.dot(along[0]))).length() < 0.05f);
            helper.succeed();
        });
    }

    /**
     * ⭐ Unreal's order: Component 1 is the child, Component 2 the parent — with Parent Dominates, a shove on the child does
     * not move the parent. (Ours had them the other way round: the parent was dragged along.)
     */
    @GameTest(template = "empty", batch = BATCH + "_order", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void component2IsTheParentParentDominatesLeavesAlone(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Supplier<ESObject> crate = () -> {
            ESObject root = PhysicsAssetExample.crate("Crate");
            ESObject tie = new ESObject("Tie");
            tie.transform().localPosition(1f, 0.5f, 0f);
            tie.addComponent(new PhysicsConstraintComponent());
            root.addChild(tie);
            return root;
        };
        StudioEntity child = carrying(helper, new BlockPos(2, 2, 3), crate);
        StudioEntity parent = carrying(helper, new BlockPos(4, 2, 3), crate);
        Vec3[] parentWas = new Vec3[1];
        helper.runAfterDelay(3, () -> {
            RigidBodyComponent childBody = component(root(child), null, RigidBodyComponent.class);
            RigidBodyComponent parentBody = component(root(parent), null, RigidBodyComponent.class);
            childBody.setEnableGravity(false);
            parentBody.setEnableGravity(false);
            PhysicsConstraintComponent tie = component(root(child), "Tie", PhysicsConstraintComponent.class);
            tie.profile().parentDominates = true;
            tie.profile().angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
            tie.setConstrainedComponents(childBody, "", parentBody, "");
        });
        helper.runAfterDelay(5, () -> {
            PhysicsConstraintComponent tie = component(root(child), "Tie", PhysicsConstraintComponent.class);
            assertTrue(helper, "joined", tie.joint() != null);
            parentWas[0] = parent.position();
            component(root(child), null, RigidBodyComponent.class).addImpulse(new Vector3f(0, 0, 2), true);
        });
        helper.runAfterDelay(20, () -> {
            double moved = parent.position().distanceTo(parentWas[0]);
            assertTrue(helper, "the parent stayed where it was: moved " + moved, moved < 0.02);
            helper.succeed();
        });
    }

    /**
     * ⭐ Set Constraint Reference Position on the world's end (Frame 2, in the level) moves where the joint holds the child
     * at once: the anchor a block higher, the box is pulled up a block. And Get Constrained Components says what it holds.
     */
    @GameTest(template = "empty", batch = BATCH + "_frame", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReferencePositionMovesWhereTheJointHolds(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 3, 3), () -> floating(joint -> {
        }));
        Vector3d[] anchor = new Vector3d[1];
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            RigidBodyComponent body = component(root(holder), null, RigidBodyComponent.class);
            var held = joint.getConstrainedComponents();
            assertTrue(helper, "it holds its body and the world: " + held, held.component1() == body
                    && held.component2() == null);
            // ⚠️ in doubles, as a level position is everywhere a script hands one: floats are a whole block apart out
            // at a game test's eight million blocks (the first version of this test was half a block off)
            anchor[0] = body.currentBody().position(new Vector3d()).add(0, 1, 0);
            joint.setConstraintReferencePosition(PhysicsConstraintComponent.ConstraintFrame.FRAME2, anchor[0]);
        });
        helper.runAfterDelay(23, () -> {
            Vector3d now = component(root(holder), null, RigidBodyComponent.class).currentBody().position(new Vector3d());
            assertTrue(helper, "pulled up a block to the new anchor: " + now.sub(anchor[0], new Vector3d()) + " off",
                    now.distance(anchor[0]) < 0.05);
            helper.succeed();
        });
    }

    /**
     * ⭐ Projection (Unreal's Set Projection Enabled): a child moved two blocks off a joint locked in place is put back on
     * it after the next step; with projection off, the joint alone has not pulled it back by then.
     */
    @GameTest(template = "empty", batch = BATCH + "_projection", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void projectionPutsAChildPulledOffBack(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity projected = carrying(helper, new BlockPos(2, 3, 3), () -> floating(joint -> {
        }));
        StudioEntity left = carrying(helper, new BlockPos(5, 3, 3), () -> floating(joint -> {
        }));
        Vector3d[] anchors = new Vector3d[2];
        helper.runAfterDelay(3, () -> {
            constraint(left).setProjectionEnabled(false);
            assertTrue(helper, "projection on by default (Unreal's), off where it was turned off",
                    constraint(projected).isProjectionEnabled() && !constraint(left).isProjectionEnabled());
            int i = 0;
            for (StudioEntity entity : List.of(projected, left)) {
                // ⚠️ a soft joint, one that lags as a long chain's or a heavy body's does: a stiff one pulls two blocks
                // back by itself within a tick, and there is nothing left to project
                constraint(entity).joint().setConstraintTuning(0.5f, 1f);
                var body = component(root(entity), null, RigidBodyComponent.class).currentBody();
                anchors[i++] = body.position(new Vector3d());
                Vector3d to = body.position(new Vector3d()).add(0, 2, 0);
                body.setTransform(to.x, to.y, to.z, body.rotation(new org.joml.Quaternionf()));
                // ⚠️ awake: a body floating still has gone to sleep, and a sleeping joint is not solved
                component(root(entity), null, RigidBodyComponent.class).wakeRigidBody();
            }
        });
        helper.runAfterDelay(5, () -> {
            double put = component(root(projected), null, RigidBodyComponent.class).currentBody()
                    .position(new Vector3d()).distance(anchors[0]);
            double still = component(root(left), null, RigidBodyComponent.class).currentBody()
                    .position(new Vector3d()).distance(anchors[1]);
            assertTrue(helper, "projected back onto its joint: " + put + " off; the other still " + still + " off",
                    put < 0.06 && still > 0.06);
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
