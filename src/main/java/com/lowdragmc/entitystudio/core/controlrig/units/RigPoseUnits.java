package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigNameSets;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementFilter;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.HashSet;
import org.jetbrains.annotations.Nullable;

/**
 * Poses kept: where a rig's elements are and what its curves are, taken as one value to be held in a variable, put
 * back later, blended in part of the way, compared with another, or read from.
 *
 * @implNote Unreal's pose cache nodes in {@code RigUnit_Hierarchy}. Where this departs from it:
 *     <ul>
 *       <li>Get Pose Cache Delta compares rotations by the angle between them, where Unreal compares their Euler
 *           angles one by one and so sees a difference across half a turn where there is none; and the elements to
 *           compare are a list, as everywhere else.
 *       <li>Get Pose Cache Transform gives a curve's value too, a pin Unreal has and never writes.
 *       <li>Create Pose Cache takes the elements and their transforms as lists, where Unreal has a list of
 *           entries.
 *       <li>For Each Pose Cache Element is not here: the items of a pose are a list, and a list is looped over.
 *     </ul>
 */
public final class RigPoseUnits {

    private RigPoseUnits() {}

    private static final String CATEGORY = "Pose Cache";
    private static final float SMALL = 1e-8f;

    /** What a node that takes or puts back some of the elements remembers: which, in a form quick to ask of. */
    public static final class Chosen {
        private final RigArray items = new RigArray(RigElementKey.TYPE);
        private final HashSet<RigElementKey> set = new HashSet<>();
        private boolean made;

        /** The elements asked for; null for all of them. */
        @Nullable
        HashSet<RigElementKey> of(RigArray wanted) {
            if (!made || !items.sameAs(wanted)) {
                made = true;
                items.set(wanted);
                set.clear();
                for (int i = 0, n = wanted.size(); i < n; i++) {
                    set.add(wanted.get(i));
                }
            }
            return set.isEmpty() ? null : set;
        }
    }

    /**
     * Takes a pose: where the rig's elements are and what its curves are, right now, as one value to keep.
     *
     * @param initial     whether to take the elements as the rig starts out rather than as they are now
     * @param elementType which elements to take
     * @param itemsToGet  the only elements to take; none for all of them
     */
    @RigUnit(
            id = "pose.get",
            name = "Get Pose Cache",
            category = CATEGORY,
            keywords = "snapshot,store,save",
            pure = true)
    public static void get(
            boolean initial,
            RigElementFilter elementType,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray itemsToGet,
            @RigUnit.Out RigPose pose,
            @RigUnit.State Chosen state,
            @RigUnit.Context RigContext context) {
        context.hierarchy().getPose(initial, elementType.mask, state.of(itemsToGet), pose);
    }

    /**
     * Puts the rig's elements where a pose has them, and its curves at what the pose has them as.
     *
     * @param pose        the pose
     * @param elementType which of its elements to put back
     * @param space       whether elements go to how they stood from their parents, or to where they were in the
     *                    rig's space
     * @param itemsToSet  the only elements to put back; none for all the pose has
     * @param weight      how much of the way to go from where each is; curves are set whole
     */
    @RigUnit(id = "pose.apply", name = "Apply Pose Cache", category = CATEGORY, keywords = "restore,load,set")
    public static void apply(
            RigPose pose,
            RigElementFilter elementType,
            @RigUnit.Pin(value = "LOCAL") RigSpace space,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray itemsToSet,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Chosen state,
            @RigUnit.Context RigContext context) {
        context.hierarchy().setPose(pose, space == RigSpace.GLOBAL, elementType.mask, state.of(itemsToSet), weight);
    }

    /** Whether a pose has nothing in it: one never taken. */
    @RigUnit(id = "pose.is_empty", name = "Is Pose Cache Empty", category = CATEGORY, pure = true, result = "isEmpty")
    public static boolean isEmpty(RigPose pose) {
        return pose.isEmpty();
    }

    /**
     * The elements a pose has.
     *
     * @param elementType which of them to list
     */
    @RigUnit(id = "pose.get_items", name = "Get Pose Cache Items", category = CATEGORY, pure = true)
    public static void getItems(
            RigPose pose,
            RigElementFilter elementType,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items) {
        items.clear();
        for (int i = 0, n = pose.size(); i < n; i++) {
            if (elementType.accepts(pose.key(i).type())) {
                items.add(pose.key(i));
            }
        }
    }

