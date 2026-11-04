package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;

import java.util.List;

/**
 * The Event Graph's model — a script graph's (KilaGraph's rules and every script's own), with the Animation Blueprint's
 * variable table.
 *
 * <p><b>Variables: KilaGraph's types plus a reference into each asset library</b>, not a script's object, component,
 * tag and colour as well: the blackboard here <i>is</i> the blueprint's variable table (design doc 39 §6), and what that
 * table stores for the pose graph to read is what it can declare.
 *
 * <p><b>The asset kinds are what make a blueprint reusable</b>: a {@code Clip} variable is "which animation does this
 * play", and swapping it on the component swaps the animation without touching the graph. Their value is the library
 * path — a plain {@code String}, so it lands in the reference lane — and the handle carries that library's picker.
 */
public class EsEventGraphModel extends EsScriptGraph.ScriptGraphModel {

    public EsEventGraphModel(EsEventGraph graph) {
        super(graph);
    }

    @Override
    protected List<TypeHandle> variableTypes() {
        return EsAssetTypeHandles.all();
    }

    // ⚠️ canCreateVariableNode is NOT overridden any more. It used to answer false, because
    // LDLib2's VariableNodeModel reads KilaGraph's VariableStore while an ABP variable lives in the
    // AnimGraphInstance's float block — so such a node missed our values, fell back to the
    // declaration's default and read that same number for ever. Both sides read the same numbers
    // now (EventGraphVariables seeds and harvests around each run, doc 39 V5), so dragging a
    // variable out of the blackboard spawns a node that works, the same as dragging one out of the
    // ABP outliner always did.
}
