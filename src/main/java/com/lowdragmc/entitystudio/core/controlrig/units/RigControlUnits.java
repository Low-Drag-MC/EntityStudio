package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigNameSets;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigFamilies;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Reading and setting the rig's controls: a control's value as the kind of value it is, where it rests, how it is
 * drawn, and the numbers that hang under it as animation channels.
 *
 * <p>A control is named here by its name alone, since only a control can be meant. A name the rig has no control of
 * is said once by the node it is on, which then gives nothing or does nothing.
 *
 * <p><b>Value and place.</b> A control's value is what an animator sets and keys: where it is from where it rests
 * (its offset), within its limits. Setting a value always keeps it within the limits. A control can also be read and
 * put in the rig's own space, which goes through its place and back to the value that gives it.
 *
 * <p>Angles are Euler angles in degrees, about x, y and z, turned in the control's own order.
 *
 * @implNote Unreal's {@code RigUnit_GetControlTransform}, {@code _SetControlTransform}, {@code _SetControlOffset},
 *     {@code _SetControlColor}, {@code _SetControlDrivenList}, {@code _SetControlVisibility}, {@code _ControlChannel}
 *     and {@code _ControlChannelFromItem}. Where this departs from it:
 *     <ul>
 *       <li>Set Control Vector and Set Control Rotator from the control's parent: Unreal starts from nothing rather
 *           than from what the control has, so a weight under one blends from nothing and the control's other parts
 *           are lost, and does not keep the value within the limits; here they start from the control's value and
 *           the limits hold.
 *       <li>Get and Set Control Rotator from the control's parent, for a control whose rotation is Euler angles:
 *           Unreal goes through a quaternion and loses turns past half a turn; here the angles are read and set as
 *           they are, and blended as angles.
 *       <li>Set Multiple Controls Integer: Unreal's weight is cut down to a whole number there, so anything under
 *           one is none; here it blends as Set Control Integer does.
 *       <li>The nodes that set several controls take the names and the values as two lists, and Set Multiple
 *           Controls Rotator one space for them all, where Unreal has a list of entries each with its own.
 *       <li>The channel nodes are four families, one node for each kind of value, where Unreal has twenty-eight
 *           nodes; a channel of angles is read and set as a vector.
 *       <li>A name the rig has no control of is said by the nodes that set as well as those that read.
 *     </ul>
 */
public final class RigControlUnits {

    private RigControlUnits() {}

    private static final String CATEGORY = "Controls";
    private static final float SMALL = 1e-8f;

    public static final String GET_CHANNEL = "control.get_channel";
    public static final String SET_CHANNEL = "control.set_channel";
    public static final String GET_CHANNEL_FROM_ITEM = "control.get_channel_from_item";
    public static final String SET_CHANNEL_FROM_ITEM = "control.set_channel_from_item";

    /** What a node that names a control remembers: the control, and what it has already complained of. */
    public static final class Control {
        final CachedRigElement cached = new CachedRigElement();

        @Nullable
        private String complainedOf;

        final RigControlValue value = new RigControlValue();
        final Trs transform = new Trs();
        final Vector3f euler = new Vector3f();
        final Quaternionf rotation = new Quaternionf();

        @Nullable
        RigControlElement find(RigContext context, String name, String node) {
            RigElementKey key = cached.key();
            if (key == null || !key.name().equals(name)) {
                cached.setKey(RigElementKey.control(name));
            }
            RigControlElement control = cached.resolveControl(context.hierarchy());
            if (control == null && !name.isEmpty() && !name.equals(complainedOf)) {
                complainedOf = name;
                context.report(RigContext.Severity.WARNING, node + ": the rig has no control " + name);
            }
            return control;
        }

        /** Says once that a control is not of a kind the node is for. */
        void wrongKind(RigContext context, RigControlElement control, String node, String wanted) {
            if (!control.name().equals(complainedOf)) {
                complainedOf = control.name();
                context.report(
                        RigContext.Severity.WARNING,
                        node + ": " + control.name() + " is a " + control.settings().controlType + ", not " + wanted);
            }
        }
    }

    /** What a node that names several controls remembers: each of them as last found. */
    public static final class Controls {
        Control[] controls = new Control[0];

        Control at(int index) {
            if (index >= controls.length) {
                int from = controls.length;
                controls = Arrays.copyOf(controls, Math.max(index + 1, from * 2));
                for (int i = from; i < controls.length; i++) {
                    controls[i] = new Control();
                }
            }
            return controls[index];
        }
    }

    private static boolean isScale(RigControlType type) {
        return type == RigControlType.SCALE || type == RigControlType.SCALE_FLOAT;
    }

    /** Where a control's angles are among its value's numbers, or {@code -1} for a kind that does not turn. */
    private static int anglesAt(RigControlType type) {
        return type == RigControlType.ROTATOR ? 0 : type.hasRotation() ? 3 : -1;
    }

    private static float lerp(float from, float to, float weight) {
        return from + (to - from) * weight;
    }

    // ---------------------------------------------------------------------------------------------- reading

