package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.physics.gen.AnimationLimits;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A rig whose bones carry a scale</b> is the same rig to the physics asset: what it makes, edits, mirrors and measures
 * lands in the model where it would on the same rig unscaled. Two ways a rig comes scaled: under an armature turned and
 * scaled as a Mixamo export's is (every bone 0.01 and turned a quarter), and with one bone scaled in its own bind pose
 * (the joint between it and its parent then joins two scales).
 */
class ScaledRigTest {

    private static final float EPS = 2e-3f;
    /** Mixamo's: Z-up turned to Y-up, centimetres */
    private static final Quaternionf TURN = new Quaternionf().rotationX((float) Math.toRadians(90));

    private static final float CM = 0.01f;

    private static PhysicsTestModels.Model mixamo(PhysicsTestModels.Model plain) {
        return PhysicsTestModels.underArmature(plain, TURN, CM);
    }

    private static PhysicsAsset generated(PhysicsTestModels.Model model) {
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.05f;
        return PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
    }

    @Test
    void theFixtureIsTheSameModel() {
        PhysicsTestModels.Model plain = PhysicsTestModels.blockHumanoid();
        for (PhysicsTestModels.Model scaled :
                List.of(mixamo(plain), PhysicsTestModels.withBoneScaled(plain, "leftArm", 2))) {
            for (int j = 0; j < plain.skeleton().jointCount(); j++) {
                String name = plain.skeleton().joint(j).name();
                assertTrue(at(plain.skeleton(), name).equals(at(scaled.skeleton(), name), 1e-5f), name);
            }
        }
        assertEquals(CM, scaleOf(bone(mixamo(plain).skeleton(), "leftArm")), 1e-6f);
    }

    @Test
    void theGeneratorMakesTheSameBodiesAndJointsInTheModel() {
        PhysicsTestModels.Model plain = PhysicsTestModels.blockHumanoid();
        sameInTheModel(plain, mixamo(plain));
        PhysicsTestModels.Model braid = PhysicsTestModels.braid();
        sameInTheModel(braid, PhysicsTestModels.withBoneScaled(braid, "braid_3", 2));
    }

    private static void sameInTheModel(PhysicsTestModels.Model plain, PhysicsTestModels.Model scaled) {
        PhysicsAsset a = generated(plain), b = generated(scaled);
        assertEquals(
                a.bodies.stream().map(body -> body.bone).toList(),
                b.bodies.stream().map(body -> body.bone).toList());
        for (PhysicsBody body : a.bodies) {
            PhysicsBody other = b.body(body.bone);
            assertEquals(body.shapes.size(), other.shapes.size(), body.bone);
            for (int i = 0; i < body.shapes.size(); i++) {
                sameShape(
                        body.bone,
                        body.shapes.get(i),
                        bone(plain.skeleton(), body.bone),
                        other.shapes.get(i),
                        bone(scaled.skeleton(), body.bone));
            }
        }
        assertEquals(a.constraints.size(), b.constraints.size());
        for (PhysicsConstraint constraint : a.constraints) {
            PhysicsConstraint other = b.constraint(constraint.name);
            assertNotNull(other, constraint.name);
            sameFrames(constraint, plain.skeleton(), other, scaled.skeleton());
        }
    }

    /** Under the armature with one bone scaled again: the joints on either side of it join two scales. */
    @Test
    void aJointsRestTurnIsTheSame() {
        PhysicsTestModels.Model plain = PhysicsTestModels.braid();
        PhysicsTestModels.Model scaled = PhysicsTestModels.underArmature(plain, TURN, CM, "braid_3", 2);
        for (String child : List.of("braid_3", "braid_4")) {
            String parent = plain.skeleton()
                    .joint(plain.skeleton()
                            .joint(plain.skeleton().indexOf(child))
                            .parent())
                    .name();
            PhysicsConstraint a = new PhysicsConstraint(child, parent), b = new PhysicsConstraint(child, parent);
            a.parentRotation.rotationZ(0.3f);
            b.parentRotation.set(
                    turnOf(bone(scaled.skeleton(), parent)).conjugate().mul(a.parentRotation));
            b.childRotation.set(turnOf(bone(scaled.skeleton(), child)).conjugate());
            Quaternionf plainTurn = ConstraintEdits.restTurn(a, plain.skeleton());
            Quaternionf scaledTurn = ConstraintEdits.restTurn(b, scaled.skeleton());
            assertTrue(same(plainTurn, scaledTurn), child + ": " + plainTurn + " / " + scaledTurn);
        }
    }

