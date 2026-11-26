package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothConfig;
import com.lowdragmc.entitystudio.core.cloth.ClothWeightedValue;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.joml.Vector3f;

/**
 * The cloth's parameters (doc 72 §5), grouped as they are thought about: mass, material, long-range attachment,
 * collision, how far it may move, environment, animation and the solver. A parameter a layer can vary is one row of Low
 * and High, its tip ending with the one sentence they share. Every change is an undo step and reaches the running preview
 * at once — the few a build bakes in by building it again.
 */
final class ClothParametersPanel extends UIElement {

    private final ClothEditorState state;
    private final ClothEdits edits;
    private final Inspector inspector = new Inspector();
    /** Rows hidden while what they depend on is off, asked each tick */
    private final List<Runnable> conditions = new ArrayList<>();

    ClothParametersPanel(ClothEditorState state, ClothEdits edits) {
        this.state = state;
        this.edits = edits;
        addClass("es-cloth-parameters");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        inspector.layout(l -> l.widthPercent(100).flex(1).minHeight(0));
        addChild(inspector);
        rebuild();
        addEventListener(UIEvents.TICK, e -> conditions.forEach(Runnable::run));
    }

    void rebuild() {
        conditions.clear();
        inspector.inspect(IConfigurable.create(this::build));
    }

    private ClothConfig config() {
        return state.asset().config;
    }

