package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;

/**
 * Carries a pose between a skeleton and a rig's bones: in before the rig runs, out after.
 *
 * <p>Bones and joints are matched by name. A bone the skeleton does not have takes no part (it stays at its initial
 * transform going in, and is not read coming out); a joint the rig does not have keeps whatever the pose held.
 *
 * <p>Poses cross in local space, which is one block of floats a bone and no walk of the tree. That is only right
 * where a bone hangs under the same parent in the rig as its joint does in the skeleton; a bone the rig has put
 * under something else crosses in rig space instead, so it lands where the pose has it.
 *
 * <p>Built for one hierarchy and one skeleton and rebuilt when either changes ({@link #isStale}). One per rig
 * instance.
 *
 * @implNote Unreal's {@code FControlRigHierarchyMappings} / {@code FControlRigPoseAdapter}: the name match, the
 *     local transfer, and the automatic fall back to global for a bone whose parents disagree. Unreal's adapter
 *     shares the pose's memory with the hierarchy; this copies ten floats a bone.
 */
public final class RigPoseMapping {

    private RigHierarchy hierarchy;
    private Skeleton skeleton;
    private int topologyVersion = -1;

    private RigBoneElement[] bones = new RigBoneElement[0];
    private int[] joints = new int[0];
    /**
     * Whether a bone's parent in the rig is something other than its joint's parent's bone, so that its local
     * transform there is not the pose's and it crosses in rig space instead.
     */
    private boolean[] reparented = new boolean[0];
    /** The joint each bone's joint hangs under, or {@code -1} for a root: what a reparented bone is read back from. */
    private int[] parentJoints = new int[0];

    private int count;
    private boolean anyReparented;
    /** For each joint, the bone it is matched to, or null. */
    private RigBoneElement[] boneOfJoint = new RigBoneElement[0];

    private final float[] floats = new float[RigHierarchy.STRIDE];
    private final Trs global = new Trs();
    private final Trs parentGlobal = new Trs();
    private final Trs local = new Trs();
    private Trs[] model = new Trs[0];

    /** Whether the hierarchy's elements, or the skeleton, are no longer the ones this was built for. */
    public boolean isStale(RigHierarchy hierarchy, Skeleton skeleton) {
        return this.hierarchy != hierarchy
                || this.skeleton != skeleton
                || topologyVersion != hierarchy.topologyVersion();
    }

    public void rebuild(RigHierarchy hierarchy, Skeleton skeleton) {
        this.hierarchy = hierarchy;
        this.skeleton = skeleton;
        topologyVersion = hierarchy.topologyVersion();
        List<RigElement> all = hierarchy.elementsOfType(RigElementType.BONE);
        if (bones.length < all.size()) {
            bones = new RigBoneElement[all.size()];
            joints = new int[all.size()];
            reparented = new boolean[all.size()];
            parentJoints = new int[all.size()];
        }
        boneOfJoint = new RigBoneElement[skeleton.jointCount()];
        count = 0;
        for (RigElement element : all) {
            int joint = skeleton.indexOf(element.name());
            if (joint >= 0) {
                boneOfJoint[joint] = (RigBoneElement) element;
            }
        }
        anyReparented = false;
        // in joint order, which is parent first: what the rig-space path below relies on
        for (int joint = 0; joint < skeleton.jointCount(); joint++) {
            RigBoneElement bone = boneOfJoint[joint];
            if (bone == null) {
                continue;
            }
            int parentJoint = skeleton.joint(joint).parent();
            RigTransformElement parent = bone.firstParent();
            RigBoneElement expected = parentJoint < 0 ? null : boneOfJoint[parentJoint];
            boolean same = parent == expected && (parentJoint < 0 || expected != null);
            bones[count] = bone;
            joints[count] = joint;
            // kept apart from the parent joint: a root joint has none, and its bone may still hang under a null
            // or a control in the rig
            reparented[count] = !same;
            parentJoints[count] = parentJoint;
            anyReparented |= !same;
            count++;
        }
        if (anyReparented && model.length < skeleton.jointCount()) {
            model = new Trs[skeleton.jointCount()];
            for (int i = 0; i < model.length; i++) {
                model[i] = new Trs();
            }
        }
    }

    /** How many bones are matched to a joint. */
    public int mappedCount() {
        return count;
    }

