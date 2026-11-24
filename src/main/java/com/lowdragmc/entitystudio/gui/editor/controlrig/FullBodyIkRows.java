package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkEffector;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkLimitType;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkRootBehavior;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkSettings;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConditionalRowsConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The rows of Full Body IK's three values, field by field: a goal, a bone's settings, the solve's settings. Bones are
 * picked from the rig and only bones can be; the numbers that are amounts go from 0 to 1; a bone's least and most
 * angle about an axis are shown only while that axis is limited, its preferred angles only while it uses them.
 *
 * <p>A row changes a copy of the value and hands the copy on ({@link RigValueRows.Factory}): the value a pin holds is
 * never changed where it is.
 */
public final class FullBodyIkRows {

    private FullBodyIkRows() {}

    private static final String KEY = "es.control_rig.fbik.";

    static void register() {
        RigValueRows.register(FullBodyIkBoneSetting.TYPE, FullBodyIkRows::boneSetting);
        RigValueRows.register(FullBodyIkEffector.TYPE, FullBodyIkRows::effector);
        RigValueRows.register(FullBodyIkSettings.TYPE, FullBodyIkRows::settings);
    }

    // ------------------------------------------------------------------------------------------------ editing

    /** Reads the value now, or a fresh one of the type where there is none. */
    @SuppressWarnings("unchecked")
    private static <T> T now(RigType<T> type, Supplier<Object> get) {
        Object value = get.get();
        return type.valueClass().isInstance(value) ? (T) value : type.defaultValue();
    }

    /** Hands on a copy of the value with one change made to it. */
    private static <T> void change(RigType<T> type, Supplier<Object> get, Consumer<Object> set, Consumer<T> edit) {
        T copy = type.create();
        type.copy(copy, now(type, get));
        edit.accept(copy);
        set.accept(copy);
    }

    /** How much of a row its name takes: the same for every row here, so that the values start in one column. */
    private static final float LABEL_SHARE = 55f;

    /** The least a value keeps of a narrow row: a number box, a list's word and its arrow. */
    private static final float VALUE_MIN_WIDTH = 40f;

    /** The same for a bone's slot, which is never narrower than {@link RigElementRefConfigurator}'s own least. */
    private static final float BONE_MIN_WIDTH = 66f;

    /** A row's tip, under its key; and its name given the same share of the row as every other's. */
    private static <T extends Configurator> T tipped(T row, String key) {
        row.setTips(KEY + key + ".tips");
        return ConfiguratorLayouts.labelShare(row, LABEL_SHARE, VALUE_MIN_WIDTH);
    }

    /** The id a number row's box carries, by the row's key ({@code max_x}): for a test to type into. */
    public static String fieldId(String key) {
        return "es_fbik_" + key;
    }

    /** A number row from {@code min} to {@code max}. */
    private static NumberConfigurator number(
            String key,
            float min,
            float max,
            float wheel,
            float fallback,
            Supplier<Float> read,
            Consumer<Float> write) {
        NumberConfigurator row = new NumberConfigurator(
                        KEY + key, read::get, value -> write.accept(value.floatValue()), fallback, true)
                .setRange(min, max)
                .setWheel(wheel);
        row.textField.setId(fieldId(key));
        return tipped(row, key);
    }

    private static NumberConfigurator whole(
            String key, int min, int max, int fallback, Supplier<Integer> read, Consumer<Integer> write) {
        NumberConfigurator row = new NumberConfigurator(
                        KEY + key, read::get, value -> write.accept(value.intValue()), fallback, true)
                .setRange(min, max)
                .setWheel(1)
                .setType(ConfigNumber.Type.INTEGER);
        return tipped(row, key);
    }

    private static BooleanConfigurator flag(String key, Supplier<Boolean> read, Consumer<Boolean> write) {
        return tipped(new BooleanConfigurator(KEY + key, read, write, false, true), key);
    }

    private static <E extends Enum<E>> SelectorConfigurator<E> choice(
            String key, Class<E> type, Supplier<E> read, Consumer<E> write) {
        List<E> constants = List.of(type.getEnumConstants());
        SelectorConfigurator<E> row = new SelectorConfigurator<>(
                KEY + key, read, write, constants.getFirst(), true, constants, EnumAccessor::getEnumDisplayKey);
        return tipped(row, key);
    }

