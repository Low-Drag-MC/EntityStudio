package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Fabrik;
import com.lowdragmc.entitystudio.core.ik.IkMath;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.TwoBoneIK;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The solvers that reach a chain of a rig's elements for a goal, working on the hierarchy in rig space.
 *
 * <p>Each takes the chain as elements, root first, and a work object it may keep its arrays in: one per call site,
 * kept between frames, so that a solve allocates nothing.
 */
public final class RigIk {

    private RigIk() {}

    /** What a FABRIK solve keeps between frames. */
    public static final class FabrikWork {
        final Fabrik.Chain chain = new Fabrik.Chain();
        Trs[] transforms = new Trs[0];
        final Trs current = new Trs();
        final Trs blended = new Trs();
        final Vector3f oldDirection = new Vector3f();
        final Vector3f newDirection = new Vector3f();
        final Quaternionf delta = new Quaternionf();

        void ensure(int count) {
            if (transforms.length < count) {
                int from = transforms.length;
                transforms = Arrays.copyOf(transforms, count);
                for (int i = from; i < count; i++) {
                    transforms[i] = new Trs();
                }
            }
        }
    }

    /**
     * FABRIK: pulls a chain of any length onto a goal by moving its joints and then turning each bone to face the
     * next. Position driven, with no joint limits: the chain flows as a whole, which suits a tail, a tentacle, a
     * many-jointed leg.
     *
     * @param chain                the elements of the chain, root first; the last is the one that reaches
     * @param count                how many of {@code chain} to use
     * @param effector             where the tip should be, in rig space
     * @param precision            how near is near enough, in rig units
     * @param weight               0 leaves the chain alone, 1 is the whole solve
     * @param propagateToChildren  whether what hangs under the chain's elements moves along
     * @param maxIterations        the most passes to make over the chain
     * @param setEffectorTransform whether the tip also takes the goal's rotation and scale
     * @implNote Unreal's {@code FRigUnit_FABRIKItemArray}. One difference, which the FABRIK animation node here
     *     already makes (design doc 36 §4): a bone's new direction is reached by the shortest rotation, where
     *     Unreal builds it from a cross product that is zero when the two directions are opposite and so leaves that
     *     bone unturned.
     */
    public static void fabrik(
            RigHierarchy hierarchy,
            RigTransformElement[] chain,
            int count,
            Trs effector,
            float precision,
            float weight,
            boolean propagateToChildren,
            int maxIterations,
            boolean setEffectorTransform,
            FabrikWork work) {
        if (count < 2 || weight <= 1e-6f) {
            return;
        }
        work.ensure(count);
        Fabrik.Chain links = work.chain;
        links.clear();
        hierarchy.getGlobalTransform(chain[0], work.transforms[0]);
        links.add(work.transforms[0].translation, 0f);
        for (int i = 1; i < count; i++) {
            hierarchy.getGlobalTransform(chain[i], work.transforms[i]);
            links.add(
                    work.transforms[i].translation,
                    work.transforms[i].translation.distance(work.transforms[i - 1].translation));
        }
        boolean moved = Fabrik.solve(links, effector.translation, precision, maxIterations);
        float t = weight >= 1f ? 1f : weight;
        if (moved) {
            // each bone turned from where it pointed to where it points now
            for (int i = 0; i < count - 1; i++) {
                Trs bone = work.transforms[i];
                work.oldDirection.set(work.transforms[i + 1].translation).sub(bone.translation);
                work.newDirection.set(links.position(i + 1)).sub(links.position(i));
                if (work.oldDirection.lengthSquared() > 1e-12f && work.newDirection.lengthSquared() > 1e-12f) {
                    work.oldDirection.normalize();
                    work.newDirection.normalize();
                    work.delta.rotationTo(work.oldDirection, work.newDirection);
                    work.delta.mul(bone.rotation, bone.rotation).normalize();
                }
            }
            for (int i = 0; i < count; i++) {
                work.transforms[i].translation.set(links.position(i));
            }
            // root first, each carrying or not carrying what is below it; the next write then puts the next link
            // where the solve has it either way
            for (int i = 0; i < count; i++) {
                set(hierarchy, chain[i], work.transforms[i], t, propagateToChildren, work);
            }
        }
        if (setEffectorTransform) {
            set(hierarchy, chain[count - 1], effector, t, propagateToChildren, work);
        }
    }

    private static void set(
            RigHierarchy hierarchy,
            RigTransformElement element,
            Trs target,
            float weight,
            boolean propagateToChildren,
            FabrikWork work) {
        if (weight >= 1f) {
            hierarchy.setGlobalTransform(element, target, propagateToChildren);
            return;
        }
        hierarchy.getGlobalTransform(element, work.current);
        work.blended.lerp(work.current, target, weight);
        hierarchy.setGlobalTransform(element, work.blended, propagateToChildren);
    }

    // ------------------------------------------------------------------------------------------- a chain

    /** A list of a rig's elements as a node last found them: looked up again only when the rig or the list changes. */
    public static final class Elements {
        RigTransformElement[] chain = new RigTransformElement[0];
        RigElementKey[] keys = new RigElementKey[0];
        int count;
        private boolean whole;

        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;

