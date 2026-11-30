package com.lowdragmc.entitystudio.core.skeleton;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;

/**
 * An immutable joint hierarchy, its reference (bind) pose, and the per-bone tables authored
 * against it.
 *
 * <p>Invariants (enforced by the constructor, trusted by everything downstream):
 * <ul>
 *   <li>Joints are in topological order: {@code joints[i].parent() < i}. Model-space
 *       computation is therefore a single forward pass, no recursion.</li>
 *   <li>Joint names are unique. Cross-asset references (clip tracks, blend profiles, mesh skin tables) are by name,
 *       resolved to indices when bound to a rig.</li>
 *   <li>Inverse bind matrices are not stored here: they live on the mesh asset (Unity's {@code Mesh.bindposes}
 *       split), so one skeleton can be shared by many meshes and a whole animation library.</li>
 * </ul>
 *
 * <p>{@link BlendProfile}s live here, as Unreal's {@code USkeleton::BlendProfiles} do: a per-bone table is a fact
 * about a rig and nothing else. A graph names one and {@code AnimGraphBinding} looks it up on the skeleton it is
 * binding against, so the same blueprint on a different rig picks up that rig's {@code UpperBody}, as in Unreal; a
 * separate asset type would have been the wrong shape as well as another thing to maintain.
 *
 * <p>An imported skeleton lives in {@code cache/}, which the importer regenerates, so it opens read-only and an author
 * copies it out to add tables, as with a clip. The copy is what a prefab then points its {@code skeletonRef} at.
 */
public final class Skeleton {
    private final Joint[] joints;
    private final LocalPose bindPose;
    private final Map<String, Integer> byName;
    /** Name → per-bone table. Insertion-ordered, because the editor lists them. */
    private final Map<String, BlendProfile> profiles;
    /** Explicit whitelist of source skeleton asset references whose animations/profiles this skeleton can use (doc 23). */
    private final List<String> compatibleWith;
    /** Per-joint translation retargeting mode, length == {@code joints.length}. */
    private final TranslationRetarget[] translationRetarget;
    // The model the editor shows this rig on has to be recorded (a rig copied out of cache/ has no source folder to
    // infer it from), but not here: it lives in the library's editor sidecar (EditorMeta), where a prefab can be the
    // subject too. The asset carries only what the runtime reads.

    public Skeleton(Joint[] joints, LocalPose bindPose) {
        this(joints, bindPose, Map.of(), List.of(), null);
    }

    public Skeleton(Joint[] joints, LocalPose bindPose, Map<String, BlendProfile> profiles) {
        this(joints, bindPose, profiles, List.of(), null);
    }

    public Skeleton(
            Joint[] joints,
            LocalPose bindPose,
            Map<String, BlendProfile> profiles,
            List<String> compatibleWith,
            TranslationRetarget[] translationRetarget) {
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
        List<String> cleaned = new ArrayList<>();
        if (compatibleWith != null) {
            for (String ref : compatibleWith) {
                if (ref != null && !ref.isEmpty() && !cleaned.contains(ref)) {
                    cleaned.add(ref);
                }
            }
        }
        this.compatibleWith = List.copyOf(cleaned);
        TranslationRetarget[] modes = new TranslationRetarget[joints.length];
        if (translationRetarget == null) {
            Arrays.fill(modes, TranslationRetarget.ANIMATION);
        } else {
            if (translationRetarget.length != joints.length) {
                throw new IllegalArgumentException(
                        "translationRetarget size " + translationRetarget.length + " != joint count " + joints.length);
            }
            for (int i = 0; i < joints.length; i++) {
                modes[i] = translationRetarget[i] == null ? TranslationRetarget.ANIMATION : translationRetarget[i];
            }
        }
        this.translationRetarget = modes;
    }

    /** The per-bone table of that name, or {@code null} — a graph names one and this answers. */
    public BlendProfile profile(String name) {
        return profiles.get(name);
    }

    /** Every table this rig carries, in the order they were authored. */
    public Map<String, BlendProfile> profiles() {
        return profiles;
    }

    /** Explicit list of compatible source skeleton refs (Unreal's {@code USkeleton::CompatibleSkeletons}). */
    public List<String> compatibleWith() {
        return compatibleWith;
    }

    public boolean isCompatibleWith(String skeletonRef) {
        return skeletonRef != null && !skeletonRef.isEmpty() && compatibleWith.contains(skeletonRef);
    }

    /** Per-joint translation retargeting mode for {@code joint}. */
    public TranslationRetarget translationRetarget(int joint) {
        return translationRetarget[joint];
    }

    /** Copy of all per-joint translation retargeting modes. */
    public TranslationRetarget[] translationRetargets() {
        return translationRetarget.clone();
    }

    /** The same joints and pose with different tables — preserving retargeting settings. */
    public Skeleton withProfiles(Map<String, BlendProfile> replacement) {
        return new Skeleton(joints, bindPose, replacement, compatibleWith, translationRetarget);
    }

    /** The same joints and pose with a different compatible-skeletons list. */
    public Skeleton withCompatibleWith(List<String> replacement) {
        return new Skeleton(joints, bindPose, profiles, replacement, translationRetarget);
    }

    /** The same joints and pose with different per-joint translation retargeting modes. */
    public Skeleton withTranslationRetarget(TranslationRetarget[] replacement) {
        return new Skeleton(joints, bindPose, profiles, compatibleWith, replacement);
    }

    /** The same joints and pose with all editable metadata replaced at once. */
    public Skeleton withMetadata(
            Map<String, BlendProfile> profiles,
            List<String> compatibleWith,
            TranslationRetarget[] translationRetarget) {
        return new Skeleton(joints, bindPose, profiles, compatibleWith, translationRetarget);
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
     * Writes the chain of {@code depth} joints ending at {@code tip} into {@code into[0..depth)}, root first: the
     * order every solver wants, and the opposite of the walk that finds it.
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
    public Matrix4f bindTransform(int joint, Matrix4f dest) {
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
     * One joint's bind transform in model space — the ancestors' composed onto its own — for
     * a control that measures the rig once at bind time (where a marker bone sits relative to the
     * bone it marks the tail of). Recursion down the parent chain with two scratch matrices, so no
     * whole-rig pose is built for one number; not for per-frame use.
     */
    public Matrix4f bindComponentTransform(int joint, Matrix4f dest, Matrix4f scratch) {
        int parent = joints[joint].parent();
        if (parent < 0) {
            return bindTransform(joint, dest);
        }
        bindComponentTransform(parent, dest, scratch);
        return dest.mulAffine(bindTransform(joint, scratch), dest);
    }
}