    private void build(ConfiguratorGroup father) {
        ConfiguratorGroup mass = group(father, "mass");
        mass.addConfigurator(choice(
                "mass_mode", ClothConfig.MassMode.class, () -> config().massMode, v -> config().massMode = v, false));
        mass.addConfigurator(when(
                number("uniform_mass", () -> config().uniformMass, v -> config().uniformMass = v, 1e-6f, 1, 1e-5f),
                () -> config().massMode == ClothConfig.MassMode.UNIFORM));
        mass.addConfigurator(when(
                number("total_mass", () -> config().totalMass, v -> config().totalMass = v, 0.001f, 100, 0.05f),
                () -> config().massMode == ClothConfig.MassMode.TOTAL));
        mass.addConfigurator(when(
                number("density", () -> config().density, v -> config().density = v, 0.001f, 10, 0.05f),
                () -> config().massMode == ClothConfig.MassMode.DENSITY));
        mass.addConfigurator(number(
                "min_mass", () -> config().minPerParticleMass, v -> config().minPerParticleMass = v, 1e-6f, 1, 1e-4f));

        ConfiguratorGroup material = group(father, "material");
        material.addConfigurator(weighted("edge_stiffness", config().edgeStiffness, 0, 1, false));
        material.addConfigurator(weighted("bending_stiffness", config().bendingStiffness, 0, 1, false));
        material.addConfigurator(bool(
                "bending_elements", () -> config().useBendingElements, v -> config().useBendingElements = v, true));
        material.addConfigurator(when(
                number("buckling_ratio", () -> config().bucklingRatio, v -> config().bucklingRatio = v, 0, 1, 0.05f),
                () -> config().useBendingElements));
        material.addConfigurator(when(
                weighted("buckling_stiffness", config().bucklingStiffness, 0, 1, false),
                () -> config().useBendingElements));
        material.addConfigurator(when(
                weighted("flatness_ratio", config().flatnessRatio, 0, 1, true), () -> config().useBendingElements));
        material.addConfigurator(weighted("area_stiffness", config().areaStiffness, 0, 1, false));

        ConfiguratorGroup tethers = group(father, "tethers");
        tethers.addConfigurator(weighted("tether_stiffness", config().tetherStiffness, 0, 1, false));
        tethers.addConfigurator(weighted("tether_scale", config().tetherScale, 0.01f, 10, false));
        tethers.addConfigurator(bool(
                "geodesic_tethers", () -> config().useGeodesicTethers, v -> config().useGeodesicTethers = v, true));

        ConfiguratorGroup collision = group(father, "collision");
        collision.addConfigurator(number(
                "collision_thickness",
                () -> config().collisionThickness,
                v -> config().collisionThickness = v,
                0,
                1,
                0.005f));
        collision.addConfigurator(number("friction", () -> config().friction, v -> config().friction = v, 0, 1, 0.05f));
        collision.addConfigurator(bool("ccd", () -> config().useCcd, v -> config().useCcd = v, false));
        // the two kinds of self collision are one or the other, as in UE: the spheres only while the other is off
        collision.addConfigurator(
                bool("self_collision", () -> config().useSelfCollisions, v -> config().useSelfCollisions = v, true));
        collision.addConfigurator(when(
                number(
                        "self_collision_thickness",
                        () -> config().selfCollisionThickness,
                        v -> config().selfCollisionThickness = v,
                        0,
                        1,
                        0.005f),
                () -> config().useSelfCollisions));
        collision.addConfigurator(when(
                number(
                        "self_collision_friction",
                        () -> config().selfCollisionFriction,
                        v -> config().selfCollisionFriction = v,
                        0,
                        1,
                        0.05f),
                () -> config().useSelfCollisions));
        collision.addConfigurator(when(
                bool(
                        "self_intersections",
                        () -> config().useSelfIntersections,
                        v -> config().useSelfIntersections = v,
                        true),
                () -> config().useSelfCollisions));
        collision.addConfigurator(when(
                bool(
                        "self_collision_spheres",
                        () -> config().useSelfCollisionSpheres,
                        v -> config().useSelfCollisionSpheres = v,
                        true),
                () -> !config().useSelfCollisions));
        BooleanSupplier spheres = () -> !config().useSelfCollisions && config().useSelfCollisionSpheres;
        collision.addConfigurator(when(
                number(
                        "self_collision_sphere_radius",
                        () -> config().selfCollisionSphereRadius,
                        v -> config().selfCollisionSphereRadius = v,
                        0,
                        1,
                        0.005f,
                        true),
                spheres));
        collision.addConfigurator(when(
                number(
                        "self_collision_sphere_stiffness",
                        () -> config().selfCollisionSphereStiffness,
                        v -> config().selfCollisionSphereStiffness = v,
                        0,
                        1,
                        0.05f),
                spheres));
        collision.addConfigurator(when(
                number(
                        "self_collision_sphere_spacing",
                        () -> config().selfCollisionSphereRadiusCullMultiplier,
                        v -> config().selfCollisionSphereRadiusCullMultiplier = v,
                        1,
                        10,
                        0.1f,
                        true),
                spheres));

        ConfiguratorGroup distances = group(father, "distances");
        distances.addConfigurator(weighted("max_distance", config().maxDistance, 0, 100, true));
        distances.addConfigurator(weighted("backstop_distance", config().backstopDistance, -100, 100, false));
        distances.addConfigurator(weighted("backstop_radius", config().backstopRadius, 0, 100, false));
        distances.addConfigurator(
                bool("legacy_backstop", () -> config().useLegacyBackstop, v -> config().useLegacyBackstop = v, false));

        ConfiguratorGroup environment = group(father, "environment");
        environment.addConfigurator(number("damping", () -> config().damping, v -> config().damping = v, 0, 1, 0.005f));
        environment.addConfigurator(
                number("local_damping", () -> config().localDamping, v -> config().localDamping = v, 0, 1, 0.005f));
        environment.addConfigurator(weighted("drag", config().drag, 0, 10, false));
        environment.addConfigurator(
                bool("outer_drag_on", () -> config().enableOuterDrag, v -> config().enableOuterDrag = v, false));
        environment.addConfigurator(
                when(weighted("outer_drag", config().outerDrag, 0, 10, false), () -> config().enableOuterDrag));
        environment.addConfigurator(weighted("lift", config().lift, 0, 10, false));
        environment.addConfigurator(
                bool("outer_lift_on", () -> config().enableOuterLift, v -> config().enableOuterLift = v, false));
        environment.addConfigurator(
                when(weighted("outer_lift", config().outerLift, 0, 10, false), () -> config().enableOuterLift));
        environment.addConfigurator(weighted("pressure", config().pressure, -10, 10, false));
        environment.addConfigurator(
                number("gravity_scale", () -> config().gravityScale, v -> config().gravityScale = v, 0, 10, 0.05f));
        environment.addConfigurator(bool(
                "gravity_override", () -> config().useGravityOverride, v -> config().useGravityOverride = v, false));
        environment.addConfigurator(
                when(vector("gravity", config().gravity, -100, 100, 0.1f), () -> config().useGravityOverride));

        ConfiguratorGroup animation = group(father, "animation");
        animation.addConfigurator(weighted("anim_drive_stiffness", config().animDriveStiffness, 0, 1, false));
        animation.addConfigurator(weighted("anim_drive_damping", config().animDriveDamping, 0, 1, false));
        animation.addConfigurator(choice(
                "velocity_space",
                ClothConfig.VelocityScaleSpace.class,
                () -> config().velocityScaleSpace,
                v -> config().velocityScaleSpace = v,
                false));
        animation.addConfigurator(vector("linear_velocity_scale", config().linearVelocityScale, 0, 1, 0.05f));
        animation.addConfigurator(number(
                "angular_velocity_scale",
                () -> config().angularVelocityScale,
                v -> config().angularVelocityScale = v,
                0,
                1,
                0.05f));
        animation.addConfigurator(bool(
                "clamp_linear_velocity",
                () -> config().enableLinearVelocityClamping,
                v -> config().enableLinearVelocityClamping = v,
                false));
        animation.addConfigurator(when(
                vector("max_linear_velocity", config().maxLinearVelocity, 0, 1000, 1),
                () -> config().enableLinearVelocityClamping));
        animation.addConfigurator(bool(
                "clamp_linear_acceleration",
                () -> config().enableLinearAccelerationClamping,
                v -> config().enableLinearAccelerationClamping = v,
                false));
        animation.addConfigurator(when(
                vector("max_linear_acceleration", config().maxLinearAcceleration, 0, 100000, 10),
                () -> config().enableLinearAccelerationClamping));
        animation.addConfigurator(bool(
                "clamp_angular_velocity",
                () -> config().enableAngularVelocityClamping,
                v -> config().enableAngularVelocityClamping = v,
                false));
        animation.addConfigurator(when(
                number(
                        "max_angular_velocity",
                        () -> config().maxAngularVelocity,
                        v -> config().maxAngularVelocity = v,
                        0,
                        10000,
                        1),
                () -> config().enableAngularVelocityClamping));
        animation.addConfigurator(bool(
                "clamp_angular_acceleration",
                () -> config().enableAngularAccelerationClamping,
                v -> config().enableAngularAccelerationClamping = v,
                false));
        animation.addConfigurator(when(
                number(
                        "max_angular_acceleration",
                        () -> config().maxAngularAcceleration,
                        v -> config().maxAngularAcceleration = v,
                        0,
                        1000000,
                        100),
                () -> config().enableAngularAccelerationClamping));
        animation.addConfigurator(choice(
                "fictitious_forces",
                ClothConfig.FictitiousForces.class,
                () -> config().fictitiousForces,
                v -> config().fictitiousForces = v,
                false));
        animation.addConfigurator(number(
                "fictitious_scale",
                () -> config().fictitiousAngularScale,
                v -> config().fictitiousAngularScale = v,
                0,
                2,
                0.05f));

        ConfiguratorGroup solver = group(father, "solver");
        solver.addConfigurator(
                integer("iterations", () -> config().iterationCount, v -> config().iterationCount = v, 1, 100));
        solver.addConfigurator(integer(
                "max_iterations", () -> config().maxIterationCount, v -> config().maxIterationCount = v, 1, 100));
        solver.addConfigurator(
                integer("substeps", () -> config().subdivisionCount, v -> config().subdivisionCount = v, 1, 100));
    }