    /** Snapped, reset and turned a third in the physics asset editor: the frames where the unscaled rig's are. */
    @Test
    void aJointsFramesAreSnappedResetAndCycledTheSame() {
        PhysicsTestModels.Model plain = PhysicsTestModels.braid();
        PhysicsTestModels.Model scaled = PhysicsTestModels.withBoneScaled(plain, "braid_3", 2);
        for (String child : List.of("braid_3", "braid_4")) {
            String parent = plain.skeleton()
                    .joint(plain.skeleton()
                            .joint(plain.skeleton().indexOf(child))
                            .parent())
                    .name();
            PhysicsConstraint a = ConstraintEdits.make(new PhysicsAsset(), plain.skeleton(), child, parent);
            PhysicsConstraint b = ConstraintEdits.make(new PhysicsAsset(), scaled.skeleton(), child, parent);
            sameFrames(a, plain.skeleton(), b, scaled.skeleton());
            a.parentRotation.rotateZ(0.4f);
            b.parentRotation.rotateZ(0.4f);
            ConstraintEdits.reset(a, plain.skeleton());
            ConstraintEdits.reset(b, scaled.skeleton());
            sameFrames(a, plain.skeleton(), b, scaled.skeleton());
            ConstraintEdits.cycleOrientation(a, plain.skeleton());
            ConstraintEdits.cycleOrientation(b, scaled.skeleton());
            sameFrames(a, plain.skeleton(), b, scaled.skeleton());
        }
    }

    /**
     * A box and a joint on the left arm made over onto the right: on either rig, the right's are the left's reflected
     * across the model (a frame's x reversed back, as the mirror writes it, and half round its z when turned).
     */
    @Test
    void aBodyAndAJointMirroredAcrossAreTheirReflection() {
        PhysicsTestModels.Model plain = PhysicsTestModels.blockHumanoid();
        for (PhysicsTestModels.Model rig : List.of(plain, mixamo(plain))) {
            Skeleton skeleton = rig.skeleton();
            PhysicsBody from = new PhysicsBody("leftArm"), to = new PhysicsBody("rightArm");
            from.shapes.add(boxInModel(
                    skeleton,
                    "leftArm",
                    new Vector3f(0.42f, 1.1f, 0.05f),
                    new Quaternionf().rotationY(0.3f),
                    new Vector3f(0.1f, 0.3f, 0.12f)));
            to.shapes.add(PhysicsShape.box(1, 1, 1));
            Mirror.Opposites sides = Mirror.Opposites.of(skeleton);
            assertTrue(Mirror.across(Mirror.BodyPart.SHAPES, from, to, sides));
            PhysicsShape left = from.shapes.getFirst(), right = to.shapes.getFirst();
            Matrix4f leftArm = bone(skeleton, "leftArm"), rightArm = bone(skeleton, "rightArm");
            assertTrue(
                    reflected(leftArm.transformPosition(new Vector3f(left.center)))
                            .equals(rightArm.transformPosition(new Vector3f(right.center)), EPS),
                    "the box's place");
            Quaternionf reflectedTurn = reflected(turnOf(leftArm).mul(left.rotation), false);
            assertTrue(same(reflectedTurn, turnOf(rightArm).mul(right.rotation)), "the box's turn");
            assertTrue(
                    new Vector3f(left.halfExtents)
                            .mul(scaleOf(leftArm))
                            .equals(new Vector3f(right.halfExtents).mul(scaleOf(rightArm)), EPS),
                    "the box's size");

            PhysicsAsset asset = new PhysicsAsset();
            PhysicsConstraint shoulder = ConstraintEdits.make(asset, skeleton, "leftArm", "root");
            PhysicsConstraint across = ConstraintEdits.make(asset, skeleton, "rightArm", "root");
            turnInModel(shoulder.parentRotation, bone(skeleton, "root"), new Quaternionf().rotationX(0.5f));
            turnInModel(shoulder.childRotation, bone(skeleton, "leftArm"), new Quaternionf().rotationZ(0.2f));
            // the joint a little below the shoulder, in each bone's units
            Vector3f below = new Vector3f(0.03f, -0.05f, 0.02f);
            shoulder.parentPosition.add(inBone(bone(skeleton, "root"), below));
            shoulder.childPosition.add(inBone(leftArm, below));
            boolean turned = Mirror.turned(shoulder, across, sides);
            assertTrue(Mirror.across(Mirror.JointPart.FRAMES, shoulder, across, sides, turned));
            Matrix4f root = bone(skeleton, "root");
            assertTrue(
                    reflected(root.transformPosition(new Vector3f(shoulder.parentPosition)))
                            .equals(root.transformPosition(new Vector3f(across.parentPosition)), EPS),
                    "frame A's place");
            assertTrue(
                    reflected(leftArm.transformPosition(new Vector3f(shoulder.childPosition)))
                            .equals(rightArm.transformPosition(new Vector3f(across.childPosition)), EPS),
                    "frame B's place");
            assertTrue(
                    same(
                            reflected(turnOf(root).mul(shoulder.parentRotation), turned),
                            turnOf(root).mul(across.parentRotation)),
                    "frame A's turn");
            assertTrue(
                    same(
                            reflected(turnOf(leftArm).mul(shoulder.childRotation), turned),
                            turnOf(rightArm).mul(across.childRotation)),
                    "frame B's turn");
        }
    }

