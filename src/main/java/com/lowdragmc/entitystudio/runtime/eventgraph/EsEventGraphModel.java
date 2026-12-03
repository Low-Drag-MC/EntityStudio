package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.ArrayList;
import java.util.List;

/**
 * The Event Graph's model — a script graph's (KilaGraph's rules and every script's own), with the Animation Blueprint's
 * variable table.
 *
 * <p>Variables: KilaGraph's types plus a reference into each asset library and a component, not a script's object, tag
 * and colour as well. The blackboard here is the blueprint's variable table (doc 39 §6), and what that table stores for
 * the pose graph to read is what it can declare.
 *
 * <p>The asset kinds are what make a blueprint reusable: a {@code Clip} variable is "which animation does this play",
 * and swapping it on the component swaps the animation without touching the graph. Their value is the library path —
 * a plain {@code String}, so it lands in the reference lane — and the handle carries that library's picker.
 *
 * <p>A component is what Copy Pose From Mesh's Source pin reads (doc 76 §10.5): exposed, an instance picks the
 * component of its tree, as it picks a clip.
 */
public class EsEventGraphModel extends EsScriptGraph.ScriptGraphModel {

    public EsEventGraphModel(EsEventGraph graph) {
        super(graph);
    }

    @Override
    protected List<TypeHandle> variableTypes() {
        List<TypeHandle> types = new ArrayList<>(EsAssetTypeHandles.all());
        types.add(EsScriptTypeHandles.COMPONENT);
        return types;
    }

    // canCreateVariableNode is not overridden: LDLib2's VariableNodeModel reads KilaGraph's VariableStore while an ABP
    // variable lives in the AnimGraphInstance's float block, and EventGraphVariables seeds the store before each run
    // (doc 39 V5), so a variable dragged out of the blackboard spawns a node that works, as one dragged out of the ABP
    // outliner does. It used to answer false, when such a node read the declaration's default for ever.
}