    // ------------------------------------------------------------------ rows

    private static String key(String name) {
        return "es.cloth.param." + name;
    }

    private static ConfiguratorGroup group(ConfiguratorGroup father, String name) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.cloth.group." + name, false);
        group.setTips("es.cloth.group." + name + ".tips");
        father.addConfigurator(group);
        return group;
    }

    /**
     * Shown only while {@code on}: a row that does nothing with the choice made is not there (the user's rule for
     * settings, as for a blend's Custom curve: an option's own rows appear only once it is chosen) rather than there and
     * inert.
     */
    private Configurator when(Configurator row, BooleanSupplier on) {
        conditions.add(showWhile(row, on));
        return row;
    }

    /**
     * What, run each tick, shows {@code row} while {@code on} and hides it otherwise — from the pane, which is ticked
     * while the row is hidden; a hidden element is not ({@code UIElement.screenTick}). Only a change is laid out again.
     */
    static Runnable showWhile(UIElement row, BooleanSupplier on) {
        Boolean[] shown = {null};
        return () -> {
            boolean now = on.getAsBoolean();
            if (!Boolean.valueOf(now).equals(shown[0])) {
                shown[0] = now;
                row.setDisplay(now);
            }
        };
    }

    private void edit(String name, boolean built, Runnable mutation) {
        if (state.writable) {
            edits.config(
                    Component.translatable("es.cloth.edit.parameter", Component.translatable(key(name))),
                    key(name),
                    built,
                    mutation);
        }
    }

    private Configurator number(
            String name, Supplier<Float> get, Consumer<Float> set, float min, float max, float wheel) {
        return number(name, get, set, min, max, wheel, false);
    }

    /** @param built whether the build bakes the value in, so changing it builds the cloth again */
    private Configurator number(
            String name, Supplier<Float> get, Consumer<Float> set, float min, float max, float wheel, boolean built) {
        NumberConfigurator row = new NumberConfigurator(
                key(name), get::get, v -> edit(name, built, () -> set.accept(v.floatValue())), get.get(), true);
        row.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
        row.setTips(key(name) + ".tips");
        row.textField.setId("es_cloth_param_" + name);
        return readOnly(oneValue(row));
    }

    private Configurator integer(String name, Supplier<Integer> get, Consumer<Integer> set, int min, int max) {
        NumberConfigurator row = new NumberConfigurator(
                key(name), get::get, v -> edit(name, false, () -> set.accept(v.intValue())), get.get(), true);
        row.setRange(min, max).setWheel(1).setType(ConfigNumber.Type.INTEGER);
        row.setTips(key(name) + ".tips");
        return readOnly(oneValue(row));
    }

    private Configurator bool(String name, Supplier<Boolean> get, Consumer<Boolean> set, boolean built) {
        BooleanConfigurator row =
                new BooleanConfigurator(key(name), get::get, v -> edit(name, built, () -> set.accept(v)), false, true);
        row.setTips(key(name) + ".tips");
        // on the box itself: the toggle stretches across the row, and its middle is empty space
        row.toggle.toggleButton.setId("es_cloth_param_" + name);
        return readOnly(ConfiguratorLayouts.shrinkLabel(row));
    }

    private <E extends Enum<E>> Configurator choice(
            String name, Class<E> type, Supplier<E> get, Consumer<E> set, boolean built) {
        SelectorConfigurator<E> row = new SelectorConfigurator<>(
                key(name),
                get,
                v -> edit(name, built, () -> set.accept(v)),
                get.get(),
                true,
                List.of(type.getEnumConstants()),
                v -> key(name) + "." + v.name().toLowerCase(Locale.ROOT));
        row.setTips(key(name) + ".tips");
        return readOnly(oneValue(row));
    }

    /**
     * Low and High beside the name, the parameter's own tip and then the sentence every such row shares. In a pane too
     * narrow for the name and both, they go under the name, one a line where even that is too narrow: two halves
     * squeezed beside the name were a few pixels each, nothing read or typed in them.
     */
    private Configurator weighted(String name, ClothWeightedValue value, float min, float max, boolean built) {
        Configurator row = new Configurator(key(name));
        float wheel = (max - min) > 5 ? 0.1f : 0.05f;
        NumberConfigurator low = new NumberConfigurator(
                "es.cloth.low",
                () -> value.low,
                v -> edit(name, built, () -> value.low = v.floatValue()),
                value.low,
                true);
        NumberConfigurator high = new NumberConfigurator(
                "es.cloth.high",
                () -> value.high,
                v -> edit(name, built, () -> value.high = v.floatValue()),
                value.high,
                true);
        for (NumberConfigurator half : new NumberConfigurator[] {low, high}) {
            half.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
            // the tip on the field, not a help icon of its own: the row's icon says the same, and two more took the
            // room the numbers need
            half.textField.style(style -> style.tooltips(
                    Component.translatable(key(name) + ".tips"), Component.translatable("es.cloth.weighted.tips")));
            half.layout(l -> l.height(14));
        }
        low.textField.setId("es_cloth_param_" + name + "_low");
        high.textField.setId("es_cloth_param_" + name + "_high");
        row.setTips(Component.translatable(key(name) + ".tips"), Component.translatable("es.cloth.weighted.tips"));
        if (!state.writable) {
            low.setActive(false);
            high.setActive(false);
        }
        return valuesUnder(row, HALF_MIN, low, high);
    }

    /**
     * A Low or High: its word and a field a number like {@code 0.035} shows whole in. Beside the name the two have about
     * as much each at the default size; under it, in a narrow pane, two of them are more than a line, so one a line
     */
    private static final float HALF_MIN = 50;
    /** An axis of a vector: its letter and a field a number like {@code 0.75} shows whole in */
    private static final float AXIS_MIN = 32;
    /**
     * The least a row's name keeps before its values go under it: a few letters of it are no name; and more than a
     * narrow pane has left after it and one value, so there they all go under it, not one
     */
    private static final float NAME_MIN = 70;
    /**
     * The name's share of a row its values are beside: what every other row's name comes to (half the row after the
     * help icon)
     */
    private static final float NAME_SHARE = 46;
    /** How much faster than the name the values take what a line has left: the name only on a line of its own */
    private static final float VALUE_GROW = 100;
    /** The help icon and the gap before it, which go with the last value */
    private static final float TIP_ROOM = 16;
    /** The least a single value keeps, the name giving way first: a field a number shows whole in */
    private static final float VALUE_MIN = 60;

    /**
     * {@code values}, each at least {@code valueMin}, on {@code row}'s own line after its name — the line wraps, so
     * where they do not all fit beside it they go under it, as many a line as fit, the help icon with the last. One
     * level of wrapping: values wrapping inside a container that itself wraps were laid out a line short, the last one
     * drawn over the row below. Every size is set rather than left to the {@code flex} shorthand, which gave the values
     * more than their share beside the name.
     */
    private static Configurator valuesUnder(Configurator row, float valueMin, Configurator... values) {
        row.label.textStyle(style -> {
            style.adaptiveWidth(false);
            style.textWrap(TextWrap.HOVER_ROLL);
        });
        row.label.setOverflowVisible(false);
        row.label.layout(
                l -> l.flexBasisPercent(NAME_SHARE).flexGrow(1).flexShrink(1).minWidth(NAME_MIN));
        row.lineContainer.layout(l -> l.wrap(FlexWrap.WRAP));
        row.inlineContainer.setDisplay(false);
        row.lineContainer.removeChild(row.tip);
        for (int i = 0; i < values.length - 1; i++) {
            values[i].layout(
                    l -> l.flexBasis(0).flexGrow(VALUE_GROW).flexShrink(1).minWidth(valueMin));
            row.lineContainer.addChild(values[i]);
        }
        // the last value and the help icon one piece, so the icon is never a line of its own
        UIElement end = new UIElement();
        end.layout(l -> l.flexDirection(FlexDirection.ROW)
                .gapAll(2)
                .flexBasis(TIP_ROOM)
                .flexGrow(VALUE_GROW)
                .flexShrink(1)
                .minWidth(valueMin + TIP_ROOM));
        Configurator last = values[values.length - 1];
        last.layout(l -> l.flexBasis(0).flexGrow(1).flexShrink(1).minWidth(valueMin));
        end.addChildren(last, row.tip);
        row.lineContainer.addChild(end);
        return row;
    }

    /** A row of one value: its name gives way before the value is squeezed below {@link #VALUE_MIN}. */
    private static <T extends Configurator> T oneValue(T row) {
        ConfiguratorLayouts.shrinkLabel(row);
        row.inlineContainer.layout(l -> l.minWidth(VALUE_MIN));
        return row;
    }

    private Configurator vector(String name, Vector3f value, float min, float max, float wheel) {
        Configurator row = new Configurator(key(name));
        String[] axes = {"x", "y", "z"};
        NumberConfigurator[] parts = new NumberConfigurator[3];
        for (int axis = 0; axis < 3; axis++) {
            int a = axis;
            NumberConfigurator part = new NumberConfigurator(
                    axes[axis],
                    () -> value.get(a),
                    v -> edit(name, false, () -> value.setComponent(a, v.floatValue())),
                    value.get(a),
                    true);
            part.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
            part.layout(l -> l.height(14));
            part.setActive(state.writable);
            parts[axis] = part;
        }
        row.setTips(key(name) + ".tips");
        return valuesUnder(row, AXIS_MIN, parts);
    }

    private <T extends Configurator> T readOnly(T row) {
        if (!state.writable) {
            row.setActive(false);
        }
        return row;
    }
}
