package com.lowdragmc.entitystudio.core.skeleton;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileSlot;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LayeredBlendPerBoneNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for Tier 1 skeleton remapping (doc 23): reference-pose rotation correction, all four
 * {@link TranslationRetarget} modes, identity fast path, forced root mapping, compatible whitelist, and cross-skeleton
 * blend profile lookup.
 */
class SkeletonRemappingTest {

    private static Skeleton twoBoneSkeleton(
            String rootName,
            String childName,
            Quaternionf rootBindRot,
            Vector3f childBindTrans,
            Quaternionf childBindRot,
            TranslationRetarget[] modes,
            List<String> compatibleWith,
            Map<String, BlendProfile> profiles) {
        Joint[] joints = {new Joint(rootName, -1), new Joint(childName, 0)};
        LocalPose bind = new LocalPose(2);
        bind.setTranslation(0, 0f, 0f, 0f);
        bind.setRotation(0, rootBindRot.x, rootBindRot.y, rootBindRot.z, rootBindRot.w);
        bind.setScale(0, 1f, 1f, 1f);
        bind.setTranslation(1, childBindTrans.x, childBindTrans.y, childBindTrans.z);
        bind.setRotation(1, childBindRot.x, childBindRot.y, childBindRot.z, childBindRot.w);
        bind.setScale(1, 1f, 1f, 1f);
        return new Skeleton(joints, bind, profiles, compatibleWith, modes);
    }

    private static Quaternionf modelRotation(Skeleton skeleton, LocalPose pose, int joint) {
        ModelPose model = new ModelPose(skeleton.jointCount());
        model.computeFrom(skeleton, pose);
        return model.matrix(joint).getNormalizedRotation(new Quaternionf());
    }

    @Test
    void identityFastPathOnSameSkeleton() {
        Skeleton rig = twoBoneSkeleton(
                "Root",
                "Arm",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of());
        SkeletonRemapping remapping = SkeletonRemapping.between(rig, rig);
        assertTrue(remapping.isIdentity());
        assertFalse(remapping.needsRotationCorrection());
        assertFalse(remapping.needsTranslationCorrection());

        Quaternionf q = new Quaternionf().rotationX((float) Math.toRadians(35));
        Quaternionf before = new Quaternionf(q);
        remapping.retargetRotation(1, q);
        assertEquals(before.x, q.x, 1e-6f);
        assertEquals(before.y, q.y, 1e-6f);
        assertEquals(before.z, q.z, 1e-6f);
        assertEquals(before.w, q.w, 1e-6f);
    }

    @Test
    void referencePoseRotationCorrectionPreservesModelSpaceDelta() {
        // Source: identity bind rotations. Target: root twisted +90° around Y, child twisted +90° around Z.
        Skeleton source = twoBoneSkeleton(
                "Root",
                "Arm",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of());
        Skeleton target = twoBoneSkeleton(
                "Root",
                "Arm",
                new Quaternionf().rotationY((float) Math.toRadians(90)),
                new Vector3f(0f, 1.5f, 0f),
                new Quaternionf().rotationZ((float) Math.toRadians(90)),
                new TranslationRetarget[] {TranslationRetarget.ANIMATION, TranslationRetarget.SKELETON},
                List.of("src_rig"),
                Map.of());

        // Source rotates Arm by +45° around model X
        Quaternionf animRot = new Quaternionf().rotationX((float) Math.toRadians(45));
        Track rotTrack = new Track("Arm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            animRot.x, animRot.y, animRot.z, animRot.w, animRot.x, animRot.y, animRot.z, animRot.w
        });
        Clip clip =
                new Clip("wave", 1f, false, new Track[] {rotTrack}, Clip.NO_NOTIFIES, null).withSkeletonRef("src_rig");

