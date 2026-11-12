package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Where a volume hung on a posed joint was between two ticks</b> — what an attack window's sweep asks so that its
 * pieces follow the swing rather than the straight line between two samples (doc 32 §9.2,
 * {@link com.lowdragmc.entitystudio.runtime.combat.AttackRules#followPose}).
 *
 * <p>A blade is carried by a chain of joints, each turning about its parent: in the fifty milliseconds of one tick a
 * fast swing turns it a hundred and fifty degrees about the shoulder, and the straight line between where it was and
 * where it is cuts through the body, half a block or more inside the arc the blade drew — the snow sword's war art
 * was drawn through a man and the sweep passed him by (2026-10-03). Unreal has no answer of its own to borrow: it
 * ships no melee window, and the per-frame socket trace every project writes chords the same way at a server's frame
 * rate. Here the frames in between are made the way an animation makes them between two keys: each joint of the chain
 * turned part of the way (its own rotation slerped, translation and scale lerped), the rig carried part of the way,
 * and the volume composed off the result — an estimate, not the animation evaluated again.
 *
 * <p>Two captures — the previous tick's and this one — of: the rig in the level, the chain's joints in their parents'
 * space (read back off the model pose, so whatever a skeletal control did to a joint is in it), and the volume in its
 * joint's space. {@link #at} rebuilds the volume at any fraction between them; at 0 and 1 it is the two captures.
 *
 * <p>Reuses everything; a capture allocates only when a chain longer than any before it arrives.
 */
public final class PoseFollow {

    /** One tick's capture. */
    private static final class Snapshot {
        boolean valid;
        Skeleton skeleton;
        int joint = -1;
        int depth;
        int[] chain = new int[0];
        Vector3f[] translation = new Vector3f[0];
        Quaternionf[] rotation = new Quaternionf[0];
        Vector3f[] scale = new Vector3f[0];
        /** The rig in the level: its place in full precision, and its turn and size. */
        double baseX;

        double baseY;
        double baseZ;
        final Quaternionf baseRotation = new Quaternionf();
        final Vector3f baseScale = new Vector3f(1f);
        /** The volume in its joint's space. */
        final Vector3f tailTranslation = new Vector3f();

        final Quaternionf tailRotation = new Quaternionf();
        final Vector3f tailScale = new Vector3f(1f);

        void ensure(int depth) {
            if (chain.length >= depth) {
                return;
            }
            chain = new int[depth];
            translation = new Vector3f[depth];
            rotation = new Quaternionf[depth];
            scale = new Vector3f[depth];
            for (int i = 0; i < depth; i++) {
                translation[i] = new Vector3f();
                rotation[i] = new Quaternionf();
                scale[i] = new Vector3f(1f);
            }
        }

        boolean sameChainAs(Snapshot other) {
            return valid && other.valid && skeleton == other.skeleton && joint == other.joint && depth == other.depth;
        }
    }

    private Snapshot previous = new Snapshot();
    private Snapshot current = new Snapshot();

    private final Matrix4f a = new Matrix4f();
    private final Matrix4f b = new Matrix4f();
    private final Matrix4f step = new Matrix4f();
    private final Vector3f t = new Vector3f();
    private final Vector3f s = new Vector3f();
    private final Quaternionf r = new Quaternionf();

    /**
     * Takes this tick's capture; the one before becomes the previous. Called once for every sample the sweep takes —
     * a source that could not be captured this tick is captured as nothing, and nothing is followed from or to it.
     *
     * @param skeleton the pose's skeleton, or null for no pose
     * @param pose     its model-space joint matrices
     * @param joint    the joint the volume hangs under
     * @param rig      the rig — what the pose's matrices are relative to — in the level, measured from
     *                 {@code (originX, originY, originZ)}
     * @param volume   the volume, measured from the same origin, without its size
     */
    public void capture(
            Skeleton skeleton,
            ModelPose pose,
            int joint,
            Matrix4fc rig,
            Matrix4fc volume,
            double originX,
            double originY,
            double originZ) {
        Snapshot capture = previous;
        previous = current;
        current = capture;
        capture.valid = false;
        if (skeleton == null
                || pose == null
                || joint < 0
                || joint >= pose.size()
                || skeleton.jointCount() != pose.size()) {
            return;
        }
        int depth = 0;
        for (int at = joint; at >= 0; at = skeleton.joint(at).parent()) {
            depth++;
        }
        capture.ensure(depth);
        capture.depth = depth;
        capture.skeleton = skeleton;
        capture.joint = joint;
        skeleton.fillChain(joint, depth, capture.chain);
        for (int i = 0; i < depth; i++) {
            int k = capture.chain[i];
            int parent = skeleton.joint(k).parent();
            Matrix4f local = parent < 0
                    ? a.set(pose.matrix(k))
                    : pose.matrix(parent).invert(a).mul(pose.matrix(k));
            decompose(local, capture.translation[i], capture.rotation[i], capture.scale[i]);
        }
        decompose(rig, t, capture.baseRotation, capture.baseScale);
        capture.baseX = originX + t.x;
        capture.baseY = originY + t.y;
        capture.baseZ = originZ + t.z;
        // the volume under its joint: (rig x joint) inverse x volume
        b.set(rig).mul(pose.matrix(joint)).invert().mul(volume);
        decompose(b, capture.tailTranslation, capture.tailRotation, capture.tailScale);
        capture.valid = true;
    }

    /** Forgets both captures — a source that left the world starts again from its next. */
    public void reset() {
        previous.valid = false;
        current.valid = false;
    }

    /** Whether the last two captures are of the same chain, so that {@link #at} can answer. */
    public boolean ready() {
        return current.sameChainAs(previous);
    }

    /**
     * Where the volume was {@code alpha} of the way from the previous capture to this one: its place in the level into
     * {@code dest[0..2]}, its turn into {@code rotation}.
     *
     * @return false when the two captures are not of one chain — the caller then goes straight
     */
    public boolean at(float alpha, double[] dest, Quaternionf rotation) {
        if (!ready()) {
            return false;
        }
        Snapshot from = previous;
        Snapshot to = current;
        // the rig, carried part of the way; its place apart, in doubles
        from.baseRotation.slerp(to.baseRotation, alpha, r);
        from.baseScale.lerp(to.baseScale, alpha, s);
        a.translationRotateScale(0f, 0f, 0f, r.x, r.y, r.z, r.w, s.x, s.y, s.z);
        // each joint turned part of the way, root first
        for (int i = 0; i < to.depth; i++) {
            from.translation[i].lerp(to.translation[i], alpha, t);
            from.rotation[i].slerp(to.rotation[i], alpha, r);
            from.scale[i].lerp(to.scale[i], alpha, s);
            a.mul(step.translationRotateScale(t.x, t.y, t.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z));
        }
        from.tailTranslation.lerp(to.tailTranslation, alpha, t);
        from.tailRotation.slerp(to.tailRotation, alpha, r);
        from.tailScale.lerp(to.tailScale, alpha, s);
        a.mul(step.translationRotateScale(t.x, t.y, t.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z));
        a.getTranslation(t);
        dest[0] = from.baseX + (to.baseX - from.baseX) * alpha + t.x;
        dest[1] = from.baseY + (to.baseY - from.baseY) * alpha + t.y;
        dest[2] = from.baseZ + (to.baseZ - from.baseZ) * alpha + t.z;
        a.getUnnormalizedRotation(rotation);
        if (rotation.lengthSquared() > 1.0E-12f) {
            rotation.normalize();
        }
        return true;
    }

    /**
     * A matrix's translation, turn and size. {@code getUnnormalizedRotation} then normalised: an imported rig carries
     * a scale, and a turn read off a scaled matrix is not unit length.
     */
    private static void decompose(Matrix4fc matrix, Vector3f translation, Quaternionf rotation, Vector3f scale) {
        matrix.getTranslation(translation);
        matrix.getScale(scale);
        matrix.getUnnormalizedRotation(rotation);
        if (rotation.lengthSquared() > 1.0E-12f) {
            rotation.normalize();
        } else {
            rotation.identity();
        }
    }
}
