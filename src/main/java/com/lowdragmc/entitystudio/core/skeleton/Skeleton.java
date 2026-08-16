package com.lowdragmc.entitystudio.core.skeleton;

import java.util.HashMap;
import java.util.Map;

/**
 * An immutable joint hierarchy plus its reference (bind) pose.
 *
 * <p>Invariants (enforced by the constructor, trusted by everything downstream):
 * <ul>
 *   <li>Joints are in topological order: {@code joints[i].parent() < i}. Model-space
 *       computation is therefore a single forward pass, no recursion.</li>
 *   <li>Joint names are unique. Cross-asset references (clip tracks, masks, mesh skin
 *       tables) are by name and resolved to indices once at load time.</li>
 *   <li>Inverse bind matrices are NOT stored here — they live on the mesh asset
 *       (same split as Unity's {@code Mesh.bindposes}), so one skeleton can be shared
 *       by many meshes and a whole animation library.</li>
 * </ul>
 */
public final class Skeleton {
    private final Joint[] joints;
    private final LocalPose bindPose;
    private final Map<String, Integer> byName;

    public Skeleton(Joint[] joints, LocalPose bindPose) {
        if (joints.length == 0) throw new IllegalArgumentException("skeleton must have at least one joint");
        if (bindPose.size() != joints.length) {
            throw new IllegalArgumentException("bind pose size " + bindPose.size() + " != joint count " + joints.length);
        }
        this.byName = new HashMap<>(joints.length * 2);
        for (int i = 0; i < joints.length; i++) {
            Joint j = joints[i];
            if (j.parent() >= i) {
                throw new IllegalArgumentException("joint " + j.name() + " (" + i + ") is not in topological order, parent=" + j.parent());
            }
            if (j.parent() < -1) throw new IllegalArgumentException("joint " + j.name() + " has invalid parent " + j.parent());
            if (byName.put(j.name(), i) != null) {
                throw new IllegalArgumentException("duplicate joint name: " + j.name());
            }
        }
        this.joints = joints.clone();
        this.bindPose = new LocalPose(joints.length);
        this.bindPose.copyFrom(bindPose);
    }

    public int jointCount() {
        return joints.length;
    }

    public Joint joint(int index) {
        return joints[index];
    }

    /** @return the joint index for the given name, or {@code -1} if absent. */
    public int indexOf(String name) {
        Integer i = byName.get(name);
        return i == null ? -1 : i;
    }

    /** Copies the bind pose into {@code dest} (the internal bind pose is never exposed mutably). */
    public void copyBindPoseTo(LocalPose dest) {
        dest.copyFrom(bindPose);
    }
}
