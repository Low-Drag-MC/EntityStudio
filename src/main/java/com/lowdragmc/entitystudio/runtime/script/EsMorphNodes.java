package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import org.jetbrains.annotations.Nullable;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;

import java.util.ArrayList;

/**
 * Morph target weights from a script — design doc 31 §3.4, Unreal's {@code SetMorphTarget}
 * ({@code AnimInstance.cpp:4506-4511}).
 *
 * <p>The other way a weight is set is an <b>animation curve</b> of the same name, which the
 * blueprint pushes every frame and which wins while it lasts (see
 * {@code MeshRendererBase.setCurveMorphWeight}). This is the gameplay half: a face a quest decided
 * on, not one an animation is playing.
 */
public final class EsMorphNodes {

    static final String GROUP = "es_morph";

    private EsMorphNodes() {
    }

    /**
     * Every mesh renderer of the target's tree — the weight is set by <b>name</b>, so a character
     * whose head and body are separate meshes takes one call rather than one per mesh.
     *
     * <p>⚠️ Not "the renderer that has that shape": the mesh may not have resolved yet, and a name
     * that belongs to a mesh the renderer is about to be pointed at is an ordinary thing for a
     * script to set ahead of time.
     */
    private static java.util.List<MeshRendererBase> renderersOf(ExecContext ctx,
                                                                @Nullable ScriptContext context, String what) {
        return ScriptTargets.components(ctx, context, what, MeshRendererBase.class, new ArrayList<>());
    }

    private static java.util.List<MeshRendererBase> renderersOf(EvalContext ctx,
                                                                @Nullable ScriptContext context, String what) {
        return ScriptTargets.components(ctx, context, what, MeshRendererBase.class, new ArrayList<>());
    }

    /** {@code SetMorphTarget}: how far this character is deformed towards a named shape. */
    @NodeAttribute(name = "es_set_morph_weight", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetMorphWeight extends AnnotatedNode {
        /** Unreal's {@code MorphTargetName} pin. */
        @InputPort
        public String morph = "";
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree, or one of its renderers; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        @InputPort
        public float weight;
        /** Whether any renderer took it: false for an empty name, or a target with none under it. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            String name = ctx.getInput("morph", String.class, "");
            boolean set = false;
            if (name != null && !name.isEmpty()) {
                ScriptContext context = EsScriptEnv.contextOf(ctx);
                Float value = ctx.getInput("weight", Float.class, 0f);
                for (MeshRendererBase renderer : renderersOf(ctx, context, "Set Morph Weight")) {
                    renderer.setMorphWeight(name, value == null ? 0f : value);
                    set = true;
                }
            }
            ctx.setOutput("ok", set);
            ctx.flow("next");
        }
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
                ScriptContext context = EsScriptEnv.contextOf(ctx);
                for (MeshRendererBase renderer : renderersOf(ctx, context, "Get Morph Weight")) {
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

    /** Back to the neutral face: forgets every scripted weight. Curves keep driving what they drive. */
    @NodeAttribute(name = "es_clear_morph_weights", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClearMorphWeights extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to act on: an object of the tree, or one of its renderers; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        /** Whether any renderer was cleared. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            boolean cleared = false;
            for (MeshRendererBase renderer : renderersOf(ctx, context, "Clear Morph Weights")) {
                renderer.clearMorphWeights();
                cleared = true;
            }
            ctx.setOutput("ok", cleared);
            ctx.flow("next");
        }
    }
}
