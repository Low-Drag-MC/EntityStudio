package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyController;
import com.lowdragmc.entitystudio.core.controlrig.units.ControlRigUnits;
import com.lowdragmc.entitystudio.core.rigvm.RigCompiler;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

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

    @Nullable
    private final RigProgram program;

    @Nullable
    private final RigGraph graph;

    private final List<RigCompiler.Message> graphMessages;

    private ControlRigDefinition(Builder builder) {
        graph = builder.graph;
        userEvents = List.copyOf(builder.userEvents);
        hierarchy = builder.hierarchy;
        // nobody adds to the shared hierarchy after this; an instance works on its own copy
        hierarchy.setControllerEnabled(false);
        variables = builder.variables;
        logic = builder.logic;
        importBonesOnBind = builder.importBonesOnBind;
        proceduralElementLimit = builder.proceduralElementLimit;
        program = builder.program;
        graphMessages = builder.graphMessages;
    }

    /** The compiled graph this rig runs, or null for a rig whose logic is written in Java or did not compile. */
    private ControlRigDefinition(ControlRigDefinition from, RigHierarchy elements) {
        graph = from.graph;
        userEvents = from.userEvents;
        hierarchy = new RigHierarchy();
        hierarchy.copyFrom(elements);
        hierarchy.setControllerEnabled(false);
        variables = from.variables;
        logic = from.logic;
        importBonesOnBind = from.importBonesOnBind;
        proceduralElementLimit = from.proceduralElementLimit;
        program = from.program;
        graphMessages = from.graphMessages;
    }

    /**
     * A definition that is this one with other elements: the same variables and the same logic, which are shared
     * and not made again. A rig's logic is compiled from its graph and its variables and from nothing of its
     * elements (a node finds an element by name when it runs), so an editor that has only moved or added elements
     * has a new rig without compiling anything.
     *
     * @param elements copied
     */
    public ControlRigDefinition withHierarchy(RigHierarchy elements) {
        return new ControlRigDefinition(this, elements);
    }

    @Nullable
    public RigProgram program() {
        return program;
    }

    /**
     * The graph this rig's logic was compiled from, or null for a rig whose logic is written in Java: what somebody
     * looking at the rig run is shown it on, when there is no file of it to open.
     */
    @Nullable
    public RigGraph graph() {
        return graph;
    }

    /** What compiling the rig's graph said: its errors, with which there is no program, and its warnings. */
    public List<RigCompiler.Message> graphMessages() {
        return graphMessages;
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

        @Nullable
        private RigGraph graph;

        @Nullable
        private RigProgram program;

        private List<RigCompiler.Message> graphMessages = List.of();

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

        /** Makes the authored hierarchy a copy of another: everything added here before is replaced. */
        public Builder hierarchy(RigHierarchy source) {
            hierarchy.copyFrom(source);
            hierarchy.setControllerEnabled(true);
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

        /**
         * The rig's logic as a graph: compiled when the definition is built, against the variables declared here.
         * Its events of its own naming are added to {@link ControlRigDefinition#userEvents}.
         *
         * <p>A graph with something wrong in it still makes a definition: what is wrong is in
         * {@link ControlRigDefinition#graphMessages}, and a rig made from it stops at once, saying so, and lets its
         * animation through.
         */
        public Builder graph(RigGraph graph) {
            this.graph = graph;
            return this;
        }

        public ControlRigDefinition build() {
            if (graph != null) {
                ControlRigUnits.ensureRegistered();
                RigCompiler.Result result = RigCompiler.compile(
                        graph,
                        new RigCompiler.Settings(
                                variables, RigContext.class, RigCompiler.Settings.DEFAULT_BACK_JUMP_LIMIT));
                graphMessages = result.messages();
                RigProgram compiled = result.program();
                program = compiled;
                if (compiled == null) {
                    String first = result.errors().get(0).toString();
                    logic = () -> new RigLogic() {
                        @Override
                        public void construction(RigContext context) {
                            throw new IllegalStateException("the rig's graph did not compile: " + first);
                        }

                        @Override
                        public boolean supports(String event) {
                            return event.equals(RigEvents.CONSTRUCTION);
                        }
                    };
                } else {
                    logic = () -> new RigGraphLogic(compiled);
                    for (String event : new java.util.TreeSet<>(compiled.events())) {
                        if (!RigEvents.isBuiltIn(event) && !userEvents.contains(event)) {
                            userEvents.add(event);
                        }
                    }
                }
            }
            return new ControlRigDefinition(this);
        }
    }
}
