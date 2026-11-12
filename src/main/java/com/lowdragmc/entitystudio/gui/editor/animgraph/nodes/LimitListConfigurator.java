package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysPlanarLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator;
import com.lowdragmc.lowdraglib2.configurator.accessors.Vector3fAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The limits of an Anim Dynamics node, as a list</b> — Unreal's {@code SphericalLimits} and
 * {@code PlanarLimits} arrays: rows you add to, remove from and re-order, each a bone field, an
 * offset and the shape's own numbers.
 *
 * <p>Hosted by the matching category of {@link AnimDynamicsEditorNode}, which titles it — see that
 * class for why a group's own title is not what shows. The rows are packed into a String option
 * ({@code AnimPhysSphericalLimit.write}) and the option is what the graph saves and the compiler
 * reads. The text was, for a while, the only way to author a limit at all — a line typed into a
 * box — which is what this replaces.
 *
 * <p>⚠️ Every field of a row <b>writes through</b>: editing the radius re-packs the option at once,
 * rather than leaving the change in an object the option knows nothing about. The row's fields are
 * built by hand for that reason — the reflective parser builds field editors that write the field
 * and stop there — and every one of them carries its own tooltip, because a row of four unlabelled
 * numbers is what an author has to guess at otherwise.
 */
public final class LimitListConfigurator<T> extends ArrayConfiguratorGroup<T> {

    /** The balls — {@code SphericalLimits}. */
    public static LimitListConfigurator<AnimPhysSphericalLimit> spherical(AnimDynamicsEditorNode node) {
        return new LimitListConfigurator<>(
                "es.anim_dynamics.category.spherical",
                node::sphericalLimits,
                node::setSphericalLimits,
                AnimPhysSphericalLimit::new,
                (get, set) -> sphericalRow(get, set, node::previewSkeleton),
                "es_spherical_limit");
    }

    /** The planes — {@code PlanarLimits}. */
    public static LimitListConfigurator<AnimPhysPlanarLimit> planar(AnimDynamicsEditorNode node) {
        return new LimitListConfigurator<>(
                "es.anim_dynamics.category.planar",
                node::planarLimits,
                node::setPlanarLimits,
                AnimPhysPlanarLimit::new,
                (get, set) -> planarRow(get, set, node::previewSkeleton),
                "es_planar_limit");
    }

    private LimitListConfigurator(
            String name,
            Supplier<List<T>> source,
            Consumer<List<T>> sink,
            Supplier<T> fresh,
            IConfiguratorProvider<T> rows,
            String buttonId) {
        // Read from the node every time: the option is the single source of truth, and the node
        // hands back the same row objects until the option changes underneath them.
        super(name, false, source, rows, true);
        setAddDefault(fresh::get);
        setCanAdd(true);
        setCanRemove(row -> true);
        setCanReorder(true);
        setOnUpdate(sink);
        addButton.setId(buttonId + "_add");
        removeButton.setId(buttonId + "_remove");
    }

    private static Configurator sphericalRow(
            Supplier<AnimPhysSphericalLimit> get, Consumer<AnimPhysSphericalLimit> set, Supplier<Skeleton> rig) {
        ConfiguratorGroup row = new ConfiguratorGroup("es.anim_dynamics.limit", false);
        row.setTips("es.anim_dynamics.limit.tips");
        row.addConfigurator(bone(get.get(), b -> get.get().bone = b, get, set, rig));
        row.addConfigurator(new Vector3fAccessor()
                .create(
                        "es.anim_dynamics.limit_offset",
                        () -> get.get().offset,
                        v -> {
                            get.get().offset.set(v);
                            set.accept(get.get());
                        },
                        true,
                        null,
                        null)
                .setTips("es.anim_dynamics.limit_offset.tips"));
        row.addConfigurator(new NumberConfigurator(
                        "es.anim_dynamics.limit_radius",
                        () -> get.get().radius,
                        v -> {
                            get.get().radius = v.floatValue();
                            set.accept(get.get());
                        },
                        0.25f,
                        true)
                .setRange(0.01f, 8f)
                .setWheel(0.02f)
                .setTips("es.anim_dynamics.limit_radius.tips"));
        row.addConfigurator(new BooleanConfigurator(
                        "es.anim_dynamics.limit_inner",
                        () -> get.get().inner,
                        v -> {
                            get.get().inner = v;
                            set.accept(get.get());
                        },
                        false,
                        true)
                .setTips("es.anim_dynamics.limit_inner.tips"));
        return row;
    }

    private static Configurator planarRow(
            Supplier<AnimPhysPlanarLimit> get, Consumer<AnimPhysPlanarLimit> set, Supplier<Skeleton> rig) {
        ConfiguratorGroup row = new ConfiguratorGroup("es.anim_dynamics.plane", false);
        row.setTips("es.anim_dynamics.plane.tips");
        row.addConfigurator(bone(get.get(), b -> get.get().bone = b, get, set, rig));
        row.addConfigurator(new Vector3fAccessor()
                .create(
                        "es.anim_dynamics.limit_offset",
                        () -> get.get().offset,
                        v -> {
                            get.get().offset.set(v);
                            set.accept(get.get());
                        },
                        true,
                        null,
                        null)
                .setTips("es.anim_dynamics.plane_offset.tips"));
        row.addConfigurator(new Vector3fAccessor()
                .create(
                        "es.anim_dynamics.plane_normal",
                        () -> get.get().normal,
                        v -> {
                            get.get().normal.set(v);
                            set.accept(get.get());
                        },
                        true,
                        null,
                        null)
                .setTips("es.anim_dynamics.plane_normal.tips"));
        return row;
    }

    /** The bone field of a row: drag a bone onto it from the Skeleton panel; red when the preview rig lacks it. */
    private static <R> Configurator bone(
            R initial, Consumer<BoneName> write, Supplier<R> get, Consumer<R> set, Supplier<Skeleton> rig) {
        Supplier<String> current = () -> get.get() instanceof AnimPhysSphericalLimit s
                ? s.bone.name()
                : get.get() instanceof AnimPhysPlanarLimit p ? p.bone.name() : "";
        return new BoneNameConfigurator(
                        "es.anim_dynamics.limit_bone",
                        current,
                        name -> {
                            write.accept(BoneName.of(name));
                            set.accept(get.get());
                        },
                        true)
                .checkAgainst(rig)
                .setTips("es.anim_dynamics.limit_bone.tips");
    }
}
