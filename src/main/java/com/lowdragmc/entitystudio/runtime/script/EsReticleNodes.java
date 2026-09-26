package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticle;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A reticle's script</b> — the events Unreal's {@code AGameplayAbilityWorldReticle} Blueprint implements,
 * as entries on a Script of the reticle's prefab (doc 41 §17.10 H). The look of a reticle is the prefab; this
 * is how it reacts: turn red when the aim cannot go there, grow to the area it covers, light up over a body.
 */
public final class EsReticleNodes {

    public static final String GROUP = "es_reticle";

    private EsReticleNodes() {
    }

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {
    }

    @Nullable
    static WorldReticle.ReticleEvent eventOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(WorldReticle.ReticleEvent.class);
    }

    /**
     * <b>The aim became good, or stopped being</b> — Unreal's {@code OnValidTargetChanged}. ⚠️ Only on a change:
     * a reticle starts out valid, so the first thing a reticle that cannot be placed hears is this with false.
     */
    @NodeAttribute(name = "es_on_reticle_valid_target_changed", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnValidTargetChanged extends AnnotatedNode implements ScriptHostedEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public boolean valid;

        @Override
        public void execute(ExecContext ctx) {
            WorldReticle.ReticleEvent event = eventOf(ctx);
            ctx.setOutput("valid", event != null && event.flag());
            ctx.flow("next");
        }
    }

    /** <b>The aim went onto a body, or off it</b> — Unreal's {@code OnTargetingAnActor}; only on a change. */
    @NodeAttribute(name = "es_on_reticle_targeting_an_actor", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnTargetingAnActor extends AnnotatedNode implements ScriptHostedEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public boolean targeting;

        @Override
        public void execute(ExecContext ctx) {
            WorldReticle.ReticleEvent event = eventOf(ctx);
            ctx.setOutput("targeting", event != null && event.flag());
            ctx.flow("next");
        }
    }

    /**
     * <b>The reticle was handed its parameters</b> — Unreal's {@code OnParametersInitialized}: the area it stands
     * for ({@code AOE Scale}), which a circle scales itself to.
     */
    @NodeAttribute(name = "es_on_reticle_parameters_initialized", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnParametersInitialized extends AnnotatedNode implements ScriptHostedEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public Vector3f aoeScale;

        @Override
        public void execute(ExecContext ctx) {
            WorldReticle.ReticleEvent event = eventOf(ctx);
            ctx.setOutput("aoeScale", event == null ? new Vector3f() : new Vector3f(event.vector()));
            ctx.flow("next");
        }
    }

    /** <b>A number was set on the reticle</b> — Unreal's {@code SetReticleMaterialParamFloat}, which its Blueprint implements. */
    @NodeAttribute(name = "es_on_reticle_material_param_float", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMaterialParamFloat extends AnnotatedNode implements ScriptHostedEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String paramName = "";
        @OutputPort
        public float value;

        @Override
        public void execute(ExecContext ctx) {
            WorldReticle.ReticleEvent event = eventOf(ctx);
            ctx.setOutput("paramName", event == null ? "" : event.name());
            ctx.setOutput("value", event == null ? 0f : event.value());
            ctx.flow("next");
        }
    }

    /** <b>A vector was set on the reticle</b> — Unreal's {@code SetReticleMaterialParamVector}. */
    @NodeAttribute(name = "es_on_reticle_material_param_vector", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMaterialParamVector extends AnnotatedNode implements ScriptHostedEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String paramName = "";
        @OutputPort
        public Vector3f value;

        @Override
        public void execute(ExecContext ctx) {
            WorldReticle.ReticleEvent event = eventOf(ctx);
            ctx.setOutput("paramName", event == null ? "" : event.name());
            ctx.setOutput("value", event == null ? new Vector3f() : new Vector3f(event.vector()));
            ctx.flow("next");
        }
    }

    /**
     * <b>Turns the reticle this script is on towards the caster</b> — Unreal's {@code FaceTowardSource}. A
     * reticle already does it every frame the way its settings say; this is for a script that wants the other way.
     */
    @NodeAttribute(name = "es_reticle_face_toward_source", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FaceTowardSource extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** About the up axis only. */
        @InputPort
        public boolean faceIn2D = true;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            WorldReticle reticle = context == null || context.owner() == null ? null
                    : WorldReticle.of(context.owner().tree());
            if (reticle != null) {
                Boolean flat = ctx.getInput("faceIn2D", Boolean.class, true);
                reticle.faceTowardSource(flat == null || flat);
            }
            ctx.flow("next");
        }
    }
}
