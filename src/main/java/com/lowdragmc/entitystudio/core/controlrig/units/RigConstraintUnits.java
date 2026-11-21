package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxisFilter;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigVectorKind;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Making one element follow others: taking its place, its rotation or its size from the elements it is constrained
 * to, each counted by a weight, or turning it to point at them.
 *
 * <p>The elements followed are given as a list, with a list of how much each counts beside it; one with no weight
 * given counts as one. An element that is not in the rig, or counts for nothing, is passed over; when none is left
 * the node does nothing.
 *
 * <p><b>Keeping the offset.</b> As the rig starts out, the element is not where the elements it follows would put
 * it. Keeping the offset keeps that difference, so that turning the constraint on moves nothing until what is
 * followed moves. The difference is worked out each time from how the rig starts out, and is kept in the frame of
 * the element's own parent, so it turns with that parent.
 *
 * <p>Each constraint writes the element's transform from its parent and carries along what hangs under it.
 *
 * @implNote Unreal's {@code RigUnit_AimBone} and {@code RigUnit_TransformConstraint}. Where this departs from it:
 *     <ul>
 *       <li>The elements followed and their weights are two lists, an axis filter is one value, and the two targets
 *           of an aim are pins of their own, where Unreal has structs.
 *       <li>Blending rotations one after another (the order dependent way): Unreal turns towards each by its own
 *           share of the whole, which for three or more is not the weighted blend; here by its share of what has
 *           been blended so far, as it does places and sizes.
 *       <li>Aim Constraint with a weight under one: Unreal applies the weight twice, once to the aim and once to
 *           the blend with where the element was; here once.
 *       <li>Aim Constraint keeping the offset with the up vector in an element's space: Unreal takes the up vector
 *           for a place whatever it is said to be; here it is what it is said to be.
 *       <li>Scale Constraint with a size below nothing: Unreal's power of it is no number; here its sign is kept.
 *       <li>Parent Constraint Math with nothing to follow gives its input, where Unreal leaves what it gave last.
 *       <li>The up axis and the world's up are y, this world's up, where Unreal's are z.
 *     </ul>
 */
public final class RigConstraintUnits {

    private RigConstraintUnits() {}

    private static final String CATEGORY = "Constraints";
    private static final float SMALL = 1e-8f;
    private static final float KINDA_SMALL = 1e-4f;

    /** How the rotations of several parents are blended. */
    public enum InterpolationType {
        /** All at once, each by its weight: the same whatever order they are listed in. */
        AVERAGE,
        /** One after another, each turned towards by the shortest way: the order they are listed in matters. */
        SHORTEST
    }

    /** A running blend of transforms. */
    static final class Mix {
        final Trs sum = new Trs();
        private float weight;

        void begin() {
            sum.translation.zero();
            // nothing, not no rotation: a sum of rotations has to start from none of any
            sum.rotation.set(0f, 0f, 0f, 0f);
            sum.scale.zero();
            weight = 0f;
        }

        void add(Trs transform, float w, InterpolationType type) {
            if (type == InterpolationType.SHORTEST) {
                if (weight <= 0f) {
                    sum.set(transform);
                } else {
                    float alpha = w / (weight + w);
                    sum.translation.lerp(transform.translation, alpha);
                    sum.scale.lerp(transform.scale, alpha);
                    sum.rotation.slerp(transform.rotation, alpha);
                }
                weight += w;
                return;
            }
            weight += w;
            sum.translation.fma(w, transform.translation);
            sum.scale.fma(w, transform.scale);
            // a rotation and its negative are the same rotation: added on the side nearer what is there
            Quaternionf q = transform.rotation;
            float side = sum.rotation.dot(q) < 0f ? -w : w;
            sum.rotation.set(
                    sum.rotation.x + q.x * side,
                    sum.rotation.y + q.y * side,
                    sum.rotation.z + q.z * side,
                    sum.rotation.w + q.w * side);
        }

        void end() {
            if (sum.rotation.lengthSquared() < SMALL) {
                sum.rotation.identity();
            } else {
                sum.rotation.normalize();
            }
        }
    }

