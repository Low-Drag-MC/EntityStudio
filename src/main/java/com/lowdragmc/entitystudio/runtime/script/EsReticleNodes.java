package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;

/**
 * <b>What a reticle's script can call on it</b> — Unreal's {@code AGameplayAbilityWorldReticle}'s one
 * {@code BlueprintCallable}. Its events are {@link WorldReticleComponent}'s declared events, heard through the
 * {@code Event} node like any other.
 */
public final class EsReticleNodes {

    public static final String GROUP = "es_reticle";

    private EsReticleNodes() {
    }

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {
    }

    /**
     * <b>Turns a reticle towards the caster</b> — Unreal's {@code FaceTowardSource}. A reticle already does it
     * every frame the way its settings say; this is for a script that wants the other way.
     */
    @NodeAttribute(name = "es_reticle_face_toward_source", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FaceTowardSource extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** The reticle; unwired, the one this script's object carries or the first below it. */
        @InputPort
        public ESTarget target;
        /** About the up axis only. */
        @InputPort
        public boolean faceIn2D = true;

        @Override
        public void execute(ExecContext ctx) {
            WorldReticleComponent reticle = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx),
                    "Face Toward Source", WorldReticleComponent.class);
            if (reticle != null) {
                Boolean flat = ctx.getInput("faceIn2D", Boolean.class, true);
                reticle.faceTowardSource(flat == null || flat);
            }
            ctx.flow("next");
        }
    }
}