        // Control: without retargeting, model-space delta on target is wrong
        LocalPose rawPose = new LocalPose(2);
        target.copyBindPoseTo(rawPose);
        clip.sample(0.5f, ClipBinding.bind(clip, target), rawPose, new SampleCursors(clip));
        Quaternionf targetBindModel = modelRotation(target, bindPoseOf(target), 1);
        Quaternionf rawModel = modelRotation(target, rawPose, 1);
        Quaternionf rawDelta = new Quaternionf(rawModel).mul(new Quaternionf(targetBindModel).conjugate());
        float rawDot = Math.abs(rawDelta.dot(animRot));
        assertTrue(rawDot < 0.9f, "control group must fail without retargeting (dot=" + rawDot + ")");

        // With retargeting via SkeletonResolver + compatible whitelist
        ClipBinding retargetedBinding = ClipBinding.bind(clip, target, ref -> "src_rig".equals(ref) ? source : null);
        assertNotNull(retargetedBinding.remapping());
        LocalPose retargetedPose = new LocalPose(2);
        target.copyBindPoseTo(retargetedPose);
        clip.sample(0.5f, retargetedBinding, retargetedPose, new SampleCursors(clip));

        Quaternionf retargetedModel = modelRotation(target, retargetedPose, 1);
        Quaternionf retargetedDelta =
                new Quaternionf(retargetedModel).mul(new Quaternionf(targetBindModel).conjugate());
        float dot = Math.abs(retargetedDelta.dot(animRot));
        assertEquals(1f, dot, 1e-4f, "retargeted model-space delta rotation must match source");
    }

    @Test
    void allFourTranslationRetargetModes() {
        // Source bone length = 1.0 along +Y; target bone length = 2.0 along +Y
        Skeleton source = twoBoneSkeleton(
                "Root",
                "Pelvis",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of());

        // Clip translates Pelvis to (0, 1.5, 0) — i.e. +0.5 above source bind pose
        Track transTrack =
                new Track("Pelvis", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 1.5f, 0f, 0f, 1.5f, 0f
                });
        Clip clip = new Clip("hop", 1f, false, new Track[] {transTrack}, Clip.NO_NOTIFIES, null);

        // 1. ANIMATION -> raw 1.5
        assertEquals(1.5f, samplePelvisY(source, TranslationRetarget.ANIMATION, clip), 1e-4f);
        // 2. SKELETON -> target bind 2.0
        assertEquals(2.0f, samplePelvisY(source, TranslationRetarget.SKELETON, clip), 1e-4f);
        // 3. ANIMATION_SCALED -> 1.5 * (2.0 / 1.0) = 3.0
        assertEquals(3.0f, samplePelvisY(source, TranslationRetarget.ANIMATION_SCALED, clip), 1e-4f);
        // 4. ANIMATION_RELATIVE -> targetBind(2.0) + (1.5 - 1.0) = 2.5
        assertEquals(2.5f, samplePelvisY(source, TranslationRetarget.ANIMATION_RELATIVE, clip), 1e-4f);
    }

    private static float samplePelvisY(Skeleton source, TranslationRetarget mode, Clip clip) {
        Skeleton target = twoBoneSkeleton(
                "Root",
                "Pelvis",
                new Quaternionf(),
                new Vector3f(0f, 2f, 0f),
                new Quaternionf(),
                new TranslationRetarget[] {TranslationRetarget.ANIMATION, mode},
                List.of(),
                Map.of());
        ClipBinding binding = ClipBinding.bind(clip, target, source);
        LocalPose pose = new LocalPose(2);
        target.copyBindPoseTo(pose);
        clip.sample(0.5f, binding, pose, new SampleCursors(clip));
        return pose.ty(1);
    }

    @Test
    void rootForcedToRootEvenWhenNamedDifferently() {
        Skeleton source = twoBoneSkeleton(
                "ArmatureRoot",
                "Spine",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of());
        Skeleton target = twoBoneSkeleton(
                "CharacterRoot",
                "Spine",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of());

        Track rootTrack = new Track(
                "ArmatureRoot", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    3f, 0f, 0f, 3f, 0f, 0f
                });
        Clip clip = new Clip("move", 1f, false, new Track[] {rootTrack}, Clip.NO_NOTIFIES, null);

        ClipBinding binding = ClipBinding.bind(clip, target, source);
        assertEquals(0, binding.jointOf(0), "source root must map to target root joint 0");
        assertTrue(binding.unresolvedJoints().isEmpty());

        LocalPose pose = new LocalPose(2);
        target.copyBindPoseTo(pose);
        clip.sample(0.5f, binding, pose, new SampleCursors(clip));
        assertEquals(3f, pose.tx(0), 1e-4f);
    }

    @Test
    void nonCompatibleSkeletonDoesNotRetargetThroughResolver() {
        Skeleton source = twoBoneSkeleton(
                "Root",
                "Pelvis",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of());
        Skeleton target = twoBoneSkeleton(
                "Root",
                "Pelvis",
                new Quaternionf(),
                new Vector3f(0f, 2f, 0f),
                new Quaternionf(),
                new TranslationRetarget[] {TranslationRetarget.ANIMATION, TranslationRetarget.SKELETON},
                List.of(), // NOT compatible with "src_rig"
                Map.of());

        Track transTrack =
                new Track("Pelvis", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 1.5f, 0f, 0f, 1.5f, 0f
                });
        Clip clip =
                new Clip("hop", 1f, false, new Track[] {transTrack}, Clip.NO_NOTIFIES, null).withSkeletonRef("src_rig");

        ClipBinding binding = ClipBinding.bind(clip, target, ref -> "src_rig".equals(ref) ? source : null);
        assertNull(binding.remapping(), "unlisted source skeleton must not activate retargeting");
    }

    @Test
    void blendProfileResolvesFromCompatibleSkeleton() {
        BlendProfile upper = new BlendProfile(
                "Upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("Arm", 1f, true)));
        Skeleton source = twoBoneSkeleton(
                "Root",
                "Arm",
                new Quaternionf(),
                new Vector3f(0f, 1f, 0f),
                new Quaternionf(),
                null,
                List.of(),
                Map.of("Upper", upper));
        Skeleton target = twoBoneSkeleton(
                "Root",
                "Arm",
                new Quaternionf(),
                new Vector3f(0f, 1.5f, 0f),
                new Quaternionf(),
                null,
                List.of("src_rig"),
                Map.of());

        AnimGraphBuilder b = new AnimGraphBuilder();
        int clipSlot = b.clipSlot("a");
        int profileSlot = b.profileSlot(BlendProfileSlot.named("Upper", BlendProfileSlot.Usage.MASK));
        AnimNode base =
                new SequencePlayerNode(clipSlot, ValuePin.constant(1f), LoopMode.LOOP, 0f, AnimGraphBuilder.AUTO);
        AnimNode layer =
                new SequencePlayerNode(clipSlot, ValuePin.constant(1f), LoopMode.LOOP, 0f, AnimGraphBuilder.AUTO);
        LayeredBlendPerBoneNode blend = new LayeredBlendPerBoneNode(
                base,
                new AnimNode[] {layer},
                new ValuePin[] {ValuePin.constant(1f)},
                new int[] {profileSlot},
                AnimGraphBuilder.AUTO);
        b.mainRoot(new OutputPoseNode(blend, AnimGraphBuilder.AUTO));
        CompiledAnimGraph compiled = b.build();

        Clip dummy = new Clip("a", 1f, true, new Track[0], Clip.NO_NOTIFIES, null);
        AnimGraphBinding binding = AnimGraphBinding.bind(
                compiled, target, name -> dummy, name -> null, ref -> "src_rig".equals(ref) ? source : null);
        assertTrue(
                binding.diagnostics().stream().noneMatch(d -> d.contains("blend profile not on this skeleton")),
                "compatible skeleton profile must resolve: " + binding.diagnostics());
        assertEquals(1f, binding.profileWeights(profileSlot)[1], 1e-4f, "Arm weight from compatible profile");
        assertEquals(0f, binding.profileWeights(profileSlot)[0], 1e-4f, "Root weight from compatible profile");
    }

    private static LocalPose bindPoseOf(Skeleton s) {
        LocalPose p = new LocalPose(s.jointCount());
        s.copyBindPoseTo(p);
        return p;
    }
}