    /** What a constraint remembers: the elements as last found, and room to work in. */
    public static final class Constraint {
        final RigHierarchyUnits.Item child = new RigHierarchyUnits.Item();
        final RigHierarchyUnits.Items parents = new RigHierarchyUnits.Items();
        final CachedRigElement primarySpace = new CachedRigElement();
        final CachedRigElement secondarySpace = new CachedRigElement();
        RigTransformElement[] found = new RigTransformElement[0];
        float[] weights = new float[0];
        int count;

        final Mix mix = new Mix();
        final Trs parent = new Trs();
        final Trs childParent = new Trs();
        final Trs childLocal = new Trs();
        final Trs childGlobal = new Trs();
        final Trs offset = new Trs();
        final Trs target = new Trs();
        final Trs result = new Trs();
        final Trs scratch = new Trs();
        final Trs blended = new Trs();
        final Vector3f point = new Vector3f();
        final Vector3f sum = new Vector3f();
        final Vector3f axis = new Vector3f();
        final Vector3f aimed = new Vector3f();
        final Vector3f primaryNow = new Vector3f();
        final Vector3f eulerA = new Vector3f();
        final Vector3f eulerB = new Vector3f();
        final Quaternionf turn = new Quaternionf();
        final Quaternionf rotation = new Quaternionf();

        /**
         * Finds the elements followed and what share of the whole each counts for.
         *
         * @return whether there is anything to follow
         */
        boolean gather(RigContext context, RigArray items, RigArray itemWeights, String node) {
            count = items.size();
            if (found.length < count) {
                found = Arrays.copyOf(found, count);
                weights = Arrays.copyOf(weights, count);
            }
            float total = 0f;
            for (int i = 0; i < count; i++) {
                float w = i < itemWeights.size() ? Math.max(itemWeights.getFloat(i), 0f) : 1f;
                found[i] = w < KINDA_SMALL ? null : parents.at(i).transform(context, items.get(i), node);
                weights[i] = found[i] == null ? 0f : w;
                total += weights[i];
            }
            if (total < KINDA_SMALL) {
                return false;
            }
            for (int i = 0; i < count; i++) {
                weights[i] /= total;
            }
            return true;
        }
    }

    // ------------------------------------------------------------------------------------------ shared steps

    private static RigTransformType global(boolean initial) {
        return initial ? RigTransformType.INITIAL_GLOBAL : RigTransformType.CURRENT_GLOBAL;
    }

    /** An element's transform from its parent, a control's with where it rests counted in. */
    private static Trs parentSpaceLocal(
            RigHierarchy h, RigTransformElement child, boolean initial, Trs dest, Trs scratch) {
        h.getTransform(child, initial ? RigTransformType.INITIAL_LOCAL : RigTransformType.CURRENT_LOCAL, dest);
        if (child instanceof RigControlElement control) {
            h.getControlOffsetTransform(
                    control, initial ? RigTransformType.INITIAL_LOCAL : RigTransformType.CURRENT_LOCAL, scratch);
            dest.mul(scratch, dest);
        }
        return dest;
    }

    /**
     * Writes an element's transform from its parent, blended in from what it was, and for a control taken back
     * from where it rests to its value.
     */
    private static void write(RigHierarchy h, RigTransformElement child, float weight, Constraint s) {
        Trs target = s.result;
        if (weight < 1f - SMALL) {
            s.blended.lerp(s.childLocal, s.result, weight);
            target = s.blended;
        }
        if (child instanceof RigControlElement control) {
            h.getControlOffsetTransform(control, RigTransformType.CURRENT_LOCAL, s.scratch);
            s.scratch.relativeTo(target, s.scratch);
            target = s.scratch;
        }
        h.setLocalTransform(child, target, true);
    }

    private static float pick(boolean take, float from, float otherwise) {
        return take ? from : otherwise;
    }

    /** Takes of a rotation only the turns about the axes a filter lets through, the rest staying as they were. */
    private static void filterRotation(
            Quaternionf rotation,
            Quaternionf was,
            RigAxisFilter filter,
            EulerRotationOrder order,
            boolean nearest,
            Constraint s) {
        if (filter.all()) {
            return;
        }
        order.fromQuaternion(was, s.eulerB);
        if (nearest) {
            // of the angles that give the same rotation, those nearest what the element has: no flip at half a turn
            order.fromQuaternion(rotation, s.eulerB, s.eulerA);
        } else {
            order.fromQuaternion(rotation, s.eulerA);
        }
        s.eulerA.set(
                pick(filter.x(), s.eulerA.x, s.eulerB.x),
                pick(filter.y(), s.eulerA.y, s.eulerB.y),
                pick(filter.z(), s.eulerA.z, s.eulerB.z));
        order.toQuaternion(s.eulerA, rotation);
    }

