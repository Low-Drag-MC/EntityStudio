package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;

/**
 * Everything about a control that is not its place: what kind of value it holds, its limits, its shape, the spaces it
 * may switch to.
 *
 * <p>Plain data; a control's settings are replaced whole ({@link RigHierarchy#setControlSettings}) so the hierarchy
 * can tell its listeners.
 *
 * @implNote Unreal's {@code FRigControlSettings}, field for field, less the two deprecated ones and the transient
 *     shape-transform override its editor keeps there.
 */
public final class RigControlSettings {

    /**
     * Settings as a value of rig graphs, for the nodes that make a control: wired from the nodes that fill them in
     * and never typed. Declared here, by the class itself, so that it is registered by the time anything has
     * settings in its hands.
     */
    public static final RigType<RigControlSettings> TYPE = RigType.object(
            "rig_control_settings", RigControlSettings.class, RigControlSettings::new, RigControlSettings::set);

    /** A space a control may switch to, and what it is called in the list. */
    public record Space(RigElementKey key, String label) {}

    public RigControlAnimationType animationType = RigControlAnimationType.ANIMATION_CONTROL;
    public RigControlType controlType = RigControlType.EULER_TRANSFORM;
    /** What it is called where controls are listed; empty for its own name. */
    public String displayName = "";
    /** The axis a one-number value slides along, and the one a two-number value leaves out. */
    public RigControlAxis primaryAxis = RigControlAxis.X;
    /** One per component of the value ({@link RigControlType#limitCount}). */
    public RigControlLimit[] limitEnabled = new RigControlLimit[0];
    /** Whether the limits are drawn with the control. */
    public boolean drawLimits = true;

    public final RigControlValue minimumValue = new RigControlValue();
    public final RigControlValue maximumValue = new RigControlValue();
    public boolean shapeVisible = true;
    public RigControlVisibility shapeVisibility = RigControlVisibility.USER_DEFINED;
    /** Which shape of the rig's shape library is drawn for it. */
    public String shapeName = DEFAULT_SHAPE;
    /** ARGB. */
    public int shapeColor = 0xFFFF0000;
    /** A control the editor made for a moment (to drag a bone or a pin by), which is never saved. */
    public boolean transientControl;
    /** For an integer control, the enum its numbers are names of: a binary class name, or empty. */
    public String controlEnum = "";
    /** Spaces offered for switching, besides the parents it already has. */
    public final List<Space> availableSpaces = new ArrayList<>();
    /** Parents that are not offered as spaces. */
    public final List<RigElementKey> removedSpaces = new ArrayList<>();
    /** The controls a proxy control drives. */
    public final List<RigElementKey> drivenControls = new ArrayList<>();
    /** Whether it is listed and keyed as part of its parent control. */
    public boolean groupWithParentControl;
    /** Whether it may switch only to {@link #availableSpaces}. */
    public boolean restrictSpaceSwitching;
    /** The numbers of its transform that are shown; empty for all of them. */
    public final List<RigControlTransformChannel> filteredChannels = new ArrayList<>();

    public EulerRotationOrder preferredRotationOrder = EulerRotationOrder.XYZ;
    /** Whether {@link #preferredRotationOrder} is in force; otherwise angles are in the project's own order. */
    public boolean usePreferredRotationOrder;

    public static final String DEFAULT_SHAPE = "Default";

    public RigControlSettings() {
        setupLimitsForType();
    }

    public RigControlSettings(RigControlType type) {
        this.controlType = type;
        minimumValue.setIdentity(type);
        maximumValue.setIdentity(type);
        setupLimitsForType();
    }

    /** The order this control's Euler angles are in. */
    public EulerRotationOrder rotationOrder() {
        return usePreferredRotationOrder ? preferredRotationOrder : EulerRotationOrder.XYZ;
    }

    /** Sizes {@link #limitEnabled} for the control's kind, keeping what was set on the components that remain. */
    public void setupLimitsForType() {
        int count = controlType.limitCount();
        if (limitEnabled.length == count) {
            return;
        }
        RigControlLimit[] resized = new RigControlLimit[count];
        for (int i = 0; i < count; i++) {
            resized[i] = i < limitEnabled.length ? limitEnabled[i] : new RigControlLimit();
        }
        limitEnabled = resized;
    }

