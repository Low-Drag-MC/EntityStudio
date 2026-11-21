package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.gui.editor.clip.AdditiveBake;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A transform as three rows: where, turned how (degrees about X, Y, Z), how big. What every transform in the rig
 * editor's Details pane is typed as.
 *
 * <p>The angles typed are kept as typed while they still make the rotation, so a row does not jump to another triple
 * that turns the same way (the same rule as the physics editor's rotation rows).
 */
final class RigTransformRows {

    private RigTransformRows() {}

    /**
     * @param key    the lang key of the rows' group; the rows are {@code key.location}, {@code key.rotation} and
     *               {@code key.scale}, each with a {@code .tips}
     * @param get    reads the transform now; a fresh one, or one the rows may keep
     * @param set    writes a changed one
     * @param scaled whether there is a scale to type
     */
    static ConfiguratorGroup group(String key, Supplier<Trs> get, Consumer<Trs> set, boolean scaled) {
        ConfiguratorGroup group = new ConfiguratorGroup(key, false);
        group.setTips(key + ".tips");
        return fill(group, get, set, scaled);
    }

    /**
     * The same three rows for a transform that is a value somewhere and not a thing of its own (typed on a pin, a
     * variable's starting value): folded away under the name it is given until it is opened, since three rows of
     * three numbers are a lot to have open on every node that takes a transform.
     *
     * @param name what the value is called where it is; shown as it is, not translated
     */
    static ConfiguratorGroup folded(String name, Supplier<Trs> get, Consumer<Trs> set) {
        return fill(new ConfiguratorGroup(name, true), get, set, true);
    }

    private static ConfiguratorGroup fill(
            ConfiguratorGroup group, Supplier<Trs> get, Consumer<Trs> set, boolean scaled) {
        @SuppressWarnings("unchecked")
        var vector = (IConfiguratorAccessor<Vector3f>) ConfiguratorAccessors.findByType(Vector3f.class);
        Vector3f draft = new Vector3f();
        group.addConfigurator(row(
                vector.create(
                        "es.control_rig.transform.location",
                        () -> new Vector3f(get.get().translation),
                        value -> {
                            Trs now = new Trs().set(get.get());
                            now.translation.set(value);
                            set.accept(now);
                        },
                        true,
                        null,
                        null),
                "location"));
        group.addConfigurator(row(
                vector.create(
                        "es.control_rig.transform.rotation",
                        () -> {
                            Quaternionf rotation = get.get().rotation;
                            if (!sameRotation(
                                    AdditiveBake.eulerToQuaternion(new float[] {draft.x, draft.y, draft.z}),
                                    rotation)) {
                                float[] euler = AdditiveBake.quaternionToEuler(rotation);
                                draft.set(euler[0], euler[1], euler[2]);
                            }
                            return new Vector3f(draft);
                        },
                        degrees -> {
                            draft.set(degrees);
                            Trs now = new Trs().set(get.get());
                            now.rotation.set(
                                    AdditiveBake.eulerToQuaternion(new float[] {degrees.x, degrees.y, degrees.z}));
                            set.accept(now);
                        },
                        true,
                        null,
                        null),
                "rotation"));
        if (scaled) {
            group.addConfigurator(row(
                    vector.create(
                            "es.control_rig.transform.scale",
                            () -> new Vector3f(get.get().scale),
                            value -> {
                                Trs now = new Trs().set(get.get());
                                now.scale.set(value);
                                set.accept(now);
                            },
                            true,
                            null,
                            null),
                    "scale"));
        }
        return group;
    }

    private static Configurator row(Configurator row, String which) {
        row.setTips("es.control_rig.transform." + which + ".tips");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /** Whether two rotations turn the same way: a quaternion and its negative do. */
    private static boolean sameRotation(Quaternionf a, Quaternionf b) {
        return Math.abs(a.dot(b)) > 1f - 1e-5f;
    }
}
