package com.lowdragmc.entitystudio.core.skeleton;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A pose kept to come back to: every joint's transform relative to its parent, by the joint's name, as the pose was
 * drawn when it was taken — what a body getting up from a ragdoll blends out of, through the Pose Snapshot node. Named
 * joints, so a snapshot fits another rig with the same bone names. Never changed once taken.
 *
 * @implNote Unreal's {@code FPoseSnapshot} ({@code SnapshotName}, {@code bIsValid}, {@code BoneNames}); fitting another
 *           rig by bone name is UE's per-bone matching.
 */
@ScriptStruct
@ScriptClass(category = "es_animation", threadSafe = true)
public final class PoseSnapshot {

    /** What a snapshot that could not be taken is — UE's default one */
    public static final PoseSnapshot INVALID = new PoseSnapshot("", null, new String[0], new LocalPose(0), false);

    private final String snapshotName;
    /** The rig it was taken on (UE's {@code SkeletalMeshName}): the same one takes it joint for joint */
    @Nullable
    private final Skeleton skeleton;

    private final String[] boneNames;
    private final LocalPose localTransforms;
    private final boolean valid;
    private final Map<String, Integer> byName = new HashMap<>();

    private PoseSnapshot(
            String snapshotName,
            @Nullable Skeleton skeleton,
            String[] boneNames,
            LocalPose localTransforms,
            boolean valid) {
        this.snapshotName = snapshotName;
        this.skeleton = skeleton;
        this.boneNames = boneNames;
        this.localTransforms = localTransforms;
        this.valid = valid;
        for (int i = 0; i < boneNames.length; i++) {
            byName.putIfAbsent(boneNames[i], i);
        }
    }

    /**
     * The pose {@code pose} of {@code skeleton} — model space, as drawn — kept: each joint relative to its parent's, as
     * UE's {@code USkeletalMeshComponent::SnapshotPose} takes the component space transforms apart.
     */
    public static PoseSnapshot of(String name, Skeleton skeleton, ModelPose pose) {
        int count = skeleton.jointCount();
        if (pose.size() != count) {
            return INVALID;
        }
        String[] names = new String[count];
        LocalPose locals = new LocalPose(count);
        Matrix4f local = new Matrix4f(), parentInverse = new Matrix4f();
        Vector3f at = new Vector3f(), scale = new Vector3f();
        Quaternionf turn = new Quaternionf();
        for (int i = 0; i < count; i++) {
            Joint joint = skeleton.joint(i);
            names[i] = joint.name();
            if (joint.parent() < 0) {
                local.set(pose.matrix(i));
            } else {
                AffineInverse.of(pose.matrix(joint.parent()), parentInverse).mul(pose.matrix(i), local);
            }
            local.getTranslation(at);
            Rotations.of(local, turn);
            local.getScale(scale);
            locals.setTranslation(i, at.x, at.y, at.z);
            locals.setRotation(i, turn.x, turn.y, turn.z, turn.w);
            locals.setScale(i, scale.x, scale.y, scale.z);
        }
        return new PoseSnapshot(name == null ? "" : name, skeleton, names, locals, true);
    }

    /** The same pose under another name — what saving it by name gives it (UE's {@code SnapshotName}). */
    public PoseSnapshot named(String name) {
        return new PoseSnapshot(name == null ? "" : name, skeleton, boneNames, localTransforms, valid);
    }

    /**
     * This pose written into {@code out}, a pose of {@code target} — joint for joint on the rig it was taken on, else
     * each joint of the target by name; joints it does not have left as they are (UE's {@code FAnimNode_PoseSnapshot::
     * ApplyPose}, on the reference pose).
     */
    public void applyTo(Skeleton target, LocalPose out) {
        if (!valid) {
            return;
        }
        if (target == skeleton && out.size() == localTransforms.size()) {
            out.copyFrom(localTransforms);
            return;
        }
        for (int i = 0; i < target.jointCount() && i < out.size(); i++) {
            Integer from = byName.get(target.joint(i).name());
            if (from != null) {
                out.copyJoint(i, localTransforms, from);
            }
        }
    }

    /** The name it was saved under. */
    @ScriptProperty
    public String snapshotName() {
        return snapshotName;
    }

    /** Whether it holds a pose: a body with no pose takes none. */
    @ScriptProperty(name = "isValid")
    public boolean isValid() {
        return valid;
    }

    /** How many bones it holds. */
    @ScriptProperty
    public int boneCount() {
        return boneNames.length;
    }

    public String boneName(int index) {
        return boneNames[index];
    }

    /** Its transforms, each joint's relative to its parent; read only. */
    public LocalPose localTransforms() {
        return localTransforms;
    }
}
