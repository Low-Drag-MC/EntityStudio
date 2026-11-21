package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigNullElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.units.RigTransformUnits;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionfc;
import org.joml.Vector3fc;

/**
 * Reading and writing the rig's elements: where a bone is, put it somewhere, what hangs under what, a control's
 * value, a curve's.
 *
 * <p>An element is named by its key. Each node keeps the element its key was last found to be ({@link Item}), so
 * that naming one every frame costs a comparison and not a lookup, and finds it again when the rig's elements
 * change. A key that names nothing is said once by the node it is on and then does nothing: a rig put on a skeleton
 * that lacks a bone goes on working with the rest.
 *
 * @implNote Unreal's {@code RigUnit_GetTransform}, {@code _SetTransform}, {@code _GetControlTransform},
 *     {@code _SetCurveValue} and the rest of {@code Units/Hierarchy}.
 */
public final class RigHierarchyUnits {

    private RigHierarchyUnits() {}

    /** What a node that names an element remembers: the element, and what it has already complained of. */
    public static final class Item {
        final CachedRigElement cached = new CachedRigElement();

        @Nullable
        private RigElementKey complainedOf;

        final Trs current = new Trs();
        final Trs blended = new Trs();
        final Trs part = new Trs();
        final RigControlValue value = new RigControlValue();

        @Nullable
        RigElement find(RigContext context, RigElementKey key, String node) {
            RigElement element = cached.setKey(key).resolve(context.hierarchy());
            if (element == null && key.isValid() && !key.equals(complainedOf)) {
                complainedOf = key;
                context.report(RigContext.Severity.WARNING, node + ": the rig has no " + key);
            }
            return element;
        }

        @Nullable
        RigTransformElement transform(RigContext context, RigElementKey key, String node) {
            RigElement element = find(context, key, node);
            if (element != null && !(element instanceof RigTransformElement) && !key.equals(complainedOf)) {
                complainedOf = key;
                context.report(RigContext.Severity.WARNING, node + ": " + key + " has no transform");
            }
            return element instanceof RigTransformElement transform ? transform : null;
        }
    }

    // --------------------------------------------------------------------------------------------- transforms

    /**
     * Where an element is.
     *
     * @param item    which element: a bone, a null, a control
     * @param space   from the rig's own space, or from the element's parent
     * @param initial whether to give where the element starts out rather than where it is now
     */
    @RigUnit(id = "hierarchy.get_transform", name = "Get Transform", category = "Hierarchy", pure = true)
    public static void getTransform(
            RigElementKey item,
            RigSpace space,
            boolean initial,
            @RigUnit.Out Trs transform,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        RigTransformElement element = state.transform(context, item, "Get Transform");
        if (element == null) {
            transform.identity();
            return;
        }
        RigHierarchy h = context.hierarchy();
        if (space == RigSpace.GLOBAL) {
            if (initial) {
                h.getInitialGlobalTransform(element, transform);
            } else {
                h.getGlobalTransform(element, transform);
            }
        } else if (initial) {
            h.getInitialLocalTransform(element, transform);
        } else {
            h.getLocalTransform(element, transform);
        }
    }

    /**
     * Puts an element somewhere.
     *
     * @param item                which element
     * @param space               whether {@code transform} is in the rig's own space or from the element's parent
     * @param initial             whether to set where the element starts out rather than where it is now
     * @param transform           where to put it
     * @param weight              how much of the way to go: 0 leaves it where it is, 1 puts it there
     * @param propagateToChildren whether what hangs under the element moves with it, or stays where it is
     */
    @RigUnit(id = "hierarchy.set_transform", name = "Set Transform", category = "Hierarchy")
    public static void setTransform(
            RigElementKey item,
            RigSpace space,
            boolean initial,
            Trs transform,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        if (weight < SMALL) {
            return;
        }
        RigTransformElement element = state.transform(context, item, "Set Transform");
        if (element != null) {
            write(element, space, initial, transform, weight, propagateToChildren, state, context);
        }
    }

    private static final float SMALL = 1e-8f;

