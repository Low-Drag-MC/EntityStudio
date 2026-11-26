package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ContactPoints;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A ragdoll in the level (doc 56 §20, 5a): a pose source's bodies in the level's own physics — where they fall onto the
 * level's blocks, onto its rigid bodies, are walked through by entities (UE's Ragdoll profile ignores pawns) or, set to
 * meet them, hold them up but never their own (§20.9), are not met by ES's queries (hits are not this batch's, the
 * user's ruling), and go along with a teleport. Each on the server, the level's physics stepping them a tick at a time,
 * the test drawing a frame after each.
 */
@GameTestHolder(EntityStudio.MODID)
public final class WorldRagdollGameTest {

    private static final String BATCH = "es_world_ragdoll";
    /** The top of {@link ESGameTestHelpers#buildFloor}'s stone, relative to the test */
    private static final double FLOOR = 2;

    private WorldRagdollGameTest() {}

    private static LevelPhysicsScene scene(GameTestHelper helper) {
        LevelPhysicsScene scene = LevelPhysicsScene.of(helper.getLevel());
        if (scene == null) {
            helper.fail("no level physics: MineBox3D did not load");
        }
        return scene;
    }

    /** A block humanoid standing at a point of the test, leaning {@code lean} degrees, its bodies in the level's scene. */
    private static PoseSourcePhysicsGameTest.Rig ragdoll(
            GameTestHelper helper, double x, double y, double z, float lean) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
        PoseSourcePhysicsGameTest.Rig rig = new PoseSourcePhysicsGameTest.Rig(model, at.x, at.y, at.z);
        rig.place.rotateZ((float) Math.toRadians(lean));
        rig.physics.setScene(scene(helper));
        rig.physics.setPhysicsAsset(PoseSourcePhysicsGameTest.assetOf(model));
        return rig;
    }

    /** Draws every rig each tick, as a client draws its frames; ends them when the test does, pass or fail. */
    private static void drawEachTick(GameTestHelper helper, List<PoseSourcePhysicsGameTest.Rig> rigs) {
        helper.onEachTick(() -> rigs.forEach(PoseSourcePhysicsGameTest.Rig::evaluate));
    }

    private static void end(List<PoseSourcePhysicsGameTest.Rig> rigs) {
        for (PoseSourcePhysicsGameTest.Rig rig : rigs) {
            rig.physics.term();
        }
    }

    private static double floor(GameTestHelper helper) {
        return helper.absoluteVec(new Vec3(0, FLOOR, 0)).y;
    }

    /**
     * Simulating in the level, it falls onto the level's own blocks and its pose lies there, nothing under the floor.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollInTheLevelFallsOntoItsBlocksAndItsPoseLiesThere(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, FLOOR + 1, 3.5, 60);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        double headStart = rig.boneInWorld("head").y;
        rig.physics.setSimulatePhysics(true);
        assertTrue(
                helper,
                "the bodies are made in the level's physics and simulate",
                rig.physics.instance() != null
                        && rig.physics.isBlending()
                        && rig.physics.instance().world()
                                == LevelPhysics.of(helper.getLevel()).world());
        drawEachTick(helper, rigs);
        helper.runAfterDelay(80, () -> {
            try {
                double floor = floor(helper);
                double head = rig.boneInWorld("head").y;
                assertTrue(
                        helper,
                        "the head came down from " + headStart + " to the floor at " + floor + ": " + head,
                        head < floor + 1 && head > floor - 0.05);
                for (int i = 0; i < rig.skeleton.jointCount(); i++) {
                    String bone = rig.skeleton.joint(i).name();
                    assertTrue(helper, bone + " is not under the floor", rig.boneInWorld(bone).y > floor - 0.05);
                }
            } finally {
                end(rigs);
            }
            assertTrue(helper, "and the bodies went with term", rig.physics.instance() == null);
            helper.succeed();
        });
    }

    /**
     * A ragdoll whose joints may stay bent (doc 56 §21.11.3): its fall bends them, and the source is told which, by the
     * asset's index and joint name — UE's On Plastic Deformation. And a bone left blank names the root body, UE's None.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollsJointsStayBentAndItsSourceIsTold(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PoseSourcePhysicsGameTest.assetOf(model);
        for (var constraint : asset.constraints) {
            constraint.profile.slerpDrive.positionDrive = true;
            constraint.profile.slerpDrive.velocityDrive = true;
            constraint.profile.angularPlasticity = true;
            constraint.profile.angularPlasticityThreshold = 10;
        }
        Vec3 at = helper.absoluteVec(new Vec3(3.5, FLOOR + 1, 3.5));
        PoseSourcePhysicsGameTest.Rig rig = new PoseSourcePhysicsGameTest.Rig(model, at.x, at.y, at.z);
        rig.place.rotateZ((float) Math.toRadians(60));
        rig.physics.setScene(scene(helper));
        rig.physics.setPhysicsAsset(asset);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        rig.physics.setSimulatePhysics(true);
        PhysicsAssetInstance bodies = rig.physics.instance();
        int root = 0;
        for (int i = 1; i < bodies.bodyCount(); i++) {
            root = bodies.boneOf(i) < bodies.boneOf(root) ? i : root;
        }
        assertTrue(
                helper,
                "a blank bone is the root body, a named one its own",
                rig.physics.bodyOfBone("") == bodies.body(root)
                        && rig.physics.bodyOfBone("head") == bodies.body(bodies.indexOf("head")));
        drawEachTick(helper, rigs);
        helper.runAfterDelay(60, () -> {
            try {
                assertTrue(
                        helper,
                        "its fall bent some, each said by index and name: " + rig.deformed,
                        !rig.deformed.isEmpty()
                                && rig.deformed.stream().allMatch(said -> {
                                    String[] parts = said.split(":", 2);
                                    int index = Integer.parseInt(parts[0]);
                                    return index >= 0
                                            && index < asset.constraints.size()
                                            && parts[1].equals(
                                                    PoseSourcePhysics.jointName(asset.constraints.get(index)));
                                }));
            } finally {
                end(rigs);
            }
            helper.succeed();
        });
    }

    /**
     * With only its left arm simulating, the rest of it is where the animation has it: a push swings the arm off the
     * animation's turn and leaves the body where it was. (Its arms hang in the animation already, so gravity alone moves
     * nothing.)
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void withOnlyAnArmSimulatingTheRestFollowsTheAnimation(GameTestHelper helper) {
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, 6, 3.5, 0);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        Vector3d bodyAnimated = rig.boneInWorld("body");
        rig.physics.setBodySimulatePhysics("leftArm", true);
        rig.physics.addImpulse(new Vector3f(0, 0, 4), "leftArm", true);
        drawEachTick(helper, rigs);
        helper.runAfterDelay(8, () -> {
            try {
                assertTrue(
                        helper,
                        "the body is where the animation has it",
                        rig.boneInWorld("body").distance(bodyAnimated) < 1e-3);
                float off = turnOffAnimation(rig, "leftArm");
                // the editor's test of the same push holds its swing to a turn too
                // (PoseSourcePhysicsGameTest: w < 0.999)
                assertTrue(helper, "the arm swung off the animation's turn: " + off + "°", off > 3);
            } finally {
                end(rigs);
            }
            helper.succeed();
        });
    }

    /**
     * Gravity Falloff in the level's physics too: lying on its side, the one arm simulating held out level where the
     * animation has it stays there with it at 1, and falls without it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void withGravityFalloffAnArmHeldOutStaysWhereTheAnimationHasIt(GameTestHelper helper) {
        List<PoseSourcePhysicsGameTest.Rig> rigs = new ArrayList<>();
        for (float falloff : new float[] {0, 1}) {
            PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, 6, 1.5 + 4 * falloff, 90);
            PhysicsAsset asset = PoseSourcePhysicsGameTest.assetOf(rig.model);
            asset.body("leftArm").gravityFalloff = falloff;
            rig.physics.setPhysicsAsset(asset);
            rig.physics.setBodySimulatePhysics("leftArm", true);
            rigs.add(rig);
        }
        drawEachTick(helper, rigs);
        // the most each is off over the second: let fall, the arm swings back up towards where it was
        float[] most = new float[2];
        helper.onEachTick(() -> {
            for (int k = 0; k < 2; k++) {
                most[k] = Math.max(most[k], turnOffAnimation(rigs.get(k), "leftArm"));
            }
        });
        helper.runAfterDelay(20, () -> {
            try {
                assertTrue(helper, "without it the arm falls: " + most[0] + "° off the animation", most[0] > 30);
                assertTrue(helper, "with it the arm stays out: " + most[1] + "°", most[1] < 2);
            } finally {
                end(rigs);
            }
            helper.succeed();
        });
    }

    /** How far a bone drawn is turned off where the animation has it, in degrees. */
    private static float turnOffAnimation(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        ModelPose animated = new ModelPose(rig.skeleton.jointCount());
        animated.computeFrom(rig.skeleton, rig.animation);
        int joint = rig.skeleton.indexOf(bone);
        Quaternionf drawn = rig.drawn.matrix(joint).getNormalizedRotation(new Quaternionf());
        Quaternionf wanted = animated.matrix(joint).getNormalizedRotation(new Quaternionf());
        return (float)
                Math.toDegrees(drawn.difference(wanted, new Quaternionf()).angle());
    }

    /**
     * A ragdoll is not met by ES's queries — a swing through it, a line of sight across it (doc 56 §20.4: hits are left
     * for later, and a ragdoll left in them would have been met as a crate).
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollIsNotMetBySwingsOrSight(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, FLOOR + 1, 3.5, 60);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        rig.physics.setSimulatePhysics(true);
        drawEachTick(helper, rigs);
        helper.runAfterDelay(60, () -> {
            try {
                Vector3d torso = bodyAt(rig, "body");
                Vec3 from = new Vec3(torso.x - 2, torso.y, torso.z);
                Vec3 to = new Vec3(torso.x + 2, torso.y, torso.z);
                List<HitResult> met = Collision.trace(helper.getLevel(), from, to)
                        .byChannel(CollisionChannels.ATTACK_ID)
                        .world(false)
                        .bodies(false)
                        .multi();
                assertTrue(helper, "a swing through its torso meets nothing: " + met, met.isEmpty());
                assertTrue(
                        helper,
                        "and a line of sight across it is clear",
                        LineOfSight.clear(helper.getLevel(), from, to));
            } finally {
                end(rigs);
            }
            helper.succeed();
        });
    }

    /**
     * It falls onto one of the level's rigid bodies and lies on it — the two meet: nothing of it in the deck. A deck four
     * blocks across, so a ragdoll toppling over on it stays on it; kinematic, as the other tests' decks: a moving body made
     * on a floor placed the same tick can be under it before its blocks are streamed in.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollRestsOnTheLevelsRigidBodies(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        Vec3 crateAt = helper.absoluteVec(new Vec3(3.5, FLOOR + 0.5, 3.5));
        Body crate =
                physics.createBody(new BodyDef().type(BodyType.KINEMATIC).position(crateAt.x, crateAt.y, crateAt.z));
        crate.createShape(new ShapeDef(), Geometry.Box.of(2, 0.5f, 2));
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, FLOOR + 1.5, 3.5, 30);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        rig.physics.setSimulatePhysics(true);
        drawEachTick(helper, rigs);
        helper.runAfterDelay(80, () -> {
            try {
                double top = floor(helper) + 1;
                for (int i = 0; i < rig.skeleton.jointCount(); i++) {
                    String bone = rig.skeleton.joint(i).name();
                    double y = rig.boneInWorld(bone).y;
                    assertTrue(helper, bone + " is on the crate's top at " + top + ", not in it: " + y, y > top - 0.05);
                }
            } finally {
                end(rigs);
                crate.destroy();
            }
            helper.succeed();
        });
    }

    /**
     * An entity walks through a ragdoll: an armor stand dropped onto one lying on the floor lands on the floor (UE's
     * Ragdoll).
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void anEntityFallsThroughARagdollOntoTheFloor(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, FLOOR + 1, 3.5, 85);
        List<PoseSourcePhysicsGameTest.Rig> rigs = new ArrayList<>(List.of(rig));
        rig.physics.setSimulatePhysics(true);
        drawEachTick(helper, rigs);
        helper.runAfterDelay(60, () -> {
            Vector3d torso = bodyAt(rig, "body");
            Vec3 above = new Vec3(torso.x, torso.y + 2, torso.z);
            ArmorStand dropped = helper.spawn(EntityType.ARMOR_STAND, helper.relativeVec(above));
            double floor = floor(helper);
            helper.runAfterDelay(40, () -> {
                try {
                    assertTrue(
                            helper,
                            "the stand landed on the floor at " + floor + " through the ragdoll: " + dropped.getY(),
                            dropped.getY() < floor + 0.05 && dropped.getY() > floor - 0.05);
                } finally {
                    end(rigs);
                    dropped.discard();
                }
                helper.succeed();
            });
        });
    }

    /**
     * Meeting entities (doc 56 §20.9), switched on with the bodies made already: an armor stand dropped onto the
     * ragdoll lands on it, and the stand it is the body of — standing where the ragdoll falls, in among its bodies —
     * neither touches them nor is pushed out of them, and they still lie in its box.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aRagdollMeetingEntitiesHoldsAnotherUpButNotItsOwn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, FLOOR + 1, 3.5, 85);
        List<PoseSourcePhysicsGameTest.Rig> rigs = new ArrayList<>(List.of(rig));
        ArmorStand own = helper.spawn(EntityType.ARMOR_STAND, new Vec3(3.5, FLOOR, 3.5));
        Vec3 ownAt = own.position();
        rig.entity = own;
        rig.physics.setSimulatePhysics(true);
        rig.physics.setCollisionProfile(CollisionProfiles.get(CollisionProfiles.PHYSICS_ACTOR));
        PhysicsAssetInstance running = rig.physics.instance();
        Set<Body> ragdoll = new HashSet<>();
        for (int i = 0; i < running.bodyCount(); i++) {
            ragdoll.add(running.body(i));
        }
        assertTrue(helper, "the ragdoll starts in among its own stand's box", inAmong(ragdoll, own));
        drawEachTick(helper, rigs);
        // every tick, from the proxy's first: met, it would push them out of its box — touching them while it does, and
        // none of them once they lie beside it
        ContactPoints contacts = new ContactPoints();
        int[] touches = new int[2];
        helper.onEachTick(() -> {
            Body proxy = LevelPhysics.of(helper.getLevel()).entities().proxyOf(own);
            int count = proxy == null || !proxy.isValid() ? 0 : proxy.contactPoints(contacts);
            touches[1] += proxy == null ? 0 : 1;
            for (int i = 0; i < count; i++) {
                Shape other = contacts.otherShape(i);
                if (other != null && ragdoll.contains(other.body())) {
                    touches[0]++;
                }
            }
        });
        helper.runAfterDelay(60, () -> {
            assertTrue(
                    helper,
                    "its own stand has had a proxy, among the moving bodies: " + touches[1] + " ticks",
                    touches[1] > 40);
            assertTrue(helper, "and it never touched one of them: " + touches[0], touches[0] == 0);
            Vector3d torso = bodyAt(rig, "body");
            Vec3 above = new Vec3(torso.x, torso.y + 2, torso.z);
            ArmorStand dropped = helper.spawn(EntityType.ARMOR_STAND, helper.relativeVec(above));
            double floor = floor(helper);
            helper.runAfterDelay(40, () -> {
                try {
                    assertTrue(
                            helper,
                            "another stand dropped on it lands on it, above the floor at " + floor + ": "
                                    + dropped.getY(),
                            dropped.getY() > floor + 0.1);
                    assertTrue(
                            helper, "its own stand moved each tick among them: " + own.tickCount, own.tickCount > 60);
                    assertTrue(
                            helper,
                            "and was never pushed out of them: " + own.position() + " from " + ownAt,
                            own.position().distanceTo(ownAt) < 0.01);
                } finally {
                    end(rigs);
                    dropped.discard();
                    own.discard();
                }
                helper.succeed();
            });
        });
    }

    /**
     * Made a ragdoll while it runs, it carries on the way it was going: its bodies made simulating at once take the
     * entity's speed, as UE's, there from the start and following the animation, keep theirs. Made at rest, a mob killed
     * mid-stride dropped where it stood.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollMadeWhileItsEntityRunsCarriesOn(GameTestHelper helper) {
        madeWhileItMoves(helper, physics -> physics.setSimulatePhysics(true), 0.5);
    }

    /** Made as its entity is put somewhere, further than a move goes in a tick, it does not fly off that way. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aRagdollMadeAsItsEntityTeleportsStaysWhereItIs(GameTestHelper helper) {
        madeWhileItMoves(helper, physics -> physics.setSimulatePhysics(true), 3);
    }

    /**
     * Switched on body by body instead — the bodies made following the animation, then every one simulating — before
     * they have moved, they carry on too.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void allItsBodiesSwitchedOnWhileItsEntityRunsItCarriesOn(GameTestHelper helper) {
        madeWhileItMoves(helper, physics -> physics.setAllBodiesSimulatePhysics(true), 0.5);
    }

    /** Ragdolled by {@code ragdollIt} with its entity {@code moved} blocks along +x this tick. */
    private static void madeWhileItMoves(GameTestHelper helper, Consumer<PoseSourcePhysics> ragdollIt, double moved) {
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, 6, 3.5, 0);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        ArmorStand runner = helper.spawn(EntityType.ARMOR_STAND, new Vec3(3.5, 6, 3.5));
        runner.setNoGravity(true);
        runner.xo = runner.getX() - moved;
        runner.yo = runner.getY();
        runner.zo = runner.getZ();
        rig.entity = runner;
        double start = rig.boneInWorld("body").x;
        ragdollIt.accept(rig.physics);
        drawEachTick(helper, rigs);
        helper.runAfterDelay(4, () -> {
            try {
                double went = bodyAt(rig, "body").x - start;
                if (moved > 1) {
                    assertTrue(helper, "put there, it stays where it is: " + went, Math.abs(went) < 0.1);
                } else {
                    // half a block a tick is ten blocks a second
                    assertTrue(helper, "it carried on along +x, a block or more in four ticks: " + went, went > 1);
                }
            } finally {
                end(rigs);
                runner.discard();
            }
            helper.succeed();
        });
    }

    /** Whether one of the bodies' bounds overlaps the entity's box. */
    private static boolean inAmong(Set<Body> bodies, ArmorStand entity) {
        for (Body body : bodies) {
            float[] b = body.bounds(new float[6]);
            if (entity.getBoundingBox().intersects(b[0], b[1], b[2], b[3], b[4], b[5])) {
                return true;
            }
        }
        return false;
    }

    /** Where the physics has the body on a bone, in the world. */
    private static Vector3d bodyAt(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        PhysicsAssetInstance running = rig.physics.instance();
        return running.body(running.indexOf(bone)).position(new Vector3d());
    }

    /**
     * Its root body destroyed by other code, a push queued on it: the tick leaves it out — terminated, its push
     * dropped — and a teleport takes the others along. Touched, by the scene's ragdoll count first, it threw and took
     * the whole ragdoll out.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyDestroyedElsewhereIsLeftOutOfTheTick(GameTestHelper helper) {
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, 6, 3.5, 0);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        rig.physics.setSimulatePhysics(true);
        drawEachTick(helper, rigs);
        Vector3d[] before = new Vector3d[1];
        int[] gone = new int[1];
        helper.runAfterDelay(5, () -> {
            PhysicsAssetInstance running = rig.physics.instance();
            // the lowest bone with a body: the one the scene reads to count moving ragdolls
            gone[0] = running.indexOf("body");
            rig.physics.addForceAtLocation(new Vector3f(0, 1000, 0), bodyAt(rig, "body"), "body");
            running.body(gone[0]).destroy();
            before[0] = bodyAt(rig, "head");
            rig.place.setTranslation(rig.place.m30() + 20, rig.place.m31(), rig.place.m32());
        });
        helper.runAfterDelay(7, () -> {
            try {
                PhysicsAssetInstance running = rig.physics.instance();
                assertTrue(helper, "the ragdoll is still there", running != null);
                for (int j = 0; j < running.jointCount(); j++) {
                    if (running.jointParent(j) == gone[0] || running.jointChild(j) == gone[0]) {
                        assertTrue(
                                helper, "the destroyed one is terminated, its joints let go", running.joint(j) == null);
                    }
                }
                Vector3d head = bodyAt(rig, "head");
                assertTrue(
                        helper,
                        "and the others went 20 blocks along: " + before[0] + " to " + head,
                        Math.abs(head.x - before[0].x - 20) < 1.5);
            } finally {
                end(rigs);
            }
            helper.succeed();
        });
    }

    /** A teleport — further than a move goes in a tick — takes every body along, not dragged there and flung. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aTeleportTakesTheBodiesAlong(GameTestHelper helper) {
        PoseSourcePhysicsGameTest.Rig rig = ragdoll(helper, 3.5, 6, 3.5, 0);
        List<PoseSourcePhysicsGameTest.Rig> rigs = List.of(rig);
        rig.physics.setSimulatePhysics(true);
        drawEachTick(helper, rigs);
        Vector3d[] before = new Vector3d[1];
        helper.runAfterDelay(5, () -> {
            before[0] = bodyAt(rig, "head");
            rig.place.setTranslation(rig.place.m30() + 20, rig.place.m31(), rig.place.m32());
        });
        helper.runAfterDelay(7, () -> {
            try {
                Vector3d head = bodyAt(rig, "head");
                assertTrue(
                        helper,
                        "the head went 20 blocks along: " + before[0] + " to " + head,
                        Math.abs(head.x - before[0].x - 20) < 1.5);
                PhysicsAssetInstance running = rig.physics.instance();
                for (int i = 0; i < running.bodyCount(); i++) {
                    float speed = running.body(i).linearVelocity(new Vector3f()).length();
                    assertTrue(
                            helper, running.bodySource(i).bone + " was not flung: " + speed + " blocks/s", speed < 20);
                }
            } finally {
                end(rigs);
            }
            helper.succeed();
        });
    }
}
