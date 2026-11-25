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
    /** Rows greyed while what they depend on is off, asked each tick */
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

    /** Greyed while {@code on} is false (UE's edit conditions): there, and saying it does nothing now. */
    private Configurator when(Configurator row, BooleanSupplier on) {
        conditions.add(() -> row.setActive(state.writable && on.getAsBoolean()));
        return row;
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
        NumberConfigurator row = new NumberConfigurator(
                key(name), get::get, v -> edit(name, false, () -> set.accept(v.floatValue())), get.get(), true);
        row.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
        row.setTips(key(name) + ".tips");
        row.textField.setId("es_cloth_param_" + name);
        return readOnly(ConfiguratorLayouts.shrinkLabel(row));
    }

    private Configurator integer(String name, Supplier<Integer> get, Consumer<Integer> set, int min, int max) {
        NumberConfigurator row = new NumberConfigurator(
                key(name), get::get, v -> edit(name, false, () -> set.accept(v.intValue())), get.get(), true);
        row.setRange(min, max).setWheel(1).setType(ConfigNumber.Type.INTEGER);
        row.setTips(key(name) + ".tips");
        return readOnly(ConfiguratorLayouts.shrinkLabel(row));
    }

    private Configurator bool(String name, Supplier<Boolean> get, Consumer<Boolean> set, boolean built) {
        BooleanConfigurator row =
                new BooleanConfigurator(key(name), get::get, v -> edit(name, built, () -> set.accept(v)), false, true);
        row.setTips(key(name) + ".tips");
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
        return readOnly(ConfiguratorLayouts.shrinkLabel(row));
    }

    /** Low and High on one row, the parameter's own tip and then the sentence every such row shares. */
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
            half.setTips(Component.translatable(key(name) + ".tips"), Component.translatable("es.cloth.weighted.tips"));
            half.layout(l -> l.flex(1).minWidth(40).height(14));
        }
        low.textField.setId("es_cloth_param_" + name + "_low");
        high.textField.setId("es_cloth_param_" + name + "_high");
        row.inlineContainer.addChildren(low, high).layout(l -> l.gapAll(2)
                .marginLeft(2)
                .flexDirection(FlexDirection.ROW)
                .wrap(FlexWrap.WRAP));
        row.setTips(Component.translatable(key(name) + ".tips"), Component.translatable("es.cloth.weighted.tips"));
        if (!state.writable) {
            low.setActive(false);
            high.setActive(false);
        }
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private Configurator vector(String name, Vector3f value, float min, float max, float wheel) {
        Configurator row = new Configurator(key(name));
        String[] axes = {"x", "y", "z"};
        for (int axis = 0; axis < 3; axis++) {
            int a = axis;
            NumberConfigurator part = new NumberConfigurator(
                    axes[axis],
                    () -> value.get(a),
                    v -> edit(name, false, () -> value.setComponent(a, v.floatValue())),
                    value.get(a),
                    true);
            part.setRange(min, max).setWheel(wheel).setType(ConfigNumber.Type.FLOAT);
            part.layout(l -> l.flex(1).minWidth(30).height(14));
            part.setActive(state.writable);
            row.inlineContainer.addChild(part);
        }
        row.inlineContainer.layout(
                l -> l.gapAll(2).marginLeft(2).flexDirection(FlexDirection.ROW).wrap(FlexWrap.WRAP));
        row.setTips(key(name) + ".tips");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private <T extends Configurator> T readOnly(T row) {
        if (!state.writable) {
            row.setActive(false);
        }
        return row;
    }
}
