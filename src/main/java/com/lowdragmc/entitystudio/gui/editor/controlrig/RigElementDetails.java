package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.RigShapeLibrary;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAnimationType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAxis;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadoutConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.resources.language.I18n;
import org.joml.Vector3f;

/**
 * What the rig editor's Details pane shows for an element of the rig: its name, what it hangs from and where it
 * rests, and for a control everything that makes it the control it is.
 *
 * <p>Every row reads the element afresh by its key (an undo makes the rig's elements anew), has a tip, and writes
 * through the document as one of the rig's own edits. Rows that follow one another on the same thing are one undo.
 */
final class RigElementDetails {

    private RigElementDetails() {}

    private static final String KEY = RigDetails.KEY;
    private static final String EDIT = RigDetails.EDIT + "element";

    private static final String[] AXES = {"x", "y", "z"};

    /** The rows for an element; nothing for a key the rig has no element of. */
    static IConfigurable of(ControlRigEditorView host, RigElementKey key) {
        RigHierarchy h = host.document().asset().hierarchy();
        return IConfigurable.create(group -> {
            RigElement element = h.find(key);
            if (element == null) {
                RigElement running = host.document().hierarchy().find(key);
                if (running != null) {
                    group.addConfigurator(notAuthored(running));
                }
                return;
            }
            group.addConfigurator(identity(host, key, element));
            if (element instanceof RigControlElement control) {
                group.addConfigurator(control(host, key, control));
                if (!control.isAnimationChannel()) {
                    group.addConfigurator(RigTransformRows.group(
                            KEY + "control.offset",
                            () -> control(
                                    h,
                                    key,
                                    c -> h.getControlOffsetTransform(c, RigTransformType.INITIAL_LOCAL, new Trs()),
                                    new Trs()),
                            value -> edit(
                                    host,
                                    key,
                                    "offset",
                                    h,
                                    c -> h.setControlOffsetTransform(c, RigTransformType.INITIAL_LOCAL, value, true)),
                            true));
                }
                Configurator value = initialValue(host, key, control.settings().controlType);
                if (value != null) {
                    group.addConfigurator(value);
                }
                if (control.settings().controlType.limitCount() > 0) {
                    group.addConfigurator(limits(host, key, control.settings().controlType));
                }
                if (control.settings().supportsShape()) {
                    group.addConfigurator(shape(host, key));
                }
                if (!control.isAnimationChannel()) {
                    group.addConfigurator(spaces(host, key));
                }
                if (control.settings().animationType == RigControlAnimationType.PROXY_CONTROL) {
                    group.addConfigurator(driven(host, key));
                }
            } else if (element instanceof RigTransformElement) {
                group.addConfigurator(RigTransformRows.group(
                        KEY + "element.initial",
                        () -> transform(h, key, t -> h.getInitialLocalTransform(t, new Trs()), new Trs()),
                        value -> host.edit(EDIT, key + ":initial", () -> {
                            if (h.find(key) instanceof RigTransformElement transform) {
                                h.setInitialLocalTransform(transform, value, true);
                                h.setLocalTransform(transform, value, true);
                            }
                        }),
                        true));
            } else if (element instanceof RigCurveElement) {
                ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "curve", false);
                rows.addConfigurator(RigDetails.tipped(
                        new NumberConfigurator(
                                        KEY + "curve.value",
                                        () -> h.find(key) instanceof RigCurveElement curve
                                                ? h.getCurveValue(curve)
                                                : 0f,
                                        value -> host.edit(EDIT, key + ":curve", () -> {
                                            if (h.find(key) instanceof RigCurveElement curve) {
                                                h.setCurveValue(curve, value.floatValue());
                                            }
                                        }),
                                        0f,
                                        true)
                                .setType(ConfigNumber.Type.FLOAT),
                        "curve.value"));
                group.addConfigurator(rows);
            }
        });
    }

    // --------------------------------------------------------------------------------------------- reading now

    private static <T> T transform(RigHierarchy h, RigElementKey key, Function<RigTransformElement, T> read, T none) {
        return h.find(key) instanceof RigTransformElement transform ? read.apply(transform) : none;
    }

    private static <T> T control(RigHierarchy h, RigElementKey key, Function<RigControlElement, T> read, T none) {
        return h.find(key) instanceof RigControlElement control ? read.apply(control) : none;
    }

    /** One edit of a control, for as long as the same thing of it is being changed. */
    private static void edit(
            ControlRigEditorView host,
            RigElementKey key,
            String what,
            RigHierarchy h,
            Consumer<RigControlElement> change) {
        host.edit(EDIT, key + ":" + what, () -> {
            if (h.find(key) instanceof RigControlElement control) {
                change.accept(control);
            }
        });
    }

    /** Changes a control's settings: a copy changed and put in the old one's place, as the hierarchy wants them. */
    private static void settings(
            ControlRigEditorView host, RigElementKey key, String what, Consumer<RigControlSettings> change) {
        RigHierarchy h = host.document().asset().hierarchy();
        edit(host, key, what, h, control -> {
            RigControlSettings changed = control.settings().copy();
            change.accept(changed);
            h.setControlSettings(control, changed);
        });
    }

    private static <T> T setting(
            ControlRigEditorView host, RigElementKey key, Function<RigControlSettings, T> read, T none) {
        return control(host.document().asset().hierarchy(), key, c -> read.apply(c.settings()), none);
    }

    // ---------------------------------------------------------------------------------------------- every element

    /**
     * An element the rig has only while it runs: a bone it took from the model it is on, or something its
     * construction made. Shown and not changed, since there is nothing of it in the rig to change.
     */
    private static Configurator notAuthored(RigElement element) {
        ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "element", false);
        rows.addConfigurator(
                RigDetails.tipped(new ReadoutConfigurator(KEY + "element.name", element::name), "element.name"));
        rows.addConfigurator(RigDetails.tipped(
                new ReadoutConfigurator(KEY + "element.kind", () -> I18n.get(RigElements.typeKey(element.type()))),
                "element.kind"));
        rows.addConfigurator(RigDetails.tipped(
                new ReadoutConfigurator(
                        KEY + "element.origin",
                        () -> I18n.get(KEY
                                + (element.isProcedural() ? "element.origin.construction" : "element.origin.model"))),
                "element.origin"));
        return rows;
    }

    private static Configurator identity(ControlRigEditorView host, RigElementKey key, RigElement element) {
        RigHierarchy h = host.document().asset().hierarchy();
        ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "element", false);
        rows.addConfigurator(RigDetails.tipped(
                CommitTextRow.row(KEY + "element.name", key::name, name -> {
                    RigElementKey[] renamed = {key};
                    host.edit(RigDetails.EDIT + "rename_element", null, () -> {
                        RigElement now = h.find(key);
                        if (now != null) {
                            renamed[0] = host.document().renameElement(now, name);
                        }
                    });
                    if (!renamed[0].equals(key)) {
                        // the rows here read the element by the key it had
                        host.inspectLater(() -> host.selectElement(renamed[0], null));
                    }
                }),
                "element.name"));
        rows.addConfigurator(RigDetails.tipped(
                new ReadoutConfigurator(KEY + "element.kind", () -> I18n.get(RigElements.typeKey(key.type()))),
                "element.kind"));
        boolean channel = element instanceof RigControlElement control && control.isAnimationChannel();
        if (element instanceof RigTransformElement) {
            rows.addConfigurator(RigDetails.tipped(
                    new RigElementRefConfigurator(
                                    KEY + "element.parent",
                                    () -> transform(
                                            h,
                                            key,
                                            t -> t.firstParent() == null
                                                    ? RigElementKey.NONE
                                                    : t.firstParent().key(),
                                            RigElementKey.NONE),
                                    parent -> host.edit(RigDetails.EDIT + "move_element", null, () -> {
                                        if (h.find(key) instanceof RigTransformElement child) {
                                            h.controller()
                                                    .setParent(
                                                            child,
                                                            parent.isValid() ? h.findTransform(parent) : null,
                                                            true);
                                        }
                                    }),
                                    () -> h)
                            // not itself, nothing under it, and for a channel only a control
                            .accepting(candidate -> candidate instanceof RigTransformElement other
                                    && !candidate.key().equals(key)
                                    && !(h.find(key) instanceof RigTransformElement self && h.isParentedTo(other, self))
                                    && !(other instanceof RigControlElement c && c.isAnimationChannel())
                                    && (!channel || other instanceof RigControlElement)),
                    "element.parent"));
        }
        return rows;
    }

    // -------------------------------------------------------------------------------------------------- a control

    private static Configurator control(ControlRigEditorView host, RigElementKey key, RigControlElement control) {
        ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "control", false);
        rows.addConfigurator(RigDetails.tipped(
                new SelectorConfigurator<>(
                        KEY + "control.type",
                        () -> setting(host, key, s -> s.controlType, RigControlType.EULER_TRANSFORM),
                        type -> {
                            if (type == setting(host, key, s -> s.controlType, type)) {
                                return;
                            }
                            settings(host, key, "type", s -> {
                                s.controlType = type;
                                s.setupLimitsForType();
                                s.minimumValue.setIdentity(type);
                                s.maximumValue.setIdentity(type);
                            });
                            // other rows for another kind of value
                            host.inspectLater(() -> host.selectElement(key, null));
                        },
                        RigControlType.EULER_TRANSFORM,
                        true,
                        List.of(RigControlType.values()),
                        type -> KEY + "control.type." + type.name().toLowerCase(Locale.ROOT)),
                "control.type"));
        if (control.isAnimationChannel()) {
            rows.addConfigurator(RigDetails.tipped(
                    new ReadoutConfigurator(
                            KEY + "control.animation_type",
                            () -> I18n.get(KEY + "control.animation_type.animation_channel")),
                    "control.animation_type"));
        } else {
            rows.addConfigurator(RigDetails.tipped(
                    new SelectorConfigurator<>(
                            KEY + "control.animation_type",
                            () -> setting(host, key, s -> s.animationType, RigControlAnimationType.ANIMATION_CONTROL),
                            type -> {
                                if (type == setting(host, key, s -> s.animationType, type)) {
                                    return;
                                }
                                settings(host, key, "animation_type", s -> s.animationType = type);
                                host.inspectLater(() -> host.selectElement(key, null));
                            },
                            RigControlAnimationType.ANIMATION_CONTROL,
                            true,
                            // a channel is made as one, under a control: not something a control is turned into
                            List.of(
                                    RigControlAnimationType.ANIMATION_CONTROL,
                                    RigControlAnimationType.PROXY_CONTROL,
                                    RigControlAnimationType.VISUAL_CUE),
                            type -> KEY + "control.animation_type."
                                    + type.name().toLowerCase(Locale.ROOT)),
                    "control.animation_type"));
        }
        rows.addConfigurator(RigDetails.tipped(
                CommitTextRow.row(
                        KEY + "control.display_name",
                        () -> setting(host, key, s -> s.displayName, ""),
                        name -> settings(host, key, "display_name", s -> s.displayName = name)),
                "control.display_name"));
        RigControlType type = control.settings().controlType;
        if (type == RigControlType.FLOAT
                || type == RigControlType.INTEGER
                || type == RigControlType.VECTOR2D
                || type == RigControlType.SCALE_FLOAT) {
            rows.addConfigurator(RigDetails.tipped(
                    new SelectorConfigurator<>(
                            KEY + "control.primary_axis",
                            () -> setting(host, key, s -> s.primaryAxis, RigControlAxis.X),
                            axis -> settings(host, key, "primary_axis", s -> s.primaryAxis = axis),
                            RigControlAxis.X,
                            true,
                            List.of(RigControlAxis.values()),
                            Enum::name),
                    "control.primary_axis"));
        }
        if (type.hasRotation()) {
            rows.addConfigurator(RigDetails.tipped(
                    new BooleanConfigurator(
                            KEY + "control.use_rotation_order",
                            () -> setting(host, key, s -> s.usePreferredRotationOrder, false),
                            on -> settings(host, key, "use_rotation_order", s -> s.usePreferredRotationOrder = on),
                            false,
                            true),
                    "control.use_rotation_order"));
            rows.addConfigurator(RigDetails.tipped(
                    new SelectorConfigurator<>(
                            KEY + "control.rotation_order",
                            () -> setting(host, key, s -> s.preferredRotationOrder, EulerRotationOrder.XYZ),
                            order -> settings(host, key, "rotation_order", s -> s.preferredRotationOrder = order),
                            EulerRotationOrder.XYZ,
                            true,
                            List.of(EulerRotationOrder.values()),
                            Enum::name),
                    "control.rotation_order"));
        }
        if (!control.isAnimationChannel()) {
            rows.addConfigurator(RigDetails.tipped(
                    new BooleanConfigurator(
                            KEY + "control.group_with_parent",
                            () -> setting(host, key, s -> s.groupWithParentControl, false),
                            on -> settings(host, key, "group_with_parent", s -> s.groupWithParentControl = on),
                            false,
                            true),
                    "control.group_with_parent"));
        }
        return rows;
    }

    // ---------------------------------------------------------------------------------------------- initial value

    /** What the control's value starts at, typed as its kind is. Null for nothing to type. */
    private static Configurator initialValue(ControlRigEditorView host, RigElementKey key, RigControlType type) {
        RigHierarchy h = host.document().asset().hierarchy();
        String name = KEY + "control.initial_value";
        Function<Integer, Float> get = index -> control(
                h,
                key,
                c -> h.getControlValue(c, RigControlValueType.INITIAL, new RigControlValue()).values[index],
                0f);
        ValueWriter set = (index, value) -> edit(host, key, "initial_value", h, control -> {
            RigControlValue now = h.getControlValue(control, RigControlValueType.INITIAL, new RigControlValue());
            now.values[index] = value;
            syncRotation(now, control.settings());
            h.setControlValue(control, now, RigControlValueType.INITIAL);
            h.setControlValue(control, now, RigControlValueType.CURRENT);
        });
        if (type == RigControlType.BOOL) {
            return RigDetails.tipped(
                    new BooleanConfigurator(
                            name, () -> get.apply(0) != 0f, on -> set.write(0, on ? 1f : 0f), false, true),
                    "control.initial_value");
        }
        ConfiguratorGroup rows = new ConfiguratorGroup(name, false);
        rows.setTips(name + ".tips");
        components(rows, type, get, set);
        return rows;
    }

    private interface ValueWriter {
        void write(int index, float value);
    }

    /**
     * The two kinds that keep a quaternion keep it beside their three angles, which are for showing: an angle typed
     * is made the quaternion here.
     */
    private static void syncRotation(RigControlValue value, RigControlSettings settings) {
        RigControlType type = settings.controlType;
        if (type == RigControlType.TRANSFORM || type == RigControlType.TRANSFORM_NO_SCALE) {
            settings.rotationOrder()
                    .toQuaternion(new Vector3f(value.values[3], value.values[4], value.values[5]), value.rotation);
        }
    }

    /** The numbers of a value of a kind, as rows: one number, or a vector for each three of them. */
    private static void components(
            ConfiguratorGroup rows, RigControlType type, Function<Integer, Float> get, ValueWriter set) {
        int count = type.limitCount();
        if (count == 1) {
            rows.addConfigurator(RigDetails.tipped(
                    new NumberConfigurator(
                                    KEY + "control.component.value",
                                    () -> get.apply(0),
                                    value -> set.write(0, value.floatValue()),
                                    0f,
                                    true)
                            .setType(
                                    type == RigControlType.INTEGER
                                            ? ConfigNumber.Type.INTEGER
                                            : ConfigNumber.Type.FLOAT),
                    "control.component.value"));
            return;
        }
        if (count == 2) {
            for (int i = 0; i < 2; i++) {
                int index = i;
                rows.addConfigurator(RigDetails.tipped(
                        new NumberConfigurator(
                                        KEY + "control.component." + AXES[i],
                                        () -> get.apply(index),
                                        value -> set.write(index, value.floatValue()),
                                        0f,
                                        true)
                                .setType(ConfigNumber.Type.FLOAT),
                        "control.component." + AXES[i]));
            }
            return;
        }
        @SuppressWarnings("unchecked")
        var vector = (IConfiguratorAccessor<Vector3f>) ConfiguratorAccessors.findByType(Vector3f.class);
        for (int at = 0; at < count; at += 3) {
            int first = at;
            String which = partOf(type, at);
            Configurator row = vector.create(
                    "es.control_rig.transform." + which,
                    () -> new Vector3f(get.apply(first), get.apply(first + 1), get.apply(first + 2)),
                    value -> {
                        for (int axis = 0; axis < 3; axis++) {
                            if (value.get(axis) != get.apply(first + axis)) {
                                set.write(first + axis, value.get(axis));
                            }
                        }
                    },
                    true,
                    null,
                    null);
            row.setTips("es.control_rig.transform." + which + ".tips");
            rows.addConfigurator(ConfiguratorLayouts.shrinkLabel(row));
        }
    }

    /** Which part of a value the three numbers from {@code at} are. */
    private static String partOf(RigControlType type, int at) {
        if (type == RigControlType.SCALE) {
            return "scale";
        }
        if (type == RigControlType.ROTATOR) {
            return "rotation";
        }
        return at == 0 ? "location" : at == 3 ? "rotation" : "scale";
    }

    // ----------------------------------------------------------------------------------------------------- limits

    private static Configurator limits(ControlRigEditorView host, RigElementKey key, RigControlType type) {
        ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "control.limits", true);
        rows.setTips(KEY + "control.limits.tips");
        rows.addConfigurator(RigDetails.tipped(
                new BooleanConfigurator(
                        KEY + "control.draw_limits",
                        () -> setting(host, key, s -> s.drawLimits, true),
                        on -> settings(host, key, "draw_limits", s -> s.drawLimits = on),
                        true,
                        true),
                "control.draw_limits"));
        int count = type.limitCount();
        for (int i = 0; i < count; i++) {
            int index = i;
            String label = count == 1
                    ? I18n.get(KEY + "control.component.value")
                    : count <= 3 && type != RigControlType.VECTOR2D
                            ? I18n.get("es.control_rig.transform." + partOf(type, 0)) + " "
                                    + AXES[i].toUpperCase(Locale.ROOT)
                            : count == 2
                                    ? AXES[i].toUpperCase(Locale.ROOT)
                                    : I18n.get("es.control_rig.transform." + partOf(type, i - i % 3)) + " "
                                            + AXES[i % 3].toUpperCase(Locale.ROOT);
            ConfiguratorGroup one = new ConfiguratorGroup(label, true);
            one.addConfigurator(RigDetails.tipped(
                    new BooleanConfigurator(
                            KEY + "control.limit.min_on",
                            () -> setting(
                                    host,
                                    key,
                                    s -> index < s.limitEnabled.length && s.limitEnabled[index].minimum,
                                    false),
                            on -> settings(host, key, "limit", s -> {
                                if (index < s.limitEnabled.length) {
                                    s.limitEnabled[index].minimum = on;
                                }
                            }),
                            false,
                            true),
                    "control.limit.min_on"));
            one.addConfigurator(RigDetails.tipped(
                    new NumberConfigurator(
                                    KEY + "control.limit.min",
                                    () -> setting(host, key, s -> s.minimumValue.values[index], 0f),
                                    value -> settings(
                                            host, key, "limit", s -> s.minimumValue.values[index] = value.floatValue()),
                                    0f,
                                    true)
                            .setType(ConfigNumber.Type.FLOAT),
                    "control.limit.min"));
            one.addConfigurator(RigDetails.tipped(
                    new BooleanConfigurator(
                            KEY + "control.limit.max_on",
                            () -> setting(
                                    host,
                                    key,
                                    s -> index < s.limitEnabled.length && s.limitEnabled[index].maximum,
                                    false),
                            on -> settings(host, key, "limit", s -> {
                                if (index < s.limitEnabled.length) {
                                    s.limitEnabled[index].maximum = on;
                                }
                            }),
                            false,
                            true),
                    "control.limit.max_on"));
            one.addConfigurator(RigDetails.tipped(
                    new NumberConfigurator(
                                    KEY + "control.limit.max",
                                    () -> setting(host, key, s -> s.maximumValue.values[index], 0f),
                                    value -> settings(
                                            host, key, "limit", s -> s.maximumValue.values[index] = value.floatValue()),
                                    0f,
                                    true)
                            .setType(ConfigNumber.Type.FLOAT),
                    "control.limit.max"));
            rows.addConfigurator(one);
        }
        return rows;
    }

    // ------------------------------------------------------------------------------------------------------ shape

    private static Configurator shape(ControlRigEditorView host, RigElementKey key) {
        RigHierarchy h = host.document().asset().hierarchy();
        ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "control.shape", false);
        rows.setTips(KEY + "control.shape.tips");
        rows.addConfigurator(RigDetails.tipped(
                new BooleanConfigurator(
                        KEY + "control.shape.visible",
                        () -> setting(host, key, s -> s.shapeVisible, true),
                        on -> settings(host, key, "shape_visible", s -> s.shapeVisible = on),
                        true,
                        true),
                "control.shape.visible"));
        List<String> names = new ArrayList<>(RigShapeLibrary.names());
        String current = setting(host, key, s -> s.shapeName, RigControlSettings.DEFAULT_SHAPE);
        if (!names.contains(current)) {
            // one whose mod is not here: still shown, so the row says what the control wants
            names.add(current);
        }
        rows.addConfigurator(RigDetails.tipped(
                new SelectorConfigurator<>(
                        KEY + "control.shape.name",
                        () -> setting(host, key, s -> s.shapeName, RigControlSettings.DEFAULT_SHAPE),
                        name -> settings(host, key, "shape_name", s -> s.shapeName = name),
                        RigControlSettings.DEFAULT_SHAPE,
                        true,
                        names,
                        name -> name),
                "control.shape.name"));
        rows.addConfigurator(RigDetails.tipped(
                new ColorConfigurator(
                        KEY + "control.shape.color",
                        () -> setting(host, key, s -> s.shapeColor, 0xFFFF0000),
                        color -> settings(host, key, "shape_color", s -> s.shapeColor = color),
                        0xFFFF0000,
                        true),
                "control.shape.color"));
        rows.addConfigurator(RigTransformRows.group(
                KEY + "control.shape.transform",
                () -> control(
                        h,
                        key,
                        c -> h.getControlShapeTransform(c, RigTransformType.INITIAL_LOCAL, new Trs()),
                        new Trs()),
                value -> edit(
                        host,
                        key,
                        "shape_transform",
                        h,
                        c -> h.setControlShapeTransform(c, RigTransformType.INITIAL_LOCAL, value)),
                true));
        return rows;
    }

    // ----------------------------------------------------------------------------------------------------- spaces

    private static Configurator spaces(ControlRigEditorView host, RigElementKey key) {
        RigHierarchy h = host.document().asset().hierarchy();
        ConfiguratorGroup rows = new ConfiguratorGroup(KEY + "control.spaces", true);
        rows.setTips(KEY + "control.spaces.tips");
        rows.addConfigurator(RigDetails.tipped(
                new BooleanConfigurator(
                        KEY + "control.restrict_spaces",
                        () -> setting(host, key, s -> s.restrictSpaceSwitching, false),
                        on -> settings(host, key, "restrict_spaces", s -> s.restrictSpaceSwitching = on),
                        false,
                        true),
                "control.restrict_spaces"));
        ArrayConfiguratorGroup<RigControlSettings.Space> list = new ArrayConfiguratorGroup<>(
                KEY + "control.spaces.list",
                false,
                () -> setting(host, key, s -> s.availableSpaces, List.of()),
                (get, set) -> {
                    ConfiguratorGroup row =
                            new ConfiguratorGroup(get.get().key().name(), false);
                    row.addConfigurator(RigDetails.tipped(
                            new RigElementRefConfigurator(
                                            KEY + "control.space.element",
                                            () -> get.get().key(),
                                            picked -> set.accept(new RigControlSettings.Space(
                                                    picked, get.get().label())),
                                            () -> h)
                                    .accepting(candidate -> candidate instanceof RigTransformElement
                                            && !candidate.key().equals(key)),
                            "control.space.element"));
                    row.addConfigurator(RigDetails.tipped(
                            new StringConfigurator(
                                    KEY + "control.space.label",
                                    () -> get.get().label(),
                                    label -> set.accept(new RigControlSettings.Space(
                                            get.get().key(), label)),
                                    "",
                                    true),
                            "control.space.label"));
                    return row;
                },
                true);
        list.setAddDefault(() -> new RigControlSettings.Space(RigElementKey.NONE, ""));
        list.setCanAdd(true);
        list.setCanRemove(row -> true);
        list.setCanReorder(true);
        // written back, or a row added here is gone on the next tick: the list is read again every tick
        list.setOnUpdate(changed -> {
            List<RigControlSettings.Space> copy = List.copyOf(changed);
            settings(host, key, "spaces", s -> {
                s.availableSpaces.clear();
                s.availableSpaces.addAll(copy);
            });
        });
        list.setTips(KEY + "control.spaces.list.tips");
        rows.addConfigurator(list);
        return rows;
    }

    /** The controls a proxy control stands for. */
    private static Configurator driven(ControlRigEditorView host, RigElementKey key) {
        RigHierarchy h = host.document().asset().hierarchy();
        ArrayConfiguratorGroup<RigElementKey> list = new ArrayConfiguratorGroup<>(
                KEY + "control.driven",
                false,
                () -> setting(host, key, s -> s.drivenControls, List.of()),
                (get, set) -> RigDetails.tipped(
                        new RigElementRefConfigurator(KEY + "control.driven.control", get, set, () -> h)
                                .accepting(candidate -> candidate.type() == RigElementType.CONTROL
                                        && !candidate.key().equals(key)),
                        "control.driven.control"),
                true);
        list.setAddDefault(() -> RigElementKey.NONE);
        list.setCanAdd(true);
        list.setCanRemove(row -> true);
        list.setCanReorder(true);
        list.setOnUpdate(changed -> {
            List<RigElementKey> copy = List.copyOf(changed);
            edit(host, key, "driven", h, control -> h.setControlDrivenControls(control, copy));
        });
        list.setTips(KEY + "control.driven.tips");
        return list;
    }
}