        /**
         * Finds the elements again when the rig's elements or the keys handed in have changed.
         *
         * @param least how many elements there have to be
         * @return whether there are that many and every one of them is there
         */
        boolean resolve(RigHierarchy h, RigArray items, int least) {
            int size = items.size();
            boolean same = hierarchy == h && topology == h.topologyVersion() && count == size;
            for (int i = 0; same && i < size; i++) {
                same = keys[i].equals(items.get(i));
            }
            if (!same) {
                hierarchy = h;
                topology = h.topologyVersion();
                if (chain.length < size) {
                    chain = Arrays.copyOf(chain, size);
                    keys = Arrays.copyOf(keys, size);
                }
                count = size;
                // a list with one missing is left alone, and looked for again when the rig changes
                whole = size >= least;
                for (int i = 0; i < size; i++) {
                    RigElementKey key = items.get(i);
                    keys[i] = key;
                    if (h.find(key) instanceof RigTransformElement transform) {
                        chain[i] = transform;
                    } else {
                        whole = false;
                    }
                }
            }
            return whole;
        }
    }

    // --------------------------------------------------------------------------------------- two bones

    /** What a two-bone solve works in. */
    public static final class TwoBoneWork {
        final TwoBoneIK.Scratch scratch = new TwoBoneIK.Scratch();
        final Vector3f elbow = new Vector3f();
        final Vector3f end = new Vector3f();
        final Vector3f axis = new Vector3f();
        final Vector3f along = new Vector3f();
        final Vector3f side = new Vector3f();
        final Quaternionf turn = new Quaternionf();
        final Quaternionf part = new Quaternionf();
    }

    /**
     * Bends two bones to reach a goal: where the elbow and the end go, then each bone turned so that the axis along
     * it points down the bone and the axis to its side points the way the limb bends.
     *
     * @param boneA               the upper bone, in the rig's space; its place stays, its rotation is solved
     * @param boneB               the lower bone; its place and rotation are solved
     * @param effector            the goal; its place is made where the end comes to, which is short of the goal
     *                            when the limb cannot reach
     * @param poleVector          a place the elbow bends towards
     * @param primaryAxis         the axis of a bone's own that lies along it
     * @param secondaryAxis       the axis of a bone's own that faces the way the limb bends
     * @param secondaryAxisWeight how much of the turn that faces it that way is made
     * @implNote Unreal's {@code FControlRigMathLibrary::SolveBasicTwoBoneIK}.
     */
    public static void basicTwoBoneIk(
            Trs boneA,
            Trs boneB,
            Trs effector,
            Vector3fc poleVector,
            Vector3fc primaryAxis,
            Vector3fc secondaryAxis,
            float secondaryAxisWeight,
            float lengthA,
            float lengthB,
            boolean enableStretch,
            float stretchStartRatio,
            float stretchMaximumRatio,
            TwoBoneWork w) {
        TwoBoneIK.solve(
                boneA.translation,
                boneB.translation,
                effector.translation,
                poleVector,
                effector.translation,
                lengthA,
                lengthB,
                enableStretch,
                stretchStartRatio,
                stretchMaximumRatio,
                w.elbow,
                w.end,
                w.scratch);
        boneB.translation.set(w.elbow);
        effector.translation.set(w.end);
        boolean straight = alignBone(boneA, boneB.translation, boneA.translation, effector.translation, primaryAxis, w);
        // the way the limb bends: from the middle of the line from root to end out to the elbow; for a limb
        // pulled straight there is no such way, and the pole says
        w.side.set(effector.translation).add(boneA.translation).mul(0.5f);
        w.side.sub(boneB.translation).negate();
        if (straight) {
            w.side.set(poleVector).sub(boneA.translation);
        }
        faceSide(boneA, secondaryAxis, secondaryAxisWeight, w);
        alignBone(boneB, effector.translation, boneA.translation, effector.translation, primaryAxis, w);
        w.side.set(effector.translation).add(boneA.translation).mul(0.5f);
        w.side.sub(boneB.translation).negate();
        if (straight) {
            w.side.set(poleVector).sub(boneB.translation);
        }
        faceSide(boneB, secondaryAxis, secondaryAxisWeight, w);
    }

    /**
     * Turns a bone the shortest way so that its primary axis points at {@code towards}; {@code along} is left the
     * way it then points.
     *
     * @return whether the bone now points straight from {@code root} at {@code end}: the limb is pulled straight
     */
    private static boolean alignBone(
            Trs bone, Vector3fc towards, Vector3fc root, Vector3fc end, Vector3fc primaryAxis, TwoBoneWork w) {
        bone.rotation.transform(primaryAxis, w.axis);
        w.along.set(towards).sub(bone.translation);
        if (!IkMath.safeNormalize(w.axis) || !IkMath.safeNormalize(w.along)) {
            w.along.zero();
            return false;
        }
        IkMath.findBetweenNormals(w.axis, w.along, w.turn);
        w.turn.mul(bone.rotation, bone.rotation).normalize();
        w.axis.set(end).sub(root);
        return IkMath.safeNormalize(w.axis) && Math.abs(w.axis.dot(w.along) - 1f) < IkMath.KINDA_SMALL;
    }

    /** Turns a bone about the way it points ({@code along}) so that its secondary axis faces {@code side}. */
    private static void faceSide(Trs bone, Vector3fc secondaryAxis, float weight, TwoBoneWork w) {
        if (weight <= IkMath.SMALL) {
            return;
        }
        w.side.fma(-w.side.dot(w.along), w.along);
        bone.rotation.transform(secondaryAxis, w.axis);
        if (!IkMath.safeNormalize(w.side) || !IkMath.safeNormalize(w.axis)) {
            return;
        }
        IkMath.findBetweenNormals(w.axis, w.side, w.turn);
        if (weight < 1f - IkMath.SMALL) {
            // part of the turn: the same axis, less of the angle
            w.turn.set(w.part.identity().slerp(w.turn, Math.max(weight, 0f)));
        }
        w.turn.mul(bone.rotation, bone.rotation).normalize();
    }
}
