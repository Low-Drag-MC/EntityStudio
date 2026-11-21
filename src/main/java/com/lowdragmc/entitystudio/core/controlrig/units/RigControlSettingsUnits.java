package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigNameSets;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAnimationType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAxis;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlLimit;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlTransformChannel;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlVisibility;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigFamilies;

/**
 * What a control is to be like, put together to hand to the node that makes it: its kind, what it is called, its
 * shape, its limits. Each node here takes settings, changes one thing about them and gives them on, so a control is
 * described by as many of them in a row as it has things to say; settings nothing is wired to are those of a plain
 * transform control.
 *
 * @implNote Unreal's {@code FRigUnit_HierarchyAddControl*_Settings} structs, which are pins of its Spawn Control
 *     nodes and are filled in there. A pin here is one value, so the parts of those structs are nodes.
 */
public final class RigControlSettingsUnits {

    private RigControlSettingsUnits() {}

    private static final String CATEGORY = "Controls|Settings";

    public static final String LIMITS = "control.settings.limits";

    /**
     * The settings of a control of a kind.
     *
     * @param controlType   what kind of value the control holds
     * @param displayName   what it is called where controls are listed; nothing for its own name
     * @param animationType whether it is a control to set and key, one that drives others, or only something to look
     *                      at
     * @param primaryAxis   for a control that is a number, the way it slides when it is dragged; for one that is two,
     *                      the way it does not
     */
    @RigUnit(
            id = "control.settings.make",
            name = "Make Control Settings",
            category = CATEGORY,
            keywords = "kind,type,spawn",
            pure = true)
    public static void make(
            @RigUnit.Pin(value = "EULER_TRANSFORM") RigControlType controlType,
            String displayName,
            @RigUnit.Pin(value = "ANIMATION_CONTROL") RigControlAnimationType animationType,
            RigControlAxis primaryAxis,
            @RigUnit.Out RigControlSettings settings) {
        settings.set(BLANK);
        setKind(settings, controlType);
        settings.displayName = displayName;
        settings.animationType = animationType;
        settings.primaryAxis = primaryAxis;
    }

    /** Read and never written: what settings start as. */
    private static final RigControlSettings BLANK = new RigControlSettings();

    /** Makes settings those of a kind, with no limits and nothing for the least and most. */
    static void setKind(RigControlSettings settings, RigControlType type) {
        settings.controlType = type;
        settings.minimumValue.setIdentity(type);
        settings.maximumValue.setIdentity(type);
        settings.setupLimitsForType();
        for (RigControlLimit limit : settings.limitEnabled) {
            limit.set(false, false);
        }
    }

    /**
     * How the control is drawn.
     *
     * @param visible whether its shape is shown
     * @param name    which shape of the rig's shapes is drawn for it
     * @param color   the colour it is drawn in
     */
    @RigUnit(
            id = "control.settings.shape",
            name = "Set Shape",
            category = CATEGORY,
            keywords = "gizmo,draw",
            pure = true)
    public static void shape(
            RigControlSettings settings,
            @RigUnit.Pin(value = "true") boolean visible,
            @RigUnit.Pin(value = RigControlSettings.DEFAULT_SHAPE, choices = RigNameSets.SHAPE) String name,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Out RigControlSettings result) {
        result.set(settings);
        result.shapeVisible = visible;
        result.shapeName = name;
        result.shapeColor = color.argb();
    }

    /**
     * Makes the control one that drives others: selecting it selects them, and it is they that are keyed.
     *
     * @param drivenControls  the controls it drives
     * @param shapeVisibility when its shape is shown
     */
    @RigUnit(id = "control.settings.proxy", name = "Set Proxy", category = CATEGORY, keywords = "driven", pure = true)
    public static void proxy(
            RigControlSettings settings,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray drivenControls,
            @RigUnit.Pin(value = "BASED_ON_SELECTION") RigControlVisibility shapeVisibility,
            @RigUnit.Out RigControlSettings result) {
        result.set(settings);
        result.animationType = RigControlAnimationType.PROXY_CONTROL;
        result.shapeVisibility = shapeVisibility;
        result.drivenControls.clear();
        for (int i = 0, n = drivenControls.size(); i < n; i++) {
            result.drivenControls.add(drivenControls.get(i));
        }
    }