    /**
     * A control's value, for a control that is a yes or a no.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.get_bool", name = "Get Control Bool", category = CATEGORY, pure = true, result = "value")
    public static boolean getBool(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Bool");
        return element != null
                && context.hierarchy()
                        .getControlValue(element, RigControlValueType.CURRENT, state.value)
                        .getBool();
    }

    /**
     * A control's value, for a control that is a number, and the least and most it may be.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.get_float", name = "Get Control Float", category = CATEGORY, pure = true)
    public static void getFloat(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out FloatRef value,
            @RigUnit.Out FloatRef minimum,
            @RigUnit.Out FloatRef maximum,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Float");
        if (element == null) {
            value.value = minimum.value = maximum.value = 0f;
            return;
        }
        value.value = context.hierarchy()
                .getControlValue(element, RigControlValueType.CURRENT, state.value)
                .getFloat();
        minimum.value = element.settings().minimumValue.getFloat();
        maximum.value = element.settings().maximumValue.getFloat();
    }

    /**
     * A control's value, for a control that is a whole number, and the least and most it may be.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.get_integer", name = "Get Control Integer", category = CATEGORY, pure = true)
    public static void getInteger(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out IntRef value,
            @RigUnit.Out IntRef minimum,
            @RigUnit.Out IntRef maximum,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Integer");
        if (element == null) {
            value.value = minimum.value = maximum.value = 0;
            return;
        }
        value.value = context.hierarchy()
                .getControlValue(element, RigControlValueType.CURRENT, state.value)
                .getInt();
        minimum.value = element.settings().minimumValue.getInt();
        maximum.value = element.settings().maximumValue.getInt();
    }

    /**
     * A control's value, for a control that is two numbers, and the least and most they may be.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.get_vector2d", name = "Get Control Vector2D", category = CATEGORY, pure = true)
    public static void getVector2D(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out Vector2f value,
            @RigUnit.Out Vector2f minimum,
            @RigUnit.Out Vector2f maximum,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Vector2D");
        if (element == null) {
            value.zero();
            minimum.zero();
            maximum.zero();
            return;
        }
        float[] now = context.hierarchy().getControlValue(element, RigControlValueType.CURRENT, state.value).values;
        value.set(now[0], now[1]);
        float[] least = element.settings().minimumValue.values;
        float[] most = element.settings().maximumValue.values;
        minimum.set(least[0], least[1]);
        maximum.set(most[0], most[1]);
    }

    /**
     * Where a control is, or for a control that is a size, how big; and the least and most its value may be.
     *
     * @param control the control's name
     * @param space   in the rig's own space, or from where the control rests, which is its value
     */
    @RigUnit(id = "control.get_vector", name = "Get Control Vector", category = CATEGORY, pure = true)
    public static void getVector(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            RigSpace space,
            @RigUnit.Out Vector3f value,
            @RigUnit.Out Vector3f minimum,
            @RigUnit.Out Vector3f maximum,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Vector");
        if (element == null) {
            value.zero();
            minimum.zero();
            maximum.zero();
            return;
        }
        RigControlSettings settings = element.settings();
        context.hierarchy()
                .getTransform(
                        element,
                        space == RigSpace.GLOBAL ? RigTransformType.CURRENT_GLOBAL : RigTransformType.CURRENT_LOCAL,
                        state.transform);
        value.set(isScale(settings.controlType) ? state.transform.scale : state.transform.translation);
        boolean three = settings.controlType == RigControlType.POSITION || settings.controlType == RigControlType.SCALE;
        float[] least = settings.minimumValue.values;
        float[] most = settings.maximumValue.values;
        if (three || settings.controlType.limitCount() >= 6) {
            minimum.set(least[0], least[1], least[2]);
            maximum.set(most[0], most[1], most[2]);
        } else {
            minimum.zero();
            maximum.zero();
        }
    }

    /**
     * Which way a control is turned, as angles; and the least and most its angles may be.
     *
     * @param control the control's name
     * @param space   in the rig's own space, or from where the control rests, which is its value: the angles as they
     *                were set, more than half a turn if they were set so
     */
    @RigUnit(
            id = "control.get_rotator",
            name = "Get Control Rotator",
            category = CATEGORY,
            keywords = "euler,angles,rotation",
            pure = true)
    public static void getRotator(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            RigSpace space,
            @RigUnit.Out Vector3f value,
            @RigUnit.Out Vector3f minimum,
            @RigUnit.Out Vector3f maximum,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Rotator");
        if (element == null) {
            value.zero();
            minimum.zero();
            maximum.zero();
            return;
        }
        RigHierarchy h = context.hierarchy();
        RigControlSettings settings = element.settings();
        int at = anglesAt(settings.controlType);
        if (space == RigSpace.LOCAL && at >= 0) {
            float[] now = h.getControlValue(element, RigControlValueType.CURRENT, state.value).values;
            value.set(now[at], now[at + 1], now[at + 2]);
        } else {
            h.getTransform(
                    element,
                    space == RigSpace.GLOBAL ? RigTransformType.CURRENT_GLOBAL : RigTransformType.CURRENT_LOCAL,
                    state.transform);
            settings.rotationOrder().fromQuaternion(state.transform.rotation, value);
        }
        if (at >= 0) {
            float[] least = settings.minimumValue.values;
            float[] most = settings.maximumValue.values;
            minimum.set(least[at], least[at + 1], least[at + 2]);
            maximum.set(most[at], most[at + 1], most[at + 2]);
        } else {
            minimum.zero();
            maximum.zero();
        }
    }