    public boolean isAnimatable() {
        return animationType.isAnimatable();
    }

    /** A channel has no shape, and neither has a bool. */
    public boolean supportsShape() {
        return animationType != RigControlAnimationType.ANIMATION_CHANNEL && controlType != RigControlType.BOOL;
    }

    public boolean isVisible() {
        return supportsShape() && shapeVisible;
    }

    public boolean isSelectable() {
        return (animationType == RigControlAnimationType.ANIMATION_CONTROL
                        || animationType == RigControlAnimationType.PROXY_CONTROL)
                && isVisible();
    }

    public boolean shouldBeGrouped() {
        return isAnimatable() && groupWithParentControl;
    }

    public RigControlSettings copy() {
        RigControlSettings copy = new RigControlSettings();
        copy.set(this);
        return copy;
    }

    public RigControlSettings set(RigControlSettings other) {
        animationType = other.animationType;
        controlType = other.controlType;
        displayName = other.displayName;
        primaryAxis = other.primaryAxis;
        if (other == this) {
            return this;
        }
        // its own limits, kept when there are as many: settings handed from node to node are copied often
        if (limitEnabled.length != other.limitEnabled.length) {
            limitEnabled = new RigControlLimit[other.limitEnabled.length];
            for (int i = 0; i < limitEnabled.length; i++) {
                limitEnabled[i] = new RigControlLimit();
            }
        }
        for (int i = 0; i < limitEnabled.length; i++) {
            limitEnabled[i].set(other.limitEnabled[i].minimum, other.limitEnabled[i].maximum);
        }
        drawLimits = other.drawLimits;
        minimumValue.set(other.minimumValue);
        maximumValue.set(other.maximumValue);
        shapeVisible = other.shapeVisible;
        shapeVisibility = other.shapeVisibility;
        shapeName = other.shapeName;
        shapeColor = other.shapeColor;
        transientControl = other.transientControl;
        controlEnum = other.controlEnum;
        availableSpaces.clear();
        availableSpaces.addAll(other.availableSpaces);
        removedSpaces.clear();
        removedSpaces.addAll(other.removedSpaces);
        drivenControls.clear();
        drivenControls.addAll(other.drivenControls);
        groupWithParentControl = other.groupWithParentControl;
        restrictSpaceSwitching = other.restrictSpaceSwitching;
        filteredChannels.clear();
        filteredChannels.addAll(other.filteredChannels);
        preferredRotationOrder = other.preferredRotationOrder;
        usePreferredRotationOrder = other.usePreferredRotationOrder;
        return this;
    }

    public boolean sameAs(RigControlSettings other) {
        if (animationType != other.animationType
                || controlType != other.controlType
                || !displayName.equals(other.displayName)
                || primaryAxis != other.primaryAxis
                || drawLimits != other.drawLimits
                || shapeVisible != other.shapeVisible
                || shapeVisibility != other.shapeVisibility
                || !shapeName.equals(other.shapeName)
                || shapeColor != other.shapeColor
                || transientControl != other.transientControl
                || !controlEnum.equals(other.controlEnum)
                || groupWithParentControl != other.groupWithParentControl
                || restrictSpaceSwitching != other.restrictSpaceSwitching
                || preferredRotationOrder != other.preferredRotationOrder
                || usePreferredRotationOrder != other.usePreferredRotationOrder
                || limitEnabled.length != other.limitEnabled.length
                || !availableSpaces.equals(other.availableSpaces)
                || !removedSpaces.equals(other.removedSpaces)
                || !drivenControls.equals(other.drivenControls)
                || !filteredChannels.equals(other.filteredChannels)) {
            return false;
        }
        for (int i = 0; i < limitEnabled.length; i++) {
            if (limitEnabled[i].minimum != other.limitEnabled[i].minimum
                    || limitEnabled[i].maximum != other.limitEnabled[i].maximum) {
                return false;
            }
        }
        return java.util.Arrays.equals(minimumValue.values, other.minimumValue.values)
                && java.util.Arrays.equals(maximumValue.values, other.maximumValue.values);
    }
}
