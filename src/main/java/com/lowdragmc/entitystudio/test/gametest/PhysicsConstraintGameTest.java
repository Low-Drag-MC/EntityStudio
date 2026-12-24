package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.MassData;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Physics constraints, and the rest of a rigid body's functions (doc 56 §21.7 #8): the example's lid turns about its
 * hinge alone; a joint to the world holds a pendulum at its length; a breakable one breaks and says so; a script joins
 * two entities' bodies; a radial push reaches every simulating body; and Unreal's setters do what they say. A batch
 * each: the prefab a body is given is the server's one test prefab.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsConstraintGameTest {

    private static final String BATCH = "es_physics_constraint";

    private PhysicsConstraintGameTest() {}

    private static boolean available(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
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
     * Where a point in {@code body}'s frame is in the level, in doubles: a float level matrix is half a block out at a
     * game test's millions of blocks.
     */
    private static Vector3d place(RigidBodyComponent body, float x, float y, float z) {
        Body b = body.currentBody();
        Vector3f local = b.rotation(new Quaternionf()).transform(new Vector3f(x, y, z));
        return b.position(new Vector3d()).add(local.x, local.y, local.z);
    }

    private static Vector3f axis(RigidBodyComponent body, float x, float y, float z) {
        return body.currentBody().rotation(new Quaternionf()).transform(new Vector3f(x, y, z));
    }

    /**
     * The example's barrel with a lid: its hinge made (the references found in the instance), the lid flung open turns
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
        // each tick, over the whole swing: a lid flung open falls shut again within a fraction of a second, and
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
            widestGap[0] = Math.max(
                    widestGap[0],
                    place(lid, 0, -PhysicsAssetExample.LID_HALF, -0.5f).distance(place(barrel, 0, 1, -0.5f)));
            widest[0] = Math.min(widest[0], axis(lid, 0, 1, 0).dot(axis(barrel, 0, 1, 0)));
            offAxis[0] = Math.min(offAxis[0], Math.abs(axis(lid, 1, 0, 0).dot(axis(barrel, 1, 0, 0))));
            lowestBarrelUp[0] = Math.min(lowestBarrelUp[0], axis(barrel, 0, 1, 0).y);
        });
        helper.runAfterDelay(5, () -> {
            ESObject root = root(crate);
            PhysicsConstraintComponent hinge = component(root, "Hinge", PhysicsConstraintComponent.class);
            assertTrue(
                    helper,
                    "the hinge's joint is made, its references found in the instance",
                    hinge != null && hinge.joint() != null && !hinge.isBroken());
            // flicked open as a hand would: its far edge pushed up — not spun about its own middle, which drove its
            // back half into the barrel's top and lost most of it there; and its far edge in its own frame, not the
            // level's: the entity's turn is the tree's.
            // The level's gravity is Minecraft's, some three times the Earth's (measured: a flick of 8 at the edge
            // opened it 20°): 16 swings it well past half open
            RigidBodyComponent lid = component(root, "Lid", RigidBodyComponent.class);
            Vector3d edge = place(lid, 0, 0, 0.5f);
            lid.getPhysicsBody()
                    .addImpulseAt(
                            axis(component(root, null, RigidBodyComponent.class), 0, 16, 0), edge.x, edge.y, edge.z);
        });
        helper.runAfterDelay(30, () -> {
            assertTrue(
                    helper,
                    "it swung open: up to " + Math.toDegrees(Math.acos(widest[0])) + "° from shut",
                    widest[0] < Math.cos(Math.toRadians(45)));
            assertTrue(helper, "its back edge never left the barrel's: at most " + widestGap[0], widestGap[0] < 0.05);
            assertTrue(
                    helper,
                    "about the hinge's axis only: its X never off the barrel's by more than "
                            + Math.toDegrees(Math.acos(offAxis[0])) + "°",
                    offAxis[0] > 0.99f);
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

    /**
     * The barrel's body made only after the lid has fallen into where it was to be — its physics switched off from the
     * start, as a client's copy of the server's root comes some ticks after its own bodies: the lid is joined back on
     * its hinge, where the two were placed, not held where it had fallen to.
     */
    @GameTest(template = "empty", batch = BATCH + "_late_end", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatComesLaterIsJoinedWhereTheTwoWerePlaced(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        // switched off in the prefab: the tree is ticked once as it is given, which would make the barrel's body
        StudioEntity crate = carrying(helper, new BlockPos(3, 2, 3), () -> {
            ESObject prefab = PhysicsAssetExample.lidCrate("LidCrate");
            prefab.getComponent(ColliderComponent.class).setCollisionEnabled(CollisionEnabled.QUERY_ONLY);
            return prefab;
        });
        ColliderComponent shell = component(root(crate), null, ColliderComponent.class);
        double[] lidStart = {Double.NaN};
        helper.onEachTick(() -> {
            RigidBodyComponent lid = component(root(crate), "Lid", RigidBodyComponent.class);
            if (Double.isNaN(lidStart[0]) && lid.currentBody() != null) {
                lidStart[0] = lid.currentBody().position(new Vector3d()).y;
            }
        });
        helper.runAfterDelay(4, () -> {
            ESObject root = root(crate);
            RigidBodyComponent barrel = component(root, null, RigidBodyComponent.class);
            RigidBodyComponent lid = component(root, "Lid", RigidBodyComponent.class);
            PhysicsConstraintComponent hinge = component(root, "Hinge", PhysicsConstraintComponent.class);
            assertTrue(helper, "no barrel body yet", barrel.currentBody() == null);
            assertTrue(helper, "nor a joint", hinge.joint() == null);
            double fell = lidStart[0] - lid.currentBody().position(new Vector3d()).y;
            assertTrue(helper, "the lid fell into where the barrel is to be: " + fell, fell > 0.1);
            shell.setCollisionEnabled(CollisionEnabled.QUERY_AND_PHYSICS);
        });
        helper.runAfterDelay(40, () -> {
            ESObject root = root(crate);
            RigidBodyComponent barrel = component(root, null, RigidBodyComponent.class);
            RigidBodyComponent lid = component(root, "Lid", RigidBodyComponent.class);
            PhysicsConstraintComponent hinge = component(root, "Hinge", PhysicsConstraintComponent.class);
            assertTrue(
                    helper,
                    "the barrel's body made, and the joint",
                    barrel.currentBody() != null && hinge.joint() != null);
            double gap = place(lid, 0, -PhysicsAssetExample.LID_HALF, -0.5f).distance(place(barrel, 0, 1, -0.5f));
            assertTrue(helper, "the lid's back edge on the barrel's: " + gap, gap < 0.05);
            float shut = axis(lid, 0, 1, 0).dot(axis(barrel, 0, 1, 0));
            assertTrue(
                    helper,
                    "and the lid shut on it: " + Math.toDegrees(Math.acos(Math.min(1, shut))) + "°",
                    shut > 0.98f);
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

    /** Held to the world, the bob swings down and stays a block and a half from the pivot. */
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
        // over a swing, not at a tick: where in its swing it is at one depends on how it started
        helper.runAfterDelay(40, () -> {
            assertTrue(helper, "it swung down through the bottom: " + lowest[0], lowest[0] < -1.3);
            assertTrue(helper, "never further than its length allows: off by " + furthest[0], furthest[0] < 0.05);
            helper.succeed();
        });
    }

    /** A bob held to the world a block and a half out, every way locked; Frame 2 turned by {@code offsetZ} degrees. */
    private static ESObject lockedBob(float offsetZ) {
        ESObject root = new ESObject("Locked");
        ESObject bob = new ESObject("Bob");
        bob.transform().localPosition(1.5f, 0f, 0f);
        bob.addComponent(box(0.2f));
        RigidBodyComponent body = new RigidBodyComponent();
        bob.addComponent(body);
        root.addChild(bob);
        ESObject pivot = new ESObject("Pivot");
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        joint.profile().twistMotion = JointMotion.LOCKED;
        joint.profile().swing1Motion = JointMotion.LOCKED;
        joint.profile().swing2Motion = JointMotion.LOCKED;
        joint.angularRotationOffset().set(0, 0, offsetZ);
        pivot.addComponent(joint);
        root.addChild(pivot);
        return root;
    }

    /**
     * Unreal's Angular Rotation Offset: Frame 2 turned from the component's own frame, what the joint holds the child to
     * is turned with it — a bob locked every way is held turned the offset about the pivot from one with none, at its
     * length, in the plane the offset turns in.
     */
    @GameTest(template = "empty", batch = BATCH + "_rotation_offset", timeoutTicks = 80)
    @PrefixGameTestTemplate(false)
    public static void anAngularRotationOffsetTurnsWhereTheJointHolds(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity plain = carrying(helper, new BlockPos(2, 6, 2), () -> lockedBob(0));
        StudioEntity turned = carrying(helper, new BlockPos(2, 6, 6), () -> lockedBob(60));
        helper.runAfterDelay(40, () -> {
            Vector3d plainArm = arm(plain), turnedArm = arm(turned);
            assertTrue(helper, "both held", plainArm != null && turnedArm != null);
            double angle = Math.toDegrees(plainArm.angle(turnedArm));
            assertTrue(helper, "held turned 60° from the one with none: " + angle, Math.abs(angle - 60) < 4);
            assertTrue(
                    helper,
                    "each at its length: " + plainArm.length() + ", " + turnedArm.length(),
                    Math.abs(plainArm.length() - 1.5) < 0.05 && Math.abs(turnedArm.length() - 1.5) < 0.05);
            assertTrue(helper, "turned about Z: still in the plane " + turnedArm, Math.abs(turnedArm.z) < 0.05);
            helper.succeed();
        });
    }

    /** From the pivot to the bob, or null before it is held. */
    @Nullable
    private static Vector3d arm(StudioEntity holder) {
        RigidBodyComponent bob = component(root(holder), "Bob", RigidBodyComponent.class);
        if (bob == null || bob.currentBody() == null) {
            return null;
        }
        Vec3 pivot = holder.position();
        return bob.currentBody().position(new Vector3d()).sub(pivot.x, pivot.y, pivot.z);
    }

    /** A bob free to turn, its linear limit half a block from the pivot; the pivot object twice the size. */
    private static ESObject slidingBob(boolean scaleLimits) {
        ESObject root = new ESObject("Sliding");
        ESObject bob = new ESObject("Bob");
        bob.addComponent(box(0.1f));
        RigidBodyComponent body = new RigidBodyComponent();
        bob.addComponent(body);
        root.addChild(bob);
        ESObject pivot = new ESObject("Pivot");
        pivot.transform().localScale(2, 2, 2);
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        joint.profile().linearMotion(JointMotion.LIMITED);
        joint.profile().linearLimit = 0.5f;
        joint.profile().twistMotion = JointMotion.FREE;
        joint.profile().swing1Motion = JointMotion.FREE;
        joint.profile().swing2Motion = JointMotion.FREE;
        joint.setScaleLinearLimits(scaleLimits);
        pivot.addComponent(joint);
        root.addChild(pivot);
        return root;
    }

    /**
     * Unreal's Scale Linear Limits, on by default: on a component twice the size, a bob hanging on its linear limit hangs
     * a block down, twice the half block it says; turned off, the half block.
     */
    @GameTest(template = "empty", batch = BATCH + "_scaled_limit", timeoutTicks = 80)
    @PrefixGameTestTemplate(false)
    public static void aComponentTwiceTheSizeHasTwiceItsLinearLimit(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity scaled = carrying(helper, new BlockPos(2, 6, 2), () -> slidingBob(true));
        StudioEntity asSaid = carrying(helper, new BlockPos(2, 6, 6), () -> slidingBob(false));
        helper.runAfterDelay(40, () -> {
            Vector3d scaledArm = arm(scaled), asSaidArm = arm(asSaid);
            assertTrue(helper, "both held", scaledArm != null && asSaidArm != null);
            assertTrue(helper, "scaled: hangs a block down, " + scaledArm, scaledArm.y < -0.95 && scaledArm.y > -1.05);
            assertTrue(
                    helper,
                    "not scaled: hangs half a block down, " + asSaidArm,
                    asSaidArm.y < -0.45 && asSaidArm.y > -0.55);
            helper.succeed();
        });
    }

    private static final String STILL = "estest:still";
    private static final String HUMANOID = "estest:block_humanoid";

    /** A block humanoid standing still, its physics asset's, and a weight under its right arm tied to the arm's body. */
    private static ESObject weightOnAnArm() {
        ESObject root = new ESObject("Humanoid");
        AnimationComponent rig = new AnimationComponent();
        rig.setClip(AssetRef.of(STILL));
        rig.setSkeleton(AssetRef.of(HUMANOID));
        rig.setPhysicsAssetRef(AssetRef.of(HUMANOID));
        root.addComponent(rig);
        // the arm's block is x -0.5 to -0.25, y 0.75 to 1.5: the weight a little under it
        ESObject weight = new ESObject("Weight");
        weight.transform().localPosition(-0.375f, 0.4f, 0f);
        weight.addComponent(box(0.1f));
        RigidBodyComponent body = new RigidBodyComponent();
        weight.addComponent(body);
        root.addChild(weight);
        ESObject tie = new ESObject("Tie");
        tie.transform().localPosition(-0.375f, 0.6f, 0f);
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        tie.addComponent(joint);
        root.addChild(tie);
        joint.setEnds(body, "", rig, "rightArm");
        return root;
    }

    /**
     * Component 2 a pose source and Constraint Bone 2 its right arm, set as the Inspector sets them — no script, and
     * nothing having asked for the humanoid's bodies: they are made for the joint, as a skeletal mesh's always are in
     * Unreal, and the weight hangs from the arm's body where it was, not on the floor.
     */
    @GameTest(template = "empty", batch = BATCH + "_bone", timeoutTicks = 120)
    @PrefixGameTestTemplate(false)
    public static void aReferenceToAPoseSourcesBoneHoldsAWeightThere(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PoseSourcePhysicsGameTest.assetOf(model);
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.CLIP,
                        ref -> STILL.equals(ref) ? ESGameTestHelpers.constX(STILL, "root", 0f, 1f, true) : null))
                .source(AssetSource.of(ESAssetKinds.SKELETON, ref -> HUMANOID.equals(ref) ? model.skeleton() : null))
                .source(AssetSource.of(ESAssetKinds.PHYSICS_ASSET, ref -> HUMANOID.equals(ref) ? asset : null))
                .build();
        StudioEntity holder = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        PrefabInstance tree = MoverPrefabs.giveBody(
                holder, ESMountFlags.CONTROL_ONLY, library, PhysicsConstraintGameTest::weightOnAnArm);
        assertTrue(helper, "the tree built", tree != null);
        // a server poses nothing of its own (doc 56 §20), and bodies on bones are only where there is a pose: given
        // one here as a script's Play gives it
        component(root(holder), null, AnimationComponent.class).play();
        double floor = holder.getY();
        double[] lowest = {Double.MAX_VALUE};
        double[] widest = {0};
        helper.onEachTick(() -> {
            PhysicsConstraintComponent tie = component(root(holder), "Tie", PhysicsConstraintComponent.class);
            RigidBodyComponent weight = component(root(holder), "Weight", RigidBodyComponent.class);
            if (tie.joint() != null && weight.currentBody() != null) {
                lowest[0] = Math.min(lowest[0], weight.currentBody().position(new Vector3d()).y - floor);
                widest[0] = Math.max(widest[0], gap(tie));
            }
        });
        helper.runAfterDelay(40, () -> {
            PhysicsConstraintComponent tie = component(root(holder), "Tie", PhysicsConstraintComponent.class);
            AnimationComponent rig = component(root(holder), null, AnimationComponent.class);
            // before asking for the arm's body, which makes them
            assertTrue(
                    helper,
                    "the humanoid's bodies were made for it",
                    rig.physics().instance() != null);
            var arm = rig.physics().bodyOfBone("rightArm");
            assertTrue(
                    helper,
                    "and its joint holds the arm's body, as Component 2",
                    arm != null && tie.joint() != null && tie.joint().bodyA() == arm);
            assertTrue(
                    helper,
                    "its bone read back as set",
                    "rightArm".equals(tie.getConstrainedComponents().boneName2()));
            assertTrue(helper, "the weight hung there, never down on the floor: lowest " + lowest[0], lowest[0] > 0.25);
            assertTrue(helper, "held at the tie throughout: at most " + widest[0] + " apart", widest[0] < 0.05);
            helper.succeed();
        });
    }

    /** Breakable at a newton, it breaks under the bob's weight: Constraint Broken is heard, and the bob falls. */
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
        // at once: it breaks in the first step after it is made, which a listener a tick later missed
        PhysicsConstraintComponent.ON_CONSTRAINT_BROKEN.listen(
                component(root(holder), "Pivot", PhysicsConstraintComponent.class), heard::add);
        helper.runAfterDelay(40, () -> {
            PhysicsConstraintComponent joint = component(root(holder), "Pivot", PhysicsConstraintComponent.class);
            assertTrue(helper, "broken, and said so once: " + heard, joint.isBroken() && heard.size() == 1);
            Vector3d bob = component(root(holder), "Bob", RigidBodyComponent.class)
                    .currentBody()
                    .position(new Vector3d());
            assertTrue(
                    helper,
                    "the bob fell away from the pivot: " + bob.distance(pivot.x, pivot.y, pivot.z),
                    bob.distance(pivot.x, pivot.y, pivot.z) > 2);
            helper.succeed();
        });
    }

    /**
     * A script joins two entities' crates (Set Constrained Components); one shoved, the other comes along. And a radial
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
            // asked for (affectsNonLiving left off): a rigid body is reached anyway
            ESObject blast = new ESObject("Blast");
            blast.transform().localPosition(-1f, 0.5f, 0f);
            blast.addComponent(
                    new RadialForceComponent().setRadius(3).setForceStrength(0).setImpulseStrength(4));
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
            // floating: nothing pressing them on the floor, no friction to say how far a shove goes
            bodyA.setEnableGravity(false);
            bodyB.setEnableGravity(false);
            component(root(a), "Tie", PhysicsConstraintComponent.class).setConstrainedComponents(bodyA, "", bodyB, "");
            apart[0] = a.position().distanceTo(b.position());
        });
        helper.runAfterDelay(5, () -> {
            assertTrue(
                    helper,
                    "joined",
                    component(root(a), "Tie", PhysicsConstraintComponent.class).joint() != null);
            component(root(a), null, RigidBodyComponent.class).addImpulse(new Vector3f(0, 0, 2), true);
        });
        helper.runAfterDelay(20, () -> {
            double went = a.getZ() - from[0].z;
            double came = b.getZ() - from[1].z;
            assertTrue(
                    helper, "shoved, it went " + went + " and the other came along " + came, went > 0.3 && came > 0.3);
            assertTrue(
                    helper,
                    "kept as far apart: " + a.position().distanceTo(b.position()) + " / " + apart[0],
                    Math.abs(a.position().distanceTo(b.position()) - apart[0]) < 0.1);
            // the radial push: the loose crate's own Blast, told not to leave its own body alone
            RadialForceComponent blast = component(root(loose), "Blast", RadialForceComponent.class);
            blast.setIgnoreOwningActor(false);
            RigidBodyComponent body = component(root(loose), null, RigidBodyComponent.class);
            // from its centre of mass, half a block over its body's origin at the crate's feet
            Body made = body.currentBody();
            MassData mass = made.massData(new MassData());
            Vector3d centre = made.toWorld(mass.centerX, mass.centerY, mass.centerZ, new Vector3d());
            Vec3 middle = blast.centre();
            Vector3f away = new Vector3f(
                            (float) (centre.x - middle.x), (float) (centre.y - middle.y), (float) (centre.z - middle.z))
                    .normalize();
            List<Entity> reached = blast.fireImpulse();
            Vector3f velocity = body.getPhysicsLinearVelocity();
            assertTrue(helper, "Fire Impulse says it reached the crate: " + reached, reached.contains(loose));
            assertTrue(
                    helper,
                    "and sends it away from the middle at 4: " + velocity + " along " + away,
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
    private static ESObject floating(Consumer<PhysicsConstraintComponent> setUp) {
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
     * The angular drives (Unreal's): SLERP toward a quarter turn about the twist axis gets there, and Get Current Twist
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
        StudioEntity holder = carrying(helper, new BlockPos(3, 4, 3), () -> floating(joint -> {}));
        // degrees, as Unreal's component gives them
        float quarter = 90;
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "made", joint.joint() != null);
            // both, as Unreal's: the damping acts through the velocity drive (toward no spin) — the position drive
            // alone is a spring without it, and swings about the target (measured: ±70° at 2.5 Hz, still going after
            // two seconds)
            joint.setOrientationDriveSLERP(true);
            joint.setAngularVelocityDriveSLERP(true);
            joint.setAngularOrientationTarget(new Vector3f(90, 0, 0));
        });
        helper.runAfterDelay(43, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(
                    helper,
                    "SLERP turned it a quarter about the twist axis: twist " + joint.getCurrentTwist() + ", swings "
                            + joint.getCurrentSwing1() + " / " + joint.getCurrentSwing2(),
                    Math.abs(joint.getCurrentTwist() - quarter) < 6
                            && Math.abs(joint.getCurrentSwing1()) < 6
                            && Math.abs(joint.getCurrentSwing2()) < 6);
            joint.setAngularDriveMode(AngularDriveMode.TWIST_AND_SWING);
            joint.setAngularOrientationTarget(new Vector3f(0, 0, 0));
        });
        helper.runAfterDelay(63, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(
                    helper,
                    "nothing pulls in Twist and Swing with its drives off: twist " + joint.getCurrentTwist(),
                    Math.abs(joint.getCurrentTwist() - quarter) < 9);
            joint.setOrientationDriveTwistAndSwing(true, true);
            joint.setAngularVelocityDriveTwistAndSwing(true, true);
        });
        helper.runAfterDelay(103, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(
                    helper,
                    "the twist drive pulled it back: twist " + joint.getCurrentTwist(),
                    Math.abs(joint.getCurrentTwist()) < 6);
            helper.succeed();
        });
    }

    /**
     * Set Constrained Components given the same two again joins them where they are now (Unreal's: it works the frames
     * out again) — a box let go and moved two blocks is held there, not pulled back to where it was first joined.
     */
    @GameTest(template = "empty", batch = BATCH + "_rejoin", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void joinedAgainItIsHeldWhereItIsNow(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 3, 3), () -> floating(joint -> {}));
        Vector3d[] moved = new Vector3d[1];
        // given by a script twice, the same two: the first call alone changes what it holds (references → given)
        helper.runAfterDelay(3, () -> constraint(holder)
                .setConstrainedComponents(component(root(holder), null, RigidBodyComponent.class), "", null, ""));
        helper.runAfterDelay(6, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            assertTrue(helper, "made", joint.joint() != null);
            joint.breakConstraint();
            RigidBodyComponent rigid = component(root(holder), null, RigidBodyComponent.class);
            var body = rigid.currentBody();
            moved[0] = body.position(new Vector3d()).add(0, 2, 0);
            body.setTransform(moved[0].x, moved[0].y, moved[0].z, body.rotation(new Quaternionf()));
            rigid.wakeRigidBody();
        });
        helper.runAfterDelay(9, () -> {
            RigidBodyComponent body = component(root(holder), null, RigidBodyComponent.class);
            constraint(holder).setConstrainedComponents(body, "", null, "");
        });
        helper.runAfterDelay(29, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            Vector3d now = component(root(holder), null, RigidBodyComponent.class)
                    .currentBody()
                    .position(new Vector3d());
            assertTrue(
                    helper,
                    "joined again, and held where it was put: " + now.distance(moved[0]) + " off",
                    joint.joint() != null && now.distance(moved[0]) < 0.05);
            helper.succeed();
        });
    }

    /**
     * A linear velocity drive (Unreal's Set Linear Velocity Drive / Target) moves the child along the parent's X at the
     * target speed — the parent being the world, its frame where the constraint was when it was made.
     */
    @GameTest(template = "empty", batch = BATCH + "_linear", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aLinearVelocityDriveMovesTheChildAlongTheParentsAxis(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(
                helper,
                new BlockPos(3, 4, 3),
                () -> floating(joint -> {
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
            Vector3f velocity =
                    component(root(holder), null, RigidBodyComponent.class).getPhysicsLinearVelocity();
            assertTrue(
                    helper,
                    "a block a second along the parent's X: " + velocity + " along " + along[0],
                    Math.abs(velocity.dot(along[0]) - 1) < 0.1f
                            && new Vector3f(velocity)
                                            .sub(new Vector3f(along[0]).mul(velocity.dot(along[0])))
                                            .length()
                                    < 0.05f);
            helper.succeed();
        });
    }

    /**
     * Unreal's order: Component 1 is the child, Component 2 the parent — with Parent Dominates, a shove on the child does
     * not move the parent. (Ours once had them the other way round: the parent was dragged along.)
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
            Vec3 moved = parent.position().subtract(parentWas[0]);
            // the way of the shove: put down only ticks ago, it may still settle a little otherwise
            assertTrue(helper, "the parent stayed where it was: moved " + moved, Math.abs(moved.z) < 0.02);
            helper.succeed();
        });
    }

    /**
     * Set Constraint Reference Position on the world's end (Frame 2, in the level) moves where the joint holds the child
     * at once: the anchor a block higher, the box is pulled up a block. And Get Constrained Components says what it holds.
     */
    @GameTest(template = "empty", batch = BATCH + "_frame", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReferencePositionMovesWhereTheJointHolds(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity holder = carrying(helper, new BlockPos(3, 3, 3), () -> floating(joint -> {}));
        Vector3d[] anchor = new Vector3d[1];
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = constraint(holder);
            RigidBodyComponent body = component(root(holder), null, RigidBodyComponent.class);
            var held = joint.getConstrainedComponents();
            assertTrue(
                    helper,
                    "it holds its body and the world: " + held,
                    held.component1() == body && held.component2() == null);
            // in doubles, as a level position is everywhere a script hands one: floats are a whole block apart out
            // at a game test's eight million blocks (this test was once half a block off)
            anchor[0] = body.currentBody().position(new Vector3d()).add(0, 1, 0);
            joint.setConstraintReferencePosition(PhysicsConstraintComponent.ConstraintFrame.FRAME2, anchor[0]);
        });
        helper.runAfterDelay(23, () -> {
            Vector3d now = component(root(holder), null, RigidBodyComponent.class)
                    .currentBody()
                    .position(new Vector3d());
            assertTrue(
                    helper,
                    "pulled up a block to the new anchor: " + now.sub(anchor[0], new Vector3d()) + " off",
                    now.distance(anchor[0]) < 0.05);
            helper.succeed();
        });
    }

    /**
     * Projection (Unreal's Set Projection Enabled): a child moved two blocks off a joint locked in place is put back on
     * it after the next step; with projection off, the joint alone has not pulled it back by then.
     */
    @GameTest(template = "empty", batch = BATCH + "_projection", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void projectionPutsAChildPulledOffBack(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity projected = carrying(helper, new BlockPos(2, 3, 3), () -> floating(joint -> {}));
        StudioEntity left = carrying(helper, new BlockPos(5, 3, 3), () -> floating(joint -> {}));
        Vector3d[] anchors = new Vector3d[2];
        helper.runAfterDelay(3, () -> {
            constraint(left).setProjectionEnabled(false);
            assertTrue(
                    helper,
                    "projection on by default (Unreal's), off where it was turned off",
                    constraint(projected).isProjectionEnabled()
                            && !constraint(left).isProjectionEnabled());
            int i = 0;
            for (StudioEntity entity : List.of(projected, left)) {
                // a soft joint, one that lags as a long chain's or a heavy body's does: a stiff one pulls two blocks
                // back by itself within a tick, and there is nothing left to project
                constraint(entity).joint().setConstraintTuning(0.5f, 1f);
                var body =
                        component(root(entity), null, RigidBodyComponent.class).currentBody();
                anchors[i++] = body.position(new Vector3d());
                Vector3d to = body.position(new Vector3d()).add(0, 2, 0);
                body.setTransform(to.x, to.y, to.z, body.rotation(new Quaternionf()));
                // awake: a body floating still has gone to sleep, and a sleeping joint is not solved
                component(root(entity), null, RigidBodyComponent.class).wakeRigidBody();
            }
        });
        helper.runAfterDelay(5, () -> {
            double put = component(root(projected), null, RigidBodyComponent.class)
                    .currentBody()
                    .position(new Vector3d())
                    .distance(anchors[0]);
            double still = component(root(left), null, RigidBodyComponent.class)
                    .currentBody()
                    .position(new Vector3d())
                    .distance(anchors[1]);
            assertTrue(
                    helper,
                    "projected back onto its joint: " + put + " off; the other still " + still + " off",
                    put < 0.06 && still > 0.06);
            helper.succeed();
        });
    }

    /**
     * A box held to the world at a Pivot object a block above its middle — so its joint has a length, which a linear
     * plasticity's threshold is a share of — no gravity unless {@code falls}.
     */
    private static ESObject hung(boolean falls, Consumer<PhysicsConstraintComponent> setUp) {
        ESObject root = new ESObject("Hung");
        root.addComponent(box(0.25f));
        RigidBodyComponent body = new RigidBodyComponent();
        body.setEnableGravity(falls);
        root.addComponent(body);
        ESObject pivot = new ESObject("Pivot");
        pivot.transform().localPosition(0f, 1f, 0f);
        PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
        joint.setComponents(body, null);
        setUp.accept(joint);
        pivot.addComponent(joint);
        root.addChild(pivot);
        return root;
    }

    /**
     * Angular plasticity (Unreal's): spun hard against its SLERP drive, a joint that may stay bent keeps much of the
     * turn, and says so (On Plastic Deformation); the same joint without it is pulled back to where it was.
     */
    @GameTest(template = "empty", batch = BATCH + "_plastic_angular", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void bentPastItsThresholdAJointStaysBent(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Consumer<PhysicsConstraintComponent> drive = joint -> {
            joint.profile().slerpDrive.positionDrive = true;
            joint.profile().slerpDrive.velocityDrive = true;
        };
        StudioEntity bends = carrying(
                helper,
                new BlockPos(2, 3, 3),
                () -> floating(joint -> {
                    drive.accept(joint);
                    joint.setAngularPlasticity(true, 10);
                }));
        StudioEntity springs = carrying(helper, new BlockPos(5, 3, 3), () -> floating(drive));
        List<PhysicsConstraintComponent.PlasticDeformation> heard = new ArrayList<>();
        PhysicsConstraintComponent.ON_PLASTIC_DEFORMATION.listen(constraint(bends), heard::add);
        helper.runAfterDelay(3, () -> {
            for (StudioEntity entity : List.of(bends, springs)) {
                RigidBodyComponent body = component(root(entity), null, RigidBodyComponent.class);
                // about the joint's twist axis, hard: the drive alone turns it back within some fifty degrees
                body.setPhysicsAngularVelocityInDegrees(axis(body, 1, 0, 0).mul(1800), false);
            }
        });
        helper.runAfterDelay(43, () -> {
            float kept = constraint(bends).getCurrentTwist();
            float back = constraint(springs).getCurrentTwist();
            assertTrue(
                    helper,
                    "the plastic joint stayed bent (" + kept + "°), the other came back (" + back + "°)",
                    Math.abs(kept) > 15 && Math.abs(back) < 5);
            assertTrue(helper, "and said so: " + heard.size(), !heard.isEmpty());
            helper.succeed();
        });
    }

    /**
     * Linear plasticity, Free (Unreal's): shoved along a joint free on X with a position drive just hard enough to pass a
     * tenth of the joint's length once, the target follows it there and it stays about that far along; without it the drive
     * pulls it back. Shoved hard it flows (the target reset every time it passes the threshold again — 7.5 blocks at
     * 10 a second): that is plasticity, not a fault.
     */
    @GameTest(template = "empty", batch = BATCH + "_plastic_linear", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void pulledPastItsThresholdAJointStaysStretched(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        Consumer<PhysicsConstraintComponent> slide = joint -> {
            joint.profile().linearXMotion = JointMotion.FREE;
            joint.profile().angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
            joint.profile().linearDriveX.positionDrive = true;
            joint.profile().linearDriveX.velocityDrive = true;
        };
        StudioEntity stretches = carrying(
                helper,
                new BlockPos(2, 3, 3),
                () -> hung(false, joint -> {
                    slide.accept(joint);
                    joint.setLinearPlasticity(true, 0.1f, ConstraintProfile.PlasticityType.FREE);
                }));
        StudioEntity springs = carrying(helper, new BlockPos(5, 3, 3), () -> hung(false, slide));
        Vector3d[] from = new Vector3d[2];
        Vector3f[] along = new Vector3f[1];
        helper.runAfterDelay(3, () -> {
            int i = 0;
            for (StudioEntity entity : List.of(stretches, springs)) {
                RigidBodyComponent body = component(root(entity), null, RigidBodyComponent.class);
                PhysicsConstraintComponent joint = component(root(entity), "Pivot", PhysicsConstraintComponent.class);
                assertTrue(helper, "joined", joint.joint() != null);
                // in physical units from its mass: 2 Hz, no swing past. In frequency units (acceleration mode) the
                // drive is scaled by the mass felt at the joint, a block above a small box's middle — mostly its
                // resistance to turning — and was measured a 0.4 Hz spring that swung 1.5 blocks out
                float mass = body.getMass();
                float omega = (float) (2 * Math.PI * 2);
                joint.setLinearDriveParams(SpringSetting.physical(mass * omega * omega, 2 * mass * omega), 0);
                from[i++] = body.currentBody().position(new Vector3d());
                along[0] = axis(body, 1, 0, 0);
                // 5 a second against a 2 Hz drive: some 0.15 out at most, past the threshold (0.1 of the block's
                // length) once
                body.addImpulse(new Vector3f(along[0]).mul(5), true);
            }
        });
        helper.runAfterDelay(43, () -> {
            double[] went = new double[2];
            int i = 0;
            for (StudioEntity entity : List.of(stretches, springs)) {
                Vector3d now = component(root(entity), null, RigidBodyComponent.class)
                        .currentBody()
                        .position(new Vector3d());
                went[i] = (now.x - from[i].x) * along[0].x
                        + (now.y - from[i].y) * along[0].y
                        + (now.z - from[i].z) * along[0].z;
                i++;
            }
            assertTrue(
                    helper,
                    "the plastic joint stayed stretched (" + went[0] + "), the other came back (" + went[1] + ")",
                    went[0] > 0.05 && went[0] < 0.2 && Math.abs(went[1]) < 0.03);
            helper.succeed();
        });
    }

    /**
     * Projection's semi-physical part (Unreal's Set Projection Params): a box hanging from a soft joint sags under its
     * weight; with the linear alpha at 1 it is put back on the joint each tick, at 0 (ours by default) it sags. The
     * tolerance set out of reach, so no teleport does it instead.
     */
    @GameTest(template = "empty", batch = BATCH + "_projection_alpha", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void theLinearAlphaTakesBackWhatASoftJointLets(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity held = carrying(helper, new BlockPos(2, 4, 3), () -> hung(true, joint -> {}));
        StudioEntity sags = carrying(helper, new BlockPos(5, 4, 3), () -> hung(true, joint -> {}));
        helper.runAfterDelay(3, () -> {
            for (StudioEntity entity : List.of(held, sags)) {
                PhysicsConstraintComponent joint = component(root(entity), "Pivot", PhysicsConstraintComponent.class);
                assertTrue(helper, "joined", joint.joint() != null);
                // a soft joint: one hertz, under Minecraft's gravity it lets the box down some 0.8 of a block
                joint.joint().setConstraintTuning(1, 1);
                joint.joint().wakeBodies();
            }
            component(root(held), "Pivot", PhysicsConstraintComponent.class).setProjectionParams(1, 0, 10, 180);
            component(root(sags), "Pivot", PhysicsConstraintComponent.class).setProjectionParams(0, 0, 10, 180);
        });
        helper.runAfterDelay(33, () -> {
            double put = gap(component(root(held), "Pivot", PhysicsConstraintComponent.class));
            double sagged = gap(component(root(sags), "Pivot", PhysicsConstraintComponent.class));
            assertTrue(
                    helper,
                    "alpha 1 held it on its joint (" + put + " off), alpha 0 let it sag (" + sagged + ")",
                    put < 0.01 && sagged > 0.1);
            helper.succeed();
        });
    }

    /** How far the joint's two anchors are apart now, in the level. */
    private static double gap(PhysicsConstraintComponent constraint) {
        var joint = constraint.joint();
        Vector3f a = joint.localPositionA(new Vector3f());
        Vector3f b = joint.localPositionB(new Vector3f());
        return joint.bodyA()
                .toWorld(a.x, a.y, a.z, new Vector3d())
                .distance(joint.bodyB().toWorld(b.x, b.y, b.z, new Vector3d()));
    }

    /**
     * An angular velocity drive (Unreal's Set Angular Velocity Drive SLERP / Target, revolutions a second) turns the child
     * a quarter turn a second about the twist axis; a box hanging from its joint pulls on it with its weight, as Get
     * Constraint Force reads.
     */
    @GameTest(template = "empty", batch = BATCH + "_velocity", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aVelocityDriveTurnsItAndItsForceIsRead(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity spun = carrying(helper, new BlockPos(2, 4, 3), () -> floating(joint -> {}));
        StudioEntity hangs = carrying(helper, new BlockPos(5, 5, 3), () -> hung(true, joint -> {}));
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = constraint(spun);
            assertTrue(helper, "made", joint.joint() != null);
            joint.setAngularVelocityDriveSLERP(true);
            joint.setAngularVelocityTarget(new Vector3f(0.25f, 0, 0));
        });
        helper.runAfterDelay(23, () -> {
            RigidBodyComponent body = component(root(spun), null, RigidBodyComponent.class);
            float about = body.getPhysicsAngularVelocityInDegrees().dot(axis(body, 1, 0, 0));
            assertTrue(
                    helper,
                    "a quarter turn a second about the twist axis: " + about,
                    Math.abs(Math.abs(about) - 90) < 9);
            RigidBodyComponent box = component(root(hangs), null, RigidBodyComponent.class);
            Vector3f force = component(root(hangs), "Pivot", PhysicsConstraintComponent.class)
                    .getConstraintForce()
                    .linearForce();
            assertTrue(
                    helper,
                    "holding up the box's weight, " + box.getMass() + " kg: " + force,
                    force.length() > box.getMass() * 9 && Math.abs(force.y) > 0.9f * force.length());
            helper.succeed();
        });
    }

    /**
     * Set on a running joint (Unreal's setters): a twist limit of 30° holds a child spun hard; with its twist locked and
     * breakable at a newton-metre, the same spin breaks it, and says so.
     */
    @GameTest(template = "empty", batch = BATCH + "_limits", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aLimitSetOnARunningJointHoldsAndAnAngularBreakBreaks(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity limited = carrying(helper, new BlockPos(2, 4, 3), () -> floating(joint -> {}));
        StudioEntity breaks = carrying(helper, new BlockPos(5, 4, 3), () -> floating(joint -> {}));
        List<PhysicsConstraintComponent.ConstraintBroken> heard = new ArrayList<>();
        float[] widest = {0};
        helper.onEachTick(() -> {
            PhysicsConstraintComponent joint = constraint(limited);
            if (joint != null && joint.joint() != null) {
                widest[0] = Math.max(widest[0], Math.abs(joint.getCurrentTwist()));
            }
        });
        helper.runAfterDelay(3, () -> {
            constraint(limited).setAngularTwistLimit(JointMotion.LIMITED, 30);
            constraint(breaks).setAngularTwistLimit(JointMotion.LOCKED, 0);
            constraint(breaks).setAngularBreakable(true, 1);
            PhysicsConstraintComponent.ON_CONSTRAINT_BROKEN.listen(constraint(breaks), heard::add);
            for (StudioEntity entity : List.of(limited, breaks)) {
                RigidBodyComponent body = component(root(entity), null, RigidBodyComponent.class);
                body.setPhysicsAngularVelocityInDegrees(axis(body, 1, 0, 0).mul(600), false);
            }
        });
        helper.runAfterDelay(20, () -> {
            assertTrue(helper, "held within its 30°: at most " + widest[0] + "°", widest[0] > 20 && widest[0] < 33);
            assertTrue(
                    helper,
                    "the locked one broke, and said so once: " + heard,
                    constraint(breaks).isBroken() && heard.size() == 1);
            helper.succeed();
        });
    }

    /**
     * Linear plasticity's Shrink and Grow (Unreal's): shoved along a free axis from a target at the joint, Grow takes
     * where it went — further than the target — and Shrink never does: nothing is nearer than a target of nothing.
     */
    @GameTest(template = "empty", batch = BATCH + "_plastic_types", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void growTakesAStretchShrinkDoesNot(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        BiConsumer<PhysicsConstraintComponent, ConstraintProfile.PlasticityType> slide = (joint, type) -> {
            joint.profile().linearXMotion = JointMotion.FREE;
            joint.profile().angularMotion(JointMotion.LOCKED, JointMotion.LOCKED, JointMotion.LOCKED);
            joint.profile().linearDriveX.positionDrive = true;
            joint.profile().linearDriveX.velocityDrive = true;
            joint.setLinearPlasticity(true, 0.1f, type);
        };
        StudioEntity grows = carrying(
                helper,
                new BlockPos(2, 3, 3),
                () -> hung(false, joint -> slide.accept(joint, ConstraintProfile.PlasticityType.GROW)));
        StudioEntity shrinks = carrying(
                helper,
                new BlockPos(5, 3, 3),
                () -> hung(false, joint -> slide.accept(joint, ConstraintProfile.PlasticityType.SHRINK)));
        Vector3d[] from = new Vector3d[2];
        Vector3f[] along = new Vector3f[1];
        helper.runAfterDelay(3, () -> {
            int i = 0;
            for (StudioEntity entity : List.of(grows, shrinks)) {
                RigidBodyComponent body = component(root(entity), null, RigidBodyComponent.class);
                PhysicsConstraintComponent joint = component(root(entity), "Pivot", PhysicsConstraintComponent.class);
                assertTrue(helper, "joined", joint.joint() != null);
                // as the Free test: physical units from its mass, 2 Hz, shoved some 0.15 out — past the threshold once
                float mass = body.getMass();
                float omega = (float) (2 * Math.PI * 2);
                joint.setLinearDriveParams(SpringSetting.physical(mass * omega * omega, 2 * mass * omega), 0);
                from[i++] = body.currentBody().position(new Vector3d());
                along[0] = axis(body, 1, 0, 0);
                body.addImpulse(new Vector3f(along[0]).mul(5), true);
            }
        });
        helper.runAfterDelay(43, () -> {
            double[] went = new double[2];
            int i = 0;
            for (StudioEntity entity : List.of(grows, shrinks)) {
                Vector3d now = component(root(entity), null, RigidBodyComponent.class)
                        .currentBody()
                        .position(new Vector3d());
                went[i] = now.sub(from[i]).dot(along[0].x, along[0].y, along[0].z);
                i++;
            }
            assertTrue(
                    helper,
                    "Grow stayed stretched (" + went[0] + "), Shrink came back (" + went[1] + ")",
                    went[0] > 0.05 && went[0] < 0.2 && Math.abs(went[1]) < 0.03);
            helper.succeed();
        });
    }

    /**
     * Projection's angular alpha (Unreal's Set Projection Params): spun against a soft locked twist, at 1 the child is
     * turned back onto it each tick; at 0 the soft lock alone lets it twist.
     */
    @GameTest(template = "empty", batch = BATCH + "_projection_angular", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void theAngularAlphaTakesBackATwistPastItsLock(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity projected = carrying(
                helper,
                new BlockPos(2, 4, 3),
                () -> floating(joint -> joint.profile().twistMotion = JointMotion.LOCKED));
        StudioEntity loose = carrying(
                helper,
                new BlockPos(5, 4, 3),
                () -> floating(joint -> joint.profile().twistMotion = JointMotion.LOCKED));
        helper.runAfterDelay(3, () -> {
            for (StudioEntity entity : List.of(projected, loose)) {
                // a soft joint: a stiff one holds its lock by itself, and there is nothing left to project
                constraint(entity).joint().setConstraintTuning(0.5f, 1f);
                RigidBodyComponent body = component(root(entity), null, RigidBodyComponent.class);
                body.setPhysicsAngularVelocityInDegrees(axis(body, 1, 0, 0).mul(400), false);
            }
            constraint(projected).setProjectionParams(0, 1, 10, 180);
            constraint(loose).setProjectionParams(0, 0, 10, 180);
        });
        float[] widest = new float[2];
        for (int tick = 4; tick <= 10; tick++) {
            helper.runAfterDelay(tick, () -> {
                widest[0] = Math.max(widest[0], Math.abs(constraint(projected).getCurrentTwist()));
                widest[1] = Math.max(widest[1], Math.abs(constraint(loose).getCurrentTwist()));
            });
        }
        helper.runAfterDelay(11, () -> {
            assertTrue(
                    helper,
                    "alpha 1 turned it back onto its lock (at most " + widest[0] + "°), alpha 0 let it twist "
                            + "(up to " + widest[1] + "°)",
                    widest[1] > 1 && widest[0] < widest[1] / 4);
            helper.succeed();
        });
    }

    /**
     * Plasticity runs only on a joint the solver runs (Chaos's): between bodies none of which simulates — a box that
     * follows its object, held to the world — turned well past the threshold, it never bends, and says nothing.
     */
    @GameTest(template = "empty", batch = BATCH + "_plastic_kinematic", timeoutTicks = 40)
    @PrefixGameTestTemplate(false)
    public static void aJointBetweenBodiesThatDoNotSimulateNeverBends(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity held = carrying(helper, new BlockPos(3, 4, 3), () -> {
            ESObject root = new ESObject("Held");
            root.addComponent(box(0.25f));
            RigidBodyComponent body = new RigidBodyComponent();
            body.setSimulatePhysics(false);
            root.addComponent(body);
            PhysicsConstraintComponent joint = new PhysicsConstraintComponent();
            joint.setComponents(body, null);
            joint.profile().slerpDrive.positionDrive = true;
            joint.profile().slerpDrive.velocityDrive = true;
            joint.setAngularPlasticity(true, 10);
            root.addComponent(joint);
            return root;
        });
        List<PhysicsConstraintComponent.PlasticDeformation> heard = new ArrayList<>();
        helper.runAfterDelay(3, () -> {
            assertTrue(helper, "made", constraint(held).joint() != null);
            PhysicsConstraintComponent.ON_PLASTIC_DEFORMATION.listen(constraint(held), heard::add);
            // its object turned half a right angle: the body follows it, the joint to the world bent with it
            root(held).transform().localRotation(new Quaternionf().rotationY((float) Math.PI / 4));
        });
        helper.runAfterDelay(12, () -> {
            float twist = Math.abs(constraint(held).getCurrentSwing1())
                    + Math.abs(constraint(held).getCurrentSwing2())
                    + Math.abs(constraint(held).getCurrentTwist());
            assertTrue(helper, "turned past the threshold: " + twist + "°", twist > 30);
            assertTrue(
                    helper,
                    "never bent: " + heard + ", target " + constraint(held).profile().orientationTarget,
                    heard.isEmpty() && constraint(held).profile().orientationTarget.w == 1);
            helper.succeed();
        });
    }

    /**
     * A projected child is drawn moving there, not snapped: a box swinging on a soft joint, put back on it each tick by a
     * linear alpha of 1, is drawn from where the tick began — a teleport would draw it where it is at every partial.
     */
    @GameTest(template = "empty", batch = BATCH + "_projection_drawn", timeoutTicks = 60)
    @PrefixGameTestTemplate(false)
    public static void aProjectedChildIsDrawnMovingThere(GameTestHelper helper) {
        if (!available(helper)) {
            return;
        }
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity swings = carrying(helper, new BlockPos(3, 5, 3), () -> hung(true, joint -> {}));
        double[] drawnBehind = {0};
        helper.runAfterDelay(3, () -> {
            PhysicsConstraintComponent joint = component(root(swings), "Pivot", PhysicsConstraintComponent.class);
            joint.joint().setConstraintTuning(1, 1);
            joint.setProjectionParams(1, 0, 10, 180);
            component(root(swings), null, RigidBodyComponent.class)
                    .setPhysicsLinearVelocity(new Vector3f(4, 0, 0), false);
        });
        for (int tick = 6; tick < 16; tick++) {
            helper.runAfterDelay(tick, () -> {
                var body =
                        component(root(swings), null, RigidBodyComponent.class).currentBody();
                drawnBehind[0] = Math.max(
                        drawnBehind[0], body.renderPosition(0, new Vector3d()).distance(body.position(new Vector3d())));
            });
        }
        helper.runAfterDelay(17, () -> {
            assertTrue(
                    helper,
                    "drawn from where each tick began, up to " + drawnBehind[0] + " behind",
                    drawnBehind[0] > 0.01);
            helper.succeed();
        });
    }

    /** Unreal's setters on a rigid body: a mass scale doubles its weight, its angular velocity reads back. */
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
            assertTrue(
                    helper,
                    "twice the weight: " + mass + " → " + body.getMass(),
                    Math.abs(body.getMass() - 2 * mass) < 0.01f * mass);
            body.setEnableGravity(false);
            body.setPhysicsAngularVelocityInDegrees(new Vector3f(0, 90, 0), false);
            assertTrue(
                    helper,
                    "turning at 90° a second about Y: " + body.getPhysicsAngularVelocityInDegrees(),
                    Math.abs(body.getPhysicsAngularVelocityInDegrees().y - 90) < 0.5f);
            // a place in the level is in doubles: pushed at its very centre of mass — out here, millions of blocks out,
            // a float's centre is up to half a block off and the push would spin it
            body.setPhysicsAngularVelocityInDegrees(new Vector3f(), false);
            body.addImpulseAtLocation(new Vector3f(0, 0, body.getMass() * 2), body.getCenterOfMass());
            assertTrue(
                    helper,
                    "pushed at its centre of mass it does not turn: " + body.getPhysicsAngularVelocityInDegrees()
                            + " at " + body.getCenterOfMass(),
                    body.getPhysicsAngularVelocityInDegrees().length() < 0.5f
                            && Math.abs(body.getPhysicsLinearVelocity().z - 2) < 0.05f);
            helper.succeed();
        });
    }
}
