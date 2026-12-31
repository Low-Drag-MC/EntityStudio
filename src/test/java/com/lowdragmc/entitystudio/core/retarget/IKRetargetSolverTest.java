package com.lowdragmc.entitystudio.core.retarget;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.RetargetClipNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for Tier 2 {@link IKRig}, {@link IKRetargeter}, {@link IKRetargetSolver}, and {@link IKRetargetBake}.
 */
class IKRetargetSolverTest {

    private static Skeleton chainSkeleton(String[] names, float rootY, float boneLenY) {
        Joint[] joints = new Joint[names.length];
        LocalPose bind = new LocalPose(names.length);
        for (int i = 0; i < names.length; i++) {
            joints[i] = new Joint(names[i], i - 1);
            bind.setTranslation(i, 0f, i == 0 ? rootY : boneLenY, 0f);
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        return new Skeleton(joints, bind);
    }

    @Test
    void crossNamingAndCrossBoneCountChainRetargeting() {
        // Source: 2-bone spine (SrcRoot -> SrcSpine1 -> SrcSpine2)
        Skeleton src = chainSkeleton(new String[] {"SrcRoot", "SrcSpine1", "SrcSpine2"}, 1f, 1f);
        // Target: 4-bone spine with completely different names
        Skeleton tgt = chainSkeleton(
                new String[] {"TgtPelvis", "TgtTorso1", "TgtTorso2", "TgtTorso3", "TgtTorso4"}, 1.5f, 0.5f);

        IKRig srcRig = new IKRig("src", "SrcRoot", List.of(new IKRig.Chain("Spine", "SrcSpine1", "SrcSpine2")));
        IKRig tgtRig = new IKRig("tgt", "TgtPelvis", List.of(new IKRig.Chain("Spine", "TgtTorso1", "TgtTorso4")));
        IKRetargeter retargeter = new IKRetargeter(
                "src_rig", "tgt_rig", List.of(new IKRetargeter.ChainMapping("Spine", "Spine")), Map.of(), 0f, 1f);

        IKRetargetSolver solver = IKRetargetSolver.compile(retargeter, srcRig, src, tgtRig, tgt);

        // Bend source spine by +30° on Spine1 and +30° on Spine2 (total 60° around X at tip)
        LocalPose srcPose = new LocalPose(src.jointCount());
        src.copyBindPoseTo(srcPose);
        Quaternionf q30 = new Quaternionf().rotationX((float) Math.toRadians(30));
        srcPose.setRotation(1, q30.x, q30.y, q30.z, q30.w);
        srcPose.setRotation(2, q30.x, q30.y, q30.z, q30.w);

        LocalPose tgtPose = new LocalPose(tgt.jointCount());
        solver.retarget(srcPose, tgtPose);

        // Verify target tip model rotation matches source tip model rotation (60° around X)
        ModelPose srcModel = new ModelPose(src.jointCount());
        srcModel.computeFrom(src, srcPose);
        ModelPose tgtModel = new ModelPose(tgt.jointCount());
        tgtModel.computeFrom(tgt, tgtPose);

        Quaternionf srcTipRot = srcModel.matrix(2).getNormalizedRotation(new Quaternionf());
        Quaternionf tgtTipRot = tgtModel.matrix(4).getNormalizedRotation(new Quaternionf());
        assertEquals(
                1f, Math.abs(srcTipRot.dot(tgtTipRot)), 1e-3f, "tip model orientation must match across N->M chain");

        // Verify target bone lengths are preserved (each torso bone still 0.5 in local Y)
        for (int i = 1; i < tgt.jointCount(); i++) {
            assertEquals(0.5f, tgtPose.ty(i), 1e-4f);
        }
    }

    @Test
    void retargetPoseOffsetAlignsAPoseToTPose() {
        // Source arm bind pose: identity (T-Pose). Target arm bind pose: rotated -45° around Z (A-Pose).
        Skeleton src = chainSkeleton(new String[] {"Hips", "Arm"}, 1f, 1f);
        Joint[] tgtJoints = {new Joint("Pelvis", -1), new Joint("UpperArm", 0)};
        LocalPose tgtBind = new LocalPose(2);
        tgtBind.setTranslation(0, 0f, 1f, 0f);
        tgtBind.setTranslation(1, 0f, 1f, 0f);
        Quaternionf aPose = new Quaternionf().rotationZ((float) Math.toRadians(-45));
        tgtBind.setRotation(1, aPose.x, aPose.y, aPose.z, aPose.w);
        Skeleton tgt = new Skeleton(tgtJoints, tgtBind);

        IKRig srcRig = new IKRig("src", "Hips", List.of(new IKRig.Chain("Arm", "Arm", "Arm")));
        IKRig tgtRig = new IKRig("tgt", "Pelvis", List.of(new IKRig.Chain("Arm", "UpperArm", "UpperArm")));

        // Offset +45° Z aligns target A-Pose into T-Pose
        Quaternionf toTPose = new Quaternionf().rotationZ((float) Math.toRadians(45));
        IKRetargeter retargeter = new IKRetargeter(
                "src",
                "tgt",
                List.of(new IKRetargeter.ChainMapping("Arm", "Arm")),
                Map.of("UpperArm", toTPose),
                0f,
                1f);
        IKRetargetSolver solver = IKRetargetSolver.compile(retargeter, srcRig, src, tgtRig, tgt);

        // When source is at bind pose (0°), target retargeted arm should be at 0° (T-Pose, not -45°)
        LocalPose srcPose = new LocalPose(2);
        src.copyBindPoseTo(srcPose);
        LocalPose tgtPose = new LocalPose(2);
        solver.retarget(srcPose, tgtPose);

        ModelPose tgtModel = new ModelPose(2);
        tgtModel.computeFrom(tgt, tgtPose);
        Quaternionf armRot = tgtModel.matrix(1).getNormalizedRotation(new Quaternionf());
        assertEquals(1f, Math.abs(armRot.dot(new Quaternionf())), 1e-4f, "A-Pose target must align to T-Pose source");
    }

    @Test
    void rootHeightScaleAndStrideScale() {
        Skeleton src = chainSkeleton(new String[] {"Hips", "Spine"}, 1.0f, 1.0f);
        Skeleton tgt = chainSkeleton(new String[] {"Pelvis", "Spine"}, 2.0f, 1.5f);

        IKRig srcRig = new IKRig("src", "Hips", List.of());
        IKRig tgtRig = new IKRig("tgt", "Pelvis", List.of());
        IKRetargeter retargeter = new IKRetargeter("src", "tgt", List.of(), Map.of(), 0f, 1.5f);

        IKRetargetSolver solver = IKRetargetSolver.compile(retargeter, srcRig, src, tgtRig, tgt);
        assertEquals(2.0f, solver.rootScale(), 1e-4f);

        LocalPose srcPose = new LocalPose(2);
        src.copyBindPoseTo(srcPose);
        // Source jumps +0.5 Y and steps +1.0 Z from bind (0, 1, 0) -> (0, 1.5, 1.0)
        srcPose.setTranslation(0, 0f, 1.5f, 1.0f);

        LocalPose tgtPose = new LocalPose(2);
        solver.retarget(srcPose, tgtPose);

        // Target bind Y=2.0 + 0.5*2.0 = 3.0; Z = 0 + 1.0*2.0*1.5 = 3.0
        assertEquals(3.0f, tgtPose.ty(0), 1e-4f);
        assertEquals(3.0f, tgtPose.tz(0), 1e-4f);
    }

    @Test
    void ikChainReachesScaledEndEffector() {
        // 3-bone arm (Shoulder -> Elbow -> Hand) along +X
        Joint[] srcJoints = {new Joint("Root", -1), new Joint("S", 0), new Joint("E", 1), new Joint("H", 2)};
        LocalPose srcBind = new LocalPose(4);
        srcBind.setTranslation(0, 0f, 1f, 0f);
        srcBind.setTranslation(1, 0f, 0f, 0f);
        srcBind.setTranslation(2, 1f, 0f, 0f);
        srcBind.setTranslation(3, 1f, 0f, 0f);
        Skeleton src = new Skeleton(srcJoints, srcBind);

        // Target arm has different segment proportions (1.2 + 0.8 = 2.0) and taller root (2.0)
        Joint[] tgtJoints = {new Joint("Pelvis", -1), new Joint("Sh", 0), new Joint("El", 1), new Joint("Ha", 2)};
        LocalPose tgtBind = new LocalPose(4);
        tgtBind.setTranslation(0, 0f, 2f, 0f);
        tgtBind.setTranslation(1, 0f, 0f, 0f);
        tgtBind.setTranslation(2, 1.2f, 0f, 0f);
        tgtBind.setTranslation(3, 0.8f, 0f, 0f);
        Skeleton tgt = new Skeleton(tgtJoints, tgtBind);

        IKRig srcRig = new IKRig("src", "Root", List.of(new IKRig.Chain("Arm", "S", "H", "hand_goal")));
        IKRig tgtRig = new IKRig("tgt", "Pelvis", List.of(new IKRig.Chain("Arm", "Sh", "Ha", "hand_goal")));
        IKRetargeter retargeter = new IKRetargeter(
                "src",
                "tgt",
                List.of(new IKRetargeter.ChainMapping("Arm", "Arm", true, true, 1f)),
                Map.of(),
                1f, // rootHeightScaleOverride = 1 so reach is within target arm's 2.0 length
                1f);

        IKRetargetSolver solver = IKRetargetSolver.compile(retargeter, srcRig, src, tgtRig, tgt);

        // Bend source arm so hand is at reachable offset in front/up
        LocalPose srcPose = new LocalPose(4);
        src.copyBindPoseTo(srcPose);
        Quaternionf bendS = new Quaternionf().rotationZ((float) Math.toRadians(35));
        Quaternionf bendE = new Quaternionf().rotationZ((float) Math.toRadians(55));
        srcPose.setRotation(1, bendS.x, bendS.y, bendS.z, bendS.w);
        srcPose.setRotation(2, bendE.x, bendE.y, bendE.z, bendE.w);

        LocalPose tgtPose = new LocalPose(4);
        solver.retarget(srcPose, tgtPose);

        ModelPose srcModel = new ModelPose(4);
        srcModel.computeFrom(src, srcPose);
        ModelPose tgtModel = new ModelPose(4);
        tgtModel.computeFrom(tgt, tgtPose);

        Vector3f srcHandRel = srcModel.matrix(3)
                .getTranslation(new Vector3f())
                .sub(srcModel.matrix(0).getTranslation(new Vector3f()));
        Vector3f tgtHandRel = tgtModel.matrix(3)
                .getTranslation(new Vector3f())
                .sub(tgtModel.matrix(0).getTranslation(new Vector3f()));

        assertEquals(0f, srcHandRel.distance(tgtHandRel), 0.02f, "IK hand must reach scaled source effector");
    }

    @Test
    void offlineBakeProducesStandaloneTargetClip() {
        Skeleton src = chainSkeleton(new String[] {"SrcRoot", "SrcArm"}, 1f, 1f);
        Skeleton tgt = chainSkeleton(new String[] {"TgtRoot", "TgtArm"}, 2f, 1.5f);

        IKRig srcRig = new IKRig("src", "SrcRoot", List.of(new IKRig.Chain("Arm", "SrcArm", "SrcArm")));
        IKRig tgtRig = new IKRig("tgt", "TgtRoot", List.of(new IKRig.Chain("Arm", "TgtArm", "TgtArm")));
        IKRetargeter retargeter =
                new IKRetargeter("src", "tgt", List.of(new IKRetargeter.ChainMapping("Arm", "Arm")), Map.of(), 0f, 1f);
        IKRetargetSolver solver = IKRetargetSolver.compile(retargeter, srcRig, src, tgtRig, tgt);

        Quaternionf q0 = new Quaternionf();
        Quaternionf q1 = new Quaternionf().rotationX((float) Math.toRadians(60));
        Track armRot = new Track("SrcArm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            q0.x, q0.y, q0.z, q0.w, q1.x, q1.y, q1.z, q1.w
        });
        Track rootPos =
                new Track("SrcRoot", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, 0f, 1f
                });
        ClipCurve curve = new ClipCurve("FootIK", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0f, 1f});
        Clip sourceClip = new Clip(
                "finisher_victim",
                1f,
                false,
                new Track[] {armRot},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {curve},
                new RootMotionTrack(rootPos, 1f));

        Clip baked = IKRetargetBake.bake(sourceClip, solver, "es:tgt_skeleton", 30f);

        assertEquals("es:tgt_skeleton", baked.skeletonRef());
        assertEquals(1, baked.curveCount());
        assertNotNull(baked.rootMotion());
        // Root motion Z=1.0 scaled by rootScale=2.0 -> 2.0
        float[] rmEnd = new float[4];
        baked.rootMotion().position().sample(1f, -1, rmEnd);
        assertEquals(2.0f, rmEnd[2], 1e-4f);

        // Bind baked clip directly to target skeleton — zero unresolved joints
        ClipBinding binding = ClipBinding.bind(baked, tgt);
        assertTrue(binding.unresolvedJoints().isEmpty());

        LocalPose pose = new LocalPose(2);
        tgt.copyBindPoseTo(pose);
        baked.sample(1f, binding, pose, new SampleCursors(baked));
        Quaternionf bakedRot = pose.getRotation(1, new Quaternionf());
        assertEquals(1f, Math.abs(bakedRot.dot(q1)), 1e-3f, "baked arm rotation at t=1 must match 60° X");
    }

    @Test
    void retargetClipNodeEvaluatesLiveInAnimGraph() {
        Skeleton src = chainSkeleton(new String[] {"SrcRoot", "SrcArm"}, 1f, 1f);
        Skeleton tgt = chainSkeleton(new String[] {"TgtRoot", "TgtArm"}, 2f, 1.5f);

        IKRig srcRig = new IKRig("src_skel", "SrcRoot", List.of(new IKRig.Chain("Arm", "SrcArm", "SrcArm")));
        IKRig tgtRig = new IKRig("tgt_skel", "TgtRoot", List.of(new IKRig.Chain("Arm", "TgtArm", "TgtArm")));
        IKRetargeter retargeter = new IKRetargeter(
                "src_rig", "tgt_rig", List.of(new IKRetargeter.ChainMapping("Arm", "Arm")), Map.of(), 0f, 1f);

        Quaternionf q45 = new Quaternionf().rotationX((float) Math.toRadians(45));
        Track armRot = new Track("SrcArm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            q45.x, q45.y, q45.z, q45.w, q45.x, q45.y, q45.z, q45.w
        });
        Clip srcClip = new Clip("slash", 1f, true, new Track[] {armRot}, Clip.NO_NOTIFIES, null);

        AnimGraphBuilder b = new AnimGraphBuilder();
        int clipSlot = b.clipSlot("slash");
        RetargetClipNode node = new RetargetClipNode(
                "my_retargeter", clipSlot, ValuePin.constant(1f), LoopMode.LOOP, AnimGraphBuilder.AUTO);
        b.mainRoot(new OutputPoseNode(node, AnimGraphBuilder.AUTO));
        CompiledAnimGraph compiled = b.build();

        IKRetargetResolver retargetResolver = new IKRetargetResolver() {
            @Override
            public IKRetargeter resolveRetargeter(String ref) {
                return "my_retargeter".equals(ref) ? retargeter : null;
            }

            @Override
            public IKRig resolveRig(String ref) {
                if ("src_rig".equals(ref)) return srcRig;
                if ("tgt_rig".equals(ref)) return tgtRig;
                return null;
            }
        };

        AnimGraphBinding binding = AnimGraphBinding.bind(
                compiled,
                tgt,
                name -> "slash".equals(name) ? srcClip : null,
                name -> null,
                ref -> "src_skel".equals(ref) ? src : null,
                retargetResolver);
        AnimGraphInstance instance = binding.newInstance();
        instance.update(0.25f);
        LocalPose out = new LocalPose(tgt.jointCount());
        instance.evaluate(out);

        Quaternionf outRot = out.getRotation(1, new Quaternionf());
        assertEquals(1f, Math.abs(outRot.dot(q45)), 1e-3f, "RetargetClipNode must retarget rotation live");
        assertEquals(1.5f, out.ty(1), 1e-4f, "RetargetClipNode must preserve target bone length");
    }

    /** A target whose IK root hangs under a bone turned half round, as the built-in player's hips hang under root. */
    private static Skeleton turnedTarget() {
        Joint[] joints = {new Joint("Root", -1), new Joint("Pelvis", 0), new Joint("Spine", 1)};
        LocalPose bind = new LocalPose(3);
        Quaternionf half = new Quaternionf().rotationY((float) Math.PI);
        for (int i = 0; i < 3; i++) {
            bind.setTranslation(i, 0f, i == 0 ? 0f : 1f, 0f);
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        bind.setRotation(0, half.x, half.y, half.z, half.w);
        return new Skeleton(joints, bind);
    }

    @Test
    void theFirstCallTurnsTheRootUnderATurnedParentAsEveryLaterCallDoes() {
        Skeleton src = chainSkeleton(new String[] {"Hips", "Spine"}, 1f, 1f);
        Skeleton tgt = turnedTarget();
        IKRetargetSolver solver = IKRetargetSolver.compile(
                new IKRetargeter("src", "tgt", List.of(), Map.of(), 0f, 1f),
                new IKRig("src", "Hips", List.of()),
                src,
                new IKRig("tgt", "Pelvis", List.of()),
                tgt);

        LocalPose srcPose = new LocalPose(2);
        src.copyBindPoseTo(srcPose);
        Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(20));
        srcPose.setRotation(0, turn.x, turn.y, turn.z, turn.w);

        LocalPose first = new LocalPose(3);
        solver.retarget(srcPose, first);
        LocalPose second = new LocalPose(3);
        solver.retarget(srcPose, second);

        ModelPose model = new ModelPose(3);
        model.computeFrom(tgt, first);
        Quaternionf pelvis = model.matrix(1).getNormalizedRotation(new Quaternionf());
        Quaternionf expected = new Quaternionf(turn).mul(new Quaternionf().rotationY((float) Math.PI));
        assertEquals(1f, Math.abs(pelvis.dot(expected)), 1e-4f, "the first call turns the pelvis by the hips' turn");
        Quaternionf a = first.getRotation(1, new Quaternionf());
        Quaternionf b = second.getRotation(1, new Quaternionf());
        assertEquals(1f, Math.abs(a.dot(b)), 1e-5f, "and the second call agrees");
    }

    /** An arm under a pelvis under an armature turned about X and scaled by {@code scale}, the same size in all. */
    private static Skeleton armUnderAnArmature(float scale) {
        Joint[] joints = {
            new Joint("Armature", -1),
            new Joint("Pelvis", 0),
            new Joint("Sh", 1),
            new Joint("El", 2),
            new Joint("Ha", 3)
        };
        LocalPose bind = new LocalPose(5);
        float[][] at = {{0f, 0f, 0f}, {0f, 0f, 2f}, {0f, 0f, 0f}, {1.2f, 0f, 0f}, {0.8f, 0f, 0f}};
        for (int i = 0; i < 5; i++) {
            bind.setTranslation(i, at[i][0] / scale, at[i][1] / scale, at[i][2] / scale);
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        Quaternionf upright = new Quaternionf().rotationX((float) -Math.PI / 2f);
        bind.setRotation(0, upright.x, upright.y, upright.z, upright.w);
        bind.setScale(0, scale, scale, scale);
        return new Skeleton(joints, bind);
    }

    private static ModelPose retargeted(Skeleton src, LocalPose srcPose, Skeleton tgt) {
        IKRetargetSolver solver = IKRetargetSolver.compile(
                new IKRetargeter(
                        "src",
                        "tgt",
                        List.of(new IKRetargeter.ChainMapping("Arm", "Arm", true, true, 1f)),
                        Map.of(),
                        1f,
                        1f),
                new IKRig("src", "Pelvis", List.of(new IKRig.Chain("Arm", "Sh", "Ha", "hand_goal"))),
                src,
                new IKRig("tgt", "Pelvis", List.of(new IKRig.Chain("Arm", "Sh", "Ha", "hand_goal"))),
                tgt);
        LocalPose out = new LocalPose(tgt.jointCount());
        solver.retarget(srcPose, out);
        ModelPose model = new ModelPose(tgt.jointCount());
        model.computeFrom(tgt, out);
        return model;
    }

    /** An armature in centimetres (its root scaled to 0.01), as the source, as the target and as both. */
    @Test
    void aScaledArmatureRetargetsAsTheSameOneAtFullSize() {
        ModelPose expected = null;
        for (float[] scales : new float[][] {{1f, 1f}, {0.01f, 1f}, {1f, 0.01f}, {0.01f, 0.01f}, {30f, 0.01f}}) {
            Skeleton src = armUnderAnArmature(scales[0]);
            LocalPose pose = new LocalPose(5);
            src.copyBindPoseTo(pose);
            pose.setTranslation(1, 0.5f / scales[0], -0.25f / scales[0], 1.7f / scales[0]);
            Quaternionf turn = new Quaternionf().rotationXYZ(0.3f, -0.5f, 0.7f);
            Quaternionf bend = new Quaternionf().rotationXYZ(-0.2f, 0.9f, 0.4f);
            pose.setRotation(1, turn.x, turn.y, turn.z, turn.w);
            pose.setRotation(2, bend.x, bend.y, bend.z, bend.w);
            pose.setRotation(3, bend.x, bend.y, bend.z, bend.w);
            ModelPose got = retargeted(src, pose, armUnderAnArmature(scales[1]));
            if (expected == null) {
                expected = got;
                assertEquals(
                        0f,
                        got.matrix(1).getTranslation(new Vector3f()).distance(new Vector3f(0.5f, 1.7f, 0.25f)),
                        1e-4f,
                        "the pelvis went where the source's did");
                continue;
            }
            String what = "source at " + scales[0] + ", target at " + scales[1] + ", joint ";
            for (int i = 1; i < 5; i++) {
                float off = got.matrix(i)
                        .getTranslation(new Vector3f())
                        .distance(expected.matrix(i).getTranslation(new Vector3f()));
                assertEquals(0f, off, 2e-3f, what + i + " stands where it does at full size");
                float turned = got.matrix(i)
                        .getUnnormalizedRotation(new Quaternionf())
                        .dot(expected.matrix(i).getUnnormalizedRotation(new Quaternionf()));
                assertEquals(1f, Math.abs(turned), 1e-3f, what + i + " is turned as at full size");
            }
        }
    }

    /** Scaled to nothing, an armature hides what hangs under it: no NaN reaches the pose. */
    @Test
    void anArmatureScaledAwayLeavesNoNaN() {
        Skeleton src = armUnderAnArmature(1f);
        LocalPose pose = new LocalPose(5);
        src.copyBindPoseTo(pose);
        pose.setScale(0, 0f, 0f, 0f);
        ModelPose model = retargeted(src, pose, armUnderAnArmature(0.01f));
        for (int i = 0; i < 5; i++) {
            assertTrue(model.matrix(i).isFinite(), "joint " + i);
        }
    }

    @Test
    void bakedRotationKeysStayOnOneHemisphereAsTrackRequires() {
        Skeleton src = chainSkeleton(new String[] {"Hips", "Spine"}, 1f, 1f);
        Skeleton tgt = chainSkeleton(new String[] {"Pelvis", "Spine"}, 1f, 1f);
        IKRetargetSolver solver = IKRetargetSolver.compile(
                new IKRetargeter("src", "tgt", List.of(), Map.of(), 0f, 1f),
                new IKRig("src", "Hips", List.of()),
                src,
                new IKRig("tgt", "Pelvis", List.of()),
                tgt);

        // a whole turn: each solved frame's quaternion comes out of a matrix, whose sign is its own
        int keys = 37;
        float[] times = new float[keys];
        float[] values = new float[keys * 4];
        Quaternionf q = new Quaternionf();
        for (int k = 0; k < keys; k++) {
            times[k] = k / (float) (keys - 1);
            q.rotationY((float) Math.toRadians(10 * k));
            values[k * 4] = q.x;
            values[k * 4 + 1] = q.y;
            values[k * 4 + 2] = q.z;
            values[k * 4 + 3] = q.w;
        }
        Clip turning = new Clip(
                "turn",
                1f,
                true,
                new Track[] {new Track("Hips", TrackPath.ROTATION, Interpolation.LINEAR, times, values)},
                Clip.NO_NOTIFIES,
                null);

        Clip baked = IKRetargetBake.bake(turning, solver, "es:tgt", 30f);

        Track pelvis = null;
        for (int i = 0; i < baked.trackCount(); i++) {
            Track track = baked.track(i);
            if (track.jointName().equals("Pelvis") && track.path() == TrackPath.ROTATION) {
                pelvis = track;
            }
        }
        assertNotNull(pelvis);
        float[] rot = pelvis.copyValues();
        for (int k = 4; k < rot.length; k += 4) {
            float dot =
                    rot[k] * rot[k - 4] + rot[k + 1] * rot[k - 3] + rot[k + 2] * rot[k - 2] + rot[k + 3] * rot[k - 1];
            assertTrue(dot >= 0f, "keys " + (k / 4 - 1) + " and " + k / 4 + " are on opposite hemispheres");
        }
    }
}
