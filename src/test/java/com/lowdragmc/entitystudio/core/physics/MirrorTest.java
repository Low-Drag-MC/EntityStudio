package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>Left and right</b> (doc 56 §17.14, 2e-3): the other side by UE's mirror names, else by where a bone stands; a body and a
 * joint made over through model space — the ones the other side is generated with.
 */
class MirrorTest {

    private final PhysicsTestModels.Model humanoid = PhysicsTestModels.blockHumanoid();
    private final Mirror.Opposites opposites = Mirror.Opposites.of(humanoid.skeleton());

    @Test
    void namesAsUesMirrorTableNamesThem() {
        assertEquals("Arm_R", Mirror.mirrorName("Arm_L"));
        assertEquals("hand_l", Mirror.mirrorName("hand_r"));
        assertEquals("r_foot", Mirror.mirrorName("l_foot"));
        assertEquals("L_Toe", Mirror.mirrorName("R_Toe"));
        assertEquals("rightArm", Mirror.mirrorName("leftArm"));
        assertEquals("ArmLeft", Mirror.mirrorName("ArmRight"));
        assertEquals("PHY_SkirtBack_R_Side_01", Mirror.mirrorName("PHY_SkirtBack_L_Side_01"));
        assertEquals("a_L_b_R_c", Mirror.mirrorName("a_L_b_L_c"), "the last one, as UE's greedy pattern finds it");
        assertEquals("spine_01", Mirror.mirrorName("spine_01"), "the middle's own");
        assertEquals("Head", Mirror.mirrorName("Head"));
        assertNull(Mirror.mirrorName("bone12"));
        assertNull(Mirror.mirrorName("PHY_Fringe_C_01"));
    }

    @Test
    void eachBonesOtherSideByNameOrByWhereItStands() {
        assertEquals("rightArm", opposites.of("leftArm"));
        assertEquals("leftLeg", opposites.of("rightLeg"));
        assertEquals("head", opposites.of("head"), "the middle's own, by name");
        assertEquals("body", opposites.of("body"), "on the middle, by where it stands");

        // a block model's bones say no side: found where their mirror images stand
        Mirror.Opposites bones = Mirror.Opposites.of(rig(
                new String[] {"root", "bone1", "bone2", "bone3", "Skirt_R_01"},
                new float[][] {{0, 0, 0}, {5, 10, 0}, {-5, 10, 0}, {3, 4, 0}, {-2, 6, 1}}));
        assertEquals("bone2", bones.of("bone1"));
        assertEquals("bone1", bones.of("bone2"));
        assertEquals("root", bones.of("root"));
        assertNull(bones.of("bone3"), "nothing stands where its mirror image does");
        assertNull(bones.of("Skirt_R_01"), "its name says right and there is no left");
    }

    @Test
    void aBodyMadeOverIsTheOneTheOtherSideIsGeneratedWith() {
        PhysicsAsset asset =
                PhysicsAssetGenerator.generate(humanoid.skeleton(), humanoid.meshes(), new GeneratorSettings());
        PhysicsBody left = asset.body("leftArm"), right = asset.body("rightArm");
        left.centerOfMassNudge.set(0.1f, -0.2f, 0.05f);
        PhysicsBody made = right.copy();
        assertTrue(Mirror.across(Mirror.BodyPart.SHAPES, left, made, opposites));
        assertTrue(Mirror.across(Mirror.BodyPart.MASS, left, made, opposites));
        assertEquals(right.shapes.size(), made.shapes.size());
        for (int i = 0; i < made.shapes.size(); i++) {
            assertSameShape(right.shapes.get(i), made.shapes.get(i), modelFrom("rightArm"));
        }
        // the nudge, in model space, the reflection of the left's
        Vector3f nudge = modelFrom("rightArm").transformDirection(new Vector3f(made.centerOfMassNudge));
        Vector3f leftNudge = modelFrom("leftArm").transformDirection(new Vector3f(left.centerOfMassNudge));
        assertTrue(nudge.distance(-leftNudge.x, leftNudge.y, leftNudge.z) < 1e-5f, nudge + " " + leftNudge);
    }

    @Test
    void aJointMadeOverOntoTheOtherSidesKeepsItsWayOfWritingIt() {
        // the humanoid table's arms twist about a bend across the body, the same way on both sides
        PhysicsAsset asset =
                PhysicsAssetGenerator.generate(humanoid.skeleton(), humanoid.meshes(), new GeneratorSettings());
        PhysicsConstraint left = Mirror.jointOf(asset, "leftArm"), right = Mirror.jointOf(asset, "rightArm");
        assertNotNull(left);
        assertNotNull(right);
        left.profile.lowerTwistLimit = -10;
        left.profile.upperTwistLimit = 30;
        left.profile.orientationTarget.rotationAxis(0.4f, 1, 0, 0);
        PhysicsConstraint made = right.copy();
        boolean turned = Mirror.turned(left, made, opposites);
        assertFalse(turned);
        assertTrue(Mirror.across(Mirror.JointPart.FRAMES, left, made, opposites, turned));
        Mirror.across(Mirror.JointPart.SETTINGS, left, made, opposites, turned);

        // where the other side's generated joint is, its twist axis the generated one's
        Skeleton rig = humanoid.skeleton();
        Vector3f at = modelFrom(rig, made.childBone).transformPosition(new Vector3f(made.childPosition));
        Vector3f generatedAt = modelFrom(rig, right.childBone).transformPosition(new Vector3f(right.childPosition));
        assertTrue(at.distance(generatedAt) < 1e-4f, at + " " + generatedAt);
        Vector3f twist = axisX(rig, made.childBone, made.childRotation);
        Vector3f generatedTwist = axisX(rig, right.childBone, right.childRotation);
        assertEquals(1, twist.dot(generatedTwist), 1e-4f, twist + " " + generatedTwist);
        assertEquals(
                1,
                axisX(rig, made.parentBone, made.parentRotation)
                        .dot(axisX(rig, right.parentBone, right.parentRotation)),
                1e-4f);
        // a bend across the body mirrored is the same bend: the limits and a twist target as they were
        assertEquals(-10, made.profile.lowerTwistLimit, 1e-6f);
        assertEquals(30, made.profile.upperTwistLimit, 1e-6f);
        assertEquals(left.profile.orientationTarget.x, made.profile.orientationTarget.x, 1e-6f);
    }