    // ---------------------------------------------------------------------------------------------- aiming

    /** A target as given, taken out of the space of the element it is given in. */
    private static void toRigSpace(
            RigHierarchy h,
            CachedRigElement cache,
            RigElementKey space,
            RigVectorKind kind,
            boolean initial,
            Vector3f target,
            Trs scratch) {
        if (cache.setKey(space).resolve(h) instanceof RigTransformElement element) {
            h.getTransform(element, global(initial), scratch);
            scratch.rotation.transform(target);
            if (kind == RigVectorKind.LOCATION) {
                target.add(scratch.translation);
            }
        }
    }

    /**
     * Makes {@code aimed} the way to point that is part of the way from an axis to where it is aimed. Aimed straight
     * behind the axis, part of the way is no way at all (the two cancel), and the axis stays as it is.
     */
    private static void partWay(Vector3f axis, Vector3f aimed, float t) {
        axis.lerp(aimed, t, aimed);
        if (aimed.lengthSquared() < SMALL) {
            aimed.set(axis);
        } else {
            aimed.normalize();
        }
    }

    /**
     * Turns a transform in the rig's space so that one of its axes points at a target, and then about that axis so
     * that another comes as near a second target as it can.
     *
     * @param primaryTarget   in the rig's space
     * @param secondaryTarget in the rig's space
     */
    private static void aim(
            Trs transform,
            float primaryWeight,
            Vector3fc primaryAxis,
            Vector3fc primaryTarget,
            RigVectorKind primaryKind,
            float secondaryWeight,
            Vector3fc secondaryAxis,
            Vector3fc secondaryTarget,
            RigVectorKind secondaryKind,
            float weight,
            Constraint s,
            RigContext context,
            String node) {
        if (weight <= SMALL || (primaryWeight <= SMALL && secondaryWeight <= SMALL)) {
            return;
        }
        boolean hasPrimary = primaryAxis.lengthSquared() > SMALL;
        if (primaryWeight > SMALL) {
            s.aimed.set(primaryTarget);
            if (primaryKind == RigVectorKind.LOCATION) {
                s.aimed.sub(transform.translation);
            }
            if (hasPrimary && s.aimed.lengthSquared() > SMALL) {
                s.aimed.normalize();
                transform.rotation.transform(primaryAxis, s.axis).normalize();
                float t = Math.min(primaryWeight * weight, 1f);
                if (t < 1f - SMALL) {
                    partWay(s.axis, s.aimed, t);
                }
                s.turn.rotationTo(s.axis, s.aimed);
                s.turn.mul(transform.rotation, transform.rotation).normalize();
            } else {
                context.report(RigContext.Severity.WARNING, node + ": there is nothing for the primary axis to aim at");
            }
        }
        if (secondaryWeight > SMALL) {
            s.aimed.set(secondaryTarget);
            if (secondaryKind == RigVectorKind.LOCATION) {
                s.aimed.sub(transform.translation);
            }
            if (hasPrimary) {
                // only what of the target is to the side of the first axis can be turned to about it
                transform.rotation.transform(primaryAxis, s.primaryNow).normalize();
                s.aimed.fma(-s.aimed.dot(s.primaryNow), s.primaryNow);
            }
            if (secondaryAxis.lengthSquared() > SMALL && s.aimed.lengthSquared() > SMALL) {
                s.aimed.normalize();
                transform.rotation.transform(secondaryAxis, s.axis).normalize();
                float t = Math.min(secondaryWeight * weight, 1f);
                if (t < 1f - SMALL) {
                    partWay(s.axis, s.aimed, t);
                }
                if (hasPrimary && s.axis.dot(s.aimed) + 1f < 1e-6f) {
                    // facing the other way: half a turn about the first axis, which leaves that where it is
                    s.turn.fromAxisAngleRad(s.primaryNow, (float) Math.PI);
                } else {
                    s.turn.rotationTo(s.axis, s.aimed);
                }
                s.turn.mul(transform.rotation, transform.rotation).normalize();
            } else {
                context.report(
                        RigContext.Severity.WARNING, node + ": there is nothing for the secondary axis to aim at");
            }
        }
    }