    /**
     * A control's angles as an animation set them, more than half a turn if it set them so, and the order they are
     * turned in.
     *
     * @param control the control's name
     * @param angles  about x, y and z, in degrees
     * @return the order the three turns are made in
     */
    @RigUnit(
            id = "control.get_euler_angles",
            name = "Get Euler Angles From Animation",
            category = CATEGORY,
            keywords = "preferred,rotation,order",
            pure = true,
            result = "rotationOrder")
    public static EulerRotationOrder getEulerAngles(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out Vector3f angles,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Euler Angles From Animation");
        angles.zero();
        if (element == null) {
            return EulerRotationOrder.XYZ;
        }
        int at = anglesAt(element.settings().controlType);
        if (at >= 0) {
            float[] now = context.hierarchy().getControlValue(element, RigControlValueType.CURRENT, state.value).values;
            angles.set(now[at], now[at + 1], now[at + 2]);
        }
        return element.settings().rotationOrder();
    }

    /**
     * Where a control is, and the least and most its value may be as transforms.
     *
     * @param control the control's name
     * @param space   in the rig's own space, or from where the control rests, which is its value
     */
    @RigUnit(id = "control.get_transform", name = "Get Control Transform", category = CATEGORY, pure = true)
    public static void getTransform(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            RigSpace space,
            @RigUnit.Out Trs transform,
            @RigUnit.Out Trs minimum,
            @RigUnit.Out Trs maximum,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Transform");
        if (element == null) {
            transform.identity();
            minimum.identity();
            maximum.identity();
            return;
        }
        RigControlSettings settings = element.settings();
        context.hierarchy()
                .getTransform(
                        element,
                        space == RigSpace.GLOBAL ? RigTransformType.CURRENT_GLOBAL : RigTransformType.CURRENT_LOCAL,
                        transform);
        settings.minimumValue.toTransform(
                settings.controlType, settings.primaryAxis, settings.rotationOrder(), minimum);
        settings.maximumValue.toTransform(
                settings.controlType, settings.primaryAxis, settings.rotationOrder(), maximum);
    }

    // ---------------------------------------------------------------------------------------------- setting

    /**
     * Sets a control that is a yes or a no.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.set_bool", name = "Set Control Bool", category = CATEGORY)
    public static void setBool(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            boolean value,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Control Bool");
        if (element != null) {
            state.value.setIdentity(element.settings().controlType).setBool(value);
            context.hierarchy().setControlValue(element, state.value, RigControlValueType.CURRENT);
        }
    }

    /**
     * Sets a control that is a number, within the control's limits.
     *
     * @param control the control's name
     * @param weight  how much of the way to go from what it is: 0 leaves it, 1 sets it
     */
    @RigUnit(id = "control.set_float", name = "Set Control Float", category = CATEGORY)
    public static void setFloat(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(value = "1") float weight,
            float value,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = weight < SMALL ? null : state.find(context, control, "Set Control Float");
        if (element != null) {
            RigHierarchy h = context.hierarchy();
            if (weight < 1f - SMALL) {
                value = lerp(
                        h.getControlValue(element, RigControlValueType.CURRENT, state.value)
                                .getFloat(),
                        value,
                        weight);
            }
            state.value.setIdentity(element.settings().controlType).setFloat(value);
            h.setControlValue(element, state.value, RigControlValueType.CURRENT);
        }
    }

    /**
     * Sets a control that is a whole number, within the control's limits.
     *
     * @param control the control's name
     * @param weight  how much of the way to go from what it is; what is left over of a whole number is dropped
     */
    @RigUnit(id = "control.set_integer", name = "Set Control Integer", category = CATEGORY)
    public static void setInteger(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(value = "1") float weight,
            int value,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = weight < SMALL ? null : state.find(context, control, "Set Control Integer");
        if (element != null) {
            RigHierarchy h = context.hierarchy();
            if (weight < 1f - SMALL) {
                value = (int) lerp(
                        h.getControlValue(element, RigControlValueType.CURRENT, state.value)
                                .getInt(),
                        value,
                        weight);
            }
            state.value.setIdentity(element.settings().controlType).setInt(value);
            h.setControlValue(element, state.value, RigControlValueType.CURRENT);
        }
    }

    /**
     * Sets a control that is two numbers, within the control's limits.
     *
     * @param control the control's name
     * @param weight  how much of the way to go from what it is
     */
    @RigUnit(id = "control.set_vector2d", name = "Set Control Vector2D", category = CATEGORY)
    public static void setVector2D(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(value = "1") float weight,
            Vector2fc value,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = weight < SMALL ? null : state.find(context, control, "Set Control Vector2D");
        if (element != null) {
            RigHierarchy h = context.hierarchy();
            float x = value.x();
            float y = value.y();
            if (weight < 1f - SMALL) {
                float[] now = h.getControlValue(element, RigControlValueType.CURRENT, state.value).values;
                x = lerp(now[0], x, weight);
                y = lerp(now[1], y, weight);
            }
            state.value.setIdentity(element.settings().controlType).setVector(x, y, 0f);
            h.setControlValue(element, state.value, RigControlValueType.CURRENT);
        }
    }

