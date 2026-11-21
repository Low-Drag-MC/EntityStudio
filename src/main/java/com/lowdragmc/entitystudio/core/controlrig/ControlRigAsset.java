package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import java.util.ArrayList;
import java.util.List;

/**
 * A rig as it is authored and saved: the elements it starts with, the variables it declares, its graph, and a few
 * settings. What an editor changes and a file holds; a {@link ControlRigDefinition}, which is what runs, is made
 * from it ({@link #define}) and is never changed afterwards.
 *
 * <p>Everything a definition built in Java with a graph can say, this can: a rig put together with
 * {@link ControlRigDefinition#builder} and {@code RigGraphBuilder} can be written down as one of these, saved, and
 * opened in the editor. A rig whose logic is a Java class cannot: a class is not something a file holds.
 *
 * @implNote Unreal's Control Rig asset as its editor sees it: the hierarchy, the graph model and the variables,
 *     before any of it is compiled.
 */
public final class ControlRigAsset {

    private final RigHierarchy hierarchy = new RigHierarchy();
    private final List<RigVariables.Variable> variables = new ArrayList<>();
    private RigGraph graph = RigGraph.EMPTY;
    private boolean importBonesOnBind;
    private int proceduralElementLimit = 2000;

    /** The elements the rig starts with. To be changed through its controller. */
    public RigHierarchy hierarchy() {
        return hierarchy;
    }

    /** The variables the rig declares, in their order. To be changed in place. */
    public List<RigVariables.Variable> variables() {
        return variables;
    }

    public RigGraph graph() {
        return graph;
    }

    public ControlRigAsset setGraph(RigGraph graph) {
        this.graph = graph;
        return this;
    }

    /** See {@link ControlRigDefinition#importBonesOnBind}. */
    public boolean importBonesOnBind() {
        return importBonesOnBind;
    }

    public ControlRigAsset setImportBonesOnBind(boolean importBonesOnBind) {
        this.importBonesOnBind = importBonesOnBind;
        return this;
    }

    /** See {@link ControlRigDefinition#proceduralElementLimit}. */
    public int proceduralElementLimit() {
        return proceduralElementLimit;
    }

    public ControlRigAsset setProceduralElementLimit(int limit) {
        this.proceduralElementLimit = limit;
        return this;
    }

    /**
     * The rig this comes to: its graph compiled against its variables, its elements copied. What is wrong with the
     * graph is in the definition's {@link ControlRigDefinition#graphMessages}; a definition is made either way.
     */
    public ControlRigDefinition define() {
        ControlRigDefinition.Builder builder = ControlRigDefinition.builder()
                .hierarchy(hierarchy)
                .variables(new RigVariables.Layout(variables))
                .proceduralElementLimit(proceduralElementLimit)
                .graph(graph);
        if (importBonesOnBind) {
            builder.importBonesOnBind();
        }
        return builder.build();
    }

    /** A copy that shares nothing with this that either could change. */
    public ControlRigAsset copy() {
        ControlRigAsset copy = new ControlRigAsset();
        copy.hierarchy.copyFrom(hierarchy);
        copy.variables.addAll(variables);
        copy.graph = graph;
        copy.importBonesOnBind = importBonesOnBind;
        copy.proceduralElementLimit = proceduralElementLimit;
        return copy;
    }
}