    /**
     * A transform turned so that one of its axes points at a target, and then about that axis so that another comes
     * as near a second target as it can: the second is what keeps it the right way up. In the rig's space.
     *
     * @param inputTransform  the transform before it is turned
     * @param primaryWeight   how much of the way the first axis goes to its target
     * @param primaryAxis     the axis of the transform's own that is to point at the target
     * @param primaryTarget   where to point it, or which way
     * @param primaryKind     whether the target is a place or a way to point
     * @param primarySpace    the element the target is given in the space of; none for the rig's own space
     * @param secondaryWeight how much of the way the second axis goes to its target
     * @param secondaryAxis   the axis that is to come as near the second target as it can
     * @param secondaryTarget where to bring it near, or which way: the up of the aim
     * @param secondaryKind   whether the second target is a place or a way to point
     * @param secondarySpace  the element the second target is given in the space of
     * @param weight          how much of it all to do
     */
    @RigUnit(
            id = "hierarchy.aim_math",
            name = "Aim Math",
            category = "Hierarchy",
            keywords = "look at,point,orient",
            pure = true)
    public static void aimMath(
            Trs inputTransform,
            @RigUnit.Pin(value = "1") float primaryWeight,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc primaryAxis,
            Vector3fc primaryTarget,
            @RigUnit.Pin(value = "LOCATION") RigVectorKind primaryKind,
            RigElementKey primarySpace,
            @RigUnit.Pin(value = "1") float secondaryWeight,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc secondaryAxis,
            Vector3fc secondaryTarget,
            @RigUnit.Pin(value = "LOCATION") RigVectorKind secondaryKind,
            RigElementKey secondarySpace,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Out Trs result,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        result.set(inputTransform);
        toRigSpace(
                h, state.primarySpace, primarySpace, primaryKind, false, state.point.set(primaryTarget), state.scratch);
        toRigSpace(
                h,
                state.secondarySpace,
                secondarySpace,
                secondaryKind,
                false,
                state.sum.set(secondaryTarget),
                state.scratch);
        aim(
                result,
                primaryWeight,
                primaryAxis,
                state.point,
                primaryKind,
                secondaryWeight,
                secondaryAxis,
                state.sum,
                secondaryKind,
                weight,
                state,
                context,
                "Aim Math");
    }

    /**
     * Turns an element so that one of its axes points at a target, and then about that axis so that another comes
     * as near a second target as it can. Where the element is and how big stay; what hangs under it turns with it.
     *
     * @param item            the element
     * @param primaryWeight   how much of the way the first axis goes to its target
     * @param primaryAxis     the axis of the element's own that is to point at the target
     * @param primaryTarget   where to point it, or which way
     * @param primaryKind     whether the target is a place or a way to point
     * @param primarySpace    the element the target is given in the space of; none for the rig's own space
     * @param secondaryWeight how much of the way the second axis goes to its target
     * @param secondaryAxis   the axis that is to come as near the second target as it can
     * @param secondaryTarget where to bring it near, or which way: the up of the aim
     * @param secondaryKind   whether the second target is a place or a way to point
     * @param secondarySpace  the element the second target is given in the space of
     * @param weight          how much of it all to do
     */
    @RigUnit(id = "hierarchy.aim", name = "Aim", category = "Hierarchy", keywords = "look at,point,orient")
    public static void aim(
            RigElementKey item,
            @RigUnit.Pin(value = "1") float primaryWeight,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc primaryAxis,
            Vector3fc primaryTarget,
            @RigUnit.Pin(value = "LOCATION") RigVectorKind primaryKind,
            RigElementKey primarySpace,
            @RigUnit.Pin(value = "1") float secondaryWeight,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc secondaryAxis,
            Vector3fc secondaryTarget,
            @RigUnit.Pin(value = "LOCATION") RigVectorKind secondaryKind,
            RigElementKey secondarySpace,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (weight <= SMALL || (primaryWeight <= SMALL && secondaryWeight <= SMALL)) {
            return;
        }
        RigTransformElement element = state.child.transform(context, item, "Aim");
        if (element == null) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        h.getGlobalTransform(element, state.childGlobal);
        toRigSpace(
                h, state.primarySpace, primarySpace, primaryKind, false, state.point.set(primaryTarget), state.scratch);
        toRigSpace(
                h,
                state.secondarySpace,
                secondarySpace,
                secondaryKind,
                false,
                state.sum.set(secondaryTarget),
                state.scratch);
        aim(
                state.childGlobal,
                primaryWeight,
                primaryAxis,
                state.point,
                primaryKind,
                secondaryWeight,
                secondaryAxis,
                state.sum,
                secondaryKind,
                weight,
                state,
                context,
                "Aim");
        h.setGlobalTransform(element, state.childGlobal, true);
    }