    /**
     * Moves a control, or for a control that is a size, sizes it; what else it has, which way it is turned, stays.
     * Within the control's limits.
     *
     * @param control the control's name
     * @param weight  how much of the way to go from where it is
     * @param value   where to put it, or how big to make it
     * @param space   whether that is in the rig's own space, or from where the control rests, which is its value
     */
    @RigUnit(id = "control.set_vector", name = "Set Control Vector", category = CATEGORY, keywords = "position,scale")
    public static void setVector(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(value = "1") float weight,
            Vector3fc value,
            RigSpace space,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = weight < SMALL ? null : state.find(context, control, "Set Control Vector");
        if (element == null) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        RigControlType type = element.settings().controlType;
        float t = Math.min(weight, 1f);
        if (space == RigSpace.GLOBAL) {
            h.getGlobalTransform(element, state.transform);
            Vector3f part = isScale(type) ? state.transform.scale : state.transform.translation;
            part.lerp(value, t);
            h.setGlobalTransform(element, state.transform, true);
            return;
        }
        if (type != RigControlType.POSITION && type != RigControlType.SCALE && type.limitCount() < 6) {
            state.wrongKind(context, element, "Set Control Vector", "a place or a size");
            return;
        }
        // a transform's place is the first three of its numbers, as a position's or a scale's value is all of them
        float[] now = h.getControlValue(element, RigControlValueType.CURRENT, state.value).values;
        now[0] = lerp(now[0], value.x(), t);
        now[1] = lerp(now[1], value.y(), t);
        now[2] = lerp(now[2], value.z(), t);
        h.setControlValue(element, state.value, RigControlValueType.CURRENT);
    }

    /**
     * Turns a control; where it is and how big stay. Within the control's limits.
     *
     * @param control the control's name
     * @param weight  how much of the way to go from how it is turned
     * @param value   the angles to turn it to
     * @param space   whether that is in the rig's own space, or from where the control rests, which is its value:
     *                there a control that keeps angles is given them as they are, more than half a turn and all
     */
    @RigUnit(
            id = "control.set_rotator",
            name = "Set Control Rotator",
            category = CATEGORY,
            keywords = "euler,angles,rotation")
    public static void setRotator(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(value = "1") float weight,
            Vector3fc value,
            RigSpace space,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = weight < SMALL ? null : state.find(context, control, "Set Control Rotator");
        if (element == null) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        RigControlSettings settings = element.settings();
        RigControlType type = settings.controlType;
        float t = Math.min(weight, 1f);
        if (space == RigSpace.GLOBAL) {
            h.getGlobalTransform(element, state.transform);
            settings.rotationOrder().toQuaternion(value, state.rotation);
            state.transform.rotation.slerp(state.rotation, t);
            h.setGlobalTransform(element, state.transform, true);
            return;
        }
        int at = anglesAt(type);
        if (at < 0) {
            state.wrongKind(context, element, "Set Control Rotator", "something that turns");
            return;
        }
        RigControlValue now = h.getControlValue(element, RigControlValueType.CURRENT, state.value);
        if (type.isEuler()) {
            now.values[at] = lerp(now.values[at], value.x(), t);
            now.values[at + 1] = lerp(now.values[at + 1], value.y(), t);
            now.values[at + 2] = lerp(now.values[at + 2], value.z(), t);
        } else {
            settings.rotationOrder().toQuaternion(value, state.rotation);
            now.rotation.slerp(state.rotation, t);
        }
        h.setControlValue(element, now, RigControlValueType.CURRENT);
    }

    // ---------------------------------------------------------------------------------------- several at once

    private static boolean paired(RigArray controls, RigArray values, String node, RigContext context) {
        if (controls.size() == values.size()) {
            return true;
        }
        context.report(
                RigContext.Severity.WARNING,
                node + ": " + values.size() + " values for " + controls.size() + " controls");
        return false;
    }

    /**
     * Sets several controls that are each a yes or a no.
     *
     * @param controls the controls' names
     * @param values   a value for each; another number of them does nothing
     */
    @RigUnit(id = "control.set_bools", name = "Set Multiple Controls Bool", category = CATEGORY)
    public static void setBools(
            @RigUnit.Pin(elements = String.class) RigArray controls,
            @RigUnit.Pin(elements = boolean.class) RigArray values,
            @RigUnit.State Controls state,
            @RigUnit.Context RigContext context) {
        if (paired(controls, values, "Set Multiple Controls Bool", context)) {
            for (int i = 0, n = controls.size(); i < n; i++) {
                setBool(controls.get(i), values.getInt(i) != 0, state.at(i), context);
            }
        }
    }

