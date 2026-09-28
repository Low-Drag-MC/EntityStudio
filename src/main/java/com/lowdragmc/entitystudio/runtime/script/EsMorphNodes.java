package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;

import java.util.ArrayList;

/**
 * Reading a morph target weight from a script — design doc 31 §3.4.
 *
 * <p>Setting and clearing are the renderer's own script functions ({@code MeshRendererBase.setMorphWeight},
 * {@code clearMorphWeights}, doc 47), which reach every renderer of the target. This one stays a node because
 * it picks <b>which</b> renderer answers — the first that has anything to say about the name — which is logic,
 * not a call.
 *
 * <p>The other way a weight is set is an <b>animation curve</b> of the same name, which the blueprint pushes
 * every frame and which wins while it lasts (see {@code MeshRendererBase.setCurveMorphWeight}).
 */
public final class EsMorphNodes {

    static final String GROUP = "es_morph";

    private EsMorphNodes() {
    }

    /** What a named shape's weight is right now — the curve's while one is driving it. */
    @NodeAttribute(name = "es_get_morph_weight", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMorphWeight extends AnnotatedNode {
        @InputPort
        public String morph = "";
        /** What to ask about: an object of the tree, or one of its renderers; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        @OutputPort
        public float out;

        @Override
        public void evaluate(EvalContext ctx) {
            String name = ctx.getInput("morph", String.class, "");
            float weight = 0f;
            if (name != null && !name.isEmpty()) {
                for (MeshRendererBase renderer : ScriptTargets.components(ctx, EsScriptEnv.contextOf(ctx),
                        "Get Morph Weight", MeshRendererBase.class, new ArrayList<>())) {
                    // the first renderer that has anything to say about this name
                    if (renderer.morphTargetsInUse().contains(name)) {
                        weight = renderer.morphWeight(name);
                        break;
                    }
                }
            }
            ctx.setOutput("out", weight);
        }
    }
}