    /**
     * Keeps an element pointing at other elements: one of its axes at the place they amount to, each counted by its
     * weight, another as near up as it can be.
     *
     * @param child                 the element
     * @param maintainOffset        whether it keeps how it is turned from that aim as the rig starts out
     * @param filter                which of its angles the constraint sets, the others staying as they are
     * @param aimAxis               the axis of the element's own that points at them
     * @param upAxis                the axis that is kept as near up as it can be
     * @param worldUpTarget         what up is: which way, or a place to keep the up axis towards
     * @param worldUpKind           whether that is a way to point or a place
     * @param worldUpSpace          the element up is given in the space of; none for the rig's own space
     * @param parents               the elements to point at
     * @param parentWeights         how much each counts; one with none given counts as one
     * @param rotationOrderForFilter the order the angles are taken in for the filter; another may serve better when
     *                              the element flips
     * @param weight                how much of the way to go from how the element was turned
     */
    @RigUnit(
            id = "constraint.aim",
            name = "Aim Constraint",
            category = CATEGORY,
            keywords = "look at,point,orient,follow")
    public static void aimConstraint(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean maintainOffset,
            RigAxisFilter filter,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc aimAxis,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc upAxis,
            @RigUnit.Pin(value = "0, 1, 0") Vector3fc worldUpTarget,
            @RigUnit.Pin(value = "DIRECTION") RigVectorKind worldUpKind,
            RigElementKey worldUpSpace,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Pin(elements = float.class) RigArray parentWeights,
            @RigUnit.Pin(value = "XZY") EulerRotationOrder rotationOrderForFilter,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (weight < KINDA_SMALL || !filter.any()) {
            return;
        }
        RigTransformElement element = state.child.transform(context, child, "Aim Constraint");
        if (element == null || !state.gather(context, parents, parentWeights, "Aim Constraint")) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        Quaternionf offset = state.rotation.identity();
        if (maintainOffset) {
            aimAt(h, element, true, aimAxis, upAxis, worldUpTarget, worldUpKind, worldUpSpace, state, context);
            h.getParentTransform(element, true, state.childParent);
            parentSpaceLocal(h, element, true, state.childLocal, state.scratch);
            // what turns the aim as the rig starts out back into how the element starts out
            state.childParent.rotation.conjugate(offset).mul(state.childGlobal.rotation);
            offset.conjugate().mul(state.childLocal.rotation).normalize();
        }
        aimAt(h, element, false, aimAxis, upAxis, worldUpTarget, worldUpKind, worldUpSpace, state, context);
        h.getParentTransform(element, false, state.childParent);
        parentSpaceLocal(h, element, false, state.childLocal, state.scratch);
        state.result.set(state.childLocal);
        state.childParent
                .rotation
                .conjugate(state.result.rotation)
                .mul(state.childGlobal.rotation)
                .mul(offset)
                .normalize();
        filterRotation(state.result.rotation, state.childLocal.rotation, filter, rotationOrderForFilter, true, state);
        write(h, element, weight, state);
    }

