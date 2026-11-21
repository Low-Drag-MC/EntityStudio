package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.RigNameSets;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * What a rig graph being edited belongs to: the rig's variables and the functions its graphs can call, which a
 * node's pins may depend on, and whoever is told when a graph has changed. A rig's document in the editor; a
 * plain table for a graph put together in code ({@link #of}).
 */
public interface RigGraphHost {

    /** The rig's variables, in their order. */
    List<RigVariables.Variable> variables();

    /**
     * The functions the rig's graphs can call, each as its name and what it takes and gives. The bodies are not
     * asked for here and may be empty.
     */
    List<RigGraph.Function> functions();

    /**
     * The events of the author's own that the rig's graphs handle, by name: what a node that runs an event may
     * name. None by default.
     */
    default List<String> customEvents() {
        return List.of();
    }

    /**
     * The rig's elements as they are authored, for a pin that names one to be picked from; null for a graph that
     * belongs to no rig, whose pins are then typed.
     */
    @Nullable
    default RigHierarchy hierarchy() {
        return null;
    }

    /**
     * A graph of the rig has changed: says what is wrong with the rig as it now stands, for that graph's own bar.
     * Nothing by default.
     */
    default void graphChanged(RigEditorGraph graph, GraphLogger logger) {}

    /** What is wrong with a node, as the rig last compiled: an error, or a warning. */
    record NodeMessage(boolean error, String text) {}

    /**
     * What the rig's last compiling said about a node of one of its graphs, or null for nothing: what the node is
     * marked with where it is drawn. The worst of them, when it said more than one thing.
     */
    @Nullable
    default NodeMessage messageOf(UUID node) {
        return null;
    }

    /**
     * The names a text pin is picked from, for a pin that says its text is one of a set
     * ({@link com.lowdragmc.entitystudio.core.rigvm.RigUnit.Pin#choices}): the rig's controls, its curves. Null for
     * a set this host does not know, whose pin is then typed as text.
     */
    @Nullable
    default List<String> names(String set) {
        return RigNameSets.of(set, hierarchy());
    }

    /** The rig's graphs as the rig is running them, for the canvas to draw; null where nothing runs them. */
    @Nullable
    default RigGraphRun run() {
        return null;
    }

    static RigGraphHost of(List<RigVariables.Variable> variables, List<RigGraph.Function> functions) {
        List<RigVariables.Variable> fixedVariables = List.copyOf(variables);
        List<RigGraph.Function> fixedFunctions = List.copyOf(functions);
        return new RigGraphHost() {
            @Override
            public List<RigVariables.Variable> variables() {
                return fixedVariables;
            }

            @Override
            public List<RigGraph.Function> functions() {
                return fixedFunctions;
            }
        };
    }
}