    /** A bone of the rig, picked: never typed, and nothing but a bone offered. */
    private static RigElementRefConfigurator bone(
            String key, RigValueRows.Context context, Supplier<RigElementKey> read, Consumer<RigElementKey> write) {
        RigElementRefConfigurator row = new RigElementRefConfigurator(KEY + key, read, write, context.hierarchy());
        row.accepting(element -> element instanceof RigBoneElement);
        tipped(row, key);
        // the slot is never narrower than a name on a node needs: its row keeps room for it
        row.inlineContainer.layout(layout -> layout.minWidth(BONE_MIN_WIDTH));
        return row;
    }

    /**
     * The group the rows are in: under the name it is given, or, as one of a list, under the bone it is for, which
     * changes as the bone is picked.
     */
    private static final class Titled extends ConfiguratorGroup {

        @Nullable
        private final Supplier<Component> title;

        @Nullable
        private Component shown;

        Titled(String name, boolean folded, Supplier<Component> fallback) {
            super(name, folded);
            this.title = name.isEmpty() ? fallback : null;
            retitle();
        }

        @Override
        public void screenTick() {
            super.screenTick();
            retitle();
        }

        private void retitle() {
            if (title == null) {
                return;
            }
            Component now = title.get();
            if (!now.equals(shown)) {
                shown = now;
                setLabel(now);
            }
        }
    }

    private static Supplier<Component> boneTitle(Supplier<RigElementKey> bone) {
        return () -> {
            RigElementKey key = bone.get();
            return key.isValid() ? Component.literal(key.name()) : Component.translatable(KEY + "no_bone");
        };
    }

    // ------------------------------------------------------------------------------------------------ a bone

    private static Configurator boneSetting(
            String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set, RigValueRows.Context context) {
        RigType<FullBodyIkBoneSetting> t = FullBodyIkBoneSetting.TYPE;
        Supplier<FullBodyIkBoneSetting> read = () -> now(t, get);
        Titled group = new Titled(name, context.folded(), boneTitle(() -> read.get().bone));
        group.addConfigurator(
                bone("bone", context, () -> read.get().bone, key -> change(t, get, set, s -> s.bone = key)));
        group.addConfigurator(number(
                "rotation_stiffness",
                0f,
                1f,
                0.01f,
                0f,
                () -> read.get().rotationStiffness,
                v -> change(t, get, set, s -> s.rotationStiffness = v)));
        group.addConfigurator(number(
                "position_stiffness",
                0f,
                1f,
                0.01f,
                0f,
                () -> read.get().positionStiffness,
                v -> change(t, get, set, s -> s.positionStiffness = v)));
        for (RigAxis axis : RigAxis.values()) {
            axisRows(group, axis, read, edit -> change(t, get, set, edit));
        }
        group.addConfigurator(flag(
                "use_preferred_angles",
                () -> read.get().usePreferredAngles,
                on -> change(t, get, set, s -> s.usePreferredAngles = on)));
        group.addConfigurator(new ConditionalRowsConfigurator(
                () -> read.get().usePreferredAngles,
                rows -> rows.addConfigurator(vector(
                        "preferred_angles",
                        () -> new Vector3f(read.get().preferredAngles),
                        v -> change(t, get, set, s -> s.preferredAngles.set(v))))));
        return group;
    }

    /** How far the bone may turn about one axis, and its least and most angles while that is limited. */
    private static void axisRows(
            ConfiguratorGroup group,
            RigAxis axis,
            Supplier<FullBodyIkBoneSetting> read,
            Consumer<Consumer<FullBodyIkBoneSetting>> edit) {
        String a = axis.name().toLowerCase(Locale.ROOT);
        group.addConfigurator(choice(
                "limit_" + a,
                FullBodyIkLimitType.class,
                () -> limitOf(read.get(), axis),
                type -> edit.accept(s -> setLimit(s, axis, type))));
        Predicate<FullBodyIkBoneSetting> limited = s -> limitOf(s, axis) == FullBodyIkLimitType.LIMITED;
        group.addConfigurator(new ConditionalRowsConfigurator(() -> limited.test(read.get()), rows -> {
            rows.addConfigurator(number(
                    "min_" + a,
                    -180f,
                    0f,
                    1f,
                    0f,
                    () -> minOf(read.get(), axis),
                    v -> edit.accept(s -> setMin(s, axis, v))));
            rows.addConfigurator(number(
                    "max_" + a,
                    0f,
                    180f,
                    1f,
                    0f,
                    () -> maxOf(read.get(), axis),
                    v -> edit.accept(s -> setMax(s, axis, v))));
        }));
    }

