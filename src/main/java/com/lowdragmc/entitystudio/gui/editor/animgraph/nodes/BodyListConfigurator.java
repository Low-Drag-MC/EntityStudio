package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;

import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The bodies of an Anim Dynamics node, as a list</b> — Unreal's {@code PhysicsBodyDefinitions}
 * array: one row per bone of the chain, each the box, the joint, the constraint setup and the
 * collision of that bone's body.
 *
 * <p>Hosted by a String option on the node like {@link LimitListConfigurator}, and different from
 * it in two ways that are both Unreal's:
 *
 * <ul>
 *   <li><b>No add, no remove, no reorder.</b> The rows are the chain's bones, in the chain's
 *       order — {@code AnimDynamicsEditorNode.syncedBodies} keeps them so, as
 *       {@code UpdateChainPhysicsBodyDefinitions} does — and a row is titled by its bone rather
 *       than carrying a bone field that the next sync would overwrite.</li>
 *   <li><b>The fields come off the definition class</b>, by its {@code @Configurable} annotations
 *       and the same accessors the Inspector uses for a component, and are wrapped so that every
 *       edit writes through to the option at once. The reflective parser would build the same
 *       editors and stop at the field. Which fields, in what order and in what groups is said here,
 *       because a constraint setup shows a cone angle <i>or</i> a twist axis and per-axis ranges,
 *       depending on its type — Unreal's edit conditions.</li>
 * </ul>
 */
public final class BodyListConfigurator extends ArrayConfiguratorGroup<AnimPhysBodyDefinition> {

    public BodyListConfigurator(AnimDynamicsEditorNode node) {
        // Read from the node every tick: the option is the single source of truth, the node hands
        // back the same row objects until the option changes underneath them, and the sync that
        // keeps the rows to the chain runs on the way.
        super("es.node.option.bodies", false, node::syncedBodies, BodyListConfigurator::row, true);
        setCanAdd(false);
        setCanRemove(false);
        setCanReorder(false);
        setOnUpdate(node::setBodies);
        addButton.setId("es_body_add");
        removeButton.setId("es_body_remove");
    }

    /** One body: titled by its bone, its fields grouped as Unreal's {@code FAnimPhysBodyDefinition} is. */
    private static Configurator row(Supplier<AnimPhysBodyDefinition> get, Consumer<AnimPhysBodyDefinition> set) {
        String bone = get.get().boundBone.name();
        ConfiguratorGroup row = new ConfiguratorGroup(bone.isEmpty() ? "es.anim_dynamics.body" : bone, true);
        row.addClass("es-anim-dynamics-body");
        field(row, get, set, "boxExtents");
        field(row, get, set, "localJointOffset");
        row.addConfigurator(constraintSetup(get, set));
        field(row, get, set, "collisionType");
        field(row, get, set, "sphereCollisionRadius");
        return row;
    }

    /**
     * Unreal's {@code FAnimPhysConstraintSetup}, with its edit conditions: a {@code Cone} shows its
     * angle, an {@code Angular} range shows its twist axis and per-axis limits. Rebuilt when the type
     * changes — on the tick after, not inside the selector's own click.
     */
    private static Configurator constraintSetup(Supplier<AnimPhysBodyDefinition> get,
                                                Consumer<AnimPhysBodyDefinition> set) {
        return new ConfiguratorGroup("es.anim_dynamics.constraint_setup", false) {
            private AnimPhysAngularConstraintType builtFor;

            {
                rebuild();
            }

            private void rebuild() {
                removeAllConfigurators();
                builtFor = get.get().angularConstraintType;
                field(this, get, set, "angularConstraintType");
                if (builtFor == AnimPhysAngularConstraintType.Cone) {
                    field(this, get, set, "coneAngle");
                } else {
                    field(this, get, set, "twistAxis");
                    field(this, get, set, "angularLimitsMin");
                    field(this, get, set, "angularLimitsMax");
                }
                field(this, get, set, "linearXLimitType");
                field(this, get, set, "linearYLimitType");
                field(this, get, set, "linearZLimitType");
                field(this, get, set, "linearAxesMin");
                field(this, get, set, "linearAxesMax");
            }

            @Override
            public void screenTick() {
                super.screenTick();
                if (get.get().angularConstraintType != builtFor) {
                    rebuild();
                }
            }
        };
    }

    /**
     * One field of the row, drawn by the accessor registered for its type — a selector for an enum,
     * three boxes for a vector, a slider with the field's own range for a number — and wired to
     * write the field <b>and then the row</b>, so the option the compiler reads is never behind
     * the screen.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void field(ConfiguratorGroup group, Supplier<AnimPhysBodyDefinition> get,
                              Consumer<AnimPhysBodyDefinition> set, String name) {
        Field field;
        try {
            field = AnimPhysBodyDefinition.class.getField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("AnimPhysBodyDefinition has no field " + name, e);
        }
        Configurable configurable = field.getAnnotation(Configurable.class);
        if (configurable == null) {
            throw new IllegalStateException("AnimPhysBodyDefinition." + name + " has no @Configurable to draw it from");
        }
        IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
        Supplier getter = () -> {
            try {
                return field.get(get.get());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        };
        Consumer setter = value -> {
            try {
                field.set(get.get(), value);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            set.accept(get.get());
        };
        group.addConfigurator(accessor.create(configurable.name(), getter, setter, true, field, get.get())
                .setTips(configurable.tips()));
    }
}