    /**
     * Whether one of the numbers of the control's value is kept above its least and below its most. The numbers are
     * counted as the value has them: a transform's place, then its angles, then its size.
     *
     * @param component which number, counted from zero
     * @param minimum   whether it is kept above its least
     * @param maximum   whether it is kept below its most
     */
    @RigUnit(
            id = "control.settings.limit_enabled",
            name = "Set Limit Enabled",
            category = CATEGORY,
            keywords = "clamp,range,axis",
            pure = true)
    public static void limitEnabled(
            RigControlSettings settings,
            int component,
            boolean minimum,
            boolean maximum,
            @RigUnit.Out RigControlSettings result) {
        result.set(settings);
        if (component >= 0 && component < result.limitEnabled.length) {
            result.limitEnabled[component].set(minimum, maximum);
        }
    }

    /**
     * Which of the numbers of a transform are shown and keyed; none for all of them.
     *
     * @param channels the numbers to show
     */
    @RigUnit(
            id = "control.settings.filtered_channels",
            name = "Set Filtered Channels",
            category = CATEGORY,
            keywords = "show,hide,translation,rotation,scale",
            pure = true)
    public static void filteredChannels(
            RigControlSettings settings,
            @RigUnit.Pin(elements = RigControlTransformChannel.class) RigArray channels,
            @RigUnit.Out RigControlSettings result) {
        result.set(settings);
        result.filteredChannels.clear();
        RigControlTransformChannel[] all = RigControlTransformChannel.values();
        for (int i = 0, n = channels.size(); i < n; i++) {
            RigControlTransformChannel channel = all[channels.getInt(i)];
            if (!result.filteredChannels.contains(channel)) {
                result.filteredChannels.add(channel);
            }
        }
    }

    /**
     * The order the control's three angles are turned in, in place of x then y then z.
     *
     * @param order which turn is made first, second and third
     */
    @RigUnit(
            id = "control.settings.rotation_order",
            name = "Set Rotation Order",
            category = CATEGORY,
            keywords = "euler,angles",
            pure = true)
    public static void rotationOrder(
            RigControlSettings settings, EulerRotationOrder order, @RigUnit.Out RigControlSettings result) {
        result.set(settings);
        result.usePreferredRotationOrder = true;
        result.preferredRotationOrder = order;
    }

    /**
     * For a control that is a whole number, the enum its numbers are names of, so that it is shown as a list of
     * names.
     *
     * @param controlEnum the enum's class name
     */
    @RigUnit(id = "control.settings.control_enum", name = "Set Control Enum", category = CATEGORY, pure = true)
    public static void controlEnum(
            RigControlSettings settings, String controlEnum, @RigUnit.Out RigControlSettings result) {
        result.set(settings);
        result.controlEnum = controlEnum;
    }

    /** Registers the family. The nodes written as methods are registered by naming this class. */
    public static void register() {
        RigUnits.register(RigFamilies.family(
                LIMITS,
                "Set Limits",
                CATEGORY,
                "The least and the most a control's value may be, and whether it is kept between them. Says so of"
                        + " every number of the value at once; Set Limit Enabled after it says otherwise of one."
                        + " Settings of a kind the least and most are not values of are given on as they are.",
                type -> {
                    RigControlUnits.requireValueType(type, "a control's value");
                    return RigUnitInfo.builder(LIMITS)
                            .keywords("clamp,range,minimum,maximum")
                            .pure()
                            .in("settings", RigControlSettings.TYPE)
                            .in("limitMinimum", RigType.BOOL, "true", false, "whether it is kept above the least")
                            .in("limitMaximum", RigType.BOOL, "true", false, "whether it is kept below the most")
                            .in("minimum", type, "", false, "the least it may be")
                            .in("maximum", type, "", false, "the most it may be")
                            .in("drawLimits", RigType.BOOL, "true", false, "whether the limits are drawn with it")
                            .out("result", RigControlSettings.TYPE)
                            .op((m, a, c) -> {
                                RigControlSettings result = (RigControlSettings) m.o[a[6]];
                                result.set((RigControlSettings) m.o[a[0]]);
                                if (!RigControlUnits.fits(type, result.controlType)) {
                                    return;
                                }
                                RigControlUnits.write(type, result, result.minimumValue, m, a[3]);
                                RigControlUnits.write(type, result, result.maximumValue, m, a[4]);
                                for (RigControlLimit limit : result.limitEnabled) {
                                    limit.set(m.i[a[1]] != 0, m.i[a[2]] != 0);
                                }
                                result.drawLimits = m.i[a[5]] != 0;
                            });
                }));
    }
}