    /**
     * Sets several controls that are each a number.
     *
     * @param controls the controls' names
     * @param values   a value for each; another number of them does nothing
     * @param weight   how much of the way to go from what each is
     */
    @RigUnit(id = "control.set_floats", name = "Set Multiple Controls Float", category = CATEGORY)
    public static void setFloats(
            @RigUnit.Pin(elements = String.class) RigArray controls,
            @RigUnit.Pin(elements = float.class) RigArray values,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Controls state,
            @RigUnit.Context RigContext context) {
        if (paired(controls, values, "Set Multiple Controls Float", context)) {
            for (int i = 0, n = controls.size(); i < n; i++) {
                setFloat(controls.get(i), weight, values.getFloat(i), state.at(i), context);
            }
        }
    }

    /**
     * Sets several controls that are each a whole number.
     *
     * @param controls the controls' names
     * @param values   a value for each; another number of them does nothing
     * @param weight   how much of the way to go from what each is
     */
    @RigUnit(id = "control.set_integers", name = "Set Multiple Controls Integer", category = CATEGORY)
    public static void setIntegers(
            @RigUnit.Pin(elements = String.class) RigArray controls,
            @RigUnit.Pin(elements = int.class) RigArray values,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Controls state,
            @RigUnit.Context RigContext context) {
        if (paired(controls, values, "Set Multiple Controls Integer", context)) {
            for (int i = 0, n = controls.size(); i < n; i++) {
                setInteger(controls.get(i), weight, values.getInt(i), state.at(i), context);
            }
        }
    }

    /**
     * Sets several controls that are each two numbers.
     *
     * @param controls the controls' names
     * @param values   a value for each; another number of them does nothing
     * @param weight   how much of the way to go from what each is
     */
    @RigUnit(id = "control.set_vector2ds", name = "Set Multiple Controls Vector2D", category = CATEGORY)
    public static void setVector2Ds(
            @RigUnit.Pin(elements = String.class) RigArray controls,
            @RigUnit.Pin(elements = Vector2f.class) RigArray values,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.State Controls state,
            @RigUnit.Context RigContext context) {
        if (paired(controls, values, "Set Multiple Controls Vector2D", context)) {
            for (int i = 0, n = controls.size(); i < n; i++) {
                setVector2D(controls.get(i), weight, values.<Vector2f>get(i), state.at(i), context);
            }
        }
    }

    /**
     * Turns several controls.
     *
     * @param controls the controls' names
     * @param values   the angles for each; another number of them does nothing
     * @param weight   how much of the way to go from how each is turned
     * @param space    whether the angles are in the rig's own space, or from where each control rests
     */
    @RigUnit(
            id = "control.set_rotators",
            name = "Set Multiple Controls Rotator",
            category = CATEGORY,
            keywords = "euler,angles,rotation")
    public static void setRotators(
            @RigUnit.Pin(elements = String.class) RigArray controls,
            @RigUnit.Pin(elements = Vector3f.class) RigArray values,
            @RigUnit.Pin(value = "1") float weight,
            RigSpace space,
            @RigUnit.State Controls state,
            @RigUnit.Context RigContext context) {
        if (paired(controls, values, "Set Multiple Controls Rotator", context)) {
            for (int i = 0, n = controls.size(); i < n; i++) {
                setRotator(controls.get(i), weight, values.<Vector3f>get(i), space, state.at(i), context);
            }
        }
    }

    // ------------------------------------------------------------------------------------ where it rests

    /**
     * Where a control rests: the place its value is measured from, where it sits when its value is nothing.
     *
     * @param control the control's name
     * @param space   in the rig's own space, or from the control's parent
     */
    @RigUnit(id = "control.get_offset", name = "Get Control Offset", category = CATEGORY, pure = true)
    public static void getOffset(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            RigSpace space,
            @RigUnit.Out Trs offsetTransform,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Offset");
        if (element == null) {
            offsetTransform.identity();
            return;
        }
        context.hierarchy().getControlOffsetTransform(element, offsetType(space), offsetTransform);
    }

    private static RigTransformType offsetType(RigSpace space) {
        return space == RigSpace.GLOBAL ? RigTransformType.INITIAL_GLOBAL : RigTransformType.INITIAL_LOCAL;
    }

    /**
     * Moves where a control rests. The control keeps its value and so moves with it, and what hangs under it too.
     * For when the rig is constructed: where a control rests is part of how the rig is made, not of how it moves.
     *
     * @param control the control's name
     * @param offset  where it is to rest
     * @param space   whether that is in the rig's own space, or from the control's parent
     */
    @RigUnit(id = "control.set_offset", name = "Set Control Offset", category = CATEGORY)
    public static void setOffset(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            Trs offset,
            RigSpace space,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Control Offset");
        if (element != null) {
            context.hierarchy().setControlOffsetTransform(element, offsetType(space), offset, true);
        }
    }

    /**
     * Moves where a control rests without turning or sizing it.
     *
     * @param control the control's name
     * @param offset  where it is to rest
     * @param space   whether that is in the rig's own space, or from the control's parent
     */
    @RigUnit(id = "control.set_translation_offset", name = "Set Control Translation Offset", category = CATEGORY)
    public static void setTranslationOffset(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            Vector3fc offset,
            RigSpace space,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Control Translation Offset");
        if (element != null) {
            RigHierarchy h = context.hierarchy();
            h.getControlOffsetTransform(element, offsetType(space), state.transform);
            state.transform.translation.set(offset);
            h.setControlOffsetTransform(element, offsetType(space), state.transform, true);
        }
    }

