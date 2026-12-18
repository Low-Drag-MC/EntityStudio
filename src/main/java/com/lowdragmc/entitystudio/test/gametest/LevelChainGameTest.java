package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * <b>A trail's chain of an animated arm keeps its precision however far out the tree stands</b> (doc 27 §11): a tree
 * put in the level far out, an arm bound to its skeleton, and the chain an effect's frames are kept as, from the blade
 * under the hand and from the hand bone. Each is measured from where the tree stands, so halfway between two frames is
 * found to a micrometre a million blocks out, where a float of the position itself is a sixteenth of a block off.
 */
@GameTestHolder(EntityStudio.MODID)
public final class LevelChainGameTest {

    private static final float BLADE = 1.2f;

    private LevelChainGameTest() {}

    /** Shoulder, elbow and hand, turned as a test says; the hand bound to its joint, a blade under it. */
    private static final class Arm implements IPoseSource {
        final Skeleton skeleton = new Skeleton(
                new Joint[] {
                    new Joint("root", -1), new Joint("shoulder", 0), new Joint("elbow", 1), new Joint("hand", 2)
                },
                new LocalPose(4));
        final LocalPose local = new LocalPose(4);
        final ModelPose pose = new ModelPose(4);
        final ESObject rig = new ESObject("Rig");
        final ESObject hand = new ESObject("Hand");
        final ESObject blade = new ESObject("Blade");
        int version;

        Arm() {
            rig.addChild(hand);
            hand.addChild(blade);
            blade.transform().localPosition(0f, 0f, -BLADE);
        }

        void bind() {
            hand.transform().bindToJoint(this, 3);
        }

        void turn(double shoulder, double elbow) {
            local.identity();
            local.setTranslation(1, 0f, 1.5f, 0f);
            Quaternionf q = new Quaternionf().rotationX((float) shoulder);
            local.setRotation(1, q.x, q.y, q.z, q.w);
            local.setTranslation(2, 0f, 0f, -1f);
            q.rotationX((float) elbow);
            local.setRotation(2, q.x, q.y, q.z, q.w);
            local.setTranslation(3, 0f, 0f, -0.9f);
            pose.computeFrom(skeleton, local);
            version++;
        }

        /** The blade's tip where the tree stands at {@code x}, worked out in doubles. */
        static Vector3d truth(double x, double y, double z, float yaw, double shoulder, double elbow) {
            return new Matrix4d()
                    .translation(x, y, z)
                    .rotateY(yaw)
                    .translate(0, 1.5, 0)
                    .rotateX(shoulder)
                    .translate(0, 0, -1)
                    .rotateX(elbow)
                    .translate(0, 0, -0.9 - BLADE)
                    .getTranslation(new Vector3d());
        }

        @Override
        public Skeleton poseSkeleton() {
            return skeleton;
        }

        @Override
        public ModelPose modelPose() {
            return pose;
        }

        @Override
        public ESObject poseRoot() {
            return rig;
        }

        @Override
        public int poseVersion() {
            return version;
        }
    }

    /**
     * Two frames of the arm a step apart, the tree moved between them: each chain ends where the object's level matrix
     * from the same origin is, to the bit (where the tree is, worked out once a chain, is the same matrix), and halfway
     * is halfway round each joint and halfway along the step, to a micrometre, at ten thousand, a hundred thousand and a
     * million blocks out.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChainFarOutIsMeasuredFromItsTree(GameTestHelper helper) {
        float yaw = 0.3f;
        for (double out : new double[] {1e4, 1e5, 1e6}) {
            Arm arm = new Arm();
            double x = out + 0.37, y = 64.25, z = -out;
            PrefabInstance tree = PrefabInstance.placedIn(
                            helper.getLevel(), new Vec3(x, y, z), new Quaternionf().rotationY(yaw))
                    .adopt(arm.rig);
            try {
                arm.bind();
                arm.turn(0.2, 0.3);
                TransformChain from = arm.blade.levelChain(new TransformChain(), 1f);
                Matrix4f level =
                        arm.blade.levelMatrix(new Matrix4f(), 1f, from.originX(), from.originY(), from.originZ());
                assertEq(helper, out + ": the chain ends where the blade is", level, from.matrix(new Matrix4f()));
                assertEq(helper, out + ": measured from where the tree stands", x, from.originX(), 0.0);
                assertEq(helper, out + ": through the tree, rig, three joints, hand and blade", 7, from.size());

                tree.place(new Vec3(x + 0.5, y, z), new Quaternionf().rotationY(yaw));
                arm.turn(1.0, 0.6);
                TransformChain to = arm.blade.levelChain(new TransformChain(), 1f);
                Matrix4f half = from.blend(to, 0.5f, new Matrix4f());
                assertTrue(helper, out + ": halfway is answered", half != null);
                Vector3d at = new Vector3d(half.m30(), half.m31(), half.m32())
                        .add(from.originX(), from.originY(), from.originZ());
                Vector3d truth = Arm.truth(x + 0.25, y, z, yaw, 0.6, 0.45);
                // what a float of the frame's own matrix makes of the tip there, for scale
                Matrix4f own = arm.blade.levelMatrix(new Matrix4f(), 1f);
                Vector3d ownTruth = Arm.truth(x + 0.5, y, z, yaw, 1.0, 0.6);
                EntityStudio.LOGGER.info(String.format(
                        "[LevelChain] %.0e out: halfway off by %.7f; the frame's own float matrix %.5f",
                        out, at.distance(truth), ownTruth.distance(own.m30(), own.m31(), own.m32())));
                assertEq(helper, out + ": halfway round each joint and along the step", 0.0, at.distance(truth), 1e-4);

                // and the hand bone's chain, as a notify anchored to the bone keeps it
                TransformChain bone = new TransformChain();
                assertTrue(helper, out + ": the hand bone", new PoseBoneLocator(arm).boneChain("hand", bone, 1f));
                Matrix4f handLevel = arm.rig
                        .levelMatrix(new Matrix4f(), 1f, bone.originX(), bone.originY(), bone.originZ())
                        .mul(arm.pose.matrix(3));
                assertEq(
                        helper,
                        out + ": the bone's chain ends where the bone is",
                        handLevel,
                        bone.matrix(new Matrix4f()));
                assertEq(helper, out + ": through the tree, rig and four joints", 6, bone.size());
            } finally {
                tree.destroy();
            }
        }
        helper.succeed();
    }
}