    private static FullBodyIkLimitType limitOf(FullBodyIkBoneSetting s, RigAxis axis) {
        return switch (axis) {
            case X -> s.x;
            case Y -> s.y;
            case Z -> s.z;
        };
    }

    private static void setLimit(FullBodyIkBoneSetting s, RigAxis axis, FullBodyIkLimitType type) {
        switch (axis) {
            case X -> s.x = type;
            case Y -> s.y = type;
            case Z -> s.z = type;
        }
    }

    private static float minOf(FullBodyIkBoneSetting s, RigAxis axis) {
        return switch (axis) {
            case X -> s.minX;
            case Y -> s.minY;
            case Z -> s.minZ;
        };
    }

    private static void setMin(FullBodyIkBoneSetting s, RigAxis axis, float value) {
        switch (axis) {
            case X -> s.minX = value;
            case Y -> s.minY = value;
            case Z -> s.minZ = value;
        }
    }

    private static float maxOf(FullBodyIkBoneSetting s, RigAxis axis) {
        return switch (axis) {
            case X -> s.maxX;
            case Y -> s.maxY;
            case Z -> s.maxZ;
        };
    }

    private static void setMax(FullBodyIkBoneSetting s, RigAxis axis, float value) {
        switch (axis) {
            case X -> s.maxX = value;
            case Y -> s.maxY = value;
            case Z -> s.maxZ = value;
        }
    }

    @SuppressWarnings("unchecked")
    private static Configurator vector(String key, Supplier<Vector3f> read, Consumer<Vector3f> write) {
        var accessor = (IConfiguratorAccessor<Vector3f>) ConfiguratorAccessors.findByType(Vector3f.class);
        return tipped(accessor.create(KEY + key, read, write, true, null, null), key);
    }

    // ------------------------------------------------------------------------------------------------ a goal

    private static Configurator effector(
            String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set, RigValueRows.Context context) {
        RigType<FullBodyIkEffector> t = FullBodyIkEffector.TYPE;
        Supplier<FullBodyIkEffector> read = () -> now(t, get);
        Titled group = new Titled(name, context.folded(), boneTitle(() -> read.get().bone));
        group.addConfigurator(
                bone("goal_bone", context, () -> read.get().bone, key -> change(t, get, set, e -> e.bone = key)));
        group.addConfigurator(RigTransformRows.group(
                KEY + "goal_transform",
                () -> new Trs().set(read.get().transform),
                trs -> change(t, get, set, e -> e.transform.set(trs)),
                false));
        group.addConfigurator(number(
                "position_alpha",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().positionAlpha,
                v -> change(t, get, set, e -> e.positionAlpha = v)));
        group.addConfigurator(number(
                "rotation_alpha",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().rotationAlpha,
                v -> change(t, get, set, e -> e.rotationAlpha = v)));
        group.addConfigurator(number(
                "strength_alpha",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().strengthAlpha,
                v -> change(t, get, set, e -> e.strengthAlpha = v)));
        group.addConfigurator(whole(
                "chain_depth",
                0,
                100,
                0,
                () -> read.get().chainDepth,
                v -> change(t, get, set, e -> e.chainDepth = v)));
        group.addConfigurator(number(
                "pull_chain_alpha",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().pullChainAlpha,
                v -> change(t, get, set, e -> e.pullChainAlpha = v)));
        group.addConfigurator(number(
                "pin_rotation",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().pinRotation,
                v -> change(t, get, set, e -> e.pinRotation = v)));
        return group;
    }

