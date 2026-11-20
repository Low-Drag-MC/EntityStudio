package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyController;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A rig as authored: the hierarchy every instance starts from, the variables it declares, and how to make its logic.
 * Shared by every instance and never changed once built; what a rig asset comes to, and what a rig written in Java
 * is registered as.
 *
 * <pre>{@code
 * ControlRigDefinition lookAt = ControlRigDefinition.builder()
 *         .importBonesOnBind()
 *         .variables(v -> v.input("Target", RigType.VECTOR3, new Vector3f(0f, 1.5f, 5f)))
 *         .hierarchy(h -> h.addControl("head_ctrl", null, new RigControlSettings(), null, null, null))
 *         .logic(LookAt::new)
 *         .build();
 * }</pre>
 *
 * @implNote Unreal's Control Rig asset (its class default object): the default hierarchy, the compiled VM and the
 *     variable defaults, which each instance copies from or points at.
 */
public final class ControlRigDefinition {

    private final RigHierarchy hierarchy;
    private final RigVariables.Layout variables;
    private final Supplier<? extends RigLogic> logic;
    private final boolean importBonesOnBind;
    private final int proceduralElementLimit;
    private final List<String> userEvents;

    private ControlRigDefinition(Builder builder) {
        userEvents = List.copyOf(builder.userEvents);
        hierarchy = builder.hierarchy;
        // nobody adds to the shared hierarchy after this; an instance works on its own copy
        hierarchy.setControllerEnabled(false);
        variables = builder.variables;
        logic = builder.logic;
        importBonesOnBind = builder.importBonesOnBind;
        proceduralElementLimit = builder.proceduralElementLimit;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** The hierarchy as authored. Read only: instances copy it. */
    public RigHierarchy hierarchy() {
        return hierarchy;
    }

    public RigVariables.Layout variables() {
        return variables;
    }

    /** A fresh logic for one instance. */
    public RigLogic newLogic() {
        return logic.get();
    }

    /**
     * Whether an instance takes its bones from the skeleton it is bound to rather than from this definition: a rig
     * that works on whatever skeleton it is put on and finds its bones by name when it constructs.
     */
    public boolean importBonesOnBind() {
        return importBonesOnBind;
    }

    /** How many elements a construction may add before it is stopped, so a loop gone wrong cannot fill memory. */
    public int proceduralElementLimit() {
        return proceduralElementLimit;
    }

    /**
     * The events of its own naming this rig answers ({@link RigLogic#userEvent}), besides the built-in ones: what an
     * editor offers when a host's event queue is being chosen. Declared, because a logic written in Java cannot be
     * asked which names it would answer.
     */
    public List<String> userEvents() {
        return userEvents;
    }

    public static final class Builder {

        private final RigHierarchy hierarchy = new RigHierarchy();
        private RigVariables.Layout variables = RigVariables.Layout.EMPTY;
        private Supplier<? extends RigLogic> logic = () -> RigLogic.NONE;
        private boolean importBonesOnBind;
        private int proceduralElementLimit = 2000;
        private final List<String> userEvents = new ArrayList<>();

        private Builder() {}

        /** See {@link ControlRigDefinition#userEvents}. */
        public Builder userEvents(String... names) {
            userEvents.addAll(List.of(names));
            return this;
        }

        /** Adds elements to the authored hierarchy. */
        public Builder hierarchy(Consumer<RigHierarchyController> build) {
            build.accept(hierarchy.controller());
            return this;
        }

        public Builder variables(Consumer<RigVariables.Builder> declare) {
            RigVariables.Builder builder = new RigVariables.Builder();
            declare.accept(builder);
            variables = builder.build();
            return this;
        }

        public Builder variables(RigVariables.Layout layout) {
            variables = layout;
            return this;
        }

        /** How each instance's logic is made: usually a constructor reference. */
        public Builder logic(Supplier<? extends RigLogic> logic) {
            this.logic = logic;
            return this;
        }

        /** See {@link ControlRigDefinition#importBonesOnBind}. */
        public Builder importBonesOnBind() {
            importBonesOnBind = true;
            return this;
        }

        public Builder proceduralElementLimit(int limit) {
            proceduralElementLimit = limit;
            return this;
        }

        public ControlRigDefinition build() {
            return new ControlRigDefinition(this);
        }
    }
}