    private static Vector3f reflected(Vector3f at) {
        return at.set(-at.x, at.y, at.z);
    }

    /** A frame reflected across the model's x, as the mirror writes one: its x the reflection's reversed. */
    private static Quaternionf reflected(Quaternionf turn, boolean halfTurned) {
        Quaternionf made = new Quaternionf(turn.x, -turn.y, -turn.z, turn.w);
        return halfTurned ? made.mul(new Quaternionf(0, 0, 1, 0)) : made;
    }

    /** A move in the model as the bone's units have it */
    private static Vector3f inBone(Matrix4f bone, Vector3f move) {
        return turnOf(bone).conjugate().transform(new Vector3f(move)).div(scaleOf(bone));
    }

    /** A plank beside the body, moved and turned through a grid of places: touching or not, the same answer on both rigs. */
    @Test
    void shapesOverlapTheSame() {
        PhysicsTestModels.Model plain = PhysicsTestModels.blockHumanoid(), scaled = mixamo(plain);
        int touching = 0, apart = 0;
        for (float x = 0.2f; x <= 0.45f; x += 0.05f) {
            for (float z = 0; z <= 0.5f; z += 0.1f) {
                for (float yaw = 0; yaw < 1.6f; yaw += 0.5f) {
                    boolean[] answers = new boolean[2];
                    for (int r = 0; r < 2; r++) {
                        Skeleton skeleton = (r == 0 ? plain : scaled).skeleton();
                        PhysicsShape body = boxInModel(
                                skeleton,
                                "body",
                                new Vector3f(0, 1.125f, 0),
                                new Quaternionf(),
                                new Vector3f(0.25f, 0.375f, 0.125f));
                        PhysicsShape plank = boxInModel(
                                skeleton,
                                "leftArm",
                                new Vector3f(x, 1.125f, z),
                                new Quaternionf().rotationY(yaw),
                                new Vector3f(0.05f, 0.05f, 0.3f));
                        answers[r] =
                                ShapeOverlap.overlaps(plank, bone(skeleton, "leftArm"), body, bone(skeleton, "body"));
                    }
                    assertEquals(answers[0], answers[1], "plank at x " + x + ", z " + z + ", turned " + yaw);
                    touching += answers[0] ? 1 : 0;
                    apart += answers[0] ? 0 : 1;
                }
            }
        }
        assertTrue(touching > 0 && apart > 0, "both answers asked: " + touching + " touching, " + apart + " apart");
    }

    @Test
    void limitsReadOffAnAnimationAreTheSame() {
        PhysicsTestModels.Model plain = PhysicsTestModels.blockHumanoid(), scaled = mixamo(plain);
        PhysicsAsset a = new PhysicsAsset(), b = new PhysicsAsset();
        for (String limb : List.of("leftLeg", "rightLeg", "leftArm")) {
            ConstraintEdits.make(a, plain.skeleton(), limb, "root");
            ConstraintEdits.make(b, scaled.skeleton(), limb, "root");
        }
        // the same swing in the model: in the armature's rig, the bone's own frame is turned with the armature
        new AnimationLimits().apply(a, plain.skeleton(), List.of(walk(new Quaternionf())));
        new AnimationLimits().apply(b, scaled.skeleton(), List.of(walk(TURN)));
        for (int i = 0; i < a.constraints.size(); i++) {
            ConstraintProfile p = a.constraints.get(i).profile, q = b.constraints.get(i).profile;
            String name = a.constraints.get(i).childBone;
            assertEquals(p.swing1Limit, q.swing1Limit, 0.5f, name);
            assertEquals(p.swing2Limit, q.swing2Limit, 0.5f, name);
            assertEquals(p.lowerTwistLimit, q.lowerTwistLimit, 0.5f, name);
            assertEquals(p.upperTwistLimit, q.upperTwistLimit, 0.5f, name);
        }
        ConstraintProfile leg = a.constraints.getFirst().profile;
        assertTrue(
                Math.max(Math.max(leg.swing1Limit, leg.swing2Limit), leg.upperTwistLimit) > 50, "the swing was read");
    }