    /** The joint the {@code i}-th matched bone is matched to. */
    public int mappedJoint(int i) {
        if (i < 0 || i >= count) {
            throw new IndexOutOfBoundsException(i);
        }
        return joints[i];
    }

    /**
     * Writes a pose into the rig's bones.
     *
     * @param resetBones whether every bone goes back to its initial transform first, so that a bone the skeleton
     *                   does not have does not keep what the rig did to it last frame
     */
    public void input(LocalPose pose, boolean resetBones) {
        RigHierarchy h = hierarchy;
        if (resetBones) {
            h.resetPoseToInitial(RigElementType.BONE.mask);
        }
        h.beginPoseWrite();
        for (int i = 0; i < count; i++) {
            if (reparented[i]) {
                continue;
            }
            int j = joints[i];
            h.writeLocal(
                    bones[i],
                    pose.tx(j),
                    pose.ty(j),
                    pose.tz(j),
                    pose.rx(j),
                    pose.ry(j),
                    pose.rz(j),
                    pose.rw(j),
                    pose.sx(j),
                    pose.sy(j),
                    pose.sz(j));
        }
        h.endPoseWrite();
        if (anyReparented) {
            composeModel(pose);
            for (int i = 0; i < count; i++) {
                if (reparented[i]) {
                    h.setGlobalTransform(bones[i], model[joints[i]], true);
                }
            }
        }
    }

    /** Reads the rig's bones back into a pose. Joints with no bone are left as they are. */
    public void output(LocalPose pose) {
        RigHierarchy h = hierarchy;
        for (int i = 0; i < count; i++) {
            int j = joints[i];
            if (!reparented[i]) {
                h.readLocal(bones[i], floats, 0);
                pose.setTranslation(j, floats[0], floats[1], floats[2]);
                pose.setRotation(j, floats[3], floats[4], floats[5], floats[6]);
                pose.setScale(j, floats[7], floats[8], floats[9]);
                continue;
            }
            // where the bone is, as seen from where its joint's parent is
            h.getGlobalTransform(bones[i], global);
            int under = parentJoints[i];
            RigBoneElement parentBone = under < 0 ? null : boneOfJoint[under];
            if (under < 0) {
                // a root joint: its local transform is where it is
                parentGlobal.identity();
            } else if (parentBone != null) {
                h.getGlobalTransform(parentBone, parentGlobal);
            } else {
                // a parent joint the rig has no bone for: where the pose puts it, which is final by now, since
                // joints are written parent first
                jointModel(pose, under, parentGlobal);
            }
            local.relativeTo(global, parentGlobal);
            pose.setTranslation(j, local.translation.x, local.translation.y, local.translation.z);
            pose.setRotation(j, local.rotation.x, local.rotation.y, local.rotation.z, local.rotation.w);
            pose.setScale(j, local.scale.x, local.scale.y, local.scale.z);
        }
    }

    private void jointModel(LocalPose pose, int joint, Trs dest) {
        dest.translation.set(pose.tx(joint), pose.ty(joint), pose.tz(joint));
        dest.rotation.set(pose.rx(joint), pose.ry(joint), pose.rz(joint), pose.rw(joint));
        dest.scale.set(pose.sx(joint), pose.sy(joint), pose.sz(joint));
        for (int at = skeleton.joint(joint).parent();
                at >= 0;
                at = skeleton.joint(at).parent()) {
            local.translation.set(pose.tx(at), pose.ty(at), pose.tz(at));
            local.rotation.set(pose.rx(at), pose.ry(at), pose.rz(at), pose.rw(at));
            local.scale.set(pose.sx(at), pose.sy(at), pose.sz(at));
            dest.mul(local, dest);
        }
    }

    private void composeModel(LocalPose pose) {
        for (int joint = 0; joint < skeleton.jointCount(); joint++) {
            Trs t = model[joint];
            t.translation.set(pose.tx(joint), pose.ty(joint), pose.tz(joint));
            t.rotation.set(pose.rx(joint), pose.ry(joint), pose.rz(joint), pose.rw(joint));
            t.scale.set(pose.sx(joint), pose.sy(joint), pose.sz(joint));
            int parent = skeleton.joint(joint).parent();
            if (parent >= 0) {
                t.mul(model[parent], t);
            }
        }
    }
}