    private static RigTransformType type(RigSpace space, boolean initial) {
        return space == RigSpace.GLOBAL ? RigTransformType.global(initial) : RigTransformType.local(initial);
    }

    /**
     * Puts an element somewhere, as every node that sets a transform does.
     *
     * <p>Where a control starts out is its offset, the frame its value is measured in: setting a control's initial
     * transform moves that, the whole way and what hangs under it too, and while the rig is being constructed leaves
     * the control's value at nothing so that it sits exactly there. For anything else, what is set while the rig is
     * being constructed as where it starts out is where it is now as well.
     */
    private static void write(
            RigTransformElement element,
            RigSpace space,
            boolean initial,
            Trs transform,
            float weight,
            boolean propagateToChildren,
            Item state,
            RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (initial && element instanceof RigControlElement control) {
            h.setControlOffsetTransform(control, type(space, true), transform, true);
            if (context.isConstruction()) {
                state.current.identity();
                h.setTransform(control, RigTransformType.INITIAL_LOCAL, state.current, true);
                h.setTransform(control, RigTransformType.CURRENT_LOCAL, state.current, true);
            }
            return;
        }
        RigTransformType type = type(space, initial);
        Trs target = transform;
        if (weight < 1f - SMALL) {
            h.getTransform(element, type, state.current);
            RigTransformUnits.lerpTransforms(state.current, transform, weight, state.blended);
            target = state.blended;
        }
        h.setTransform(element, type, target, propagateToChildren);
        if (initial && context.isConstruction()) {
            h.setTransform(element, type.makeCurrent(), target, propagateToChildren);
        }
    }

    /** What a node that names several elements remembers: each of them as last found. */
    public static final class Items {
        Item[] items = new Item[0];

        Item at(int index) {
            if (index >= items.length) {
                int from = items.length;
                items = java.util.Arrays.copyOf(items, Math.max(index + 1, from * 2));
                for (int i = from; i < items.length; i++) {
                    items[i] = new Item();
                }
            }
            return items[index];
        }
    }

    /**
     * Where several elements are.
     *
     * @param items   which elements; one that is not in the rig gives no transform at all
     * @param space   from the rig's own space, or from each element's parent
     * @param initial whether to give where the elements start out rather than where they are now
     */
    @RigUnit(id = "hierarchy.get_transform_array", name = "Get Transform Array", category = "Hierarchy", pure = true)
    public static void getTransformArray(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            RigSpace space,
            boolean initial,
            @RigUnit.Out @RigUnit.Pin(elements = Trs.class) RigArray transforms,
            @RigUnit.State Items state,
            @RigUnit.Context RigContext context) {
        int count = items.size();
        transforms.resize(count);
        for (int i = 0; i < count; i++) {
            getTransform(items.get(i), space, initial, transforms.get(i), state.at(i), context);
        }
    }