    /** A box placed, turned and sized in the model, written in the bone's space. */
    private static PhysicsShape boxInModel(
            Skeleton skeleton, String boneName, Vector3f at, Quaternionf turn, Vector3f half) {
        Matrix4f bone = bone(skeleton, boneName);
        float scale = scaleOf(bone);
        Vector3f center = bone.invertAffine(new Matrix4f()).transformPosition(new Vector3f(at));
        return PhysicsShape.box(half.x / scale, half.y / scale, half.z / scale)
                .at(center.x, center.y, center.z)
                .turned(turnOf(bone).conjugate().mul(turn));
    }

    /** {@code local}, a frame on {@code bone}, turned by {@code turn} in the model. */
    private static void turnInModel(Quaternionf local, Matrix4f bone, Quaternionf turn) {
        Quaternionf boneTurn = turnOf(bone);
        local.set(new Quaternionf(boneTurn).conjugate().mul(turn).mul(boneTurn).mul(local))
                .normalize();
    }

    /** The left leg swung 50° forward and 30° back about the model's X, written as the rig's local turns are. */
    private static Clip walk(Quaternionf frame) {
        float[] times = {0, 0.25f, 0.5f, 0.75f, 1};
        float[] angles = {0, 50, 0, -30, 0};
        float[] values = new float[4 * times.length];
        for (int i = 0; i < times.length; i++) {
            Quaternionf q = new Quaternionf(frame)
                    .conjugate()
                    .mul(new Quaternionf().rotationX((float) Math.toRadians(angles[i])))
                    .mul(frame);
            values[4 * i] = q.x;
            values[4 * i + 1] = q.y;
            values[4 * i + 2] = q.z;
            values[4 * i + 3] = q.w;
        }
        Track track = new Track("leftLeg", TrackPath.ROTATION, Interpolation.LINEAR, times, values);
        return new Clip("walk", 1f, true, new Track[] {track}, Clip.NO_NOTIFIES, null);
    }

