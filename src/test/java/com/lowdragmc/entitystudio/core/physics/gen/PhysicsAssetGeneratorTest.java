package com.lowdragmc.entitystudio.core.physics.gen;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.physics.*;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Generating a physics asset (doc 56 §17.5): the hull, the fitted shapes, the humanoid's names and joints, the
 * whole asset from a block humanoid and a braid, generating again over hand edits, and limits read off animations.
 */
class PhysicsAssetGeneratorTest {

    private static final float PX = 1 / 16f;

    // ---- the hull ------------------------------------------------------------------------------------------------

    @Test
    void aCubesHullIsItsEightCornersWhateverIsInside() {
        Random random = new Random(1);
        float[] points = new float[3 * 58];
        int k = 0;
        for (int corner = 0; corner < 8; corner++) {
            points[k++] = (corner & 1) == 0 ? -0.5f : 0.5f;
            points[k++] = (corner & 2) == 0 ? -0.5f : 0.5f;
            points[k++] = (corner & 4) == 0 ? -0.5f : 0.5f;
        }
        while (k < points.length) {
            points[k++] = random.nextFloat() - 0.5f;
        }
        QuickHull.Hull hull = QuickHull.build(points, points.length / 3, 128);
        assertNotNull(hull);
        assertEquals(8, hull.vertexCount());
        assertEquals(1, QuickHull.volume(hull), 1e-5);
        assertNull(
                QuickHull.build(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0}, 4, 128),
                "four points in a plane span nothing");
    }

    @Test
    void aHullCutShortKeepsTheFarthestPointsAndHoldsNoneOutsideTheFullOne() {
        Random random = new Random(2);
        float[] points = new float[3 * 300];
        for (int i = 0; i < 300; i++) {
            Vector3f p = new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f)
                    .normalize();
            points[3 * i] = p.x;
            points[3 * i + 1] = p.y * 0.5f;
            points[3 * i + 2] = p.z;
        }
        // all 300 lie on the surface, so the whole hull has every one of them
        QuickHull.Hull full = QuickHull.build(points, 300, 1000);
        QuickHull.Hull cut = QuickHull.build(points, 300, 16);
        assertNotNull(full);
        assertNotNull(cut);
        assertTrue(cut.vertexCount() <= 16, "at most the budget: " + cut.vertexCount());
        assertTrue(
                QuickHull.volume(cut) > 0.6 * QuickHull.volume(full),
                "most of the volume: " + QuickHull.volume(cut) + " of " + QuickHull.volume(full));
        assertTrue(QuickHull.volume(cut) <= QuickHull.volume(full) + 1e-6);
        // every point is on or inside every face of the full hull
        float[] v = full.vertices();
        int[] t = full.triangles();
        for (int f = 0; f < t.length; f += 3) {
            Vector3f a = new Vector3f(v[3 * t[f]], v[3 * t[f] + 1], v[3 * t[f] + 2]);
            Vector3f b = new Vector3f(v[3 * t[f + 1]], v[3 * t[f + 1] + 1], v[3 * t[f + 1] + 2]);
            Vector3f c = new Vector3f(v[3 * t[f + 2]], v[3 * t[f + 2] + 1], v[3 * t[f + 2] + 2]);
            Vector3f n =
                    b.sub(a, new Vector3f()).cross(c.sub(a, new Vector3f())).normalize();
            for (int i = 0; i < 300; i++) {
                float d = n.dot(points[3 * i] - a.x, points[3 * i + 1] - a.y, points[3 * i + 2] - a.z);
                assertTrue(d < 1e-4f, "point " + i + " outside a face by " + d);
            }
        }
    }

    // ---- fitting ---------------------------------------------------------------------------------------------------

    /** The corners and faces of a box of half extents (hx, hy, hz) turned by {@code q} about {@code c}. */
    private static float[][] turnedBox(float hx, float hy, float hz, Quaternionf q, Vector3f c) {
        float[] points = new float[24];
        for (int i = 0; i < 8; i++) {
            Vector3f p = q.transform(
                            new Vector3f((i & 1) == 0 ? -hx : hx, (i & 2) == 0 ? -hy : hy, (i & 4) == 0 ? -hz : hz))
                    .add(c);
            points[3 * i] = p.x;
            points[3 * i + 1] = p.y;
            points[3 * i + 2] = p.z;
        }
        int[] faces = {
            0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7, 3
        };
        float[] triangles = new float[faces.length];
        for (int i = 0; i < faces.length; i++) {
            triangles[i] = faces[i];
        }
        return new float[][] {points, triangles};
    }

    private static int[] ints(float[] values) {
        int[] ints = new int[values.length];
        for (int i = 0; i < values.length; i++) {
            ints[i] = (int) values[i];
        }
        return ints;
    }

    @Test
    void aTurnedLimbWithASquareSectionIsBoxedExactlyByItsTriangles() {
        // a block limb 4×12×4 turned 30° about its own long axis: its principal axes cannot tell which way round the
        // square section is, its faces can
        Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(30)).rotateZ((float) Math.toRadians(10));
        float[][] box = turnedBox(0.125f, 0.375f, 0.125f, q, new Vector3f(0.1f, -0.3f, 0.05f));
        ShapeFitter.Box fitted = ShapeFitter.box(box[0], 8, ints(box[1]), true);
        assertEquals(0.125 * 0.375 * 0.125 * 8, fitted.volume(), 1e-5, "as tight as the box itself");
        Vector3f sorted = sorted(fitted.extents());
        assertEquals(0.125f, sorted.x, 1e-4f);
        assertEquals(0.125f, sorted.y, 1e-4f);
        assertEquals(0.375f, sorted.z, 1e-4f);
        assertEquals(0.1f, fitted.center().x, 1e-4f);
        assertEquals(-0.3f, fitted.center().y, 1e-4f);

        ShapeFitter.Box bone = ShapeFitter.box(box[0], 8, ints(box[1]), false);
        assertTrue(bone.volume() > fitted.volume() * 1.2f, "in the bone's axes it is looser: " + bone.volume());
    }

    private static Vector3f sorted(Vector3f v) {
        float[] a = {v.x, v.y, v.z};
        Arrays.sort(a);
        return new Vector3f(a[0], a[1], a[2]);
    }

    @Test
    void aCapsuleRunsAlongTheLongestSideAndEndsWhereTheBoxDoes() {
        float[][] box = turnedBox(0.125f, 0.375f, 0.125f, new Quaternionf(), new Vector3f());
        PhysicsShape capsule =
                ShapeFitter.primitive(GeneratorSettings.ShapeType.CAPSULE, ShapeFitter.box(box[0], 8, null, true));
        assertEquals(PhysicsShape.Kind.CAPSULE, capsule.kind);
        assertEquals(0.125f * 1.01f, capsule.radius, 1e-5f);
        assertEquals(
                0.375f * 1.01f,
                capsule.halfHeight + capsule.radius,
                1e-5f,
                "its tips at the box's ends (UE's stop short)");
        Vector3f along = capsule.rotation.transform(new Vector3f(0, 1, 0));
        assertEquals(1, Math.abs(along.y), 1e-5f, "along the long side: " + along);

        PhysicsShape sphere =
                ShapeFitter.primitive(GeneratorSettings.ShapeType.SPHERE, ShapeFitter.box(box[0], 8, null, true));
        assertEquals(0.375f * 1.01f, sphere.radius, 1e-5f, "UE: the largest half extent");
    }

    /** UE's tapered capsule fit (PhysicsAssetUtils.cpp:972-1003) is its capsule fit, both radii the capsule's. */
    @Test
    void aTaperedCapsuleIsFittedAsTheCapsuleIsWithBothEndsItsRadius() {
        Quaternionf turn = new Quaternionf().rotationXYZ(0.3f, -0.7f, 0.2f);
        float[][] box = turnedBox(0.4f, 0.125f, 0.2f, turn, new Vector3f(0.1f, 0.5f, -0.2f));
        ShapeFitter.Box fitted = ShapeFitter.box(box[0], 8, null, true);
        PhysicsShape capsule = ShapeFitter.primitive(GeneratorSettings.ShapeType.CAPSULE, fitted);
        PhysicsShape tapered = ShapeFitter.primitive(GeneratorSettings.ShapeType.TAPERED_CAPSULE, fitted);
        assertEquals(PhysicsShape.Kind.TAPERED_CAPSULE, tapered.kind);
        assertEquals(capsule.radius, tapered.radius, 0);
        assertEquals(capsule.radius, tapered.bottomRadius, 0);
        assertEquals(capsule.halfHeight, tapered.halfHeight, 0);
        assertEquals(capsule.center, tapered.center);
        assertEquals(capsule.rotation, tapered.rotation);
        assertEquals(0, tapered.halfWidth, 0);
        assertFalse(tapered.oneSided);

        // the whole generator, and Add Bodies through it: every body one tapered capsule
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = GeneratorSettings.ShapeType.TAPERED_CAPSULE;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        assertFalse(asset.bodies.isEmpty());
        for (PhysicsBody body : asset.bodies) {
            assertEquals(1, body.shapes.size(), body.bone);
            assertEquals(PhysicsShape.Kind.TAPERED_CAPSULE, body.shapes.getFirst().kind, body.bone);
        }
    }

    @Test
    void multipleHullsCutAnLShapeWhereOneHullWouldFillTheCorner() {
        // an L of two boxes: one hull fills the inside corner, two hulls do not
        float[] points = new float[3 * 16];
        float[][] boxes = {{0, 0, 0, 2, 0.5f, 0.5f}, {0, 0, 0, 0.5f, 2, 0.5f}};
        int k = 0;
        for (float[] b : boxes) {
            for (int i = 0; i < 8; i++) {
                points[k++] = (i & 1) == 0 ? b[0] : b[3];
                points[k++] = (i & 2) == 0 ? b[1] : b[4];
                points[k++] = (i & 4) == 0 ? b[2] : b[5];
            }
        }
        ShapeFitter.Box fallback = ShapeFitter.box(points, 16, null, true);
        PhysicsShape one = ShapeFitter.convex(points, 16, 16, fallback);
        List<PhysicsShape> two = ShapeFitter.multiConvex(points, 16, 4, 16, fallback);
        float total = 0;
        for (PhysicsShape shape : two) {
            total += shape.volume();
        }
        assertTrue(two.size() >= 2, "cut: " + two.size());
        assertTrue(
                total < 0.8f * one.volume(), "the halves leave the corner out: " + total + " against " + one.volume());
    }

    // ---- the humanoid's names -------------------------------------------------------------------------------------

    @Test
    void humanoidBonesAreReadFromTheUsualRigsNames() {
        assertSlot("mixamorig:Hips", HumanoidRig.Part.HIPS, HumanoidRig.Side.CENTER);
        assertSlot("mixamorig:LeftArm", HumanoidRig.Part.UPPER_ARM, HumanoidRig.Side.LEFT);
        assertSlot("mixamorig:RightForeArm", HumanoidRig.Part.LOWER_ARM, HumanoidRig.Side.RIGHT);
        assertSlot("mixamorig:LeftUpLeg", HumanoidRig.Part.UPPER_LEG, HumanoidRig.Side.LEFT);
        assertSlot("upperarm_l", HumanoidRig.Part.UPPER_ARM, HumanoidRig.Side.LEFT);
        assertSlot("calf_r", HumanoidRig.Part.LOWER_LEG, HumanoidRig.Side.RIGHT);
        assertSlot("clavicle_l", HumanoidRig.Part.SHOULDER, HumanoidRig.Side.LEFT);
        assertSlot("spine_03", HumanoidRig.Part.SPINE, HumanoidRig.Side.CENTER);
        assertSlot("DEF-thigh.R", HumanoidRig.Part.UPPER_LEG, HumanoidRig.Side.RIGHT);
        assertSlot("DEF-forearm.L", HumanoidRig.Part.LOWER_ARM, HumanoidRig.Side.LEFT);
        assertSlot("J_Bip_L_UpperArm", HumanoidRig.Part.UPPER_ARM, HumanoidRig.Side.LEFT);
        assertSlot("J_Bip_C_Neck", HumanoidRig.Part.NECK, HumanoidRig.Side.CENTER);
        assertSlot("Bip01 R Calf", HumanoidRig.Part.LOWER_LEG, HumanoidRig.Side.RIGHT);
        assertSlot("leftLeg", HumanoidRig.Part.UPPER_LEG, HumanoidRig.Side.LEFT);
        assertSlot("right_arm", HumanoidRig.Part.UPPER_ARM, HumanoidRig.Side.RIGHT);
        assertSlot("body", HumanoidRig.Part.SPINE, HumanoidRig.Side.CENTER);
        assertSlot("head", HumanoidRig.Part.HEAD, HumanoidRig.Side.CENTER);
        assertNull(HumanoidRig.read("upperarm_twist_01_l"), "a twist helper is not the arm");
        assertNull(HumanoidRig.read("HeadTop_End"), "an end marker is not the head");
        assertNull(HumanoidRig.read("mixamorig:LeftHandIndex1"), "a finger");
        assertNull(HumanoidRig.read("arm"), "an arm of no side");
        assertNull(HumanoidRig.read("braid_1"));
    }

    private static void assertSlot(String name, HumanoidRig.Part part, HumanoidRig.Side side) {
        assertEquals(new HumanoidRig.Slot(part, side), HumanoidRig.read(name), name);
    }

    @Test
    void mixamosLegIsTheShinBelowItsUpLegAndRigifysSecondSegmentIsRigid() {
        String[] names = {
            "mixamorig:Hips",
            "mixamorig:Spine",
            "mixamorig:Head",
            "mixamorig:LeftUpLeg",
            "mixamorig:LeftLeg",
            "mixamorig:RightUpLeg",
            "mixamorig:RightLeg",
            "DEF-upper_arm.L",
            "DEF-upper_arm.L.001"
        };
        int[] parents = {-1, 0, 1, 0, 3, 0, 5, 1, 7};
        float[][] at = {
            {0, 1, 0},
            {0, 1.2f, 0},
            {0, 1.6f, 0},
            {0.1f, 0.95f, 0},
            {0.1f, 0.5f, 0},
            {-0.1f, 0.95f, 0},
            {-0.1f, 0.5f, 0},
            {0.2f, 1.4f, 0},
            {0.3f, 1.4f, 0}
        };
        HumanoidRig rig = HumanoidRig.recognise(skeleton(names, parents, at));
        assertNotNull(rig);
        assertEquals(HumanoidRig.Part.LOWER_LEG, rig.slot(4).part());
        assertEquals(HumanoidRig.Part.LOWER_LEG, rig.slot(6).part());
        assertEquals(HumanoidRig.Part.UPPER_ARM, rig.slot(7).part());
        assertEquals(HumanoidRig.Part.SEGMENT, rig.slot(8).part());
        assertEquals(1, rig.up.y, 1e-5f);
        assertEquals(-1, rig.right.x, 1e-5f, "toward the right leg");
        assertEquals(1, rig.forward.z, 1e-5f, "up × right");
    }

    private static Skeleton skeleton(String[] names, int[] parents, float[][] modelPositions) {
        Joint[] joints = new Joint[names.length];
        LocalPose bind = new LocalPose(names.length);
        bind.identity();
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], parents[i]);
            float[] p = modelPositions[i];
            float[] q = parents[i] < 0 ? new float[3] : modelPositions[parents[i]];
            bind.setTranslation(i, p[0] - q[0], p[1] - q[1], p[2] - q[2]);
        }
        return new Skeleton(joints, bind);
    }

    @Test
    void bothArmsBendForwardAndBothKneesBackWhereUnitysWouldBendOneElbowTheWrongWay() {
        // T-pose arms (out sideways) and I-pose legs: the twist turns the bone forward from its rest, left as right
        String[] names = {
            "hips",
            "spine",
            "head",
            "upperarm_l",
            "lowerarm_l",
            "upperarm_r",
            "lowerarm_r",
            "thigh_l",
            "calf_l",
            "thigh_r",
            "calf_r"
        };
        int[] parents = {-1, 0, 1, 1, 3, 1, 5, 0, 7, 0, 9};
        float[][] at = {
            {0, 1, 0},
            {0, 1.3f, 0},
            {0, 1.6f, 0},
            {0.2f, 1.45f, 0},
            {0.5f, 1.45f, 0},
            {-0.2f, 1.45f, 0},
            {-0.5f, 1.45f, 0},
            {0.1f, 0.95f, 0},
            {0.1f, 0.5f, 0},
            {-0.1f, 0.95f, 0},
            {-0.1f, 0.5f, 0}
        };
        HumanoidRig rig = HumanoidRig.recognise(skeleton(names, parents, at));
        assertNotNull(rig);
        Vector3f forward = new Vector3f(0, 0, 1);
        for (int elbow : new int[] {4, 6}) {
            Vector3f along = new Vector3f(at[elbow][0] - at[elbow - 1][0], 0, 0);
            HumanoidRig.JointSpec spec = rig.joint(elbow, along, 1, false);
            assertNotNull(spec);
            assertEquals(0, spec.lowerTwist(), "the elbow bends one way");
            assertEquals(90, spec.upperTwist());
            Vector3f bent =
                    new Quaternionf().fromAxisAngleDeg(spec.twistAxis(), 45).transform(new Vector3f(along).normalize());
            assertTrue(bent.dot(forward) > 0.5f, names[elbow] + " bends forward: " + bent);
        }
        for (int knee : new int[] {8, 10}) {
            HumanoidRig.JointSpec spec = rig.joint(knee, new Vector3f(0, -1, 0), 1, false);
            assertNotNull(spec);
            assertEquals(-80, spec.lowerTwist());
            assertEquals(0, spec.upperTwist());
            Vector3f bent =
                    new Quaternionf().fromAxisAngleDeg(spec.twistAxis(), -45).transform(new Vector3f(0, -1, 0));
            assertTrue(bent.dot(forward) < -0.5f, names[knee] + " bends back: " + bent);
            assertEquals(JointMotion.LOCKED, spec.swing1());
        }
    }

    // ---- the whole asset -------------------------------------------------------------------------------------------

    @Test
    void aBlockHumanoidGetsABoxPerCuboidAndHangsItsLimbsFromItsTorso() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.shapeType = GeneratorSettings.ShapeType.BLOCK_PARTS;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);

        assertEquals(
                List.of("body", "head", "rightArm", "leftArm", "rightLeg", "leftLeg"),
                asset.bodies.stream().map(body -> body.bone).toList(),
                "no body on the bare root (UE would make a tiny one)");
        PhysicsBody arm = asset.body("rightArm");
        assertNotNull(arm);
        assertEquals(1, arm.shapes.size());
        PhysicsShape box = arm.shapes.get(0);
        assertEquals(PhysicsShape.Kind.BOX, box.kind);
        assertEquals(2 * PX * 1.01f, box.halfExtents.x, 1e-5f);
        assertEquals(6 * PX * 1.01f, box.halfExtents.y, 1e-5f);
        assertEquals(-4 * PX, box.center.y, 1e-5f, "hanging below the shoulder");

        assertEquals(5, asset.constraints.size());
        for (PhysicsConstraint constraint : asset.constraints) {
            assertEquals("body", constraint.parentBone, constraint.name + " hangs from the torso");
            assertTrue(constraint.profile.disableCollision);
            assertEquals(Provenance.ASSET, constraint.provenance.source);
            assertAtRest(model.skeleton(), constraint);
        }
        PhysicsConstraint hip = asset.constraint("leftLeg");
        assertNotNull(hip);
        assertEquals(-20, hip.profile.lowerTwistLimit);
        assertEquals(70, hip.profile.upperTwistLimit);
        assertEquals(JointMotion.LOCKED, hip.profile.swing2Motion);
        PhysicsConstraint head = asset.constraint("head");
        assertNotNull(head);
        assertEquals(-25, head.profile.lowerTwistLimit);
        assertEquals(40, head.profile.upperTwistLimit);

        assertEquals(1, asset.collisionGroups.size());
        CollisionGroup group = asset.collisionGroups.get(0);
        assertEquals(6, group.bones.size());
        assertFalse(asset.collides("leftLeg", "rightLeg", null), "UE: the generated bodies start not colliding");
    }

    /** At the bind pose the two frames coincide: every angle nothing. */
    private static void assertAtRest(Skeleton skeleton, PhysicsConstraint constraint) {
        Matrix4f child =
                skeleton.bindComponentTransform(skeleton.indexOf(constraint.childBone), new Matrix4f(), new Matrix4f());
        Matrix4f parent = skeleton.bindComponentTransform(
                skeleton.indexOf(constraint.parentBone), new Matrix4f(), new Matrix4f());
        Quaternionf a = parent.getNormalizedRotation(new Quaternionf()).mul(constraint.parentRotation);
        Quaternionf b = child.getNormalizedRotation(new Quaternionf()).mul(constraint.childRotation);
        JointAngles angles = new JointAngles().set(a, b);
        assertEquals(0, angles.twist, 1e-4f, constraint.name);
        assertEquals(0, angles.swing, 1e-4f, constraint.name);
        Vector3f joint = parent.transformPosition(constraint.parentPosition, new Vector3f());
        Vector3f origin = child.getTranslation(new Vector3f());
        assertEquals(0, joint.distance(origin), 1e-5f, constraint.name + "'s frames meet at the child bone");
    }

    @Test
    void capsulesByDefaultAndTheBodiesNotCollidingByDefaultOverlapOnlyAtTheJoints() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.disableCollisionsByDefault = false;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        assertTrue(asset.bodies.stream().allMatch(body -> body.shapes.get(0).kind == PhysicsShape.Kind.CAPSULE));
        assertTrue(asset.collisionGroups.isEmpty());
        // the legs are flush side by side: UE's last pass keeps the overlapping pair apart; the head is far from
        // the legs
        assertFalse(asset.collides("leftLeg", "rightLeg", null), "the legs overlap in the bind pose");
        assertTrue(asset.collides("head", "leftLeg", null), "the head and a leg do not");
    }

    @Test
    void aBraidGetsABodyPerSegmentOnceTheyAreAllowedThatSmallEachTwistingAlongItsBone() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        assertEquals(6, asset.bodies.size());
        assertEquals(5, asset.constraints.size());
        for (int i = 1; i <= 5; i++) {
            PhysicsConstraint link = asset.constraint("braid_" + i);
            assertNotNull(link);
            assertEquals(i == 1 ? "head" : "braid_" + (i - 1), link.parentBone);
            assertEquals(JointMotion.LIMITED, link.profile.swing1Motion, "not a humanoid part: UE's 45° all round");
            assertEquals(45, link.profile.swing1Limit);
            Matrix4f bone = model.skeleton()
                    .bindComponentTransform(model.skeleton().indexOf(link.childBone), new Matrix4f(), new Matrix4f());
            Vector3f twist = bone.getNormalizedRotation(new Quaternionf())
                    .mul(link.childRotation)
                    .transform(new Vector3f(1, 0, 0));
            assertTrue(twist.y < -0.9f, "the twist axis runs down the segment: " + twist);
            assertAtRest(model.skeleton(), link);
        }

        GeneratorSettings coarse = new GeneratorSettings();
        PhysicsAsset merged = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), coarse);
        assertTrue(
                merged.bodies.size() < 6,
                "at UE's 20 cm the small segments merge into their parents: " + merged.bodies.size());
    }

    @Test
    void generatingAgainKeepsTheShapesEditedByHandAndWhatWasMadeByHand() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        PhysicsBody head = asset.body("head");
        assertNotNull(head);
        head.shapes.clear();
        head.shapes.add(PhysicsShape.sphere(0.3f).at(0, 0.25f, 0));
        head.provenance.override(Provenance.SHAPES);
        head.massScale = 2;
        PhysicsConstraint hip = asset.constraint("leftLeg");
        assertNotNull(hip);
        hip.profile.upperTwistLimit = 100;
        hip.provenance.override(Provenance.TWIST);
        PhysicsBody prop = new PhysicsBody("root");
        prop.shapes.add(PhysicsShape.box(0.1f, 0.1f, 0.1f));
        asset.bodies.add(prop);

        settings.shapeType = GeneratorSettings.ShapeType.BOX;
        PhysicsAsset again = PhysicsAssetGenerator.regenerate(asset, model.skeleton(), model.meshes(), settings);
        PhysicsBody newHead = again.body("head");
        assertNotNull(newHead);
        assertEquals(PhysicsShape.Kind.SPHERE, newHead.shapes.get(0).kind, "the hand-edited shapes stay");
        assertEquals(2, newHead.massScale, "and what the generator does not make is not touched");
        assertEquals(PhysicsShape.Kind.BOX, again.body("leftArm").shapes.get(0).kind, "the rest are made again");
        assertEquals(100, again.constraint("leftLeg").profile.upperTwistLimit, "a hand-edited twist stays");
        assertEquals(-20, again.constraint("leftLeg").profile.lowerTwistLimit, "it is the twist as a whole");
        assertNotNull(again.body("root"), "a body made by hand stays");
        assertTrue(again.collisionGroups.get(0).bones.containsAll(List.of("body", "head", "leftLeg")));
    }

    @Test
    void generatingAgainLeavesTheCollisionGroupsAsTheAuthorSetThem() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        CollisionGroup generated = asset.collisionGroups.get(0);
        generated.bones.remove("leftLeg");
        generated.color = 0x112233;
        CollisionGroup legs = new CollisionGroup();
        legs.name = "Legs";
        legs.bones.add("leftLeg");
        legs.selfCollide = true;
        asset.collisionGroups.add(legs);
        asset.bodies.removeIf(body -> body.bone.equals("rightArm"));
        asset.constraints.removeIf(constraint -> constraint.childBone.equals("rightArm"));
        generated.bones.remove("rightArm");

        PhysicsAsset again = PhysicsAssetGenerator.regenerate(asset, model.skeleton(), model.meshes(), settings);
        assertEquals("Legs", again.groupOf("leftLeg").name, "a body moved to a group of the author's stays there");
        assertEquals(0x112233, again.groupOf("head").color, "the generator's group keeps its edits");
        assertEquals(
                PhysicsAssetGenerator.GROUP, again.groupOf("rightArm").name, "a body made again joins the generator's");
        assertEquals(2, again.collisionGroups.size());
    }

    @Test
    void aBodyKeptForItsEditsKeepsItsJointWhenTheGeneratorNoLongerMakesIt() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings fine = new GeneratorSettings();
        fine.minBoneSize = 0.05f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), fine);
        PhysicsBody tip = asset.body("braid_5");
        assertNotNull(tip);
        tip.shapes.get(0).radius *= 2;
        tip.provenance.override(Provenance.SHAPES);

        // at UE's 20 cm the tip merges into braid_4 and the generator makes no body for it
        PhysicsAsset again =
                PhysicsAssetGenerator.regenerate(asset, model.skeleton(), model.meshes(), new GeneratorSettings());
        assertNotNull(again.body("braid_5"), "kept for its edits");
        PhysicsConstraint joint = again.constraint("braid_5");
        assertNotNull(joint, "and so is its joint, or it would fall off");
        assertNotNull(again.body(joint.parentBone), "to a body that is still there: " + joint.parentBone);
    }

    @Test
    void aHumanoidsHipBendsOnTheTwistAboutItsSideAxisAndForwardIsPositive() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        for (String leg : List.of("leftLeg", "rightLeg")) {
            PhysicsConstraint hip = asset.constraint(leg);
            assertNotNull(hip);
            Matrix4f bone = model.skeleton()
                    .bindComponentTransform(model.skeleton().indexOf(leg), new Matrix4f(), new Matrix4f());
            Quaternionf frame = bone.getNormalizedRotation(new Quaternionf()).mul(hip.childRotation);
            Vector3f twist = frame.transform(new Vector3f(1, 0, 0));
            assertEquals(1, Math.abs(twist.x), 1e-4f, leg + "'s twist is the side axis, the bend's: " + twist);
            // the humanoid faces +Z: a positive twist swings the leg forward
            Vector3f swung = new Quaternionf().fromAxisAngleDeg(twist, 30).transform(new Vector3f(0, -1, 0));
            assertTrue(swung.z > 0.4f, leg + " swings forward on a positive twist: " + swung);
            assertTrue(
                    hip.profile.upperTwistLimit > -hip.profile.lowerTwistLimit, "and goes further forward than back");
        }
    }

    @Test
    void aMarginOfNothingOnAJointNoClipMovesLeavesItAtTheSmallestLimitNotANumberThatIsNot() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        AnimationLimits limits = new AnimationLimits();
        limits.margin = 0;
        limits.apply(
                asset,
                model.skeleton(),
                List.of(new Clip("still", 1f, true, new Track[] {swing("leftLeg", 0, 0)}, Clip.NO_NOTIFIES, null)));
        for (PhysicsConstraint constraint : asset.constraints) {
            assertTrue(
                    Float.isFinite(constraint.profile.swing1Limit) && Float.isFinite(constraint.profile.swing2Limit),
                    constraint.name + ": " + constraint.profile.swing1Limit + ", " + constraint.profile.swing2Limit);
            assertTrue(constraint.profile.swing1Limit > 0);
        }
    }

    @Test
    void limitsReadOffAnAnimationTakeEveryFrameAndTheBindPoseAndAMargin() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.angularLimits = GeneratorSettings.AngularLimits.LIMITED;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        // the left leg swings forward and back about the side axis, out to 50° forward and 30° back
        Clip walk = new Clip("walk", 1f, true, new Track[] {swing("leftLeg", 50, -30)}, Clip.NO_NOTIFIES, null);
        AnimationLimits limits = new AnimationLimits();
        AnimationLimits.Result result = limits.apply(asset, model.skeleton(), List.of(walk));
        assertEquals(5, result.constraints());
        assertTrue(result.frames() >= 30);

        PhysicsConstraint hip = asset.constraint("leftLeg");
        assertNotNull(hip);
        // the leg's frame twists about the leg itself, so a swing forward and back is swing, not twist
        float reach = Math.max(hip.profile.swing1Limit, hip.profile.swing2Limit);
        assertEquals(60, reach, 1.5f, "the farthest swing, 50°, and 10° margin");
        assertEquals(
                10, Math.min(hip.profile.swing1Limit, hip.profile.swing2Limit), 1.5f, "the other way only the margin");
        assertEquals(-10, hip.profile.lowerTwistLimit, 0.5f);
        assertEquals(10, hip.profile.upperTwistLimit, 0.5f);
        PhysicsConstraint arm = asset.constraint("rightArm");
        assertNotNull(arm);
        assertEquals(10, arm.profile.swing1Limit, 0.5f, "a joint the clip never moves: just the margin");
    }

    /** A rotation track about the model's X, from {@code forward} degrees to {@code back} and back again. */
    private static Track swing(String joint, float forward, float back) {
        float[] times = {0, 0.25f, 0.5f, 0.75f, 1};
        float[] angles = {0, forward, 0, back, 0};
        float[] values = new float[4 * times.length];
        for (int i = 0; i < times.length; i++) {
            Quaternionf q = new Quaternionf().rotateX((float) Math.toRadians(angles[i]));
            values[4 * i] = q.x;
            values[4 * i + 1] = q.y;
            values[4 * i + 2] = q.z;
            values[4 * i + 3] = q.w;
        }
        return new Track(joint, TrackPath.ROTATION, Interpolation.LINEAR, times, values);
    }

    // ---- overlap ---------------------------------------------------------------------------------------------------

    @Test
    void shapesOverlapExactlyAsTheirKindsAre() {
        Matrix4f origin = new Matrix4f();
        PhysicsShape ball = PhysicsShape.sphere(0.5f);
        assertTrue(ShapeOverlap.overlaps(
                ball, origin, PhysicsShape.sphere(0.5f), new Matrix4f().translation(0.99f, 0, 0)));
        assertFalse(ShapeOverlap.overlaps(
                ball, origin, PhysicsShape.sphere(0.5f), new Matrix4f().translation(1.01f, 0, 0)));
        // a box turned 45° reaches √2/2 along x
        PhysicsShape turned = PhysicsShape.box(0.5f, 0.5f, 0.5f).turned(new Quaternionf().rotateY((float) Math.PI / 4));
        assertTrue(ShapeOverlap.overlaps(turned, origin, ball, new Matrix4f().translation(1.2f, 0, 0)));
        assertFalse(ShapeOverlap.overlaps(turned, origin, ball, new Matrix4f().translation(1.22f, 0, 0)));
        // a capsule along y, 0.2 thick, ends at 0.7: a ball just above it and just off its side
        PhysicsShape capsule = PhysicsShape.capsule(0.2f, 0.5f);
        assertTrue(ShapeOverlap.overlaps(capsule, origin, ball, new Matrix4f().translation(0, 1.19f, 0)));
        assertFalse(ShapeOverlap.overlaps(capsule, origin, ball, new Matrix4f().translation(0.71f, 0, 0)));
        // two boxes apart along y, one of them turned
        PhysicsShape cube = PhysicsShape.box(0.5f, 0.5f, 0.5f);
        assertFalse(ShapeOverlap.overlaps(cube, origin, turned, new Matrix4f().translation(1.2f, 1.2f, 0)));
    }

    @Test
    void aBodyAddedBetweenTwoJoinedBodiesTakesTheChildEndOfTheirJoint() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        Skeleton skeleton = model.skeleton();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, model.meshes(), settings);
        PhysicsAssetEdits.deleteBody(asset, skeleton, "braid_3");
        assertNotNull(asset.constraintBetween("braid_4", "braid_2"), "deleting joined braid_4 on to braid_2");

        PhysicsAsset added =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), settings, List.of("braid_3"));

        PhysicsBody body = added.body("braid_3");
        assertNotNull(body);
        assertFalse(body.shapes.isEmpty());
        assertEquals(
                Provenance.BONE, body.provenance.source, "the author's choice of bone, not the whole asset's pass");
        PhysicsConstraint above = added.constraintBetween("braid_3", "braid_2");
        assertNotNull(above, "joined to the body above");
        assertAtRest(skeleton, above);
        PhysicsConstraint below = added.constraintBetween("braid_4", "braid_3");
        assertNotNull(below, "the joint that ran past it now ends on it");
        assertNull(added.constraintBetween("braid_4", "braid_2"));
        assertAtRest(skeleton, below);
        assertEquals(Provenance.BONE, below.provenance.source);
        assertEquals(
                List.of("head", "braid_1", "braid_2", "braid_3", "braid_4", "braid_5"),
                added.bodies.stream().map(b -> b.bone).toList(),
                "in the rig's order");
        assertNotSame(asset, added);
        assertNull(asset.body("braid_3"), "what it was given is left alone");
    }

    @Test
    void generatingABodyAgainReplacesItsShapesEvenTheOnesEditedByHand() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        PhysicsAsset fresh = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
        PhysicsAsset edited = fresh.copy();
        PhysicsBody braid = edited.body("braid_2");
        braid.shapes.getFirst().radius *= 3;
        braid.provenance.override(Provenance.SHAPES);

        PhysicsAsset again = PhysicsAssetGenerator.generateBones(
                edited, model.skeleton(), model.meshes(), settings, List.of("braid_2"));

        assertEquals(fresh.body("braid_2").shapes, again.body("braid_2").shapes, "fitted as the generator fits it");
        assertFalse(again.body("braid_2").provenance.isOverridden(Provenance.SHAPES), "the generator's again");
        assertEquals(fresh.constraints.size(), again.constraints.size(), "no joint made for a body that had one");
    }

    @Test
    void aBodyAskedForByNameStaysWhenGeneratingEverythingAgainWouldMakeNoneThere() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        Skeleton skeleton = model.skeleton();
        GeneratorSettings coarse = new GeneratorSettings();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, model.meshes(), coarse);
        String bare = null;
        for (int i = 5; i >= 1 && bare == null; i--) {
            bare = asset.body("braid_" + i) == null ? "braid_" + i : null;
        }
        assertNotNull(bare, "at UE's 20 cm a segment merges into its parent");

        PhysicsAsset added =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), coarse, List.of(bare));
        assertNotNull(added.body(bare), "asked for by name, however small");
        assertNotNull(added.constraint(bare));

        PhysicsAsset again = PhysicsAssetGenerator.regenerate(added, skeleton, model.meshes(), coarse);
        PhysicsBody kept = again.body(bare);
        assertNotNull(kept, "generating everything again refits it but does not take it away");
        assertEquals(Provenance.BONE, kept.provenance.source);
        assertEquals(added.body(bare).shapes, kept.shapes);
        PhysicsConstraint joint = again.constraint(bare);
        assertNotNull(joint, "nor its joint");
        assertAtRest(skeleton, joint);
    }

    @Test
    void aBodyDeletedAndGeneratedAgainTakesBackTheJointItsChildWasMovedOffIt() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        Skeleton skeleton = model.skeleton();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        PhysicsAsset fresh = PhysicsAssetGenerator.generate(skeleton, model.meshes(), settings);
        PhysicsAsset asset = fresh.copy();
        PhysicsAssetEdits.deleteBody(asset, skeleton, "braid_3");
        PhysicsConstraint mended = asset.constraintBetween("braid_4", "braid_2");
        assertNotNull(mended);
        assertEquals(Provenance.ASSET, mended.provenance.source, "still the generator's joint, moved");

        PhysicsAsset again = PhysicsAssetGenerator.regenerate(asset, skeleton, model.meshes(), settings);
        assertNotNull(again.body("braid_3"), "the generator makes it again");
        assertNull(again.constraintBetween("braid_4", "braid_2"), "no fork: braid_4 hangs from one body");
        assertNotNull(again.constraintBetween("braid_4", "braid_3"));
        assertNotNull(again.constraintBetween("braid_3", "braid_2"));
        assertEquals(fresh.constraints.size(), again.constraints.size());
        for (PhysicsConstraint constraint : again.constraints) {
            assertAtRest(skeleton, constraint);
        }
    }

    @Test
    void aBoneWithNothingOfItsOwnToFitGetsNoBodyAndKeepsTheShapesOfOneItHas() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        Skeleton skeleton = model.skeleton();
        GeneratorSettings settings = new GeneratorSettings();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, model.meshes(), settings);
        PhysicsAsset none =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), settings, List.of("root"));
        assertNull(none.body("root"), "the bare root has no vertices of its own (UE makes no body)");
        assertEquals(asset.constraints.size(), none.constraints.size());

        PhysicsAssetEdits.addShape(asset, "root", PhysicsShape.Kind.SPHERE, true);
        List<PhysicsShape> shapes = List.of(asset.body("root").shapes.getFirst().copy());
        PhysicsAsset kept =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), settings, List.of("root"));
        assertEquals(shapes, kept.body("root").shapes, "nothing to fit: the shapes it had stay (UE)");
    }

    @Test
    void aBodyAddedWithNoBodyAboveHangsFromTheHubAsTheWholeAssetsDo() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        Skeleton skeleton = model.skeleton();
        GeneratorSettings settings = new GeneratorSettings();
        PhysicsAsset fresh = PhysicsAssetGenerator.generate(skeleton, model.meshes(), settings);
        PhysicsAsset asset = fresh.copy();
        PhysicsAssetEdits.deleteBody(asset, skeleton, "head");
        assertNull(asset.constraint("head"));

        PhysicsAsset added =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), settings, List.of("head"));
        PhysicsConstraint neck = added.constraint("head");
        assertNotNull(neck, "the head's bone has the bare root above it: it hangs from the torso, the hub");
        assertEquals("body", neck.parentBone);
        assertEquals(
                fresh.constraint("head").profile,
                neck.profile,
                "the humanoid's neck, as generating everything makes it");
        assertAtRest(skeleton, neck);
    }

    @Test
    void aBodyAddedAboveABodyWithNoJointJoinsIt() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        Skeleton skeleton = model.skeleton();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, model.meshes(), settings);
        // braid_4 as a body put on by hand is: no joint (UE's Add Shape makes none)
        asset.constraints.removeIf(constraint -> constraint.childBone.equals("braid_4"));
        PhysicsAssetEdits.deleteBody(asset, skeleton, "braid_3");
        assertNull(asset.constraint("braid_4"));

        PhysicsAsset added =
                PhysicsAssetGenerator.generateBones(asset, skeleton, model.meshes(), settings, List.of("braid_3"));
        PhysicsConstraint below = added.constraintBetween("braid_4", "braid_3");
        assertNotNull(below, "UE's MakeNewBody: the body below whose nearest body above it now is gets joined to it");
        assertEquals(Provenance.BONE, below.provenance.source);
        assertAtRest(skeleton, below);
        assertNotNull(added.constraintBetween("braid_3", "braid_2"));
        assertNull(added.constraintBetween("braid_5", "braid_3"), "braid_5's nearest body above is braid_4");
    }
}
