package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * {@link WarpPointResolver} over a montage's first slot track and the skeleton it plays on —
 * Unreal's {@code ExtractRootTransformFromAnimation} and
 * {@code CalculateRootTransformRelativeToWarpPointAtTime} ({@code MotionWarpingComponent.cpp:102-121, 204-233}).
 *
 * <p>The root's absolute transform is the clip's root motion track, which is where the importer
 * put the travel. A bone's transform is the clip's pose at that time, composed to model space
 * over the skeleton, with the travel <b>left out</b> — the pose is sampled without it, as
 * Unreal samples with {@code bExtractRootMotion = false}. The root relative to the bone is the
 * same either way, since both would carry the same travel; what matters is that they are read
 * from the same pose.
 *
 * <p>A pose and a binding per segment, made on first use and kept: a warp point is asked for once
 * per window activation, and the objects are the size of a pose.
 */
public final class SkeletonWarpPoints implements WarpPointResolver {

    private final Montage montage;
    private final MontageRootMotion.SegmentClips clips;
    private final Skeleton skeleton;
    private final Segment[] segments;

    private static final class Segment {
        ClipBinding binding;
        SampleCursors cursors;
        LocalPose pose;
        ModelPose model;
    }

    public SkeletonWarpPoints(Montage montage, MontageRootMotion.SegmentClips clips, Skeleton skeleton) {
        this.montage = montage;
        this.clips = clips;
        this.skeleton = skeleton;
        this.segments = new Segment
                [montage.slotTrackCount() == 0
                        ? 0
                        : montage.slotTrack(0).segments().size()];
    }

    @Override
    public boolean rootAt(float trackTime, float[] out) {
        int index = segmentIndexAt(trackTime);
        if (index < 0) {
            return false;
        }
        Clip clip = clips.clip(index);
        RootMotionTrack motion = clip == null ? null : clip.rootMotion();
        if (motion == null) {
            return false;
        }
        float animTime = montage.slotTrack(0).segments().get(index).animPositionAt(trackTime);
        Vector3f position = motion.samplePosition(animTime, new Vector3f());
        out[0] = position.x;
        out[1] = position.y;
        out[2] = position.z;
        out[3] = motion.sampleYaw(animTime);
        return true;
    }

    @Override
    public boolean rootRelativeToBone(String bone, float trackTime, float[] out) {
        int boneJoint = bone == null || bone.isEmpty() ? -1 : skeleton.indexOf(bone);
        if (boneJoint < 0) {
            return false;
        }
        int index = segmentIndexAt(trackTime);
        if (index < 0) {
            return false;
        }
        Clip clip = clips.clip(index);
        if (clip == null) {
            return false;
        }
        Segment segment = segmentFor(index, clip);
        int rootJoint = segment.binding.rootJoint() >= 0 ? segment.binding.rootJoint() : 0;
        float animTime = montage.slotTrack(0).segments().get(index).animPositionAt(trackTime);
        skeleton.copyBindPoseTo(segment.pose);
        segment.cursors.reset();
        clip.sample(animTime, segment.binding, segment.pose, segment.cursors);
        if (clip.forceRootLock() && clip.rootMotion() != null) {
            // the root where the pose draws it — Unreal's warp points come through GetBonePose, which locks it
            segment.binding.lockRoot(segment.pose, clip.rootMotion());
        }
        segment.model.computeFrom(skeleton, segment.pose);

        Matrix4f rootMatrix = segment.model.matrix(rootJoint);
        Matrix4f boneMatrix = segment.model.matrix(boneJoint);
        Vector3f rootPosition = rootMatrix.getTranslation(new Vector3f());
        Vector3f bonePosition = boneMatrix.getTranslation(new Vector3f());
        float rootYaw = yawOf(rootMatrix);
        float boneYaw = yawOf(boneMatrix);
        // the root in the bone's frame: the difference, turned by the bone's facing
        Vector3f relative = rootPosition.sub(bonePosition).rotateY(-boneYaw);
        out[0] = relative.x;
        out[1] = relative.y;
        out[2] = relative.z;
        out[3] = rootYaw - boneYaw;
        return true;
    }

    /** The heading of a model-space matrix about {@code +Y}, radians — where its forward ({@code −Z}) points. */
    static float yawOf(Matrix4f matrix) {
        Vector3f forward = matrix.transformDirection(new Vector3f(0f, 0f, -1f));
        return (float) Math.atan2(-forward.x, -forward.z);
    }

    private int segmentIndexAt(float trackTime) {
        if (montage.slotTrackCount() == 0) {
            return -1;
        }
        MontageSlotTrack track = montage.slotTrack(0);
        int index = track.segmentIndexAt(trackTime);
        if (index >= 0) {
            return index;
        }
        // the end of a window sits on the shared instant past the last segment: use the segment ending there
        List<MontageSegment> list = track.segments();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (Math.abs(list.get(i).endPos() - trackTime) < 1e-4f) {
                return i;
            }
        }
        return -1;
    }

    private Segment segmentFor(int index, Clip clip) {
        Segment segment = segments[index];
        if (segment == null) {
            segment = new Segment();
            segment.binding = ClipBinding.bind(clip, skeleton);
            segment.cursors = new SampleCursors(clip);
            segment.pose = new LocalPose(skeleton.jointCount());
            segment.model = new ModelPose(skeleton.jointCount());
            segments[index] = segment;
        }
        return segment;
    }

    @Nullable
    public Skeleton skeleton() {
        return skeleton;
    }
}