    /**
     * Turns where a control rests without moving or sizing it.
     *
     * @param control the control's name
     * @param offset  which way it is to rest
     * @param space   whether that is in the rig's own space, or from the control's parent
     */
    @RigUnit(id = "control.set_rotation_offset", name = "Set Control Rotation Offset", category = CATEGORY)
    public static void setRotationOffset(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            Quaternionfc offset,
            RigSpace space,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Control Rotation Offset");
        if (element != null) {
            RigHierarchy h = context.hierarchy();
            h.getControlOffsetTransform(element, offsetType(space), state.transform);
            state.transform.rotation.set(offset);
            h.setControlOffsetTransform(element, offsetType(space), state.transform, true);
        }
    }

    /**
     * Sizes where a control rests without moving or turning it.
     *
     * @param control the control's name
     * @param scale   how big it is to rest
     * @param space   whether that is in the rig's own space, or from the control's parent
     */
    @RigUnit(id = "control.set_scale_offset", name = "Set Control Scale Offset", category = CATEGORY)
    public static void setScaleOffset(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc scale,
            RigSpace space,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Control Scale Offset");
        if (element != null) {
            RigHierarchy h = context.hierarchy();
            h.getControlOffsetTransform(element, offsetType(space), state.transform);
            state.transform.scale.set(scale);
            h.setControlOffsetTransform(element, offsetType(space), state.transform, true);
        }
    }

    // --------------------------------------------------------------------------------------- how it is drawn

    /**
     * Where a control's shape is drawn, from the control itself.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.get_shape_transform", name = "Get Shape Transform", category = CATEGORY, pure = true)
    public static void getShapeTransform(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out Trs transform,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Shape Transform");
        if (element == null) {
            transform.identity();
            return;
        }
        context.hierarchy().getControlShapeTransform(element, RigTransformType.CURRENT_LOCAL, transform);
    }

    /**
     * Moves, turns and sizes a control's shape without touching the control: a bigger handle, one set off to the
     * side of what it moves.
     *
     * @param control   the control's name
     * @param transform where to draw the shape, from the control itself
     */
    @RigUnit(id = "control.set_shape_transform", name = "Set Shape Transform", category = CATEGORY)
    public static void setShapeTransform(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            Trs transform,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Shape Transform");
        if (element != null) {
            context.hierarchy().setControlShapeTransform(element, RigTransformType.INITIAL_LOCAL, transform);
        }
    }

    /**
     * The colour a control's shape is drawn in.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.get_color", name = "Get Control Color", category = CATEGORY, pure = true)
    public static void getColor(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out RigColor color,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Control Color");
        if (element == null) {
            color.set(0f, 0f, 0f, 1f);
            return;
        }
        color.setArgb(element.settings().shapeColor);
    }

    /**
     * Changes the colour a control's shape is drawn in.
     *
     * @param control the control's name
     */
    @RigUnit(id = "control.set_color", name = "Set Control Color", category = CATEGORY)
    public static void setColor(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            RigColor color,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Control Color");
        if (element != null) {
            context.hierarchy().setControlShapeColor(element, color.argb());
        }
    }

    /**
     * Whether a control's shape is shown.
     *
     * @param item the control
     */
    @RigUnit(
            id = "control.get_visibility",
            name = "Get Control Visibility",
            category = CATEGORY,
            keywords = "shown,hidden",
            pure = true,
            result = "visible")
    public static boolean getVisibility(
            RigElementKey item, @RigUnit.State CachedRigElement state, @RigUnit.Context RigContext context) {
        RigControlElement control = state.setKey(item).resolveControl(context.hierarchy());
        return control != null && control.settings().shapeVisible;
    }

    /**
     * Shows or hides a control's shape, or the shape of every control with something in its name.
     *
     * @param item    the control; with none named, {@code pattern} chooses
     * @param pattern what the names of the controls to show or hide have in them; a small letter is not its capital
     * @param visible whether to show them
     */
    @RigUnit(
            id = "control.set_visibility",
            name = "Set Control Visibility",
            category = CATEGORY,
            keywords = "show,hide")
    public static void setVisibility(
            RigElementKey item,
            @RigUnit.Pin(constant = true) String pattern,
            @RigUnit.Pin(value = "true") boolean visible,
            @RigUnit.State CachedRigElement state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (item.isValid()) {
            RigControlElement control = state.setKey(item).resolveControl(h);
            if (control != null) {
                h.setControlVisibility(control, visible);
            }
            return;
        }
        if (pattern.isEmpty()) {
            return;
        }
        List<RigElement> controls = h.elementsOfType(RigElementType.CONTROL);
        for (int i = 0, n = controls.size(); i < n; i++) {
            if (controls.get(i).name().contains(pattern)) {
                h.setControlVisibility((RigControlElement) controls.get(i), visible);
            }
        }
    }

    // ------------------------------------------------------------------------------------- what it drives

