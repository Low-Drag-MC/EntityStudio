package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * <b>A mesh's materials, set from a script</b> — Unreal's {@code UMeshComponent} material parameter calls
 * ({@code MeshComponent.h:208-218}): a value set on every material a renderer draws with that has a parameter of
 * the name, for that renderer alone.
 */
public final class EsMaterialNodes {

    static final String GROUP = "es_material";

    private EsMaterialNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    /** The renderers the target means — one, or every one on the object; unwired, the script's owner's. */
    private static boolean onEach(ExecContext ctx, String node, Consumer<MeshRendererBase> set) {
        List<MeshRendererBase> renderers = ScriptTargets.components(ctx, EsScriptEnv.contextOf(ctx), node,
                MeshRendererBase.class, new ArrayList<>());
        renderers.forEach(set);
        return !renderers.isEmpty();
    }

    /** Unreal's {@code SetScalarParameterValueOnMaterials}. */
    @NodeAttribute(name = "es_set_scalar_parameter_value_on_materials", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetScalarParameterValueOnMaterials extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String parameterName = "";
        @InputPort
        public float parameterValue;
        /** Whether a renderer took it. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            String name = ctx.getInput("parameterName", String.class, "");
            float value = ctx.getFloat("parameterValue", 0f);
            ctx.setOutput("ok", onEach(ctx, "Set Scalar Parameter Value On Materials",
                    renderer -> renderer.setScalarParameterValueOnMaterials(name, value)));
            ctx.flow("next");
        }
    }

    /** Unreal's {@code SetVectorParameterValueOnMaterials}: the vector as a colour with full alpha. */
    @NodeAttribute(name = "es_set_vector_parameter_value_on_materials", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetVectorParameterValueOnMaterials extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String parameterName = "";
        @InputPort
        public Vector3f parameterValue = new Vector3f();
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            String name = ctx.getInput("parameterName", String.class, "");
            Vector3f value = ctx.getInput("parameterValue", Vector3f.class, new Vector3f());
            ctx.setOutput("ok", onEach(ctx, "Set Vector Parameter Value On Materials",
                    renderer -> renderer.setVectorParameterValueOnMaterials(name, value)));
            ctx.flow("next");
        }
    }

    /** Unreal's {@code SetColorParameterValueOnMaterials}. */
    @NodeAttribute(name = "es_set_color_parameter_value_on_materials", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetColorParameterValueOnMaterials extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String parameterName = "";
        @InputPort
        public Vector4f parameterValue = new Vector4f(1f, 1f, 1f, 1f);
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            String name = ctx.getInput("parameterName", String.class, "");
            Vector4f value = ctx.getInput("parameterValue", Vector4f.class, new Vector4f(1f, 1f, 1f, 1f));
            ctx.setOutput("ok", onEach(ctx, "Set Color Parameter Value On Materials",
                    renderer -> renderer.setColorParameterValueOnMaterials(name, value)));
            ctx.flow("next");
        }
    }
}
