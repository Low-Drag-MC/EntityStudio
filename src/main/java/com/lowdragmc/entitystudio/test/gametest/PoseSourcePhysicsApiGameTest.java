package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PreviewPhysicsScene;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>A pose source's physics as UE's skeletal mesh component's functions have it</b> (doc 56 §20, 5b): the bodies taken
 * away or out of the simulation, blend weights added up, the turning and radial pushes, speeds by bone, sleep, gravity and
 * mass by body, the joints' motors, limits, breaking and profiles, and a pull toward the animation that brings a flung
 * braid back. A head with a braid of five links in the editor's own scene, stepped a frame at a time.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PoseSourcePhysicsApiGameTest {

    private static final String BATCH = "es_pose_physics_api";

    private PoseSourcePhysicsApiGameTest() {}

    /** The braid hanging from a head two blocks up; {@code edit} changes its asset before the bodies are made. */
    private static PoseSourcePhysicsGameTest.Rig braid(
            PreviewPhysicsScene scene, @Nullable Consumer<PhysicsAsset> edit) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        PoseSourcePhysicsGameTest.Rig rig = new PoseSourcePhysicsGameTest.Rig(model, 0, 2, 0);
        PhysicsAsset asset = PoseSourcePhysicsGameTest.assetOf(model);
        if (edit != null) {
            edit.accept(asset);
        }
        rig.physics.setScene(scene);
        rig.physics.setPhysicsAsset(asset);
        return rig;
    }

    /** The braid simulating, its head where the animation has it. */
    private static PoseSourcePhysicsGameTest.Rig hangingBraid(
            PreviewPhysicsScene scene, @Nullable Consumer<PhysicsAsset> edit) {
        PoseSourcePhysicsGameTest.Rig rig = braid(scene, edit);
        rig.physics.setAllBodiesBelowSimulatePhysics("braid_1", true, true);
        return rig;
    }

    private static int body(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        return rig.physics.instance().indexOf(bone);
    }

    private static Vector3d bodyAt(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        return rig.physics.instance().body(body(rig, bone)).position(new Vector3d());
    }

    private static Vector3f velocity(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        return rig.physics.physicsLinearVelocity(bone);
    }

    /** A joint of the pose drawn relative to its parent's, as the animation's locals are. */
    private static Matrix4f local(PoseSourcePhysicsGameTest.Rig rig, ModelPose pose, String bone) {
        int joint = rig.skeleton.indexOf(bone);
        int parent = rig.skeleton.joint(joint).parent();
        Matrix4f m = new Matrix4f(pose.matrix(joint));
        return parent < 0 ? m : new Matrix4f(pose.matrix(parent)).invertAffine().mul(m);
    }

    /** How far, in degrees, a bone drawn is turned off the animation's turn of it relative to its parent. */
    private static float localTurnOff(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        int joint = rig.skeleton.indexOf(bone);
        Quaternionf drawn = local(rig, rig.drawn, bone).getNormalizedRotation(new Quaternionf());
        Quaternionf wanted = rig.animation.getRotation(joint, new Quaternionf());
        return (float)
                Math.toDegrees(drawn.difference(wanted, new Quaternionf()).angle());
    }

    /** How far a bone drawn is from where the animation has it, blocks. */
    private static double offAnimation(PoseSourcePhysicsGameTest.Rig rig, String bone) {
        ModelPose animated = new ModelPose(rig.skeleton.jointCount());
        animated.computeFrom(rig.skeleton, rig.animation);
        return rig.boneInWorld(bone).distance(rig.inWorld(animated, bone));
    }

    @Nullable
    private static PhysicsConstraint constraintOf(PhysicsAsset asset, String child) {
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(child)) {
                return constraint;
            }
        }
        return null;
    }

    /**
     * ⭐ Term Bodies Below: the bodies at and under a bone are gone with every joint holding them, and those bones are drawn
     * as the animation has them relative to their parents while the rest still swings.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void termBodiesBelowTakesTheBodiesAndTheirJointsAndTheBonesTakeTheAnimation(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, null);
            PoseSourcePhysicsGameTest.run(scene, rig, 0.3f);
            rig.physics.termBodiesBelow("braid_3");
            PhysicsAssetInstance running = rig.physics.instance();
            for (String bone : new String[] {"braid_3", "braid_4", "braid_5"}) {
                assertTrue(helper, bone + "'s body is gone", !running.isLive(body(rig, bone)));
            }
            assertTrue(
                    helper,
                    "braid_2's and the head's are not",
                    running.isLive(body(rig, "braid_2")) && running.isLive(body(rig, "head")));
            for (int j = 0; j < running.jointCount(); j++) {
                String child = running.jointSource(j).childBone;
                boolean below = child.equals("braid_3") || child.equals("braid_4") || child.equals("braid_5");
                assertTrue(
                        helper,
                        child + "'s joint " + (below ? "is gone" : "holds"),
                        (running.joint(j) == null) == below);
            }
            rig.physics.setPhysicsLinearVelocity(new Vector3f(0, 0, 3), false, "braid_2");
            PoseSourcePhysicsGameTest.run(scene, rig, 0.5f);
            Matrix4f drawn = local(rig, rig.drawn, "braid_4");
            Vector3f at = drawn.getTranslation(new Vector3f());
            Vector3f wanted = rig.animation.getTranslation(rig.skeleton.indexOf("braid_4"), new Vector3f());
            assertTrue(
                    helper,
                    "braid_4 hangs from braid_3 as the animation has it: " + at + " / " + wanted,
                    at.distance(wanted) < 1e-4 && localTurnOff(rig, "braid_4") < 0.05f);
            assertTrue(
                    helper,
                    "while braid_2 swings off it: " + localTurnOff(rig, "braid_2") + "°",
                    localTurnOff(rig, "braid_2") > 2);
        }
        helper.succeed();
    }

    /**
     * ⭐ Set All Bodies Below Physics Disabled: a body switched off holds still where it is — a push moves nothing — and is
     * drawn as the animation has it; switched on again, it is put where its bone is drawn.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodySwitchedOffHoldsStillAndIsPutAtItsBoneWhenSwitchedOn(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, null);
            PoseSourcePhysicsGameTest.run(scene, rig, 0.3f);
            rig.physics.setAllBodiesBelowPhysicsDisabled("braid_4", true, true);
            assertTrue(
                    helper,
                    "braid_4 and braid_5 are out",
                    rig.physics.isPhysicsDisabled("braid_4")
                            && rig.physics.isPhysicsDisabled("braid_5")
                            && !rig.physics.isPhysicsDisabled("braid_3"));
            Vector3d held = bodyAt(rig, "braid_4");
            rig.physics.addImpulse(new Vector3f(0, 0, 5), "braid_4", true);
            rig.physics.setPhysicsLinearVelocity(new Vector3f(0, 0, 3), false, "braid_2");
            rig.physics.setPhysicsLinearVelocity(new Vector3f(0, 0, 4), false, "braid_3");
            PoseSourcePhysicsGameTest.run(scene, rig, 0.5f);
            assertTrue(
                    helper,
                    "braid_4's body held still: " + held + " / " + bodyAt(rig, "braid_4"),
                    bodyAt(rig, "braid_4").distance(held) < 1e-5);
            // UE (PhysAnim.cpp:258-272): its bone where the animation has it in the model, not hanging off braid_3
            assertTrue(
                    helper,
                    "and is drawn where the animation has it: " + offAnimation(rig, "braid_4"),
                    offAnimation(rig, "braid_4") < 1e-4);
            assertTrue(helper, "while braid_2 swings", localTurnOff(rig, "braid_2") > 2);
            assertTrue(
                    helper,
                    "and braid_3 with it, away from where the animation has it",
                    offAnimation(rig, "braid_3") > 0.05);
            rig.physics.setAllBodiesBelowPhysicsDisabled("braid_4", false, true);
            assertTrue(
                    helper,
                    "switched on, braid_4's body is where its bone is drawn: " + bodyAt(rig, "braid_4") + " / "
                            + rig.boneInWorld("braid_4"),
                    bodyAt(rig, "braid_4").distance(rig.boneInWorld("braid_4")) < 1e-3);
        }
        helper.succeed();
    }

    /** Accumulate All Bodies Below Physics Blend Weight adds up to all of it and down with no floor, as UE's does. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void accumulatingTheBlendWeightAddsUpToAllOfItAndDownWithNoFloor(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, null);
            rig.physics.setAllBodiesBelowPhysicsBlendWeight("braid_1", 0, false, true);
            rig.physics.accumulateAllBodiesBelowPhysicsBlendWeight("braid_3", 0.4f, false);
            rig.physics.accumulateAllBodiesBelowPhysicsBlendWeight("braid_3", 0.4f, false);
            assertTrue(
                    helper,
                    "braid_3 and under take 0.8: " + rig.physics.bodyBlendWeight("braid_5"),
                    Math.abs(rig.physics.bodyBlendWeight("braid_3") - 0.8f) < 1e-5
                            && Math.abs(rig.physics.bodyBlendWeight("braid_5") - 0.8f) < 1e-5);
            assertTrue(helper, "braid_2 none", rig.physics.bodyBlendWeight("braid_2") == 0);
            rig.physics.accumulateAllBodiesBelowPhysicsBlendWeight("braid_3", 0.5f, false);
            assertTrue(helper, "up to all of it", rig.physics.bodyBlendWeight("braid_4") == 1);
            rig.physics.accumulateAllBodiesBelowPhysicsBlendWeight("braid_3", -2, false);
            assertTrue(
                    helper,
                    "and down with no floor: " + rig.physics.bodyBlendWeight("braid_4"),
                    rig.physics.bodyBlendWeight("braid_4") == -1);
            assertTrue(helper, "blended by weight", !rig.physics.isPhysicsBlendingEnabled());
            rig.physics.setEnablePhysicsBlending(true);
            assertTrue(helper, "or whole", rig.physics.isPhysicsBlendingEnabled());
        }
        helper.succeed();
    }

    /**
     * The turning pushes are UE's: an angular impulse with Vel Change is that much spin, without it the inertia's share
     * (Scale By Moment of Inertia takes it back), and a torque with Accel Change is that much spin a second.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theTurningPushesSpinABodyAsUnrealsDo(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = braid(scene, null);
            rig.physics.setSimulatePhysics(true);
            rig.physics.termBodiesBelow("braid_1");
            rig.physics.setEnableGravity(false);
            rig.physics.addAngularImpulseInRadians(new Vector3f(0, 3, 0), null, true);
            Vector3f spin = rig.physics.physicsAngularVelocityInRadians(null);
            assertTrue(helper, "a change of spin of 3 about y: " + spin, spin.distance(0, 3, 0) < 1e-4);
            rig.physics.setPhysicsAngularVelocityInRadians(new Vector3f(), false, null);
            Vector3f impulse = new Vector3f(0.01f, 0.02f, 0);
            rig.physics.addAngularImpulseInRadians(impulse, null, false);
            spin = rig.physics.physicsAngularVelocityInRadians(null);
            Vector3f back = rig.physics.scaleByMomentOfInertia(spin, null);
            assertTrue(
                    helper,
                    "an impulse turns it by the inertia's share: " + spin + ", back " + back,
                    spin.length() > 0 && back.distance(impulse) < 1e-3 * impulse.length() + 1e-6);
            rig.physics.setPhysicsAngularVelocityInRadians(new Vector3f(), false, null);
            rig.physics.addTorqueInRadians(new Vector3f(0, 2, 0), null, true);
            scene.tick();
            spin = rig.physics.physicsAngularVelocityInRadians(null);
            assertTrue(
                    helper,
                    "a torque of 2 rad/s² for a tick: " + spin.y,
                    Math.abs(spin.y - 2 * PreviewPhysicsScene.TICK) < 0.02);
        }
        helper.succeed();
    }

    /**
     * Speeds by bone: below a bone set at once and nothing above it; the speed at a point counts the turning; a change of
     * speed at a body's centre is that change exactly.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void speedsAreSetAndReadByBone(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, null);
            rig.physics.setEnableGravity(false);
            rig.physics.setAllBodiesBelowLinearVelocity("braid_3", new Vector3f(0, 0, 2), true);
            for (String bone : new String[] {"braid_3", "braid_4", "braid_5"}) {
                assertTrue(
                        helper,
                        bone + " moves at 2 along z: " + velocity(rig, bone),
                        velocity(rig, bone).distance(0, 0, 2) < 1e-5);
            }
            assertTrue(helper, "braid_2 does not", velocity(rig, "braid_2").length() < 1e-5);
            rig.physics.setPhysicsAngularVelocityInRadians(new Vector3f(0, 1, 0), false, "braid_5");
            Vector3d point = rig.physics.centerOfMass("braid_5").add(1, 0, 0);
            Vector3f there = rig.physics.physicsLinearVelocityAtPoint(point, "braid_5");
            assertTrue(
                    helper,
                    "a block out along x it moves at its speed and its turn's: " + there,
                    there.distance(0, 0, 1) < 1e-4);
            Vector3f before = velocity(rig, "braid_2");
            rig.physics.addVelocityChangeImpulseAtLocation(
                    new Vector3f(1, 0, 0), rig.physics.centerOfMass("braid_2"), "braid_2");
            assertTrue(
                    helper,
                    "a change of speed at its centre is that change",
                    velocity(rig, "braid_2").sub(before).distance(1, 0, 0) < 1e-4);
        }
        helper.succeed();
    }

    /**
     * ⭐ Add Radial Impulse: what is within the radius is shoved away from the middle — with Vel Change each by the
     * strength, faded with Linear falloff — nothing past the edge; without Vel Change the strength is shared by mass, so
     * every body changes speed alike.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aRadialImpulseShovesWhatIsWithinItsRadiusAway(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = braid(scene, null);
            rig.physics.setAllBodiesSimulatePhysics(true);
            rig.physics.setEnableGravity(false);
            Vector3d head = rig.physics.centerOfMass("head");
            Vector3d origin = new Vector3d(head).add(0, 0, 0.5);
            double tail = rig.physics.centerOfMass("braid_5").distance(origin);
            assertTrue(helper, "the braid's end is past 0.75 of the middle: " + tail, tail > 0.8);
            rig.physics.addRadialImpulse(origin, 0.75f, 4, RadialForceComponent.Falloff.CONSTANT, true);
            assertTrue(
                    helper,
                    "the head is shoved straight away at 4: " + velocity(rig, "head"),
                    velocity(rig, "head").distance(0, 0, -4) < 1e-3);
            assertTrue(
                    helper,
                    "the braid's end, past the edge, is not",
                    velocity(rig, "braid_5").length() < 1e-5);
            rig.physics.setAllPhysicsLinearVelocity(new Vector3f(), false);
            rig.physics.addRadialImpulse(origin, 0.75f, 4, RadialForceComponent.Falloff.LINEAR, true);
            assertTrue(
                    helper,
                    "faded: a third of the way in, a third of it: "
                            + velocity(rig, "head").length(),
                    Math.abs(velocity(rig, "head").length() - 4 * (0.75 - 0.5) / 0.75) < 1e-3);
            rig.physics.setAllPhysicsLinearVelocity(new Vector3f(), false);
            rig.physics.addRadialImpulse(origin, 10, 3, RadialForceComponent.Falloff.CONSTANT, false);
            float alike = 3 / rig.physics.mass();
            for (String bone : new String[] {"head", "braid_1", "braid_5"}) {
                assertTrue(
                        helper,
                        bone + " changes speed by the strength over the whole mass, " + alike + ": "
                                + velocity(rig, bone).length(),
                        Math.abs(velocity(rig, bone).length() - alike) < 1e-3 * alike);
            }
        }
        helper.succeed();
    }

    /**
     * Sleep and gravity by body: all asleep then one woken; gravity off for all, on below a bone whatever its asset says,
     * and back on for all — a body whose asset says it does not fall stays off then (UE's).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void sleepAndGravityAreSetByBody(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, asset -> {
                for (PhysicsBody body : asset.bodies) {
                    if (body.bone.equals("braid_5")) {
                        body.enableGravity = false;
                    }
                }
            });
            PoseSourcePhysicsGameTest.run(scene, rig, 0.2f);
            rig.physics.putAllRigidBodiesToSleep();
            assertTrue(helper, "all asleep", !rig.physics.isAnyRigidBodyAwake());
            rig.physics.wakeRigidBody("braid_2");
            assertTrue(helper, "one woken", rig.physics.isAnyRigidBodyAwake());
            PhysicsAssetInstance running = rig.physics.instance();
            rig.physics.setEnableGravity(false);
            assertTrue(
                    helper,
                    "gravity off for all",
                    !rig.physics.isGravityEnabled()
                            && !rig.physics.isBodyGravityEnabled("braid_2")
                            && running.body(body(rig, "braid_2")).gravityScale() == 0);
            rig.physics.setEnableGravityOnAllBodiesBelow(true, "braid_4", true);
            assertTrue(
                    helper,
                    "on below braid_4, its asset aside",
                    rig.physics.isBodyGravityEnabled("braid_5")
                            && running.body(body(rig, "braid_5")).gravityScale() > 0
                            && !rig.physics.isBodyGravityEnabled("braid_3"));
            rig.physics.setEnableGravity(true);
            assertTrue(
                    helper,
                    "back on for all but the one its asset keeps off",
                    running.body(body(rig, "braid_2")).gravityScale() > 0
                            && running.body(body(rig, "braid_5")).gravityScale() == 0);
        }
        helper.succeed();
    }

    /** Mass by body: scaled, overridden and back, the centre moved, and where all of it balances. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void massAndItsCentreAreSetByBody(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = braid(scene, null);
            // ⭐ a body that follows the animation weighs what it would simulating (UE's; Box3D's weigh nothing)
            float following = rig.physics.boneMass("head", false);
            Vector3d followingCentre = rig.physics.centerOfMass("head");
            rig.physics.setAllBodiesSimulatePhysics(true);
            assertTrue(
                    helper,
                    "the head weighs the same following and simulating: " + following + " / "
                            + rig.physics.boneMass("head", false),
                    following > 0
                            && Math.abs(following - rig.physics.boneMass("head", false)) < 1e-3 * following
                            && followingCentre.distance(rig.physics.centerOfMass("head")) < 1e-4);
            rig.physics.setEnableGravity(false);
            float made = rig.physics.boneMass("braid_2", false);
            rig.physics.setMassScale("braid_2", 2);
            assertTrue(
                    helper,
                    "twice the mass: " + made + " → " + rig.physics.boneMass("braid_2", false),
                    Math.abs(rig.physics.boneMass("braid_2", false) - 2 * made) < 1e-3 * made
                            && rig.physics.massScale("braid_2") == 2);
            assertTrue(
                    helper,
                    "and with Scale Mass scaled again, as UE's",
                    Math.abs(rig.physics.boneMass("braid_2", true) - 4 * made) < 1e-3 * made);
            rig.physics.setMassOverrideInKg("braid_2", 5, true);
            assertTrue(helper, "5 kg", Math.abs(rig.physics.boneMass("braid_2", false) - 5) < 1e-4);
            rig.physics.setMassOverrideInKg("braid_2", 5, false);
            assertTrue(
                    helper,
                    "and back to its shapes' times its scale",
                    Math.abs(rig.physics.boneMass("braid_2", false) - 2 * made) < 1e-3 * made);
            Vector3d centre = rig.physics.centerOfMass("braid_3");
            rig.physics.setCenterOfMass(new Vector3f(0.1f, 0, 0), "braid_3");
            assertTrue(
                    helper,
                    "its centre a tenth along x: " + centre + " → " + rig.physics.centerOfMass("braid_3"),
                    rig.physics.centerOfMass("braid_3").sub(centre).distance(0.1, 0, 0) < 1e-3);
            Vector3d sum = new Vector3d();
            double mass = 0;
            PhysicsAssetInstance running = rig.physics.instance();
            for (int i = 0; i < running.bodyCount(); i++) {
                double m = running.body(i).mass() * running.bodyInstance(i).massScale;
                sum.fma(m, running.body(i).worldCenter(new Vector3d()));
                mass += m;
            }
            assertTrue(
                    helper,
                    "it all balances at the mass-weighted centre",
                    rig.physics.skeletalCenterOfMass().distance(sum.div(mass)) < 1e-6);
            rig.physics.setAllUseCcd(true);
            for (int i = 0; i < running.bodyCount(); i++) {
                assertTrue(
                        helper,
                        running.bodySource(i).bone + " is swept",
                        running.body(i).isBullet());
            }
        }
        helper.succeed();
    }

    /**
     * ⭐ The joints' motors: with them on and Update Joints From Animation, the braid holds the animation's bend; off, it
     * hangs; a joint whose angles are all held to 0 is locked straight whatever its motor wants.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void motorsHoldTheAnimationsBendAndALockedJointStaysStraight(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            // free to turn: the generator's limits would hold the bend short of what the motor asks
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, asset -> constraintOf(asset, "braid_2")
                    .profile
                    .angularMotion(JointMotion.FREE, JointMotion.FREE, JointMotion.FREE));
            // ⚠️ two links, gravity off: a motor's strength is per unit of its own two bodies' inertia (UE's
            // acceleration
            // mode), so it neither holds the whole braid hanging below it out sideways nor damps the braid swaying as
            // one
            // about the head — measured, a five-link braid swayed ±6° about the bend at about 1 Hz for as long as it
            // ran
            rig.physics.termBodiesBelow("braid_3");
            rig.physics.setEnableGravity(false);
            // sideways: bent back or forward, the braid's end would come up against the head
            Quaternionf bend = new Quaternionf().rotateZ((float) Math.toRadians(50));
            rig.animation.setRotation(rig.skeleton.indexOf("braid_2"), bend.x, bend.y, bend.z, bend.w);
            PoseSourcePhysicsGameTest.run(scene, rig, 1.5f);
            float limp = localTurnOff(rig, "braid_2");
            assertTrue(helper, "with no motors it stays off the bend: " + limp + "°", limp > 25);
            rig.physics.setUpdateJointsFromAnimation(true);
            rig.physics.setAllMotorsAngularPositionDrive(true, true, false);
            // ⚠️ and the velocity drive with it, as UE's active ragdolls have it: the position drive alone is an
            // undamped
            // spring, the damping is the velocity drive's (the braid swung about the bend for as long as it was
            // watched)
            rig.physics.setAllMotorsAngularVelocityDrive(true, true, false);
            rig.physics.setAllMotorsAngularDriveParams(new SpringSetting(10, 1), 0, false);
            PoseSourcePhysicsGameTest.run(scene, rig, 2f);
            float held = localTurnOff(rig, "braid_2");
            assertTrue(helper, "with them it holds the bend: " + held + "°", held < 12);
            // UE: switched off, the joints keep the last target and the motors as gameplay set them
            rig.physics.setUpdateJointsFromAnimation(false);
            PoseSourcePhysicsGameTest.run(scene, rig, 1f);
            assertTrue(
                    helper,
                    "no longer aiming, it still holds the bend: " + localTurnOff(rig, "braid_2") + "°",
                    localTurnOff(rig, "braid_2") < 12
                            && rig.physics
                                    .instance()
                                    .runningProfile(rig.physics.instance().jointIndexOf("braid_2"))
                                    .slerpDrive
                                    .velocityDrive);
            rig.physics.setAngularLimits("braid_2", 0, 0, 0);
            PoseSourcePhysicsGameTest.run(scene, rig, 1f);
            JointAngles angles = new JointAngles();
            assertTrue(helper, "the angles read", rig.physics.currentJointAngles("braid_2", angles));
            assertTrue(
                    helper,
                    "locked straight: swing " + Math.toDegrees(angles.swing) + "°, twist "
                            + Math.toDegrees(angles.twist),
                    Math.toDegrees(angles.swing) < 5 && Math.abs(Math.toDegrees(angles.twist)) < 5);
        }
        helper.succeed();
    }

    /**
     * ⭐ Break Constraint: the joint gone, what hangs from it simulating with its own joints' drives off, and the push sends
     * it off; a joint pulled past its breaking force breaks by itself and the source is told, by index and name.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aJointBrokenLetsWhatHangsFromItGoAndOnePulledApartSaysSo(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = braid(scene, null);
            rig.physics.setAllBodiesBelowSimulatePhysics("braid_1", true, true);
            rig.physics.setBodySimulatePhysics("braid_4", false);
            PoseSourcePhysicsGameTest.run(scene, rig, 0.3f);
            rig.physics.breakConstraint(new Vector3f(0, 0, 0.5f), rig.physics.centerOfMass("braid_3"), "braid_3");
            PhysicsAssetInstance running = rig.physics.instance();
            int joint = running.jointIndexOf("braid_3");
            assertTrue(helper, "the joint is broken", running.joint(joint) == null);
            assertTrue(helper, "what hangs from it simulates, braid_4 too", rig.physics.isSimulatingPhysics("braid_4"));
            ConstraintProfile below = running.runningProfile(running.jointIndexOf("braid_4"));
            assertTrue(
                    helper,
                    "its own joint's drives are off",
                    !below.slerpDrive.positionDrive
                            && !below.twistDrive.positionDrive
                            && !below.swingDrive.positionDrive);
            double link = bodyAt(rig, "braid_2").distance(bodyAt(rig, "braid_3"));
            PoseSourcePhysicsGameTest.run(scene, rig, 1f);
            assertTrue(
                    helper,
                    "and it fell away: " + link + " → " + bodyAt(rig, "braid_2").distance(bodyAt(rig, "braid_3")),
                    bodyAt(rig, "braid_2").distance(bodyAt(rig, "braid_3")) > link + 1);
            assertTrue(helper, "a joint broken on purpose is not told", rig.broken.isEmpty());
        }
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            int[] index = {-1};
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, asset -> {
                PhysicsConstraint weak = constraintOf(asset, "braid_3");
                weak.profile.linearBreakable = true;
                weak.profile.linearBreakThreshold = 1e-4f;
                index[0] = asset.constraints.indexOf(weak);
            });
            PoseSourcePhysicsGameTest.run(scene, rig, 0.5f);
            assertTrue(
                    helper,
                    "the weak joint broke and said so: " + rig.broken,
                    rig.broken.equals(List.of(index[0] + ":braid_3")));
            assertTrue(helper, "its name by its index", "braid_3".equals(rig.physics.findConstraintBoneName(index[0])));
        }
        helper.succeed();
    }

    /** Set Constraint Profile swaps one joint by name; a profile it does not have leaves it, or with Default If Not Found resets it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void oneJointTakesAProfileByName(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = hangingBraid(scene, asset -> {
                ConstraintProfile stiff = constraintOf(asset, "braid_2").profile.copy();
                stiff.twistMotion = JointMotion.LOCKED;
                constraintOf(asset, "braid_2").profiles.put("stiff", stiff);
            });
            PhysicsAssetInstance running = rig.physics.instance();
            int braid2 = running.jointIndexOf("braid_2"), braid3 = running.jointIndexOf("braid_3");
            JointMotion was = running.runningProfile(braid3).twistMotion;
            rig.physics.setConstraintProfile("braid_2", "stiff", false);
            assertTrue(helper, "braid_2 is on it", running.runningProfile(braid2).twistMotion == JointMotion.LOCKED);
            rig.physics.setAllMotorsAngularPositionDrive(true, true, false);
            rig.physics.setConstraintProfile("braid_3", "stiff", false);
            assertTrue(
                    helper,
                    "braid_3 has none of that name and stays as it runs",
                    running.runningProfile(braid3).twistMotion == was
                            && running.runningProfile(braid3).slerpDrive.positionDrive);
            rig.physics.setConstraintProfile("braid_3", "stiff", true);
            assertTrue(helper, "or goes back to its default", !running.runningProfile(braid3).slerpDrive.positionDrive);
            // ⭐ a profile for all, then a motor: what runs changes, the asset every body is made from does not
            rig.physics.setConstraintProfileForAll(null, true);
            rig.physics.setAllMotorsAngularPositionDrive(true, true, false);
            PhysicsConstraint asset2 = constraintOf(rig.physics.physicsAsset(), "braid_2");
            assertTrue(helper, "the motor runs on braid_2", running.runningProfile(braid2).slerpDrive.positionDrive);
            assertTrue(
                    helper,
                    "the asset's profile is as it was",
                    !asset2.profile.slerpDrive.positionDrive
                            && asset2.profiles.get("stiff").twistMotion == JointMotion.LOCKED);
        }
        helper.succeed();
    }

    /**
     * ⭐ A pull toward the animation brings a flung braid back (with gravity off, nothing else would); the bodies made
     * again, its owner is told (UE's {@code OnSkelMeshPhysicsCreated}) and pulls the new ones, as a physical animation
     * component does; each owner's pulls are its own.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPullBringsAFlungBraidBackAndIsPutOnTheBodiesMadeAgain(GameTestHelper helper) {
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            PoseSourcePhysicsGameTest.Rig rig = braid(scene, null);
            PhysicalAnimationSettings pull = PhysicalAnimationSettings.makePhysicalAnimationSettings(
                    false, new SpringSetting(1.5f, 1), new SpringSetting(1.5f, 1), 0, 0);
            Object owner = new Object(), other = new Object();
            int[] made = {0};
            Runnable pullAgain = () -> {
                made[0]++;
                rig.physics.forEachBoneBelow(
                        "braid_1", true, bone -> rig.physics.setPhysicalAnimation(owner, bone, pull, 1));
            };
            rig.physics.registerOnPhysicsCreated(pullAgain);
            rig.physics.setAllBodiesBelowSimulatePhysics("braid_1", true, true);
            assertTrue(
                    helper,
                    "told the bodies were made, and pulled them",
                    made[0] == 1 && rig.physics.physicalAnimation(owner, "braid_5") != null);
            rig.physics.setEnableGravity(false);
            for (int round = 0; round < 2; round++) {
                PoseSourcePhysicsGameTest.run(scene, rig, 0.3f);
                rig.physics.setPhysicsLinearVelocity(new Vector3f(0, 0, 12), false, "braid_5");
                PoseSourcePhysicsGameTest.run(scene, rig, 0.1f);
                double flung = offAnimation(rig, "braid_5");
                assertTrue(helper, "round " + round + ": flung " + flung, flung > 0.1);
                PoseSourcePhysicsGameTest.run(scene, rig, 1.5f);
                double back = 0;
                for (int i = 0; i < 30; i++) {
                    scene.advance(1 / 60f);
                    rig.evaluate();
                    back = Math.max(back, offAnimation(rig, "braid_5"));
                }
                assertTrue(helper, "round " + round + ": back where the animation has it: " + back, back < 0.05);
                rig.physics.term();
                assertTrue(helper, "gone with the bodies", rig.physics.physicalAnimation(owner, "braid_5") == null);
                rig.physics.setAllBodiesBelowSimulatePhysics("braid_1", true, true);
                assertTrue(
                        helper,
                        "made again: told, and pulled again",
                        made[0] == round + 2 && rig.physics.physicalAnimation(owner, "braid_5") != null);
            }
            rig.physics.setPhysicalAnimation(other, "braid_5", pull, 1);
            rig.physics.releasePhysicalAnimation(owner);
            assertTrue(
                    helper,
                    "one owner let go, the other's pull stays",
                    rig.physics.physicalAnimation(owner, "braid_5") == null
                            && rig.physics.physicalAnimation(other, "braid_5") != null);
            rig.physics.unregisterOnPhysicsCreated(pullAgain);
            rig.physics.term();
            rig.physics.setAllBodiesBelowSimulatePhysics("braid_1", true, true);
            assertTrue(
                    helper, "no longer told", made[0] == 3 && rig.physics.physicalAnimation(owner, "braid_5") == null);
        }
        helper.succeed();
    }
}