    /**
     * The controls a control drives: for a proxy control, the ones that are selected and keyed when it is.
     *
     * @param control the control's name
     */
    @RigUnit(
            id = "control.get_driven",
            name = "Get Driven Controls",
            category = CATEGORY,
            keywords = "proxy",
            pure = true)
    public static void getDriven(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray driven,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Get Driven Controls");
        driven.clear();
        if (element != null) {
            List<RigElementKey> keys = element.settings().drivenControls;
            for (int i = 0, n = keys.size(); i < n; i++) {
                driven.add(keys.get(i));
            }
        }
    }

    /**
     * Says which controls a control drives.
     *
     * @param control the control's name
     * @param driven  the controls it drives
     */
    @RigUnit(id = "control.set_driven", name = "Set Driven Controls", category = CATEGORY, keywords = "proxy")
    public static void setDriven(
            @RigUnit.Pin(choices = RigNameSets.CONTROL) String control,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray driven,
            @RigUnit.State Control state,
            @RigUnit.Context RigContext context) {
        RigControlElement element = state.find(context, control, "Set Driven Controls");
        if (element == null) {
            return;
        }
        List<RigElementKey> now = element.settings().drivenControls;
        boolean same = now.size() == driven.size();
        for (int i = 0; same && i < now.size(); i++) {
            same = now.get(i).equals(driven.get(i));
        }
        if (!same) {
            ArrayList<RigElementKey> keys = new ArrayList<>(driven.size());
            for (int i = 0, n = driven.size(); i < n; i++) {
                keys.add(driven.get(i));
            }
            context.hierarchy().setControlDrivenControls(element, keys);
        }
    }

    // ---------------------------------------------------------------------------------------------- channels

    /** What a node that reads or sets a channel remembers: the channel, and what it has already complained of. */
    public static final class Channel {
        final CachedRigElement item = new CachedRigElement();
        final RigControlValue value = new RigControlValue();

        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;

        @Nullable
        private String host;

        @Nullable
        private String channel;

        @Nullable
        private RigControlElement found;

        @Nullable
        private Object complainedOf;

        /** The channel of that name under the control of that name, or null. */
        @Nullable
        RigControlElement byName(RigHierarchy h, String host, String channel) {
            if (hierarchy != h
                    || topology != h.topologyVersion()
                    || !host.equals(this.host)
                    || !channel.equals(this.channel)) {
                hierarchy = h;
                topology = h.topologyVersion();
                this.host = host;
                this.channel = channel;
                found = null;
                RigControlElement control = h.findControl(host);
                for (int i = 0, n = control == null ? 0 : control.childCount(); i < n; i++) {
                    if (control.child(i) instanceof RigControlElement child
                            && child.isAnimationChannel()
                            && child.displayName().equals(channel)) {
                        found = child;
                        break;
                    }
                }
            }
            return found;
        }

        void complain(RigContext context, Object of, String text) {
            if (!of.equals(complainedOf)) {
                complainedOf = of;
                context.report(RigContext.Severity.WARNING, text);
            }
        }
    }

    /** Registers the families. The nodes written as methods are registered by naming this class. */
    public static void register() {
        family(
                GET_CHANNEL,
                "Get Animation Channel",
                "The value of a channel: one of the numbers that hang under a control to be set and keyed with it.",
                type -> channel(GET_CHANNEL, type, true, false));
        family(
                SET_CHANNEL,
                "Set Animation Channel",
                "Sets a channel: one of the numbers that hang under a control to be set and keyed with it. Within"
                        + " the channel's limits.",
                type -> channel(SET_CHANNEL, type, true, true));
        family(
                GET_CHANNEL_FROM_ITEM,
                "Get Animation Channel From Item",
                "The value of a channel named by its own key rather than by the control it hangs under. Reads the"
                        + " value of any control of the kind.",
                type -> channel(GET_CHANNEL_FROM_ITEM, type, false, false));
        family(
                SET_CHANNEL_FROM_ITEM,
                "Set Animation Channel From Item",
                "Sets a channel named by its own key rather than by the control it hangs under, within its limits."
                        + " Sets the value of any control of the kind.",
                type -> channel(SET_CHANNEL_FROM_ITEM, type, false, true));
    }

    private static void family(
            String id, String name, String doc, java.util.function.Function<RigType<?>, RigUnitInfo.Builder> member) {
        RigUnits.register(RigFamilies.family(id, name, CATEGORY, doc, member));
    }

