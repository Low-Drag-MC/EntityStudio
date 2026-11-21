package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.List;

/**
 * Which pins of a rig graph may be wired together: execution to execution, and a value to a pin of the same rig
 * type. Nothing is converted on a wire, as nothing is when the graph is compiled; a number that is to be a vector
 * goes through a node that makes it one.
 *
 * <p>By rig type and not by Java class, which is what the editor compares otherwise: every array is one class, and
 * a wire from an array of numbers into a pin for an array of names would look right and not compile.
 */
public class RigGraphModel extends CustomGraphModelImpl {

    public RigGraphModel(Graph graph) {
        super(graph);
    }

    /** The rig's variables are the rig's, kept in its document: a graph of it declares none of its own. */
    @Override
    public List<TypeHandle> getVariableSupportTypes() {
        return List.of();
    }

    @Override
    public boolean canAssignTo(PortModel destination, PortModel source) {
        TypeHandle to = destination.getDataTypeHandle();
        TypeHandle from = source.getDataTypeHandle();
        boolean toFlow = TypeHandles.EXECUTION_FLOW.equals(to);
        boolean fromFlow = TypeHandles.EXECUTION_FLOW.equals(from);
        if (toFlow || fromFlow) {
            return toFlow && fromFlow;
        }
        RigType<?> wanted = RigTypeHandles.typeOf(to);
        return wanted != null && wanted == RigTypeHandles.typeOf(from);
    }
}