    /**
     * Puts several elements each somewhere.
     *
     * @param items               which elements
     * @param space               whether the transforms are in the rig's own space or from each element's parent
     * @param initial             whether to set where the elements start out rather than where they are now
     * @param transforms          where to put them, one for each element; another number of them does nothing
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under each element moves with it
     */
    @RigUnit(id = "hierarchy.set_transform_array", name = "Set Transform Array", category = "Hierarchy")
    public static void setTransformArray(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            RigSpace space,
            boolean initial,
            @RigUnit.Pin(elements = Trs.class) RigArray transforms,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Items state,
            @RigUnit.Context RigContext context) {
        int count = items.size();
        if (transforms.size() != count) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Set Transform Array: " + transforms.size() + " transforms for " + count + " items");
            return;
        }
        for (int i = 0; i < count; i++) {
            setTransform(
                    items.get(i), space, initial, transforms.get(i), weight, propagateToChildren, state.at(i), context);
        }
    }

    /**
     * Moves an element without turning or sizing it.
     *
     * @param item                which element
     * @param space               whether the place is in the rig's own space or from the element's parent
     * @param initial             whether to set where the element starts out rather than where it is now
     * @param translation         where to put it
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the element moves with it
     */
    @RigUnit(
            id = "hierarchy.set_translation",
            name = "Set Translation",
            category = "Hierarchy",
            keywords = "position,location,move")
    public static void setTranslation(
            RigElementKey item,
            RigSpace space,
            boolean initial,
            Vector3fc translation,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        RigTransformElement element = weight < SMALL ? null : state.transform(context, item, "Set Translation");
        if (element != null) {
            context.hierarchy().getTransform(element, type(space, initial), state.part);
            state.part.translation.set(translation);
            write(element, space, initial, state.part, weight, propagateToChildren, state, context);
        }
    }

    /**
     * Turns an element without moving or sizing it.
     *
     * @param item                which element
     * @param space               whether the rotation is in the rig's own space or from the element's parent
     * @param initial             whether to set how the element starts out rather than how it is now
     * @param rotation            which way to turn it
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the element moves with it
     */
    @RigUnit(
            id = "hierarchy.set_rotation",
            name = "Set Rotation",
            category = "Hierarchy",
            keywords = "orientation,turn")
    public static void setRotation(
            RigElementKey item,
            RigSpace space,
            boolean initial,
            Quaternionfc rotation,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        RigTransformElement element = weight < SMALL ? null : state.transform(context, item, "Set Rotation");
        if (element != null) {
            context.hierarchy().getTransform(element, type(space, initial), state.part);
            state.part.rotation.set(rotation);
            write(element, space, initial, state.part, weight, propagateToChildren, state, context);
        }
    }

    /**
     * Sizes an element without moving or turning it.
     *
     * @param item                which element
     * @param space               whether the size is in the rig's own space or from the element's parent
     * @param initial             whether to set how the element starts out rather than how it is now
     * @param scale               how big to make it
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the element is sized with it
     */
    @RigUnit(id = "hierarchy.set_scale", name = "Set Scale", category = "Hierarchy", keywords = "size")
    public static void setScale(
            RigElementKey item,
            RigSpace space,
            boolean initial,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc scale,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        RigTransformElement element = weight < SMALL ? null : state.transform(context, item, "Set Scale");
        if (element != null) {
            context.hierarchy().getTransform(element, type(space, initial), state.part);
            state.part.scale.set(scale);
            write(element, space, initial, state.part, weight, propagateToChildren, state, context);
        }
    }

    /** What a node that names two elements remembers. */
    public static final class Pair {
        final Item child = new Item();
        final Item parent = new Item();
        final Trs childGlobal = new Trs();
        final Trs parentGlobal = new Trs();
        final Trs relative = new Trs();
    }

    /** @return whether both were found; their transforms in the rig's space are then in the pair */
    private static boolean globals(
            Pair state,
            RigElementKey child,
            boolean childInitial,
            RigElementKey parent,
            boolean parentInitial,
            String node,
            RigContext context) {
        RigTransformElement childElement = state.child.transform(context, child, node);
        RigTransformElement parentElement = state.parent.transform(context, parent, node);
        if (childElement == null || parentElement == null) {
            return false;
        }
        RigHierarchy h = context.hierarchy();
        h.getTransform(childElement, RigTransformType.global(childInitial), state.childGlobal);
        h.getTransform(parentElement, RigTransformType.global(parentInitial), state.parentGlobal);
        return true;
    }

    /**
     * One element as seen from another, which need not be what it hangs under.
     *
     * @param child         the element
     * @param childInitial  whether to take where the element starts out rather than where it is now
     * @param parent        the element to see it from
     * @param parentInitial whether to take where that one starts out
     */
    @RigUnit(
            id = "hierarchy.get_relative_transform",
            name = "Get Relative Transform",
            category = "Hierarchy",
            pure = true)
    public static void getRelativeTransform(
            RigElementKey child,
            boolean childInitial,
            RigElementKey parent,
            boolean parentInitial,
            @RigUnit.Out Trs relativeTransform,
            @RigUnit.State Pair state,
            @RigUnit.Context RigContext context) {
        if (globals(state, child, childInitial, parent, parentInitial, "Get Relative Transform", context)) {
            RigTransformUnits.makeRelative(state.childGlobal, state.parentGlobal, relativeTransform);
        } else {
            relativeTransform.identity();
        }
    }

    /**
     * Puts an element somewhere as seen from another, which need not be what it hangs under.
     *
     * @param child               the element to move
     * @param parent              the element the transform is given from
     * @param parentInitial       whether to take where that one starts out rather than where it is now
     * @param transform           where to put the child, as seen from the parent
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the child moves with it
     */
    @RigUnit(id = "hierarchy.set_relative_transform", name = "Set Relative Transform", category = "Hierarchy")
    public static void setRelativeTransform(
            RigElementKey child,
            RigElementKey parent,
            boolean parentInitial,
            Trs transform,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Pair state,
            @RigUnit.Context RigContext context) {
        if (weight < SMALL || !globals(state, child, false, parent, parentInitial, "Set Relative Transform", context)) {
            return;
        }
        RigTransformUnits.makeAbsolute(transform, state.parentGlobal, state.relative);
        RigTransformElement element = state.child.transform(context, child, "Set Relative Transform");
        write(element, RigSpace.GLOBAL, false, state.relative, weight, propagateToChildren, state.child, context);
    }

    /**
     * Moves an element to a place given from another, keeping how it is turned and sized as seen from there.
     *
     * @param child               the element to move
     * @param parent              the element the place is given from
     * @param parentInitial       whether to take where that one starts out rather than where it is now
     * @param translation         where to put the child, as seen from the parent
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the child moves with it
     */
    @RigUnit(id = "hierarchy.set_relative_translation", name = "Set Relative Translation", category = "Hierarchy")
    public static void setRelativeTranslation(
            RigElementKey child,
            RigElementKey parent,
            boolean parentInitial,
            Vector3fc translation,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Pair state,
            @RigUnit.Context RigContext context) {
        if (weight < SMALL
                || !globals(state, child, false, parent, parentInitial, "Set Relative Translation", context)) {
            return;
        }
        RigTransformUnits.makeRelative(state.childGlobal, state.parentGlobal, state.relative);
        state.relative.translation.set(translation);
        RigTransformUnits.makeAbsolute(state.relative, state.parentGlobal, state.relative);
        RigTransformElement element = state.child.transform(context, child, "Set Relative Translation");
        write(element, RigSpace.GLOBAL, false, state.relative, weight, propagateToChildren, state.child, context);
    }

    /**
     * Turns an element to a rotation given from another, keeping where it is and how big as seen from there.
     *
     * @param child               the element to turn
     * @param parent              the element the rotation is given from
     * @param parentInitial       whether to take how that one starts out rather than how it is now
     * @param rotation            which way to turn the child, as seen from the parent
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the child moves with it
     */
    @RigUnit(id = "hierarchy.set_relative_rotation", name = "Set Relative Rotation", category = "Hierarchy")
    public static void setRelativeRotation(
            RigElementKey child,
            RigElementKey parent,
            boolean parentInitial,
            Quaternionfc rotation,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Pair state,
            @RigUnit.Context RigContext context) {
        if (weight < SMALL || !globals(state, child, false, parent, parentInitial, "Set Relative Rotation", context)) {
            return;
        }
        RigTransformUnits.makeRelative(state.childGlobal, state.parentGlobal, state.relative);
        state.relative.rotation.set(rotation);
        RigTransformUnits.makeAbsolute(state.relative, state.parentGlobal, state.relative);
        RigTransformElement element = state.child.transform(context, child, "Set Relative Rotation");
        write(element, RigSpace.GLOBAL, false, state.relative, weight, propagateToChildren, state.child, context);
    }

    /**
     * Moves an element by a transform given in its own frame: along its own axes, about its own middle.
     *
     * @param item                which element; one that is not in the rig is passed over without a word
     * @param offsetTransform     how to move it, as seen from where it is
     * @param weight              how much of the way to go
     * @param propagateToChildren whether what hangs under the element moves with it
     */
    @RigUnit(
            id = "hierarchy.offset_transform",
            name = "Offset Transform",
            category = "Hierarchy",
            keywords = "add,relative,nudge")
    public static void offsetTransform(
            RigElementKey item,
            Trs offsetTransform,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        if (weight < SMALL) {
            return;
        }
        RigElement found = state.cached.setKey(item).resolve(context.hierarchy());
        if (!(found instanceof RigTransformElement element)) {
            return;
        }
        // in whichever of the two it is already worked out in: the answer is the same, and nothing is worked out
        // that was not going to be
        RigHierarchy h = context.hierarchy();
        RigSpace space = h.isDirty(element, RigTransformType.CURRENT_GLOBAL) ? RigSpace.LOCAL : RigSpace.GLOBAL;
        h.getTransform(element, type(space, false), state.part);
        RigTransformUnits.makeAbsolute(offsetTransform, state.part, state.part);
        write(element, space, false, state.part, weight, propagateToChildren, state, context);
    }

    /** How Modify Transforms takes the transforms it is given. */
    public enum ModifyMode {
        /** Added to how each element stands under its parent: in the element's own frame. */
        ADDITIVE_LOCAL,
        /** Added to where each element is in the rig's space: about the rig's own middle. */
        ADDITIVE_GLOBAL,
        /** Put in place of how each element stands under its parent. */
        OVERRIDE_LOCAL,
        /** Put in place of where each element is in the rig's space. */
        OVERRIDE_GLOBAL
    }

    /** What {@link #modifyTransforms} remembers. */
    public static final class ModifyState {
        final Items items = new Items();
        final Trs transform = new Trs();
        final Trs current = new Trs();
        final Trs none = new Trs();
    }

    /**
     * Changes several elements' transforms at once, each by its own: added to what it has, or in its place.
     *
     * @param items         which elements
     * @param transforms    the transform for each; another number of them does nothing
     * @param weight        how much of the change to make
     * @param weightMinimum the weight at or below which nothing is changed
     * @param weightMaximum the weight at or above which the whole change is made
     * @param mode          whether the transforms are added or put in place, and in which space
     */
    @RigUnit(
            id = "hierarchy.modify_transforms",
            name = "Modify Transforms",
            category = "Hierarchy",
            keywords = "additive,override,pose")
    public static void modifyTransforms(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(elements = Trs.class) RigArray transforms,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(constant = true) float weightMinimum,
            @RigUnit.Pin(value = "1", constant = true) float weightMaximum,
            @RigUnit.Pin(constant = true) ModifyMode mode,
            @RigUnit.State ModifyState state,
            @RigUnit.Context RigContext context) {
        float minimum = Math.min(weightMinimum, weightMaximum);
        float maximum = Math.max(weightMinimum, weightMaximum);
        int count = items.size();
        if (weight <= minimum + SMALL || maximum - minimum <= SMALL || transforms.size() != count) {
            return;
        }
        float t = Math.max(0f, Math.min(1f, (weight - minimum) / (maximum - minimum)));
        boolean blend = t < 1f - SMALL;
        RigHierarchy h = context.hierarchy();
        for (int i = 0; i < count; i++) {
            RigElement found = state.items.at(i).cached.setKey(items.get(i)).resolve(h);
            if (!(found instanceof RigTransformElement element)) {
                continue;
            }
            Trs given = transforms.get(i);
            Trs transform = state.transform;
            switch (mode) {
                case OVERRIDE_LOCAL, OVERRIDE_GLOBAL -> {
                    RigTransformType type = mode == ModifyMode.OVERRIDE_LOCAL
                            ? RigTransformType.CURRENT_LOCAL
                            : RigTransformType.CURRENT_GLOBAL;
                    if (blend) {
                        h.getTransform(element, type, state.current);
                        RigTransformUnits.lerpTransforms(state.current, given, t, transform);
                    } else {
                        transform.set(given);
                    }
                    h.setTransform(element, type, transform, true);
                }
                case ADDITIVE_LOCAL -> {
                    amount(given, t, blend, state);
                    RigTransformType type = h.isDirty(element, RigTransformType.CURRENT_LOCAL)
                            ? RigTransformType.CURRENT_GLOBAL
                            : RigTransformType.CURRENT_LOCAL;
                    h.getTransform(element, type, state.current);
                    // the change first, in the element's own frame, and then where the element is
                    RigTransformUnits.makeAbsolute(transform, state.current, transform);
                    h.setTransform(element, type, transform, true);
                }
                case ADDITIVE_GLOBAL -> {
                    amount(given, t, blend, state);
                    h.getTransform(element, RigTransformType.CURRENT_GLOBAL, state.current);
                    // where the element is first, and then the change, in the rig's frame
                    RigTransformUnits.makeAbsolute(state.current, transform, transform);
                    h.setTransform(element, RigTransformType.CURRENT_GLOBAL, transform, true);
                }
            }
        }
    }

    /** Puts in the state's transform as much of a change as the weight asks for. */
    private static void amount(Trs given, float t, boolean blend, ModifyState state) {
        if (blend) {
            RigTransformUnits.lerpTransforms(state.none, given, t, state.transform);
        } else {
            state.transform.set(given);
        }
    }

    /** What {@link #projectToNewParent} remembers. */
    public static final class Projection {
        final Item child = new Item();
        final Item oldParent = new Item();
        final Item newParent = new Item();
        final Trs a = new Trs();
        final Trs b = new Trs();
    }

    /**
     * Where an element would be if it stood to one element as it stands to another: by default, how it starts out
     * under its old parent, carried over to where a new parent is now.
     *
     * @param child            the element
     * @param childInitial     whether to take where the element starts out
     * @param oldParent        the element it is seen from
     * @param oldParentInitial whether to take where that one starts out
     * @param newParent        the element it is to stand the same way to
     * @param newParentInitial whether to take where that one starts out
     */
    @RigUnit(
            id = "hierarchy.project_to_new_parent",
            name = "Project to new Parent",
            category = "Hierarchy",
            keywords = "reparent,relative",
            pure = true)
    public static void projectToNewParent(
            RigElementKey child,
            @RigUnit.Pin(value = "true") boolean childInitial,
            RigElementKey oldParent,
            @RigUnit.Pin(value = "true") boolean oldParentInitial,
            RigElementKey newParent,
            boolean newParentInitial,
            @RigUnit.Out Trs transform,
            @RigUnit.State Projection state,
            @RigUnit.Context RigContext context) {
        String node = "Project to new Parent";
        RigTransformElement childElement = state.child.transform(context, child, node);
        RigTransformElement oldElement = state.oldParent.transform(context, oldParent, node);
        RigTransformElement newElement = state.newParent.transform(context, newParent, node);
        if (childElement == null || oldElement == null || newElement == null) {
            transform.identity();
            return;
        }
        RigHierarchy h = context.hierarchy();
        h.getTransform(childElement, RigTransformType.global(childInitial), state.a);
        h.getTransform(oldElement, RigTransformType.global(oldParentInitial), state.b);
        RigTransformUnits.makeRelative(state.a, state.b, state.a);
        h.getTransform(newElement, RigTransformType.global(newParentInitial), state.b);
        RigTransformUnits.makeAbsolute(state.a, state.b, transform);
    }

    /** What {@link #findClosestItem} remembers. */
    public static final class Closest {
        final Items items = new Items();
        final Trs at = new Trs();
    }

    /**
     * Which of several elements is nearest a point, as they are now.
     *
     * @param items the elements; those not in the rig are passed over
     * @param point the point, in the rig's space
     * @return the nearest; a key that names nothing when there are none
     */
    @RigUnit(
            id = "hierarchy.find_closest_item",
            name = "Find Closest Item",
            category = "Hierarchy",
            keywords = "nearest,distance",
            pure = true,
            result = "item")
    public static RigElementKey findClosestItem(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            Vector3fc point,
            @RigUnit.State Closest state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigElementKey nearest = NONE;
        float least = Float.MAX_VALUE;
        for (int i = 0, n = items.size(); i < n; i++) {
            RigElementKey key = items.get(i);
            if (state.items.at(i).cached.setKey(key).resolve(h) instanceof RigTransformElement element) {
                float distance =
                        h.getGlobalTransform(element, state.at).translation.distanceSquared(point);
                if (distance < least) {
                    least = distance;
                    nearest = key;
                }
            }
        }
        return nearest;
    }

    // ---------------------------------------------------------------------------------------- what there is

    /** Whether the rig has an element of that key. */
    @RigUnit(id = "hierarchy.item_exists", name = "Item Exists", category = "Hierarchy", pure = true, result = "exists")
    public static boolean itemExists(
            RigElementKey item, @RigUnit.State CachedRigElement state, @RigUnit.Context RigContext context) {
        return state.setKey(item).resolve(context.hierarchy()) != null;
    }

    /** The element another hangs under; a key that names nothing for an element at the top. */
    @RigUnit(id = "hierarchy.get_parent", name = "Get Parent", category = "Hierarchy", pure = true, result = "parent")
    public static RigElementKey getParent(
            RigElementKey child, @RigUnit.State Item state, @RigUnit.Context RigContext context) {
        RigTransformElement element = state.transform(context, child, "Get Parent");
        RigTransformElement parent = element == null ? null : element.firstParent();
        return parent == null ? NONE : parent.key();
    }

    private static final RigElementKey NONE = new RigElementKey(RigElementType.BONE, "");

    /**
     * The elements from one down to another that hangs under it, both included, the upper one first: the bones of a
     * limb, to hand to a solver. Empty when the second does not hang under the first.
     *
     * @param first the upper end
     * @param last  the lower end
     */
    @RigUnit(id = "hierarchy.get_chain", name = "Get Chain", category = "Hierarchy", pure = true)
    public static void getChain(
            RigElementKey first,
            RigElementKey last,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.State ChainState state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (state.hierarchy != h
                || state.topology != h.topologyVersion()
                || !first.equals(state.first)
                || !last.equals(state.last)) {
            state.hierarchy = h;
            state.topology = h.topologyVersion();
            state.first = first;
            state.last = last;
            state.found.clear();
            RigElement top = h.find(first);
            RigElement at = h.find(last);
            int length = 0;
            for (RigElement up = at; up instanceof RigTransformElement transform; up = transform.firstParent()) {
                length++;
                if (up == top) {
                    // counted from the bottom, written from the top
                    state.found.resize(length);
                    int index = length;
                    for (RigElement element = at; index > 0; element = ((RigTransformElement) element).firstParent()) {
                        state.found.set(--index, element.key());
                    }
                    break;
                }
            }
            if (state.found.isEmpty() && first.isValid() && last.isValid()) {
                String why = top == null
                        ? first + " is not in the rig"
                        : at == null ? last + " is not in the rig" : last + " does not hang under " + first;
                context.report(RigContext.Severity.WARNING, "Get Chain: " + why);
            }
        }
        items.set(state.found);
    }

    /** What {@link #getChain} remembers: the chain it found, and what it found it for. */
    public static final class ChainState {
        @Nullable
        RigHierarchy hierarchy;

        int topology = -1;

        @Nullable
        RigElementKey first;

        @Nullable
        RigElementKey last;

        final RigArray found = new RigArray(RigElementKey.TYPE);
    }

    /**
     * Makes a null: an element with a transform and nothing else, to aim at or to hang things under. Only while the
     * rig is being constructed; anywhere else it makes nothing and says so.
     *
     * @param name      what to call it; an element of that name already there is given back instead
     * @param parent    what it hangs under, or nothing for the top
     * @param transform where it starts out
     * @param space     whether {@code transform} is in the rig's own space or from {@code parent}
     * @return the null's key
     */
    @RigUnit(id = "hierarchy.spawn_null", name = "Spawn Null", category = "Hierarchy|Construction", result = "item")
    public static RigElementKey spawnNull(
            String name, RigElementKey parent, Trs transform, RigSpace space, @RigUnit.Context RigContext context) {
        if (!context.isConstruction()) {
            context.report(
                    RigContext.Severity.WARNING, "Spawn Null: elements are only made while the rig is constructed");
            return NONE;
        }
        RigHierarchy h = context.hierarchy();
        RigNullElement existing = h.findNull(name);
        if (existing != null) {
            return existing.key();
        }
        RigElement under = parent.isValid() ? h.find(parent) : null;
        if (parent.isValid() && !(under instanceof RigTransformElement)) {
            context.report(RigContext.Severity.WARNING, "Spawn Null: the rig has no " + parent + " to hang it under");
            return NONE;
        }
        return context.controller()
                .addNull(name, (RigTransformElement) under, transform, space == RigSpace.GLOBAL)
                .key();
    }

    // ---------------------------------------------------------------------------------------------- controls

    /**
     * A control's value, for a control that is a number.
     *
     * @param control the control's name
     */
    @RigUnit(
            id = "hierarchy.get_control_float",
            name = "Get Control Float",
            category = "Hierarchy|Controls",
            pure = true,
            result = "value")
    public static float getControlFloat(
            String control, @RigUnit.State Item state, @RigUnit.Context RigContext context) {
        RigControlElement element = control(state, context, control, "Get Control Float");
        if (element == null) {
            return 0f;
        }
        context.rig().getControlValue(element, state.value);
        return state.value.getFloat();
    }

    /**
     * Sets a control that is a number, within the control's limits.
     *
     * @param control the control's name
     */
    @RigUnit(id = "hierarchy.set_control_float", name = "Set Control Float", category = "Hierarchy|Controls")
    public static void setControlFloat(
            String control, float value, @RigUnit.State Item state, @RigUnit.Context RigContext context) {
        RigControlElement element = control(state, context, control, "Set Control Float");
        if (element != null) {
            state.value.setIdentity(element.settings().controlType).setFloat(value);
            context.rig().setControlValue(element, state.value, null);
        }
    }

    @Nullable
    private static RigControlElement control(Item state, RigContext context, String name, String node) {
        if (state.cached.key() == null || !state.cached.key().name().equals(name)) {
            state.cached.setKey(RigElementKey.control(name));
        }
        return state.find(context, state.cached.key(), node) instanceof RigControlElement control ? control : null;
    }

    // ------------------------------------------------------------------------------------------------ curves

    /**
     * A curve's value this frame.
     *
     * @param curve the curve's name
     * @param value its value; nothing when it has none
     * @param valid whether it has one: whether the animation played it or the rig has set it this frame
     */
    @RigUnit(id = "hierarchy.get_curve_value", name = "Get Curve Value", category = "Hierarchy|Curves", pure = true)
    public static void getCurveValue(
            String curve,
            @RigUnit.Out FloatRef value,
            @RigUnit.Out BoolRef valid,
            @RigUnit.State Item state,
            @RigUnit.Context RigContext context) {
        RigCurveElement element = curve(state, context, curve, "Get Curve Value");
        if (element == null) {
            value.value = 0f;
            valid.value = false;
            return;
        }
        value.value = context.hierarchy().getCurveValue(element);
        valid.value = context.hierarchy().isCurveValueSet(element);
    }

    /**
     * Gives a curve a value for this frame.
     *
     * @param curve the curve's name
     */
    @RigUnit(id = "hierarchy.set_curve_value", name = "Set Curve Value", category = "Hierarchy|Curves")
    public static void setCurveValue(
            String curve, float value, @RigUnit.State Item state, @RigUnit.Context RigContext context) {
        RigCurveElement element = curve(state, context, curve, "Set Curve Value");
        if (element != null) {
            context.hierarchy().setCurveValue(element, value);
        }
    }

    @Nullable
    private static RigCurveElement curve(Item state, RigContext context, String name, String node) {
        if (state.cached.key() == null || !state.cached.key().name().equals(name)) {
            state.cached.setKey(RigElementKey.curve(name));
        }
        return state.find(context, state.cached.key(), node) instanceof RigCurveElement curve ? curve : null;
    }
}
