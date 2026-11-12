package com.lowdragmc.entitystudio.core.skeleton;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An immutable joint hierarchy, its reference (bind) pose, and the per-bone tables authored
 * against it.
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
 *
 * <h2>{@link BlendProfile}s live here, as they do in Unreal</h2>
 *
 * <p>{@code USkeleton::BlendProfiles} ({@code Skeleton.h:526}). A per-bone table is a fact about a
 * rig and about nothing else, so a graph names one by <b>name</b> and
 * {@code AnimGraphBinding} looks it up on the skeleton it is binding against — which it is holding
 * anyway. The same blueprint bound to a different rig therefore picks up <i>that</i> rig's
 * {@code UpperBody}, which is the behaviour Unreal has and the reason a separate asset type would
 * have been the wrong shape as well as another thing to maintain.
 *
 * <p>⚠️ An imported skeleton lives in {@code cache/}, which the importer regenerates — so it opens
 * <b>read-only</b> and an author copies it out to add tables, exactly as a clip does. The copy is
 * what a prefab then points its {@code skeletonRef} at.
 */
public final class Skeleton {
    private final Joint[] joints;
    private final LocalPose bindPose;
    private final Map<String, Integer> byName;
    /** Name → per-bone table. Insertion-ordered, because the editor lists them. */
    private final Map<String, BlendProfile> profiles;
    // The model the editor shows this rig on is NOT here. It used to be — a Source Model reference
    // the runtime never read, kept because a rig copied out of cache/ has no source folder left to
    // infer it from — and it now lives in the library's editor sidecar (EditorMeta), where a prefab
    // can be the subject too. The asset carries nothing it does not read.

    public Skeleton(Joint[] joints, LocalPose bindPose) {
        this(joints, bindPose, Map.of());
    }

    public Skeleton(Joint[] joints, LocalPose bindPose, Map<String, BlendProfile> profiles) {
        if (joints.length == 0) throw new IllegalArgumentException("skeleton must have at least one joint");
        if (bindPose.size() != joints.length) {
            throw new IllegalArgumentException(
                    "bind pose size " + bindPose.size() + " != joint count " + joints.length);
        }
        this.byName = new HashMap<>(joints.length * 2);
        for (int i = 0; i < joints.length; i++) {
            Joint j = joints[i];
            if (j.parent() >= i) {
                throw new IllegalArgumentException(
                        "joint " + j.name() + " (" + i + ") is not in topological order, parent=" + j.parent());
            }
            if (j.parent() < -1)
                throw new IllegalArgumentException("joint " + j.name() + " has invalid parent " + j.parent());
            if (byName.put(j.name(), i) != null) {
                throw new IllegalArgumentException("duplicate joint name: " + j.name());
            }
        }
        this.joints = joints.clone();
        this.bindPose = new LocalPose(joints.length);
        this.bindPose.copyFrom(bindPose);
        this.profiles = Collections.unmodifiableMap(new LinkedHashMap<>(profiles));
    }

    /** The per-bone table of that name, or {@code null} — a graph names one and this answers. */
    public BlendProfile profile(String name) {
        return profiles.get(name);
    }

    /** Every table this rig carries, in the order they were authored. */
    public Map<String, BlendProfile> profiles() {
        return profiles;
    }

    /** The same joints and pose with different tables — how the editor saves one. */
    public Skeleton withProfiles(Map<String, BlendProfile> replacement) {
        return new Skeleton(joints, bindPose, replacement);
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

    /**
     * How many joints lie on the parent chain from {@code tip} up to and including {@code root},
     * or {@code 0} if {@code tip} is not below {@code root} — which is also the answer for either
     * end being {@code -1}, so a caller can hand the result of {@link #indexOf} straight in.
     *
     * <p>Every chain solver asks this, because every one of them is configured by naming the two
     * ends of a run of bones and has to turn that into the run. Unreal's equivalent walk lives in
     * each node's {@code InitializeBoneReferences}; here it lives once, so "not below" means the
     * same thing in all of them.
     */
    public int chainLength(int tip, int root) {
        if (tip < 0 || root < 0) {
            return 0;
        }
        int depth = 0;
        for (int at = tip; at >= 0; at = joints[at].parent()) {
            depth++;
            if (at == root) {
                return depth;
            }
        }
        return 0;
    }

    /**
     * Writes the chain of {@code depth} joints ending at {@code tip} into {@code into[0..depth)},
     * <b>root first</b> — the order every solver wants, and the opposite of the walk that finds it.
     *
     * <p>{@code depth} is what {@link #chainLength} returned for the same tip; passing a larger one
     * walks off the top of the rig.
     */
    public void fillChain(int tip, int depth, int[] into) {
        int index = depth;
        for (int at = tip; index > 0; at = joints[at].parent()) {
            into[--index] = at;
        }
    }

    /** Copies the bind pose into {@code dest} (the internal bind pose is never exposed mutably). */
    public void copyBindPoseTo(LocalPose dest) {
        dest.copyFrom(bindPose);
    }

    /**
     * One joint's bind transform, in its parent's space, as a matrix — Unreal's
     * {@code GetRefPoseArray()[index]}. For the one reader that wants a single bone's reference
     * pose per frame (a control measuring "how far from the bind pose"), without copying the rig.
     */
    public org.joml.Matrix4f bindTransform(int joint, org.joml.Matrix4f dest) {
        return dest.translationRotateScale(
                bindPose.tx(joint),
                bindPose.ty(joint),
                bindPose.tz(joint),
                bindPose.rx(joint),
                bindPose.ry(joint),
                bindPose.rz(joint),
                bindPose.rw(joint),
                bindPose.sx(joint),
                bindPose.sy(joint),
                bindPose.sz(joint));
    }

    /**
     * One joint's bind transform in <b>model space</b> — the ancestors' composed onto its own — for
     * a control that measures the rig once at bind time (where a marker bone sits relative to the
     * bone it marks the tail of). Recursion down the parent chain with two scratch matrices, so no
     * whole-rig pose is built for one number; not for per-frame use.
     */
    public org.joml.Matrix4f bindComponentTransform(int joint, org.joml.Matrix4f dest, org.joml.Matrix4f scratch) {
        int parent = joints[joint].parent();
        if (parent < 0) {
            return bindTransform(joint, dest);
        }
        bindComponentTransform(parent, dest, scratch);
        return dest.mulAffine(bindTransform(joint, scratch), dest);
    }
}