    @Test
    void aSnapshotKeepsEachBonesOwnTurnAndScale() {
        Skeleton skeleton = mixamo(PhysicsTestModels.blockHumanoid()).skeleton();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        ModelPose pose = new ModelPose(skeleton.jointCount());
        pose.computeFrom(skeleton, bind);
        LocalPose kept = PoseSnapshot.of("bind", skeleton, pose).localTransforms();
        Quaternionf want = new Quaternionf(), got = new Quaternionf();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            bind.getRotation(j, want);
            kept.getRotation(j, got);
            assertTrue(same(want, got), skeleton.joint(j).name() + ": " + want + " / " + got);
            Vector3f wantScale = new Vector3f(), gotScale = new Vector3f();
            bind.getScale(j, wantScale);
            kept.getScale(j, gotScale);
            assertTrue(
                    wantScale.equals(gotScale, 1e-4f), skeleton.joint(j).name() + ": " + wantScale + " / " + gotScale);
        }
    }

    // ---- in the model
    // ------------------------------------------------------------------------------------------------

    /** The same solid in the model: a box turned a half round any of its axes, or a capsule end over end, is the same. */
    private static void sameShape(String what, PhysicsShape a, Matrix4f aBone, PhysicsShape b, Matrix4f bBone) {
        assertEquals(a.kind, b.kind, what);
        float aScale = scaleOf(aBone), bScale = scaleOf(bBone);
        Vector3f aAt = aBone.transformPosition(new Vector3f(a.center)),
                bAt = bBone.transformPosition(new Vector3f(b.center));
        assertTrue(aAt.equals(bAt, EPS), what + " at " + aAt + " / " + bAt);
        Quaternionf aTurn = turnOf(aBone).mul(a.rotation), bTurn = turnOf(bBone).mul(b.rotation);
        switch (a.kind) {
            case SPHERE -> assertEquals(a.radius * aScale, b.radius * bScale, EPS, what);
            case CAPSULE -> {
                assertEquals(a.radius * aScale, b.radius * bScale, EPS, what);
                assertEquals(a.halfHeight * aScale, b.halfHeight * bScale, EPS, what);
                Vector3f aAxis = aTurn.transform(new Vector3f(0, 1, 0)), bAxis = bTurn.transform(new Vector3f(0, 1, 0));
                assertEquals(1, Math.abs(aAxis.dot(bAxis)), 1e-3f, what + " along " + aAxis + " / " + bAxis);
            }
            case BOX -> {
                for (int i = 0; i < 3; i++) {
                    Vector3f side = aTurn.transform(new Vector3f().setComponent(i, a.halfExtents.get(i) * aScale));
                    boolean found = false;
                    for (int k = 0; k < 3; k++) {
                        Vector3f other = bTurn.transform(new Vector3f().setComponent(k, b.halfExtents.get(k) * bScale));
                        found |= side.equals(other, EPS) || side.equals(other.negate(), EPS);
                    }
                    assertTrue(found, what + ": side " + side + " of " + aTurn + " / " + bTurn);
                }
            }
            case CONVEX ->
                assertEquals(a.volume() * aScale * aScale * aScale, b.volume() * bScale * bScale * bScale, 1e-4f, what);
        }
    }

    private static void sameFrames(PhysicsConstraint a, Skeleton aRig, PhysicsConstraint b, Skeleton bRig) {
        assertEquals(a.parentBone, b.parentBone);
        assertEquals(a.childBone, b.childBone);
        Matrix4f aParent = bone(aRig, a.parentBone), bParent = bone(bRig, b.parentBone);
        Matrix4f aChild = bone(aRig, a.childBone), bChild = bone(bRig, b.childBone);
        String name = a.childBone + " from " + a.parentBone;
        assertTrue(
                aParent.transformPosition(new Vector3f(a.parentPosition))
                        .equals(bParent.transformPosition(new Vector3f(b.parentPosition)), EPS),
                name + ": frame A's place");
        assertTrue(
                aChild.transformPosition(new Vector3f(a.childPosition))
                        .equals(bChild.transformPosition(new Vector3f(b.childPosition)), EPS),
                name + ": frame B's place");
        Quaternionf aA = turnOf(aParent).mul(a.parentRotation),
                bA = turnOf(bParent).mul(b.parentRotation);
        assertTrue(same(aA, bA), name + ": frame A's turn " + aA + " / " + bA);
        Quaternionf aB = turnOf(aChild).mul(a.childRotation),
                bB = turnOf(bChild).mul(b.childRotation);
        assertTrue(same(aB, bB), name + ": frame B's turn " + aB + " / " + bB);
        assertEquals(a.profile.swing1Limit, b.profile.swing1Limit, 0.01f, name);
        assertEquals(a.profile.swing2Limit, b.profile.swing2Limit, 0.01f, name);
        assertEquals(a.profile.lowerTwistLimit, b.profile.lowerTwistLimit, 0.01f, name);
        assertEquals(a.profile.upperTwistLimit, b.profile.upperTwistLimit, 0.01f, name);
    }

    private static Matrix4f bone(Skeleton skeleton, String name) {
        return skeleton.bindComponentTransform(skeleton.indexOf(name), new Matrix4f(), new Matrix4f());
    }

    private static Vector3f at(Skeleton skeleton, String name) {
        return bone(skeleton, name).getTranslation(new Vector3f());
    }

    /** The test's own reading of a bone's turn: scale taken off first */
    private static Quaternionf turnOf(Matrix4f m) {
        return m.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    private static float scaleOf(Matrix4f m) {
        Vector3f s = m.getScale(new Vector3f());
        return Math.max(Math.abs(s.x), Math.max(Math.abs(s.y), Math.abs(s.z)));
    }

    private static boolean same(Quaternionf a, Quaternionf b) {
        return Math.abs(a.dot(b)) > 1 - 1e-4f
                && Math.abs(a.lengthSquared() - 1) < 1e-3f
                && Math.abs(b.lengthSquared() - 1) < 1e-3f;
    }
}
