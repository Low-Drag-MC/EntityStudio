package com.lowdragmc.entitystudio.gui.editor.script;

import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import org.jetbrains.annotations.Nullable;

/**
 * The canvas of every graph that holds script members — a script's, an ability's, a calculation's: LDLib2's, with
 * every script member in its node menu ({@link MemberLibrary}).
 *
 * <p>A subclass rather than a hook in LDLib2: the library takes any entry with any way of making a node, and this
 * is where a graph whose nodes include the member nodes adds its entries once the library has been built for it.
 * The one thing borrowed is LDLib2's folder paths, which {@code MemberLibrary} has to match.
 */
public class ScriptGraphView extends GraphView {

    @Override
    public GraphView loadGraph(@Nullable Graph graph) {
        super.loadGraph(graph);
        if (graph != null && graph.getSupportNodes().contains(MemberNodes.CallFunction.class)) {
            MemberLibrary.addTo(itemLibrary, graph.getClass());
        }
        return this;
    }
}