    // ------------------------------------------------------------------------------------------------ the solve

    private static Configurator settings(
            String name, RigType<?> type, Supplier<Object> get, Consumer<Object> set, RigValueRows.Context context) {
        RigType<FullBodyIkSettings> t = FullBodyIkSettings.TYPE;
        Supplier<FullBodyIkSettings> read = () -> now(t, get);
        ConfiguratorGroup group =
                new ConfiguratorGroup(name.isEmpty() ? "es.rig.type.full_body_ik_settings" : name, context.folded());

        ConfiguratorGroup solver = new ConfiguratorGroup(KEY + "solver", false);
        solver.setTips(KEY + "solver.tips");
        solver.addConfigurator(whole(
                "iterations",
                0,
                1000,
                20,
                () -> read.get().iterations,
                v -> change(t, get, set, s -> s.iterations = v)));
        solver.addConfigurator(whole(
                "sub_iterations",
                0,
                1000,
                0,
                () -> read.get().subIterations,
                v -> change(t, get, set, s -> s.subIterations = v)));
        solver.addConfigurator(number(
                "mass_multiplier",
                0f,
                10f,
                0.1f,
                1f,
                () -> read.get().massMultiplier,
                v -> change(t, get, set, s -> s.massMultiplier = v)));
        solver.addConfigurator(flag(
                "allow_stretch", () -> read.get().allowStretch, on -> change(t, get, set, s -> s.allowStretch = on)));
        solver.addConfigurator(number(
                "max_angle",
                0f,
                180f,
                1f,
                30f,
                () -> read.get().maxAngle,
                v -> change(t, get, set, s -> s.maxAngle = v)));
        solver.addConfigurator(number(
                "over_relaxation",
                1f,
                2f,
                0.01f,
                1.3f,
                () -> read.get().overRelaxation,
                v -> change(t, get, set, s -> s.overRelaxation = v)));
        solver.addConfigurator(number(
                "global_pull_chain_alpha",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().globalPullChainAlpha,
                v -> change(t, get, set, s -> s.globalPullChainAlpha = v)));
        group.addConfigurator(solver);

        ConfiguratorGroup root = new ConfiguratorGroup(KEY + "root", false);
        root.setTips(KEY + "root.tips");
        root.addConfigurator(choice(
                "root_behavior",
                FullBodyIkRootBehavior.class,
                () -> read.get().rootBehavior,
                behavior -> change(t, get, set, s -> s.rootBehavior = behavior)));
        root.addConfigurator(number(
                "pre_pull_rotation_alpha",
                0f,
                1f,
                0.01f,
                0f,
                () -> read.get().prePullRotationAlpha,
                v -> change(t, get, set, s -> s.prePullRotationAlpha = v)));
        root.addConfigurator(number(
                "pre_pull_rotation_x",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullRotationAlphaX,
                v -> change(t, get, set, s -> s.prePullRotationAlphaX = v)));
        root.addConfigurator(number(
                "pre_pull_rotation_y",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullRotationAlphaY,
                v -> change(t, get, set, s -> s.prePullRotationAlphaY = v)));
        root.addConfigurator(number(
                "pre_pull_rotation_z",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullRotationAlphaZ,
                v -> change(t, get, set, s -> s.prePullRotationAlphaZ = v)));
        root.addConfigurator(number(
                "pre_pull_position_alpha",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullPositionAlpha,
                v -> change(t, get, set, s -> s.prePullPositionAlpha = v)));
        root.addConfigurator(number(
                "pre_pull_position_x",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullPositionAlphaX,
                v -> change(t, get, set, s -> s.prePullPositionAlphaX = v)));
        root.addConfigurator(number(
                "pre_pull_position_y",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullPositionAlphaY,
                v -> change(t, get, set, s -> s.prePullPositionAlphaY = v)));
        root.addConfigurator(number(
                "pre_pull_position_z",
                0f,
                1f,
                0.01f,
                1f,
                () -> read.get().prePullPositionAlphaZ,
                v -> change(t, get, set, s -> s.prePullPositionAlphaZ = v)));
        group.addConfigurator(root);
        return group;
    }
}