    /** The element's transform in the rig's space, aimed at where what it follows is; into {@code childGlobal}. */
    private static void aimAt(
            RigHierarchy h,
            RigTransformElement element,
            boolean initial,
            Vector3fc aimAxis,
            Vector3fc upAxis,
            Vector3fc worldUpTarget,
            RigVectorKind worldUpKind,
            RigElementKey worldUpSpace,
            Constraint s,
            RigContext context) {
        s.sum.zero();
        for (int i = 0; i < s.count; i++) {
            if (s.found[i] != null) {
                s.sum.fma(s.weights[i], h.getTransform(s.found[i], global(initial), s.parent).translation);
            }
        }
        s.point.set(worldUpTarget);
        toRigSpace(h, s.secondarySpace, worldUpSpace, worldUpKind, initial, s.point, s.scratch);
        h.getTransform(element, global(initial), s.childGlobal);
        // the two targets are held apart from what the aim itself works in
        Vector3f target = s.eulerA.set(s.sum);
        Vector3f up = s.eulerB.set(s.point);
        aim(
                s.childGlobal,
                1f,
                aimAxis,
                target,
                RigVectorKind.LOCATION,
                1f,
                upAxis,
                up,
                worldUpKind,
                1f,
                s,
                context,
                "Aim Constraint");
    }

    // ------------------------------------------------------------------------------------------- following

    /** Adds each element followed, as the rig starts out or as it is now, to the running blend. */
    private static void mixParents(
            RigHierarchy h, boolean initial, InterpolationType type, @Nullable Trs childInitialGlobal, Constraint s) {
        s.mix.begin();
        for (int i = 0; i < s.count; i++) {
            if (s.found[i] == null) {
                continue;
            }
            h.getTransform(s.found[i], global(initial), s.target);
            if (childInitialGlobal != null) {
                // where the element would be were it carried by this one from how the rig starts out
                h.getInitialGlobalTransform(s.found[i], s.parent);
                s.offset.relativeTo(childInitialGlobal, s.parent);
                s.target.mul(s.target, s.offset);
                s.target.rotation.normalize();
            }
            s.mix.add(s.target, s.weights[i], type);
        }
        s.mix.end();
    }

    /**
     * Makes an element follow others as if it hung under them: its place, its rotation and its size all taken from
     * theirs, each counted by its weight.
     *
     * @param child                  the element
     * @param maintainOffset         whether it keeps where it is from each of them as the rig starts out, as if
     *                               carried by them from there, or is put where they are
     * @param translationFilter      along which axes its place is taken from them
     * @param rotationFilter         about which axes its rotation is
     * @param scaleFilter            along which axes its size is
     * @param parents                the elements to follow
     * @param parentWeights          how much each counts; one with none given counts as one
     * @param interpolationType      how their rotations are blended
     * @param rotationOrderForFilter the order the angles are taken in for the rotation filter
     * @param weight                 how much of the way to go from where the element was
     */
    @RigUnit(id = "constraint.parent", name = "Parent Constraint", category = CATEGORY, keywords = "follow,attach")
    public static void parentConstraint(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean maintainOffset,
            RigAxisFilter translationFilter,
            RigAxisFilter rotationFilter,
            RigAxisFilter scaleFilter,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Pin(elements = float.class) RigArray parentWeights,
            InterpolationType interpolationType,
            @RigUnit.Pin(value = "XZY") EulerRotationOrder rotationOrderForFilter,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (weight < KINDA_SMALL) {
            return;
        }
        RigTransformElement element = state.child.transform(context, child, "Parent Constraint");
        if (element == null || !state.gather(context, parents, parentWeights, "Parent Constraint")) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        Trs childInitial = maintainOffset ? h.getInitialGlobalTransform(element, state.childGlobal) : null;
        mixParents(h, false, interpolationType, childInitial, state);
        h.getParentTransform(element, false, state.childParent);
        Trs mixed = state.result.relativeTo(state.mix.sum, state.childParent);
        Trs was = parentSpaceLocal(h, element, false, state.childLocal, state.scratch);
        mixed.translation.set(
                pick(translationFilter.x(), mixed.translation.x, was.translation.x),
                pick(translationFilter.y(), mixed.translation.y, was.translation.y),
                pick(translationFilter.z(), mixed.translation.z, was.translation.z));
        if (rotationFilter.any()) {
            filterRotation(mixed.rotation, was.rotation, rotationFilter, rotationOrderForFilter, false, state);
        } else {
            mixed.rotation.set(was.rotation);
        }
        mixed.scale.set(
                pick(scaleFilter.x(), mixed.scale.x, was.scale.x),
                pick(scaleFilter.y(), mixed.scale.y, was.scale.y),
                pick(scaleFilter.z(), mixed.scale.z, was.scale.z));
        write(h, element, weight, state);
    }

