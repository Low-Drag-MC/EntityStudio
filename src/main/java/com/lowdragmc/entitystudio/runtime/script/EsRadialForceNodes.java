package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;

/**
 * <b>What a script says to a Radial Force</b> — Unreal's {@code FireImpulse} on a {@code URadialForceComponent}.
 * Thin: {@link RadialForceComponent} is the API. Its {@code Activate} / {@code Deactivate} is every component's
 * {@code Set Component Enabled}.
 */
public final class EsRadialForceNodes {

    private EsRadialForceNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    /** <b>Fire Impulse</b> — one shove on everything in the Radial Force's reach; see {@link RadialForceComponent#fireImpulse}. */
    @NodeAttribute(name = "es_radial_force_fire_impulse", group = EsMovementNodes.GROUP, graphTypes = EsScriptGraph.class)
    public static class FireImpulse extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** The Radial Force, or an object carrying one; unwired, the script's owner. */
        @InputPort
        public ESTarget target;
        /** How many bodies it reached — none on a client, where nothing is pushed. */
        @OutputPort
        public int reached;

        @Override
        public void execute(ExecContext ctx) {
            RadialForceComponent force = ScriptTargets.component(ctx, EsScriptEnv.contextOf(ctx), "Fire Impulse",
                    RadialForceComponent.class);
            ctx.setOutput("reached", force == null ? 0 : force.fireImpulse().size());
            ctx.flow("next");
        }
    }

}
