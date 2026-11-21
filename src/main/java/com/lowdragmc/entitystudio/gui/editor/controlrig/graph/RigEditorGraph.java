package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.units.ControlRigUnits;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphNodeRegistry;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A Control Rig's graph as the graph editor holds it: the rig's main graph, or the body of one of its functions.
 * Every node of it is a {@link RigGraphNode}, which says what sort of node it is and draws the pins that sort has
 * ({@link RigNodeShape}); what the game runs is made from it by {@link RigGraphFrontend}, and a graph the game
 * runs is drawn as one of these by {@link RigGraphAuthoring}.
 *
 * <p>Belongs to a {@link RigGraphHost}, which a variable's node and a function's call draw their pins from. Until
 * it is given one ({@link #attach}) it has no variables and no functions, and such nodes are drawn without the pins
 * that depend on them.
 */
public class RigEditorGraph extends Graph {

    public static final GraphNodeRegistry NODE_REGISTRY = GraphNodeRegistry.create(
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "rig_graph"), RigEditorGraph.class);

    private static final RigGraphHost NOBODY = RigGraphHost.of(List.of(), List.of());

    private RigGraphHost host = NOBODY;

    /** The function whose body this is, by name; empty for the rig's main graph. */
    private String function = "";

    static {
        // The node library registers itself the first time a rig is compiled, and a graph here can be drawn before
        // any has been: a node of a library nobody has registered yet is a node with no pins, drawn without a
        // complaint and saved without its wires.
        ControlRigUnits.ensureRegistered();
    }

    public RigEditorGraph() {}

    /**
     * Says whose graph this is.
     *
     * @param function the name of the function this is the body of, or empty for the main graph
     */
    public RigEditorGraph attach(RigGraphHost host, String function) {
        this.host = host;
        this.function = function;
        return this;
    }

    public RigGraphHost host() {
        return host;
    }

    /** The function whose body this is, by name; empty for the rig's main graph. */
    public String function() {
        return function;
    }

    /** Where a node of this graph finds the variables and functions its pins depend on. */
    public RigNodeShape.Context shapeContext() {
        return new RigNodeShape.Context() {
            @Override
            @Nullable
            public RigType<?> variableType(String name) {
                for (RigVariables.Variable variable : host.variables()) {
                    if (variable.name().equals(name)) {
                        return variable.type();
                    }
                }
                return null;
            }

            @Override
            @Nullable
            public RigGraph.Function function(String name) {
                for (RigGraph.Function declared : host.functions()) {
                    if (declared.name().equals(name)) {
                        return declared;
                    }
                }
                return null;
            }

            @Override
            @Nullable
            public RigGraph.Function enclosing() {
                return function.isEmpty() ? null : function(function);
            }
        };
    }

    @Override
    public void onGraphChanged(GraphLogger logger) {
        super.onGraphChanged(logger);
        host.graphChanged(this, logger);
    }

    @Override
    public List<Class<? extends Node>> getSupportNodes() {
        return NODE_REGISTRY.getNodeClasses();
    }

    /**
     * Nothing: the one node class there is stands for every sort of node, and is not something to add by itself.
     * The menu has an entry for each node of the node library and each of the graph's own instead
     * ({@code RigNodeLibrary}).
     */
    @Override
    public List<Class<? extends Node>> getLibrarySupportNodes() {
        return List.of();
    }

    @Override
    protected CustomGraphModelImpl createGraphModel() {
        return new RigGraphModel(this);
    }

    /**
     * Named here so that the editor does not make one of every node to find out: a node that has not been told what
     * it is has no pins to find.
     */
    @Override
    public List<TypeHandle> getSupportTypes() {
        return List.of(
                RigTypeHandles.of(RigType.FLOAT),
                RigTypeHandles.of(RigType.INT),
                RigTypeHandles.of(RigType.BOOL),
                RigTypeHandles.of(RigType.STRING),
                RigTypeHandles.of(RigType.VECTOR3),
                RigTypeHandles.of(RigType.QUAT),
                RigTypeHandles.of(RigType.TRANSFORM),
                RigTypeHandles.of(RigElementKey.TYPE));
    }

    /** No constant nodes in the menu: a value is typed on the pin it is for, or held by a Constant node. */
    @Override
    public List<TypeHandle> getLibrarySupportTypes() {
        return List.of();
    }
}