    /**
     * Where a transform would be were it carried by several elements, each counted by its weight, from where they
     * are as the rig starts out to where they are now. In the rig's space.
     *
     * @param input             the transform as it stands when the elements are where the rig starts them out
     * @param parents           the elements that carry it
     * @param parentWeights     how much each counts; one with none given counts as one
     * @param interpolationType how their rotations are blended
     */
    @RigUnit(
            id = "constraint.parent_math",
            name = "Parent Constraint Math",
            category = CATEGORY,
            keywords = "follow,attach",
            pure = true)
    public static void parentConstraintMath(
            Trs input,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Pin(elements = float.class) RigArray parentWeights,
            InterpolationType interpolationType,
            @RigUnit.Out Trs output,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (!state.gather(context, parents, parentWeights, "Parent Constraint Math")) {
            output.set(input);
            return;
        }
        mixParents(context.hierarchy(), false, interpolationType, state.childGlobal.set(input), state);
        output.set(state.mix.sum);
    }

    /**
     * Makes an element take its place from others, each counted by its weight; which way it is turned and how big
     * stay.
     *
     * @param child          the element
     * @param maintainOffset whether it keeps where it is from the place they amount to as the rig starts out
     * @param filter         along which axes its place is taken from them
     * @param parents        the elements to follow
     * @param parentWeights  how much each counts; one with none given counts as one
     * @param weight         how much of the way to go from where the element was
     */
    @RigUnit(id = "constraint.position", name = "Position Constraint", category = CATEGORY, keywords = "follow,point")
    public static void positionConstraint(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean maintainOffset,
            RigAxisFilter filter,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Pin(elements = float.class) RigArray parentWeights,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (weight < KINDA_SMALL || !filter.any()) {
            return;
        }
        RigTransformElement element = state.child.transform(context, child, "Position Constraint");
        if (element == null || !state.gather(context, parents, parentWeights, "Position Constraint")) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        Vector3f offset = state.axis.zero();
        if (maintainOffset) {
            h.getParentTransform(element, true, state.childParent);
            state.childParent.inverseTransformPosition(place(h, true, state));
            offset.set(parentSpaceLocal(h, element, true, state.childLocal, state.scratch).translation)
                    .sub(state.point);
        }
        h.getParentTransform(element, false, state.childParent);
        Vector3f mixed = state.childParent
                .inverseTransformPosition(place(h, false, state))
                .add(offset);
        Trs was = parentSpaceLocal(h, element, false, state.childLocal, state.scratch);
        state.result.set(was);
        state.result.translation.set(
                pick(filter.x(), mixed.x, was.translation.x),
                pick(filter.y(), mixed.y, was.translation.y),
                pick(filter.z(), mixed.z, was.translation.z));
        write(h, element, weight, state);
    }

    /** The place the elements followed amount to, in the rig's space; into {@code point}. */
    private static Vector3f place(RigHierarchy h, boolean initial, Constraint s) {
        s.point.zero();
        for (int i = 0; i < s.count; i++) {
            if (s.found[i] != null) {
                s.point.fma(s.weights[i], h.getTransform(s.found[i], global(initial), s.parent).translation);
            }
        }
        return s.point;
    }

