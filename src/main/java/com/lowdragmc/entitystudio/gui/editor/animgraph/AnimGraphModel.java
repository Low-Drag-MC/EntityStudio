package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.List;

/**
 * Connection rules for all three animation graph types (design doc 06 §3.1):
 *
 * <ul>
 *   <li>POSE connects only to POSE (space mismatches and pose→value are rejected; conversion is an explicit node);
 *   <li>FLOAT ↔ INT freely (the runtime carries ints as floats);
 *   <li>wide values to wide values, numbers never to wide values;
 *   <li>everything else falls back to the framework's strict rules.
 * </ul>
 *
 * <p>Never use {@code TypeHandle.isAssignableFrom}: it compares a handle against itself (an LDLib2 bug). This override
 * is the single source of wire validation.
 */
public class AnimGraphModel extends CustomGraphModelImpl {

    public AnimGraphModel(Graph graph) {
        super(graph);
    }

    @Override
    protected String getNodeDiscriminator(AbstractNodeModel node) {
        if (node instanceof StateMachineNodeModel) return "es_state_machine";
        return super.getNodeDiscriminator(node);
    }

    @Override
    protected AbstractNodeModel createNodeFromDiscriminator(String type) {
        if ("es_state_machine".equals(type)) return new StateMachineNodeModel();
        return super.createNodeFromDiscriminator(type);
    }

    /**
     * No graph-level variables anywhere: the Animation Blueprint owns the only variable table (design doc 14 §2.4), and
     * no dive level shows the framework blackboard panel.
     */
    @Override
    public List<TypeHandle> getVariableSupportTypes() {
        return List.of();
    }

    @Override
    public boolean canAssignTo(PortModel destination, PortModel source) {
        TypeHandle dst = destination.getDataTypeHandle();
        TypeHandle src = source.getDataTypeHandle();

        boolean dstPose = dst.equals(AnimTypeHandles.POSE_LOCAL);
        boolean srcPose = src.equals(AnimTypeHandles.POSE_LOCAL);
        if (dstPose || srcPose) {
            return dstPose && srcPose;
        }
        if (isNumeric(dst) && isNumeric(src)) {
            return true;
        }
        // Wide values connect to wide values, and the compiler decides whether the widths agree. Not by
        // handle identity or bound class: the vector nodes declare Vector3 pins because a pin must name
        // one type, but their maths is width-generic, so refusing a width-4 value would forbid a wire that
        // compiles and runs. The author gets a compile error naming both widths instead: the same graph
        // feeds three consumers, and only the compiler sees the whole expression.
        if (isWide(dst) && isWide(src)) {
            return true;
        }
        // a number and a wide value are different shapes, and nothing downstream would make sense of it
        if (isWide(dst) != isWide(src)) {
            return false;
        }
        return super.canAssignTo(destination, source);
    }

    private static boolean isNumeric(TypeHandle handle) {
        return handle.equals(TypeHandles.FLOAT) || handle.equals(TypeHandles.INT);
    }

    /** More than one component: a vector pin, or any registered type wider than a scalar. */
    private static boolean isWide(TypeHandle handle) {
        if (handle.equals(AnimTypeHandles.VECTOR)) {
            return true;
        }
        var type = EsTypeHandles.varTypeOf(handle);
        return type != null && type.width() > 1;
    }
}
