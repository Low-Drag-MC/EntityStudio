package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonRemapping;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonResolver;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The clip-to-skeleton binding product: track index → joint index of a concrete skeleton.
 * Built once at load time (name lookup happens only here) and cached alongside the assets;
 * the sampling hot path goes through pure indices.
 */
public final class ClipBinding {
    private final int[] trackToJoint;
    private final int rootJoint;
    private final Matrix4f rootBasis;
    private final Matrix4f rootBasisInverse;
    /** The rotation half of {@link #rootBasis}, which is the frame the importer split the heading in. */
    private final Quaternionf rootBasisRotation;

    @Nullable
    private final SkeletonRemapping remapping;

    private final List<String> unresolved;

    private ClipBinding(
            int[] trackToJoint,
            int rootJoint,
            Matrix4f rootBasis,
            @Nullable SkeletonRemapping remapping,
            List<String> unresolved) {
        this.trackToJoint = trackToJoint;
        this.rootJoint = rootJoint;
        this.rootBasis = rootBasis;
        this.rootBasisInverse = AffineInverse.of(rootBasis, new Matrix4f());
        // unnormalized: the basis is scaled (a Mixamo Armature's by 0.01), and JOML's "normalized"
        // is an assumption about the matrix, not something it does
        this.rootBasisRotation = Rotations.of(rootBasis, new Quaternionf());
        this.remapping = remapping;
        this.unresolved = List.copyOf(unresolved);
    }

    public static ClipBinding bind(Clip clip, Skeleton skeleton) {
        return bind(clip, skeleton, (Skeleton) null);
    }

    /**
     * Binds {@code clip} to {@code target}, resolving {@link Clip#skeletonRef()} through {@code skeletons} when the
     * target explicitly lists that source skeleton in {@link Skeleton#compatibleWith()} (doc 23 §2.3).
     */
    public static ClipBinding bind(Clip clip, Skeleton target, @Nullable SkeletonResolver skeletons) {
        Skeleton source = null;
        if (skeletons != null && !clip.skeletonRef().isEmpty() && target.isCompatibleWith(clip.skeletonRef())) {
            source = skeletons.resolve(clip.skeletonRef());
        }
        return bind(clip, target, source);
    }

    /**
     * Binds {@code clip} authored on {@code source} to {@code target}. When {@code source != null && source != target},
     * builds/reuses {@link SkeletonRemapping#between(Skeleton, Skeleton)} so root-to-root matching, reference-pose
     * rotation correction, and per-bone {@code TranslationRetarget} modes apply during sampling.
     */
    public static ClipBinding bind(Clip clip, Skeleton target, @Nullable Skeleton source) {
        SkeletonRemapping remapping =
                (source != null && source != target) ? SkeletonRemapping.between(source, target) : null;
        int[] map = new int[clip.trackCount()];
        List<String> unresolved = new ArrayList<>();
        for (int i = 0; i < map.length; i++) {
            String name = clip.track(i).jointName();
            int joint = resolveJoint(name, target, source, remapping);
            map[i] = joint;
            if (joint < 0 && !unresolved.contains(name)) {
                unresolved.add(name);
            }
        }
        int root = -1;
        if (clip.rootMotion() != null) {
            String name = clip.rootMotion().jointName();
            root = resolveJoint(name, target, source, remapping);
            if (root < 0 && !unresolved.contains(name)) {
                unresolved.add(name);
            }
        }
        return new ClipBinding(map, root, rootBasis(target, root), remapping, unresolved);
    }

    private static int resolveJoint(
            String name, Skeleton target, @Nullable Skeleton source, @Nullable SkeletonRemapping remapping) {
        if (source != null && remapping != null) {
            int s = source.indexOf(name);
            if (s >= 0) {
                return remapping.targetJoint(s);
            }
        }
        return target.indexOf(name);
    }

    /** Retargeting table applied during sampling, or {@code null} when bound directly without cross-skeleton remapping. */
    @Nullable
    public SkeletonRemapping remapping() {
        return remapping;
    }

    /**
     * Model-space transform of the root motion joint's parent in the bind pose — the frame the
     * lifted curve is expressed in.
     *
     * <p>The importer lifts root motion in model space (a Mixamo Armature is Z-up and scaled 0.01,
     * so the joint's own axes say nothing about horizontal vs vertical), so putting the motion back
     * on the joint needs the same conversion. Safe to fold into a constant because the importer only
     * ever picks a joint whose ancestors the clip does not animate.
     */
    private static Matrix4f rootBasis(Skeleton skeleton, int rootJoint) {
        int parent = rootJoint < 0 ? -1 : skeleton.joint(rootJoint).parent();
        if (parent < 0) {
            return new Matrix4f();
        }
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        ModelPose model = new ModelPose(skeleton.jointCount());
        model.computeFrom(skeleton, bind);
        return new Matrix4f(model.matrix(parent));
    }