    /**
     * Makes an element take its rotation from others, each counted by its weight; where it is and how big stay.
     *
     * @param child                  the element
     * @param maintainOffset         whether it keeps how it is turned from the rotation they amount to as the rig
     *                               starts out
     * @param filter                 about which axes its rotation is taken from them
     * @param parents                the elements to follow
     * @param parentWeights          how much each counts; one with none given counts as one
     * @param interpolationType      how their rotations are blended
     * @param rotationOrderForFilter the order the angles are taken in for the filter
     * @param weight                 how much of the way to go from how the element was turned
     */
    @RigUnit(id = "constraint.rotation", name = "Rotation Constraint", category = CATEGORY, keywords = "follow,orient")
    public static void rotationConstraint(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean maintainOffset,
            RigAxisFilter filter,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Pin(elements = float.class) RigArray parentWeights,
            InterpolationType interpolationType,
            @RigUnit.Pin(value = "XZY") EulerRotationOrder rotationOrderForFilter,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (weight < KINDA_SMALL || !filter.any()) {
            return;
        }
        RigTransformElement element = state.child.transform(context, child, "Rotation Constraint");
        if (element == null || !state.gather(context, parents, parentWeights, "Rotation Constraint")) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        Quaternionf offset = state.rotation.identity();
        if (maintainOffset) {
            mixParents(h, true, interpolationType, null, state);
            h.getParentTransform(element, true, state.childParent);
            parentSpaceLocal(h, element, true, state.childLocal, state.scratch);
            state.childParent.rotation.conjugate(offset).mul(state.mix.sum.rotation);
            offset.conjugate().mul(state.childLocal.rotation).normalize();
        }
        mixParents(h, false, interpolationType, null, state);
        h.getParentTransform(element, false, state.childParent);
        Trs was = parentSpaceLocal(h, element, false, state.childLocal, state.scratch);
        state.result.set(was);
        state.childParent
                .rotation
                .conjugate(state.result.rotation)
                .mul(state.mix.sum.rotation)
                .mul(offset)
                .normalize();
        filterRotation(state.result.rotation, was.rotation, filter, rotationOrderForFilter, false, state);
        write(h, element, weight, state);
    }

    /**
     * Makes an element take its size from others, each counted by its weight; where it is and which way it is
     * turned stay. Sizes are blended as sizes are, by multiplying: halfway between four times and once is twice.
     *
     * @param child          the element
     * @param maintainOffset whether it keeps how big it is beside the size they amount to as the rig starts out
     * @param filter         along which axes its size is taken from them
     * @param parents        the elements to follow
     * @param parentWeights  how much each counts; one with none given counts as one
     * @param weight         how much of the way to go from the size the element was
     */
    @RigUnit(id = "constraint.scale", name = "Scale Constraint", category = CATEGORY, keywords = "follow,size")
    public static void scaleConstraint(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean maintainOffset,
            RigAxisFilter filter,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Pin(elements = float.class) RigArray parentWeights,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Constraint state,
            @RigUnit.Context RigContext context) {
        if (weight < KINDA_SMALL || !filter.any()) {
            return;
        }
        RigTransformElement element = state.child.transform(context, child, "Scale Constraint");
        if (element == null || !state.gather(context, parents, parentWeights, "Scale Constraint")) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        Vector3f offset = state.axis.set(1f);
        if (maintainOffset) {
            h.getParentTransform(element, true, state.childParent);
            divide(size(h, true, state), state.childParent.scale);
            offset.set(parentSpaceLocal(h, element, true, state.childLocal, state.scratch).scale);
            divide(offset, state.point);
        }
        h.getParentTransform(element, false, state.childParent);
        Vector3f mixed = divide(size(h, false, state), state.childParent.scale).mul(offset);
        Trs was = parentSpaceLocal(h, element, false, state.childLocal, state.scratch);
        state.result.set(was);
        state.result.scale.set(
                pick(filter.x(), mixed.x, was.scale.x),
                pick(filter.y(), mixed.y, was.scale.y),
                pick(filter.z(), mixed.z, was.scale.z));
        write(h, element, weight, state);
    }

    /** The size the elements followed amount to, in the rig's space; into {@code point}. */
    private static Vector3f size(RigHierarchy h, boolean initial, Constraint s) {
        s.point.set(1f);
        for (int i = 0; i < s.count; i++) {
            if (s.found[i] != null) {
                Vector3f scale = h.getTransform(s.found[i], global(initial), s.parent).scale;
                s.point.mul(power(scale.x, s.weights[i]), power(scale.y, s.weights[i]), power(scale.z, s.weights[i]));
            }
        }
        return s.point;
    }

    private static float power(float base, float exponent) {
        return Math.copySign((float) Math.pow(Math.abs(base), exponent), base);
    }

    /** {@code value} divided by {@code by}, a part of {@code by} that is next to nothing taken for a little. */
    private static Vector3f divide(Vector3f value, Vector3fc by) {
        return value.set(value.x / notZero(by.x()), value.y / notZero(by.y()), value.z / notZero(by.z()));
    }

    private static float notZero(float value) {
        return Math.abs(value) < KINDA_SMALL ? Math.copySign(KINDA_SMALL, value) : value;
    }
}