    /**
     * Where a pose has an element, or what it has a curve as.
     *
     * @param item       the element
     * @param space      in the rig's space, or from the element's parent
     * @param valid      whether the pose has it
     * @param transform  where it has it
     * @param curveValue what it has it as, for a curve with a value
     */
    @RigUnit(id = "pose.get_transform", name = "Get Pose Cache Transform", category = CATEGORY, pure = true)
    public static void getTransform(
            RigPose pose,
            RigElementKey item,
            RigSpace space,
            @RigUnit.Out BoolRef valid,
            @RigUnit.Out Trs transform,
            @RigUnit.Out FloatRef curveValue) {
        int at = pose.indexOf(item);
        valid.value = at >= 0;
        transform.identity();
        curveValue.value = 0f;
        if (at >= 0) {
            transform.set(space == RigSpace.GLOBAL ? pose.global(at) : pose.local(at));
            float value = pose.curveValue(at);
            curveValue.value = Float.isNaN(value) ? 0f : value;
        }
    }

    /**
     * Where a pose has each of its elements, in the order it has them (the order Get Pose Cache Items gives).
     *
     * @param space in the rig's space, or from each element's parent
     * @param valid whether the pose has anything
     */
    @RigUnit(id = "pose.get_transform_array", name = "Get Pose Cache Transform Array", category = CATEGORY, pure = true)
    public static void getTransformArray(
            RigPose pose,
            RigSpace space,
            @RigUnit.Out BoolRef valid,
            @RigUnit.Out @RigUnit.Pin(elements = Trs.class) RigArray transforms) {
        int count = pose.size();
        valid.value = count > 0;
        transforms.resize(Math.min(count, RigArray.MAX_SIZE));
        for (int i = 0, n = transforms.size(); i < n; i++) {
            transforms.<Trs>get(i).set(space == RigSpace.GLOBAL ? pose.global(i) : pose.local(i));
        }
    }

    /**
     * What a pose has a curve as.
     *
     * @param curve      the curve's name
     * @param valid      whether the pose has the curve, with a value
     * @param curveValue its value
     */
    @RigUnit(id = "pose.get_curve", name = "Get Pose Cache Curve", category = CATEGORY, pure = true)
    public static void getCurve(
            RigPose pose,
            @RigUnit.Pin(choices = RigNameSets.CURVE) String curve,
            @RigUnit.Out BoolRef valid,
            @RigUnit.Out FloatRef curveValue,
            @RigUnit.State Named state) {
        if (!curve.equals(state.name)) {
            state.name = curve;
            state.key = RigElementKey.curve(curve);
        }
        int at = pose.indexOf(state.key);
        float value = at >= 0 ? pose.curveValue(at) : Float.NaN;
        valid.value = !Float.isNaN(value);
        curveValue.value = valid.value ? value : 0f;
    }

    /** What {@link #getCurve} remembers: the key of the name it was last given. */
    public static final class Named {
        @Nullable
        String name;

        RigElementKey key = RigElementKey.NONE;
    }

