package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import java.util.List;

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
     * A graph of the rig has changed: says what is wrong with the rig as it now stands, for that graph's own bar.
     * Nothing by default.
     */
    default void graphChanged(RigEditorGraph graph, GraphLogger logger) {}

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