    private static RigUnitInfo.Builder channel(String id, RigType<?> type, boolean byName, boolean set) {
        requireValueType(type, "a channel");
        RigUnitInfo.Builder builder =
                RigUnitInfo.builder(id).keywords("control,attribute").context(RigContext.class);
        if (byName) {
            builder.in("control", RigType.STRING, "", false, "the name of the control the channel hangs under")
                    .in("channel", RigType.STRING, "", false, "the channel's name as it is listed");
        } else {
            builder.in("item", RigElementKey.TYPE, "", false, "the channel");
        }
        builder.in(
                "initial",
                RigType.BOOL,
                "",
                false,
                "whether it is the value the channel starts out with rather than the one it has now");
        int first = byName ? 2 : 1;
        if (set) {
            builder.in("value", type);
        } else {
            builder.pure().out("value", type);
        }
        String node = (set ? "Set" : "Get") + " Animation Channel";
        return builder.state("cache", Channel::new).op((m, a, c) -> {
            RigContext context = (RigContext) c;
            RigHierarchy h = context.hierarchy();
            Channel state = (Channel) m.o[a[first + 2]];
            RigControlElement control;
            if (byName) {
                String host = (String) m.o[a[0]];
                String name = (String) m.o[a[1]];
                control = state.byName(h, host, name);
                if (control == null && !host.isEmpty() && !name.isEmpty()) {
                    state.complain(context, name, node + ": the control " + host + " has no channel " + name);
                }
            } else {
                RigElementKey key = (RigElementKey) m.o[a[0]];
                control = state.item.setKey(key).resolveControl(h);
                if (control == null && key.isValid()) {
                    state.complain(context, key, node + ": the rig has no control " + key.name());
                }
            }
            if (control != null && !fits(type, control.settings().controlType)) {
                state.complain(
                        context,
                        control,
                        node + ": " + control.name() + " is a " + control.settings().controlType + ", not a " + type);
                control = null;
            }
            RigControlValueType which = m.i[a[first]] != 0 ? RigControlValueType.INITIAL : RigControlValueType.CURRENT;
            int value = a[first + 1];
            if (set) {
                if (control != null) {
                    write(type, control.settings(), state.value, m, value);
                    h.setControlValue(control, state.value, which);
                }
            } else if (control != null) {
                read(type, control, h.getControlValue(control, which, state.value), m, value);
            } else {
                nothing(type, m, value);
            }
        });
    }

    /**
     * Refuses a type that no control's value is of.
     *
     * @param what what the value is of, for the refusal to say
     */
    static void requireValueType(RigType<?> type, String what) {
        if (type != RigType.BOOL
                && type != RigType.FLOAT
                && type != RigType.INT
                && type != RigType.VECTOR2
                && type != RigType.VECTOR3
                && type != RigType.TRANSFORM) {
            throw new IllegalArgumentException(what + " is a yes or no, a number, a whole number, two numbers, a"
                    + " vector or a transform, and not a " + type);
        }
    }

    /** Whether a control of a kind has a value of a type. */
    static boolean fits(RigType<?> type, RigControlType kind) {
        return switch (kind) {
            case BOOL -> type == RigType.BOOL;
            case FLOAT, SCALE_FLOAT -> type == RigType.FLOAT;
            case INTEGER -> type == RigType.INT;
            case VECTOR2D -> type == RigType.VECTOR2;
            case POSITION, SCALE, ROTATOR -> type == RigType.VECTOR3;
            case TRANSFORM, TRANSFORM_NO_SCALE, EULER_TRANSFORM -> type == RigType.TRANSFORM;
        };
    }

    private static void read(RigType<?> type, RigControlElement control, RigControlValue value, RigMemory m, int at) {
        float[] v = value.values;
        if (type == RigType.FLOAT) {
            m.f[at] = v[0];
        } else if (type == RigType.BOOL) {
            m.i[at] = v[0] != 0f ? 1 : 0;
        } else if (type == RigType.INT) {
            m.i[at] = (int) v[0];
        } else if (type == RigType.VECTOR2) {
            ((Vector2f) m.o[at]).set(v[0], v[1]);
        } else if (type == RigType.VECTOR3) {
            ((Vector3f) m.o[at]).set(v[0], v[1], v[2]);
        } else {
            RigControlSettings settings = control.settings();
            value.toTransform(settings.controlType, settings.primaryAxis, settings.rotationOrder(), (Trs) m.o[at]);
        }
    }

    /** Makes a value of a control of those settings what a register of the type has. */
    static void write(RigType<?> type, RigControlSettings settings, RigControlValue value, RigMemory m, int at) {
        value.setIdentity(settings.controlType);
        if (type == RigType.FLOAT) {
            value.setFloat(m.f[at]);
        } else if (type == RigType.BOOL) {
            value.setBool(m.i[at] != 0);
        } else if (type == RigType.INT) {
            value.setInt(m.i[at]);
        } else if (type == RigType.VECTOR2) {
            Vector2f vector = (Vector2f) m.o[at];
            value.setVector(vector.x, vector.y, 0f);
        } else if (type == RigType.VECTOR3) {
            Vector3f vector = (Vector3f) m.o[at];
            value.setVector(vector.x, vector.y, vector.z);
        } else {
            value.fromTransform((Trs) m.o[at], settings.controlType, settings.primaryAxis, settings.rotationOrder());
        }
    }

    private static void nothing(RigType<?> type, RigMemory m, int at) {
        if (type == RigType.FLOAT) {
            m.f[at] = 0f;
        } else if (type == RigType.BOOL || type == RigType.INT) {
            m.i[at] = 0;
        } else if (type == RigType.VECTOR2) {
            ((Vector2f) m.o[at]).zero();
        } else if (type == RigType.VECTOR3) {
            ((Vector3f) m.o[at]).zero();
        } else {
            ((Trs) m.o[at]).identity();
        }
    }
}
