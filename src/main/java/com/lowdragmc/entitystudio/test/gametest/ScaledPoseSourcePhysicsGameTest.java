package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.PoseSourcePhysicsGameTest.FRAME;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PreviewPhysicsScene;
import com.lowdragmc.entitystudio.test.gametest.PoseSourcePhysicsGameTest.Rig;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.function.UnaryOperator;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>A pose source's physics on a scaled rig or a scaled entity</b> does what it does unscaled: each check run on the plain
 * rig, on the same rig under a Mixamo export's armature (every bone turned a quarter and scaled 0.01) and on the plain rig
 * stood twice the size, read in the model so the three are compared alike.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScaledPoseSourcePhysicsGameTest {

    private ScaledPoseSourcePhysicsGameTest() {}

    enum Variant {
        PLAIN(model -> model, 1),
        ARMATURE(
                model -> PhysicsTestModels.underArmature(
                        model, new Quaternionf().rotationX((float) Math.toRadians(90)), 0.01f),
                1),
        ENTITY(model -> model, 2);

        final UnaryOperator<PhysicsTestModels.Model> model;
        final double scale;

        Variant(UnaryOperator<PhysicsTestModels.Model> model, double scale) {
            this.model = model;
            this.scale = scale;
        }

        Rig rig(PhysicsTestModels.Model plain, double x, double y, double z) {
            Rig rig = new Rig(model.apply(plain), x, y, z);
            rig.place.scale(scale);
            return rig;
        }
    }

    /** Simulating with nothing to move it, the pose drawn is the animation's: every bone where and as it is turned. */
    @GameTest(template = "empty", batch = "es_scaled_pose_at_rest")
    @PrefixGameTestTemplate(false)
    public static void atRestTheDrawnPoseIsTheAnimations(GameTestHelper helper) {
        for (PhysicsTestModels.Model plain :
                new PhysicsTestModels.Model[] {PhysicsTestModels.blockHumanoid(), PhysicsTestModels.braid()}) {
            for (Variant variant : Variant.values()) {
                try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                    scene.setGravity(0);
                    Rig rig = variant.rig(plain, 0, 3, 0);
                    rig.physics.setScene(scene);
                    rig.physics.setPhysicsAsset(PoseSourcePhysicsGameTest.assetOf(rig.model));
                    rig.physics.setSimulatePhysics(true);
                    PoseSourcePhysicsGameTest.run(scene, rig, 0.2f);
                    String off = offTheAnimation(rig, 0.01f, 1);
                    assertTrue(helper, variant + " " + plain.mesh().name() + ": " + off, off.isEmpty());
                }
            }
        }
        helper.succeed();
    }

    /** UE's switching a body back on puts it where its bone is drawn: there and turned as it is. */
    @GameTest(template = "empty", batch = "es_scaled_pose_put_back")
    @PrefixGameTestTemplate(false)
    public static void aBodySwitchedBackOnIsPutAtItsBone(GameTestHelper helper) {
        for (Variant variant : Variant.values()) {
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                scene.setGravity(0);
                Rig rig = variant.rig(PhysicsTestModels.braid(), 0, 3, 0);
                rig.physics.setScene(scene);
                rig.physics.setPhysicsAsset(PoseSourcePhysicsGameTest.assetOf(rig.model));
                rig.physics.setSimulatePhysics(true);
                rig.physics.setAllBodiesBelowPhysicsDisabled("braid_3", true, true);
                PoseSourcePhysicsGameTest.raise(rig, "braid_3", 40);
                rig.evaluate();
                rig.physics.setAllBodiesBelowPhysicsDisabled("braid_3", false, true);
                PhysicsAssetInstance bodies = rig.physics.instance();
                Body body = bodies.body(bodies.indexOf("braid_3"));
                Matrix4d bone =
                        new Matrix4d(rig.place).mul(new Matrix4d(rig.drawn.matrix(rig.skeleton.indexOf("braid_3"))));
                Vector3d at = body.position(new Vector3d());
                Quaternionf turn = body.rotation(new Quaternionf());
                Quaternionf boneTurn = new Matrix4f(bone).getUnnormalizedRotation(new Quaternionf());
                assertTrue(
                        helper,
                        variant + ": at its bone " + at + " / " + bone.getTranslation(new Vector3d()),
                        at.distance(bone.getTranslation(new Vector3d())) < 1e-3 * variant.scale);
                assertTrue(
                        helper,
                        variant + ": turned as its bone, " + PoseSourcePhysicsGameTest.degrees(turn, boneTurn)
                                + "° off",
                        Math.abs(turn.lengthSquared() - 1) < 1e-3
                                && PoseSourcePhysicsGameTest.degrees(turn, boneTurn) < 1);
            }
        }
        helper.succeed();
    }

    /** A world pull holds the braid up where the animation has it, against gravity. */
    @GameTest(template = "empty", batch = "es_scaled_pose_world_pull")
    @PrefixGameTestTemplate(false)
    public static void aWorldPullHoldsTheBodiesWhereTheAnimationHasThem(GameTestHelper helper) {
        for (Variant variant : Variant.values()) {
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                Rig rig = variant.rig(PhysicsTestModels.braid(), 0, 3, 0);
                rig.physics.setScene(scene);
                rig.physics.setPhysicsAsset(PoseSourcePhysicsGameTest.assetOf(rig.model));
                rig.physics.setSimulatePhysics(true);
                PoseSourcePhysicsGameTest.pullBelow(rig, null, PoseSourcePhysicsGameTest.pull(false, 5), 1);
                PoseSourcePhysicsGameTest.run(scene, rig, 1);
                String off = offTheAnimation(rig, 0.1f, 10);
                assertTrue(helper, variant + ": " + off, off.isEmpty());
            }
        }
        helper.succeed();
    }

    /** A local pull turns the last link, the only one simulating, to the animation's angle to the link above. */
    @GameTest(template = "empty", batch = "es_scaled_pose_local_pull")
    @PrefixGameTestTemplate(false)
    public static void aLocalPullTurnsALinkToTheAnimationsAngle(GameTestHelper helper) {
        for (Variant variant : Variant.values()) {
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                scene.setGravity(0);
                Rig rig = variant.rig(PhysicsTestModels.braid(), 0, 3, 0);
                rig.physics.setScene(scene);
                rig.physics.setPhysicsAsset(
                        PoseSourcePhysicsGameTest.free(PoseSourcePhysicsGameTest.assetOf(rig.model)));
                rig.physics.setSimulatePhysics(false);
                rig.physics.setBodySimulatePhysics("braid_5", true);
                PoseSourcePhysicsGameTest.pullBelow(rig, "braid_5", PoseSourcePhysicsGameTest.pull(true, 6), 1);
                PoseSourcePhysicsGameTest.raise(rig, "braid_5", 50);
                PoseSourcePhysicsGameTest.run(scene, rig, 1);
                int link = rig.skeleton.indexOf("braid_5");
                float off = PoseSourcePhysicsGameTest.degrees(
                        turnOf(rig.drawn.matrix(link)),
                        turnOf(PoseSourcePhysicsGameTest.animated(rig).matrix(link)));
                assertTrue(helper, variant + ": the link " + off + "° off the animation's turn", off < 5);
            }
        }
        helper.succeed();
    }

    /** Joints driven with Update Joints From Animation turn the braid to where the animation lifts it. */
    @GameTest(template = "empty", batch = "es_scaled_pose_joint_motors")
    @PrefixGameTestTemplate(false)
    public static void jointsDrivenFromTheAnimationTurnTheBraidToIt(GameTestHelper helper) {
        for (Variant variant : Variant.values()) {
            try (PreviewPhysicsScene scene = new PreviewPhysicsScene()) {
                scene.setGravity(0);
                Rig rig = variant.rig(PhysicsTestModels.braid(), 0, 3, 0);
                PhysicsAsset asset = PoseSourcePhysicsGameTest.free(PoseSourcePhysicsGameTest.assetOf(rig.model));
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
                rig.physics.setUpdateJointsFromAnimation(true);
                PoseSourcePhysicsGameTest.raise(rig, "braid_1", 40);
                double closest = Double.MAX_VALUE;
                int tip = rig.skeleton.indexOf("braid_5");
                for (int frame = 0; frame < 3 / FRAME; frame++) {
                    PoseSourcePhysicsGameTest.run(scene, rig, FRAME);
                    Vector3f drawn = rig.drawn.matrix(tip).getTranslation(new Vector3f());
                    Vector3f wanted =
                            PoseSourcePhysicsGameTest.animated(rig).matrix(tip).getTranslation(new Vector3f());
                    closest = Math.min(closest, drawn.distance(wanted));
                }
                assertTrue(
                        helper, variant + ": the tip came within " + closest + " of the animation's", closest < 0.05);
            }
        }
        helper.succeed();
    }

    /** Every bone of the drawn pose against the animation's in the model, or "" when all are within the bounds. */
    private static String offTheAnimation(Rig rig, float blocks, float degrees) {
        ModelPose animated = PoseSourcePhysicsGameTest.animated(rig);
        StringBuilder off = new StringBuilder();
        for (int i = 0; i < rig.skeleton.jointCount(); i++) {
            Matrix4f drawn = rig.drawn.matrix(i), wanted = animated.matrix(i);
            float distance = drawn.getTranslation(new Vector3f()).distance(wanted.getTranslation(new Vector3f()));
            float angle = PoseSourcePhysicsGameTest.degrees(turnOf(drawn), turnOf(wanted));
            if (distance > blocks || angle > degrees || !Float.isFinite(distance) || !Float.isFinite(angle)) {
                off.append(rig.skeleton.joint(i).name())
                        .append(' ')
                        .append(distance)
                        .append(" blocks ")
                        .append(angle)
                        .append("°; ");
            }
        }
        return off.toString();
    }

    /** The test's own reading of a turn: scale taken off first */
    private static Quaternionf turnOf(Matrix4f matrix) {
        return matrix.getUnnormalizedRotation(new Quaternionf()).normalize();
    }
}
