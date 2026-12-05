package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsHandle;
import com.lowdragmc.entitystudio.runtime.physics.PreviewPhysicsScene;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.entity.StepUpOn;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.Shape;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A pose source's physics (doc 56 §7.1, §17.13, 2d-1) — UE's skeletal mesh component's: a source that simulates
 * falls to the floor and its pose lies there; the bodies that do not simulate follow the animation; how much of a body the
 * pose takes is its weight, in its parent's space; a part switched on alone moves alone. Each in a scene of its own (the
 * editor preview's kind), stepped by the test a drawn frame at a time.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PoseSourcePhysicsGameTest {

    static final float FRAME = 1 / 60f;

    private PoseSourcePhysicsGameTest() {}

    /** All a pose source is to its physics: a rig, the animation's pose, the pose drawn, where it stands. */
    static final class Rig implements PoseSourcePhysics.Host {
        final PhysicsTestModels.Model model;
        final Skeleton skeleton;
        final LocalPose animation;
        final ModelPose drawn;
        final Matrix4d place = new Matrix4d();
        final PoseSourcePhysics physics = new PoseSourcePhysics(this);

        Rig(PhysicsTestModels.Model model, double x, double y, double z) {
            this.model = model;
            skeleton = model.skeleton();
            animation = new LocalPose(skeleton.jointCount());
            skeleton.copyBindPoseTo(animation);
            drawn = new ModelPose(skeleton.jointCount());
            drawn.computeFrom(skeleton, animation);
            place.translation(x, y, z);
        }

        /** A source's frame: the animation's pose, then the physics blended in. */
        void evaluate() {
            drawn.computeFrom(skeleton, animation);
            physics.blend();
        }

        Vector3d boneInWorld(String bone) {
            return inWorld(drawn, bone);
        }

        Vector3d inWorld(ModelPose pose, String bone) {
            Vector3f at = pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
            return place.transformPosition(new Vector3d(at.x, at.y, at.z));
        }

        @Override
        public Skeleton poseSkeleton() {
            return skeleton;
        }

        @Override
        public LocalPose animationPose() {
            return animation;
        }

        @Override
        public ModelPose modelPose() {
            return drawn;
        }

        @Override
        public void modelToWorld(Matrix4d dest, float partialTicks) {
            dest.set(place);
        }

        /** The joints that broke by themselves, by the asset's index and name, as the source was told */
        final List<String> broken = new ArrayList<>();

        @Override
        public void constraintBroken(int constraintIndex, String jointName) {
            broken.add(constraintIndex + ":" + jointName);
        }

        /** The joints that stayed bent, as the source was told */
        final List<String> deformed = new ArrayList<>();

        @Override
        public void plasticDeformation(int constraintIndex, String jointName) {
            deformed.add(constraintIndex + ":" + jointName);
        }

        /** The entity it is the body of, or none */
        @Nullable
        Entity entity;

        @Nullable
        @Override
        public Entity hostEntity() {
            return entity;
        }
    }

    static PhysicsAsset assetOf(PhysicsTestModels.Model model) {
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        return PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
    }

    static void run(PreviewPhysicsScene scene, Rig rig, float seconds) {
        for (float t = 0; t < seconds; t += FRAME) {
            scene.advance(FRAME);
            rig.evaluate();
        }
    }

    /**
     * Whether an entity walking into the bodies may step up onto them: their owner's answer by default (Unreal's skinned
     * mesh, {@code SkinnedMeshComponent.cpp}), and what it is set to on the running bodies.
     */
    @GameTest(template = "empty", batch = "es_pose_physics_step_up")
    @PrefixGameTestTemplate(false)
    public static void itsBodiesAreSteppedOntoAsTheirOwnerSaysUnlessSet(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 2, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(true);
            PhysicsAssetInstance bodies = rig.physics.instance();
            assertTrue(helper, "the bodies are made", bodies != null && bodies.bodyCount() > 0);
            assertTrue(helper, "their owner's answer, by default", allSay(bodies, StepUpOn.OWNER));
            rig.physics.setStepUpOn(StepUpOn.NO);
            assertTrue(helper, "no, set on the running bodies", allSay(bodies, StepUpOn.NO));
            rig.physics.term();
        }
        helper.succeed();
    }

    private static boolean allSay(PhysicsAssetInstance bodies, StepUpOn stepUpOn) {
        for (int i = 0; i < bodies.bodyCount(); i++) {
            for (Shape shape : bodies.body(i).shapes()) {
                if (EntityCollisions.stepUpOn(shape) != stepUpOn) {
                    return false;
                }
            }
        }
        return true;
    }

    @GameTest(template = "empty", batch = "es_pose_physics_falls")
    @PrefixGameTestTemplate(false)
    public static void aSourceThatSimulatesFallsToTheFloorAndItsPoseLiesThere(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            scene.setFloor(true, 0);
            Rig rig = new Rig(model, 0, 2, 0);
            // leaning well over, so it lands on its side: a block humanoid dropped upright lands on its feet and stands
            rig.place.rotateZ((float) Math.toRadians(60));
            Vector3d headStart = rig.boneInWorld("head");
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(true);
            assertTrue(
                    helper,
                    "the bodies are made and simulate",
                    rig.physics.instance() != null
                            && rig.physics.isSimulatingPhysics(null)
                            && rig.physics.isBlending());
            run(scene, rig, 3);
            Vector3d head = rig.boneInWorld("head");
            assertTrue(
                    helper,
                    "the head came down from " + headStart + " to the floor: " + head,
                    head.y < 1 && head.y > -0.05);
            for (int i = 0; i < model.skeleton().jointCount(); i++) {
                Vector3d bone = rig.boneInWorld(model.skeleton().joint(i).name());
                assertTrue(
                        helper, model.skeleton().joint(i).name() + " is not under the floor: " + bone, bone.y > -0.05);
            }
            LocalPose bind = new LocalPose(model.skeleton().jointCount());
            model.skeleton().copyBindPoseTo(bind);
            assertTrue(helper, "the animation's pose is only read", sameLocal(bind, rig.animation));
            rig.physics.term();
            rig.evaluate();
            assertTrue(
                    helper,
                    "no bodies, the animation's pose again",
                    rig.boneInWorld("head").distance(headStart) < 1e-4);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_follow")
    @PrefixGameTestTemplate(false)
    public static void bodiesThatDoNotSimulateFollowTheAnimationAndAWeightTakesThatMuchOfTheRest(
            GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(false);
            PhysicsAssetInstance bodies = rig.physics.instance();
            assertTrue(
                    helper,
                    "the bodies are made and follow the pose",
                    bodies != null && !rig.physics.isSimulatingPhysics(null) && !rig.physics.isBlending());

            // the animation moves the whole braid a block along x; a tick later its bodies are there
            rig.animation.setTranslation(0, rig.animation.tx(0) + 1, rig.animation.ty(0), rig.animation.tz(0));
            rig.evaluate();
            scene.tick();
            for (int i = 0; i < bodies.bodyCount(); i++) {
                Vector3d at = bodies.body(i).position(new Vector3d());
                Vector3d bone = rig.boneInWorld(bodies.bodySource(i).bone);
                assertTrue(
                        helper,
                        bodies.bodySource(i).bone + "'s body at its bone: " + at + " / " + bone,
                        at.distance(bone) < 1e-3);
            }

            // simulating, the braid falls; at weight 0 the pose is the animation's, at a half halfway
            rig.physics.setSimulatePhysics(true);
            run(scene, rig, 0.5f);
            ModelPose animated = new ModelPose(model.skeleton().jointCount());
            animated.computeFrom(model.skeleton(), rig.animation);
            Vector3f fallen = rig.drawn.matrix(0).getTranslation(new Vector3f());
            Vector3f still = animated.matrix(0).getTranslation(new Vector3f());
            assertTrue(helper, "the head fell: " + fallen + " from " + still, still.y - fallen.y > 0.5f);
            rig.physics.setAllBodiesPhysicsBlendWeight(0, false);
            rig.evaluate();
            assertTrue(helper, "at weight 0 the pose is the animation's", samePose(animated, rig.drawn));
            rig.physics.setAllBodiesPhysicsBlendWeight(0.5f, false);
            rig.evaluate();
            Vector3f half = rig.drawn.matrix(0).getTranslation(new Vector3f());
            Vector3f expected = new Vector3f(still).lerp(fallen, 0.5f);
            assertTrue(
                    helper,
                    "at a half the root is halfway: " + half + " / " + expected,
                    half.distance(expected) < 2e-3f);
            // UE's reason for blending in local space: every link stays on its joint, however far the physics is from
            // the animation — taken against the parent as already blended, each would be pulled off it
            Skeleton skeleton = model.skeleton();
            for (int i = 1; i < skeleton.jointCount(); i++) {
                int parent = skeleton.joint(i).parent();
                float bound = animated.matrix(i)
                        .getTranslation(new Vector3f())
                        .distance(animated.matrix(parent).getTranslation(new Vector3f()));
                float drawn = rig.drawn
                        .matrix(i)
                        .getTranslation(new Vector3f())
                        .distance(rig.drawn.matrix(parent).getTranslation(new Vector3f()));
                assertTrue(
                        helper,
                        skeleton.joint(i).name() + " on its joint at a half: " + drawn + " / " + bound,
                        Math.abs(drawn - bound) < 0.02f);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_part")
    @PrefixGameTestTemplate(false)
    public static void aPartSwitchedOnAloneMovesAloneAndAnImpulseOnItsBoneMovesIt(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            scene.setGravity(0);
            Rig rig = new Rig(model, 0, 2, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(false);
            rig.physics.setAllBodiesBelowSimulatePhysics("leftArm", true, true);
            assertTrue(
                    helper,
                    "the left arm simulates, the body does not",
                    rig.physics.isSimulatingPhysics("leftArm") && !rig.physics.isSimulatingPhysics("body"));
            Vector3d armBefore = rig.boneInWorld("leftArm");
            Vector3d bodyBefore = rig.boneInWorld("body");
            rig.physics.addImpulse(new Vector3f(0, 0, 3), "leftArm", true);
            rig.physics.addImpulse(new Vector3f(0, 0, 3), "body", true);
            run(scene, rig, 0.5f);
            Vector3d arm = rig.boneInWorld("leftArm");
            Quaternionf armTurn =
                    rig.drawn.matrix(model.skeleton().indexOf("leftArm")).getNormalizedRotation(new Quaternionf());
            assertTrue(
                    helper,
                    "the arm was pushed: it swung or moved " + armBefore + " -> " + arm + " " + armTurn,
                    arm.distance(armBefore) > 0.02 || Math.abs(armTurn.w) < 0.999f);
            assertTrue(
                    helper,
                    "the body follows its pose, not a push: " + rig.boneInWorld("body"),
                    rig.boneInWorld("body").distance(bodyBefore) < 1e-4);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_edit")
    @PrefixGameTestTemplate(false)
    public static void anAssetEditedWhileItRunsIsTakenWhereTheBodiesAreAndANewJointRemakesThem(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        PhysicsAsset asset = assetOf(model);
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(asset);
            rig.physics.setSimulatePhysics(true);
            run(scene, rig, 0.4f);
            PhysicsAssetInstance bodies = rig.physics.instance();
            assertTrue(helper, "running", bodies != null);
            int link = bodies.indexOf("braid_3");
            Vector3d at = bodies.body(link).position(new Vector3d());
            float massBefore = bodies.body(link).mass();

            // a heavier link, more damping, a bigger shape, a tighter joint: all where they are
            var source = asset.body("braid_3");
            source.massScale = 3;
            source.linearDamping = 2;
            source.shapes.getFirst().halfExtents.mul(1.5f);
            var joint = asset.constraint("braid_3");
            joint.profile.swing1Limit = 7;
            rig.physics.refresh();
            assertTrue(helper, "the same bodies, not made again", rig.physics.instance() == bodies);
            assertTrue(
                    helper,
                    "the link where it was: " + bodies.body(link).position(new Vector3d()) + " / " + at,
                    bodies.body(link).position(new Vector3d()).distance(at) < 1e-6);
            assertTrue(
                    helper,
                    "heavier: " + massBefore + " -> " + bodies.body(link).mass(),
                    bodies.body(link).mass() > massBefore * 2);
            int j = -1;
            for (int i = 0; i < bodies.jointCount(); i++) {
                if (bodies.jointSource(i).name.equals("braid_3")) {
                    j = i;
                }
            }
            float limit = bodies.joint(j).settings(new ConstraintJointSettings()).swing1Limit;
            assertTrue(
                    helper,
                    "its joint runs the new limit: " + Math.toDegrees(limit),
                    Math.abs(Math.toDegrees(limit) - 7) < 1e-3);
            run(scene, rig, 0.2f);

            // its weight edited alone, its shapes as they were: weighed from the shapes again, the nudge and the
            // inertia stretch taken once — not on top of the last weighing
            source.centerOfMassNudge.set(0, 0.05f, 0);
            source.inertiaScale.set(1, 2, 1);
            rig.physics.refresh();
            MassData first = bodies.body(link).massData(new MassData());
            source.massScale = 4;
            rig.physics.refresh();
            MassData second = bodies.body(link).massData(new MassData());
            float ratio = second.mass / first.mass;
            assertTrue(helper, "heavier again: " + first.mass + " -> " + second.mass, ratio > 1.2f);
            assertTrue(
                    helper,
                    "the centre nudged once: " + first.centerY + " / " + second.centerY,
                    Math.abs(second.centerY - first.centerY) < 1e-5f);
            assertTrue(
                    helper,
                    "the inertia only as much heavier: " + first.inertia.m00 + " × " + ratio + " / "
                            + second.inertia.m00,
                    Math.abs(second.inertia.m00 - first.inertia.m00 * ratio) < 1e-4f * Math.max(1, second.inertia.m00));

            // a joint taken away: made again, from where they had got to
            Vector3d before = rig.boneInWorld("braid_5");
            asset.constraints.removeIf(c -> c.name.equals("braid_5"));
            rig.physics.refresh();
            assertTrue(helper, "gone, to be made again", rig.physics.instance() == null);
            rig.physics.setSimulatePhysics(true);
            assertTrue(helper, "made again", rig.physics.instance() != null && rig.physics.instance() != bodies);
            rig.evaluate();
            assertTrue(
                    helper,
                    "from where the link had got to: " + rig.boneInWorld("braid_5") + " / " + before,
                    rig.boneInWorld("braid_5").distance(before) < 1e-3);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_world_pull")
    @PrefixGameTestTemplate(false)
    public static void aWorldPullHoldsTheBodiesWhereTheAnimationHasThemFollowsItAndNoStrengthLetsGo(
            GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(true);
            pullBelow(rig, null, pull(false, 5), 1);
            assertTrue(
                    helper,
                    "every body pulled",
                    rig.physics.physicalAnimation(PULLER, "head") != null
                            && rig.physics.physicalAnimation(PULLER, "braid_5") != null);
            run(scene, rig, 1);
            Vector3d head = rig.boneInWorld("head"), tip = rig.boneInWorld("braid_5");
            ModelPose animated = animated(rig);
            assertTrue(
                    helper,
                    "held up against gravity where the animation has it: head " + head + ", tip " + tip,
                    head.distance(rig.inWorld(animated, "head")) < 0.06
                            && tip.distance(rig.inWorld(animated, "braid_5")) < 0.1);

            // the animation walks a block along x: the bodies go with it
            rig.animation.setTranslation(0, rig.animation.tx(0) + 1, rig.animation.ty(0), rig.animation.tz(0));
            run(scene, rig, 1);
            animated = animated(rig);
            assertTrue(
                    helper,
                    "followed to " + rig.inWorld(animated, "head") + ": " + rig.boneInWorld("head"),
                    rig.boneInWorld("head").distance(rig.inWorld(animated, "head")) < 0.08);

            // UE's strength multiplier at 0: nothing holds them
            pullBelow(rig, null, pull(false, 5), 0);
            run(scene, rig, 0.5f);
            assertTrue(
                    helper,
                    "let go, it falls: " + rig.boneInWorld("head"),
                    rig.inWorld(animated, "head").y - rig.boneInWorld("head").y > 0.5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_local_pull")
    @PrefixGameTestTemplate(false)
    public static void aLocalPullTurnsALinkToTheAnimationsAngleToTheBodyAbove(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        float[] off = new float[2];
        for (int pulled = 0; pulled < 2; pulled++) {
            // no gravity: only the pull turns anything
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                scene.setGravity(0);
                Rig rig = new Rig(model, 0, 3, 0);
                rig.physics.setScene(scene);
                rig.physics.setPhysicsAsset(free(assetOf(model)));
                // the last link alone simulates; the rest follow the animation
                rig.physics.setSimulatePhysics(false);
                rig.physics.setBodySimulatePhysics("braid_5", true);
                if (pulled == 1) {
                    pullBelow(rig, "braid_5", pull(true, 6), 1);
                    assertTrue(
                            helper,
                            "the link is pulled, nothing else",
                            rig.physics.physicalAnimation(PULLER, "braid_5") != null
                                    && rig.physics.physicalAnimation(PULLER, "braid_4") == null);
                }
                // made hanging as bound; then the animation turns it 50° back from the link above
                raise(rig, "braid_5", 50);
                run(scene, rig, 1);
                int link = rig.skeleton.indexOf("braid_5");
                Quaternionf drawn = rig.drawn.matrix(link).getNormalizedRotation(new Quaternionf());
                Quaternionf wanted = animated(rig).matrix(link).getNormalizedRotation(new Quaternionf());
                off[pulled] = degrees(drawn, wanted);
            }
        }
        assertTrue(
                helper,
                "unpulled the link keeps the turn it was made with (" + off[0] + "° off the animation's); pulled it "
                        + "turns to it (" + off[1] + "° off)",
                off[0] > 40 && off[1] < 5);

        // relative to the body above, not to where the animation has it: the link above is held turned 40° off its
        // animation by a pin — pulled toward the world's animated turn, the last link would stay 40° off it
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            scene.setGravity(0);
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(free(assetOf(model)));
            rig.physics.setSimulatePhysics(false);
            rig.physics.setBodySimulatePhysics("braid_4", true);
            rig.physics.setBodySimulatePhysics("braid_5", true);
            pullBelow(rig, "braid_5", pull(true, 6), 1);
            PhysicsAssetInstance bodies = rig.physics.instance();
            Body above = bodies.body(bodies.indexOf("braid_4"));
            Quaternionf aboveTurn = above.rotation(new Quaternionf());
            PhysicsHandle pin = new PhysicsHandle(scene);
            pin.softLinearConstraint = false;
            pin.softAngularConstraint = false;
            pin.grab(above, above.position(new Vector3d()), aboveTurn, true);
            pin.setTargetRotation(
                    new Quaternionf().rotationX((float) Math.toRadians(40)).mul(aboveTurn));
            run(scene, rig, 1.5f);
            Quaternionf aboveNow =
                    rig.drawn.matrix(rig.skeleton.indexOf("braid_4")).getNormalizedRotation(new Quaternionf());
            Quaternionf linkNow =
                    rig.drawn.matrix(rig.skeleton.indexOf("braid_5")).getNormalizedRotation(new Quaternionf());
            Quaternionf linkAnimated =
                    animated(rig).matrix(rig.skeleton.indexOf("braid_5")).getNormalizedRotation(new Quaternionf());
            float toAbove = degrees(linkNow, aboveNow), toAnimation = degrees(linkNow, linkAnimated);
            assertTrue(
                    helper,
                    "the link above turned 40° by its pin: " + degrees(aboveNow, aboveTurn),
                    degrees(aboveNow, aboveTurn) > 30);
            assertTrue(
                    helper,
                    "the last link turned with the body above (" + toAbove + "° from it), not held to the world ("
                            + toAnimation + "° from its animated turn)",
                    toAbove < 5 && toAnimation > 30);
            pin.release();
        }
        helper.succeed();
    }

    /** The angle between two turns, the short way round. */
    static float degrees(Quaternionf a, Quaternionf b) {
        float angle = (float) Math.toDegrees(a.difference(b, new Quaternionf()).angle());
        return Math.min(angle, 360 - angle);
    }

    @GameTest(template = "empty", batch = "es_pose_physics_joint_motors")
    @PrefixGameTestTemplate(false)
    public static void jointsDrivenToAnAngleAimAtTheAnimationsWithUpdateJointsFromAnimation(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        // the closest the tip came to the animation's tip, and the furthest it went from where it was made
        double[] toAnimation = {Double.MAX_VALUE, Double.MAX_VALUE}, fromBind = new double[2];
        for (int update = 0; update < 2; update++) {
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                scene.setGravity(0);
                Rig rig = new Rig(model, 0, 3, 0);
                PhysicsAsset asset = free(assetOf(model));
                for (var constraint : asset.constraints) {
                    constraint.profile.angularDriveMode = AngularDriveMode.SLERP;
                    constraint.profile.slerpDrive.positionDrive = true;
                    constraint.profile.slerpDrive.velocityDrive = true;
                    constraint.profile.slerpDrive.spring.frequency = 6;
                }
                rig.physics.setScene(scene);
                rig.physics.setPhysicsAsset(asset);
                rig.physics.setSimulatePhysics(true);
                rig.physics.setBodySimulatePhysics("head", false);
                rig.physics.setUpdateJointsFromAnimation(update == 1);
                Vector3d bindTip = rig.boneInWorld("braid_5");
                // made at the bind pose; then the animation lifts the braid
                raise(rig, "braid_1", 40);
                // the drives are per unit of each link's own inertia (acceleration mode, UE's), so the five links turn
                // as a slow pendulum that swings past and back: measured where it gets to, not where it is at one
                // moment
                for (int frame = 0; frame < 3 / FRAME; frame++) {
                    run(scene, rig, FRAME);
                    toAnimation[update] = Math.min(
                            toAnimation[update],
                            rig.boneInWorld("braid_5").distance(rig.inWorld(animated(rig), "braid_5")));
                    fromBind[update] = Math.max(
                            fromBind[update], rig.boneInWorld("braid_5").distance(bindTip));
                }
            }
        }
        assertTrue(
                helper,
                "off, the drives hold the profile's angle (the bind pose's): went " + fromBind[0] + " from it",
                fromBind[0] < 0.05);
        assertTrue(
                helper,
                "on, they turn the braid to the animation's: came within " + toAnimation[1] + " of it, " + fromBind[1]
                        + " from the bind pose",
                toAnimation[1] < 0.05 && fromBind[1] > 0.2);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_handle")
    @PrefixGameTestTemplate(false)
    public static void aHandleCarriesABodyToItsTargetAPinHoldsOneStillAndLettingGoLetsItSwing(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(true);
            PhysicsAssetInstance bodies = rig.physics.instance();
            Body head = bodies.body(bodies.indexOf("head"));

            // the head taken on the editor's spring, the braid hanging from it, and carried aside and up
            Vector3d headAt = head.position(new Vector3d());
            PhysicsHandle hand = new PhysicsHandle(scene);
            hand.grab(head, headAt, new Quaternionf(), true);
            Vector3d target = new Vector3d(headAt).add(0.5, 0.5, 0);
            hand.setTargetLocation(target);
            run(scene, rig, 1.5f);
            Vector3d held = hand.heldPoint(scene.partialTick(), new Vector3d());
            assertTrue(
                    helper, "the head carried to " + target + ": " + held, held != null && held.distance(target) < 0.1);
            hand.release();
            assertTrue(helper, "let go", hand.grabbed() == null);
            run(scene, rig, 0.4f);
            assertTrue(
                    helper,
                    "let go, it falls: " + head.position(new Vector3d()),
                    target.y - head.position(new Vector3d()).y > 0.5);
        }
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(true);
            PhysicsAssetInstance bodies = rig.physics.instance();
            Body link = bodies.body(bodies.indexOf("braid_3")), head = bodies.body(bodies.indexOf("head"));

            // a link pinned where it is, rigidly: it stays there while the rest hangs from it
            Vector3d linkAt = link.position(new Vector3d());
            PhysicsHandle pin = new PhysicsHandle(scene);
            pin.softLinearConstraint = false;
            pin.softAngularConstraint = false;
            pin.grab(link, linkAt, link.rotation(new Quaternionf()), true);
            run(scene, rig, 1);
            assertTrue(
                    helper,
                    "the pinned link has not moved: " + link.position(new Vector3d()) + " / " + linkAt,
                    link.position(new Vector3d()).distance(linkAt) < 0.02);
            assertTrue(
                    helper,
                    "the head hangs from it, not fallen away: " + head.position(new Vector3d()),
                    head.position(new Vector3d()).distance(linkAt) < 1);
            pin.release();
            run(scene, rig, 0.5f);
            assertTrue(helper, "the pin let go, it falls", linkAt.y - link.position(new Vector3d()).y > 0.5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_pose_physics_teleport")
    @PrefixGameTestTemplate(false)
    public static void aTeleportTakesEveryBodyAlongKeepingItsSpeedAndFlingsNothing(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
            Rig rig = new Rig(model, 0, 3, 0);
            rig.physics.setScene(scene);
            rig.physics.setPhysicsAsset(assetOf(model));
            rig.physics.setSimulatePhysics(true);
            // the head goes with the source, the braid swings from it as the source walks along x
            rig.physics.setBodySimulatePhysics("head", false);
            for (int i = 0; i < 30; i++) {
                rig.place.translateLocal(0.04, 0, 0);
                scene.advance(FRAME);
                rig.evaluate();
            }
            PhysicsAssetInstance bodies = rig.physics.instance();
            int count = bodies.bodyCount();
            Vector3d[] at = new Vector3d[count];
            Vector3f[] speed = new Vector3f[count];
            for (int i = 0; i < count; i++) {
                at[i] = bodies.body(i).position(new Vector3d());
                speed[i] = bodies.body(i).linearVelocity(new Vector3f());
            }
            Matrix4d before = new Matrix4d(rig.place);
            rig.place.translateLocal(6, 0, 0);
            rig.physics.teleport(before);
            for (int i = 0; i < count; i++) {
                String bone = bodies.bodySource(i).bone;
                Vector3d now = bodies.body(i).position(new Vector3d());
                assertTrue(
                        helper,
                        bone + " six blocks on, at once: " + at[i] + " -> " + now,
                        now.distance(new Vector3d(at[i]).add(6, 0, 0)) < 1e-5);
                assertTrue(
                        helper,
                        bone + " keeps its speed: " + speed[i] + " / "
                                + bodies.body(i).linearVelocity(new Vector3f()),
                        bodies.body(i).linearVelocity(new Vector3f()).distance(speed[i]) < 1e-4f);
            }
            scene.tick();
            rig.evaluate();
            // moved six blocks in one tick instead, the head would be driven at 120 blocks a second and the braid flung
            for (int i = 0; i < count; i++) {
                Vector3f after = bodies.body(i).linearVelocity(new Vector3f());
                assertTrue(
                        helper,
                        bodies.bodySource(i).bone + " not flung: " + speed[i] + " -> " + after,
                        after.distance(speed[i]) < 3);
            }
        }
        helper.succeed();
    }

    /**
     * Told its object was teleported (a script's Set Position with Teleport), the next tick carries every body along
     * however short the way — a block, far under what counts as a jump by itself — and flings nothing. Moved the same
     * block untold, the head is driven there over the tick and the braid swung.
     */
    @GameTest(template = "empty", batch = "es_pose_physics_teleport")
    @PrefixGameTestTemplate(false)
    public static void toldOfATeleportTheNextTickCarriesTheBodiesHoweverShortTheWay(GameTestHelper helper) {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        float[] worstChange = new float[2];
        for (int told = 0; told < 2; told++) {
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                Rig rig = new Rig(model, 0, 3, 0);
                rig.physics.setScene(scene);
                rig.physics.setPhysicsAsset(assetOf(model));
                rig.physics.setSimulatePhysics(true);
                rig.physics.setBodySimulatePhysics("head", false);
                for (int i = 0; i < 30; i++) {
                    rig.place.translateLocal(0.04, 0, 0);
                    scene.advance(FRAME);
                    rig.evaluate();
                }
                PhysicsAssetInstance bodies = rig.physics.instance();
                int count = bodies.bodyCount();
                Vector3d[] at = new Vector3d[count];
                Vector3f[] speed = new Vector3f[count];
                for (int i = 0; i < count; i++) {
                    at[i] = bodies.body(i).position(new Vector3d());
                    speed[i] = bodies.body(i).linearVelocity(new Vector3f());
                }
                rig.place.translateLocal(1, 0, 0);
                if (told == 1) {
                    rig.physics.teleported();
                }
                scene.tick();
                rig.evaluate();
                for (int i = 0; i < count; i++) {
                    float change = bodies.body(i).linearVelocity(new Vector3f()).distance(speed[i]);
                    worstChange[told] = Math.max(worstChange[told], change);
                    if (told == 1) {
                        String bone = bodies.bodySource(i).bone;
                        Vector3d now = bodies.body(i).position(new Vector3d());
                        assertTrue(
                                helper,
                                bone + " a block on: " + at[i] + " -> " + now,
                                now.distance(new Vector3d(at[i]).add(1, 0, 0)) < 0.3);
                    }
                }
            }
        }
        assertTrue(
                helper,
                "untold, the block is a move: something is flung, its speed changed by " + worstChange[0],
                worstChange[0] > 5);
        assertTrue(helper, "told, nothing is: changed by at most " + worstChange[1], worstChange[1] < 3);
        helper.succeed();
    }

    /** Whose the pulls in these tests are: a physical animation component's would be its own */
    static final Object PULLER = new Object();

    /** The bodies at and under {@code bone} (null: every one) pulled by {@link #PULLER}, {@code strength} times. */
    static void pullBelow(Rig rig, @Nullable String bone, PhysicalAnimationSettings data, float strength) {
        rig.physics.forEachBoneBelow(
                bone, true, each -> rig.physics.setPhysicalAnimation(PULLER, each, data, strength));
    }

    /** A pull of {@code hertz}, critically damped: orientation only (local), or orientation and position (world). */
    static PhysicalAnimationSettings pull(boolean local, float hertz) {
        PhysicalAnimationSettings settings = new PhysicalAnimationSettings();
        settings.local = local;
        settings.orientation.frequency = hertz;
        settings.position.frequency = hertz;
        return settings;
    }

    /** Every joint free to turn, so only what the test drives moves them. */
    static PhysicsAsset free(PhysicsAsset asset) {
        for (var constraint : asset.constraints) {
            constraint.profile.angularMotion(JointMotion.FREE, JointMotion.FREE, JointMotion.FREE);
        }
        return asset;
    }

    /** The animation turns a bone back about x by {@code degrees} from where it is. */
    static void raise(Rig rig, String bone, float degrees) {
        int joint = rig.skeleton.indexOf(bone);
        Quaternionf turn =
                rig.animation.getRotation(joint, new Quaternionf()).rotateLocalX((float) Math.toRadians(degrees));
        rig.animation.setRotation(joint, turn.x, turn.y, turn.z, turn.w);
    }

    static ModelPose animated(Rig rig) {
        ModelPose pose = new ModelPose(rig.skeleton.jointCount());
        pose.computeFrom(rig.skeleton, rig.animation);
        return pose;
    }

    private static boolean sameLocal(LocalPose a, LocalPose b) {
        for (int i = 0; i < a.size(); i++) {
            if (Math.abs(a.tx(i) - b.tx(i)) > 1e-6
                    || Math.abs(a.ty(i) - b.ty(i)) > 1e-6
                    || Math.abs(a.tz(i) - b.tz(i)) > 1e-6
                    || Math.abs(a.rw(i) - b.rw(i)) > 1e-6
                    || Math.abs(a.rx(i) - b.rx(i)) > 1e-6) {
                return false;
            }
        }
        return true;
    }

    private static boolean samePose(ModelPose a, @Nullable ModelPose b) {
        if (b == null || a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            Matrix4f x = a.matrix(i), y = b.matrix(i);
            if (!x.equals(y, 1e-5f)) {
                return false;
            }
        }
        return true;
    }
}