    @Test
    void aJointWithNoneAcrossTwistingAlongItsLimbIsMadeAlongTheOtherAndTwistsTheOtherWay() {
        Skeleton rig = rig(new String[] {"root", "bone1", "bone2"}, new float[][] {{0, 0, 0}, {5, 10, 0}, {-5, 10, 0}});
        Mirror.Opposites bones = Mirror.Opposites.of(rig);
        Vector3f limb = new Vector3f(1, -2, 0).normalize();
        PhysicsConstraint left = new PhysicsConstraint("bone1", "root");
        left.childRotation.rotationTo(new Vector3f(1, 0, 0), limb);
        left.parentRotation.set(left.childRotation);
        left.parentPosition.set(5, 10, 0);
        left.profile.lowerTwistLimit = -10;
        left.profile.upperTwistLimit = 30;
        PhysicsConstraint made = new PhysicsConstraint("bone2", "root");
        boolean turned = Mirror.turned(left, null, bones);
        assertTrue(turned, "along a limb: its twist axis along the other limb");
        Mirror.across(Mirror.JointPart.FRAMES, left, made, bones, turned);
        Mirror.across(Mirror.JointPart.SETTINGS, left, made, bones, turned);
        Vector3f twist = axisX(rig, "bone2", made.childRotation);
        assertTrue(twist.distance(-limb.x, limb.y, limb.z) < 1e-5f, twist.toString());
        assertTrue(modelFrom(rig, "root")
                        .transformPosition(new Vector3f(made.parentPosition))
                        .distance(-5, 10, 0)
                < 1e-5f);
        assertEquals(-30, made.profile.lowerTwistLimit, 1e-6f, "the other way round: the limits swapped and turned");
        assertEquals(10, made.profile.upperTwistLimit, 1e-6f);
    }

    private static Vector3f axisX(Skeleton rig, String bone, Quaternionf frame) {
        Quaternionf boneTurn = modelFrom(rig, bone).getNormalizedRotation(new Quaternionf());
        return boneTurn.mul(frame, new Quaternionf()).transform(new Vector3f(1, 0, 0));
    }

    private Matrix4f modelFrom(String bone) {
        return modelFrom(humanoid.skeleton(), bone);
    }

    private static Matrix4f modelFrom(Skeleton rig, String bone) {
        return rig.bindComponentTransform(rig.indexOf(bone), new Matrix4f(), new Matrix4f());
    }

    /** The same shape in model space, however its frame is written: its centre, size, and the line or box it spans. */
    private static void assertSameShape(PhysicsShape expected, PhysicsShape actual, Matrix4f bone) {
        assertEquals(expected.kind, actual.kind);
        List<Vector3f> want = points(expected, bone), got = points(actual, bone);
        for (Vector3f point : want) {
            assertTrue(got.stream().anyMatch(p -> p.distance(point) < 1e-4f), point + " not in " + got);
        }
        assertEquals(expected.radius, actual.radius, 1e-6f);
        assertEquals(expected.halfHeight, actual.halfHeight, 1e-6f);
    }

    private static List<Vector3f> points(PhysicsShape shape, Matrix4f bone) {
        List<Vector3f> points = new ArrayList<>();
        Vector3f h = shape.halfExtents;
        float[][] corners =
                switch (shape.kind) {
                    case BOX ->
                        new float[][] {
                            {h.x, h.y, h.z},
                            {-h.x, h.y, h.z},
                            {h.x, -h.y, h.z},
                            {h.x, h.y, -h.z},
                            {-h.x, -h.y, h.z},
                            {-h.x, h.y, -h.z},
                            {h.x, -h.y, -h.z},
                            {-h.x, -h.y, -h.z}
                        };
                    case CAPSULE -> new float[][] {{0, shape.halfHeight, 0}, {0, -shape.halfHeight, 0}};
                    default -> new float[][] {{0, 0, 0}};
                };
        for (float[] c : corners) {
            Vector3f local =
                    shape.rotation.transform(new Vector3f(c[0], c[1], c[2])).add(shape.center);
            points.add(bone.transformPosition(local));
        }
        return points;
    }

    /** Bones hanging off the first, at these places in model space. */
    static Skeleton rig(String[] names, float[][] at) {
        Joint[] joints = new Joint[names.length];
        LocalPose bind = new LocalPose(names.length);
        bind.identity();
        for (int j = 0; j < names.length; j++) {
            joints[j] = new Joint(names[j], j == 0 ? -1 : 0);
            float[] p = at[j], q = j == 0 ? new float[3] : at[0];
            bind.setTranslation(j, p[0] - q[0], p[1] - q[1], p[2] - q[2]);
        }
        return new Skeleton(joints, bind);
    }
}
