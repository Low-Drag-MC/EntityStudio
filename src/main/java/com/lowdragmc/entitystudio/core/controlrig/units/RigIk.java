package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Fabrik;
import com.lowdragmc.entitystudio.core.ik.Trs;
import java.util.Arrays;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
}