    /** Root joint local translation → model space (the frame the lifted curve lives in). */
    public Vector3f rootToModel(Vector3f local, Vector3f dest) {
        return rootBasis.transformPosition(dest.set(local));
    }

    /** The way back, for writing a model-space root position onto the joint. */
    public Vector3f rootToLocal(Vector3f model, Vector3f dest) {
        return rootBasisInverse.transformPosition(dest.set(model));
    }

    /**
     * Raises the root joint of {@code pose} by {@code rise} along the model's up — the height a lifted
     * curve took ({@link RootMotionTrack#riseAt}) put back where the travel stays: a player that
     * never moves its owner, an additive's delta. Nothing to do for a clip whose root is not here.
     */
    public void addRootRise(LocalPose pose, float rise) {
        if (rootJoint < 0 || rise == 0f) {
            return;
        }
        Vector3f model =
                rootToModel(new Vector3f(pose.tx(rootJoint), pose.ty(rootJoint), pose.tz(rootJoint)), new Vector3f());
        model.y += rise;
        rootToLocal(model, model);
        pose.setTranslation(rootJoint, model.x, model.y, model.z);
    }

    /**
     * Holds the root joint of {@code pose} where {@code motion}'s first key has it — a
     * {@link Clip#forceRootLock() locked} clip's root, as sampled: its position, height included, put at
     * the first key's in model space. The horizontal is the first key's already (the importer leaves it
     * there), and so is the heading when the importer lifted it; the height is what a source that keeps
     * it in the pose still moves. A source that keeps the turn in the pose ({@code
     * ImportSettings.extractRootMotionTurn} off) keeps it here too: only what was lifted can be held.
     */
    public void lockRoot(LocalPose pose, RootMotionTrack motion) {
        if (rootJoint < 0) {
            return;
        }
        Vector3f model =
                rootToModel(new Vector3f(pose.tx(rootJoint), pose.ty(rootJoint), pose.tz(rootJoint)), new Vector3f());
        model.y = motion.startHeight();
        rootToLocal(model, model);
        pose.setTranslation(rootJoint, model.x, model.y, model.z);
    }

    /**
     * Turns the root joint of {@code pose} by {@code radians} about the model's up — the heading a
     * lifted curve took ({@link RootMotionTrack#turnAt}) put back, outermost, as the importer split
     * it off: {@code Q = twist · swing} in the root's parent frame, the pose holding the first key's
     * twist.
     */
    public void addRootTurn(LocalPose pose, float radians) {
        if (rootJoint < 0 || radians == 0f) {
            return;
        }
        Quaternionf model = new Quaternionf(rootBasisRotation).mul(pose.getRotation(rootJoint, new Quaternionf()));
        new Quaternionf().rotationY(radians).mul(model, model);
        Quaternionf local = new Quaternionf(rootBasisRotation).conjugate().mul(model);
        pose.setRotation(rootJoint, local.x, local.y, local.z, local.w);
    }

    /**
     * The height and heading {@code motion} lifted off the root at clip time {@code time} put back on it
     * ({@link #addRootRise}, {@link #addRootTurn}): the root of {@code pose} where the clip as authored has it, but for
     * its travel.
     */
    public void addRootMotion(LocalPose pose, RootMotionTrack motion, float time) {
        addRootRise(pose, motion.riseAt(time));
        addRootTurn(pose, motion.turnAt(time));
    }

    /**
     * The horizontal travel {@code motion} lifted off the root put back at clip time {@code time}: the root where the
     * clip as authored has it across the ground. With {@link #addRootMotion}, the whole root as authored.
     */
    public void addRootTravel(LocalPose pose, RootMotionTrack motion, float time) {
        if (rootJoint < 0) {
            return;
        }
        Vector3f at = motion.samplePosition(time, new Vector3f());
        Vector3f model =
                rootToModel(new Vector3f(pose.tx(rootJoint), pose.ty(rootJoint), pose.tz(rootJoint)), new Vector3f());
        model.x = at.x;
        model.z = at.z;
        rootToLocal(model, model);
        pose.setTranslation(rootJoint, model.x, model.y, model.z);
    }

    /**
     * {@link #addRootMotion} undone: the turn and the rise taken off again, in the other order, for a pose that shows the
     * root as authored to be stored as the clip stores it.
     */
    public void removeRootMotion(LocalPose pose, RootMotionTrack motion, float time) {
        addRootTurn(pose, -motion.turnAt(time));
        addRootRise(pose, -motion.riseAt(time));
    }

    /**
     * Joint index the clip's root motion was lifted from, or {@code -1} when the clip carries none
     * (or its root joint is absent here). Writing the motion back into the pose needs it.
     */
    public int rootJoint() {
        return rootJoint;
    }

    /** @return target joint index for the given track, or {@code -1} if the joint is absent (track is skipped). */
    public int jointOf(int trackIndex) {
        return trackToJoint[trackIndex];
    }

    /** Joint names referenced by the clip but absent from the skeleton — for load-time warnings. */
    public List<String> unresolvedJoints() {
        return unresolved;
    }
}
