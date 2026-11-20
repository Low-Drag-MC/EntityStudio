package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigSpace;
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
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import org.jetbrains.annotations.Nullable;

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
        if (weight <= 1e-6f) {
            return;
        }
        RigTransformElement element = state.transform(context, item, "Set Transform");
        if (element == null) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        Trs target = transform;
        if (weight < 1f) {
            if (space == RigSpace.GLOBAL) {
                if (initial) {
                    h.getInitialGlobalTransform(element, state.current);
                } else {
                    h.getGlobalTransform(element, state.current);
                }
            } else if (initial) {
                h.getInitialLocalTransform(element, state.current);
            } else {
                h.getLocalTransform(element, state.current);
            }
            target = state.blended.lerp(state.current, transform, weight);
        }
        if (space == RigSpace.GLOBAL) {
            if (initial) {
                h.setInitialGlobalTransform(element, target, propagateToChildren);
            } else {
                h.setGlobalTransform(element, target, propagateToChildren);
            }
        } else if (initial) {
            h.setInitialLocalTransform(element, target, propagateToChildren);
        } else {
            h.setLocalTransform(element, target, propagateToChildren);
        }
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