    /**
     * Whether two poses are the same, and which elements they are not the same in. Each of where an element is,
     * how it is turned, how big it is and what a curve is counts only when it is given a size of difference to
     * look for; one of nothing is not looked at.
     *
     * @param positionThreshold how far apart, along any one axis, the same element may be before it differs
     * @param rotationThreshold how many degrees apart it may be turned
     * @param scaleThreshold    how much its size may differ, along any one axis
     * @param curveThreshold    how much a curve may differ
     * @param elementType       which elements to compare
     * @param space             whether to compare where elements are in the rig's space, or how they stand from
     *                          their parents
     * @param itemsToCompare    the only elements to compare; none for all that either pose has
     * @param posesAreEqual     whether none of them differs
     * @param itemsWithDelta    those that differ; an element only one of the poses has is one of them
     */
    @RigUnit(
            id = "pose.get_delta",
            name = "Get Pose Cache Delta",
            category = CATEGORY,
            keywords = "compare,difference,changed,equal",
            pure = true)
    public static void getDelta(
            RigPose poseA,
            RigPose poseB,
            @RigUnit.Pin(value = "0.001") float positionThreshold,
            float rotationThreshold,
            float scaleThreshold,
            float curveThreshold,
            RigElementFilter elementType,
            @RigUnit.Pin(value = "LOCAL") RigSpace space,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray itemsToCompare,
            @RigUnit.Out BoolRef posesAreEqual,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray itemsWithDelta) {
        itemsWithDelta.clear();
        boolean global = space == RigSpace.GLOBAL;
        float position = Math.abs(positionThreshold);
        float rotation = Math.abs(rotationThreshold);
        float scale = Math.abs(scaleThreshold);
        float curve = Math.abs(curveThreshold);
        if (!itemsToCompare.isEmpty()) {
            for (int i = 0, n = itemsToCompare.size(); i < n; i++) {
                RigElementKey key = itemsToCompare.get(i);
                if (elementType.accepts(key.type())
                        && differs(poseA, poseA.indexOf(key), poseB, global, position, rotation, scale, curve)) {
                    itemsWithDelta.add(key);
                }
            }
        } else {
            for (int i = 0, n = poseA.size(); i < n; i++) {
                if (elementType.accepts(poseA.key(i).type())
                        && differs(poseA, i, poseB, global, position, rotation, scale, curve)) {
                    itemsWithDelta.add(poseA.key(i));
                }
            }
            // and what only the second has
            for (int i = 0, n = poseB.size(); i < n; i++) {
                if (elementType.accepts(poseB.key(i).type()) && poseA.indexOf(poseB.key(i)) < 0) {
                    itemsWithDelta.add(poseB.key(i));
                }
            }
        }
        posesAreEqual.value = itemsWithDelta.isEmpty();
    }

    /** Whether the element at {@code at} of one pose is not there, or not the same, in another. */
    private static boolean differs(
            RigPose a, int at, RigPose b, boolean global, float position, float rotation, float scale, float curve) {
        if (at < 0) {
            return true;
        }
        int other = b.indexOf(a.key(at));
        if (other < 0) {
            return true;
        }
        if (a.key(at).type() == RigElementType.CURVE) {
            float x = a.curveValue(at);
            float y = b.curveValue(other);
            if (Float.isNaN(x) || Float.isNaN(y)) {
                return Float.isNaN(x) != Float.isNaN(y);
            }
            return curve > SMALL && Math.abs(x - y) >= curve;
        }
        Trs x = global ? a.global(at) : a.local(at);
        Trs y = global ? b.global(other) : b.local(other);
        if (position > SMALL && apart(x.translation, y.translation, position)) {
            return true;
        }
        if (scale > SMALL && apart(x.scale, y.scale, scale)) {
            return true;
        }
        if (rotation > SMALL) {
            float dot = Math.min(1f, Math.abs(x.rotation.dot(y.rotation)));
            return Math.toDegrees(2.0 * Math.acos(dot)) >= rotation;
        }
        return false;
    }

    private static boolean apart(org.joml.Vector3fc a, org.joml.Vector3fc b, float by) {
        return Math.abs(a.x() - b.x()) >= by || Math.abs(a.y() - b.y()) >= by || Math.abs(a.z() - b.z()) >= by;
    }

    /**
     * Makes a pose of elements and transforms given, rather than taken from the rig: for a pose worked out, to be
     * put on the rig or kept for comparing.
     *
     * @param items            the elements; one the rig has not got, and one with no transform, is left out
     * @param localTransforms  each element's transform from its parent
     * @param globalTransforms each element's transform in the rig's space
     */
    @RigUnit(id = "pose.create", name = "Create Pose Cache", category = CATEGORY, keywords = "make,build", pure = true)
    public static void create(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(elements = Trs.class) RigArray localTransforms,
            @RigUnit.Pin(elements = Trs.class) RigArray globalTransforms,
            @RigUnit.Out RigPose pose,
            @RigUnit.Context RigContext context) {
        pose.clear();
        int count = items.size();
        if (localTransforms.size() != count || globalTransforms.size() != count) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Create Pose Cache: " + localTransforms.size() + " and " + globalTransforms.size()
                            + " transforms for " + count + " items");
            return;
        }
        RigHierarchy h = context.hierarchy();
        for (int i = 0; i < count; i++) {
            RigElementKey key = items.get(i);
            RigTransformElement element = h.findTransform(key);
            if (element == null) {
                continue;
            }
            int at = pose.add(key);
            pose.local(at).set(localTransforms.<Trs>get(i));
            pose.global(at).set(globalTransforms.<Trs>get(i));
            RigTransformElement parent = h.activeParent(element);
            if (parent != null) {
                pose.setActiveParent(at, parent.key());
            }
        }
    }
}
