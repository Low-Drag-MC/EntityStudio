package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptEnv;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;

import java.util.function.BiConsumer;

/**
 * <b>Changing what the keys mean, for a while</b> — Unreal's {@code Add Mapping Context} and
 * {@code Remove Mapping Context} ({@link MappingContexts}): an ability that aims adds a context in which the mouse
 * buttons confirm and cancel, and takes it away when it ends.
 *
 * <p>⚠️ On the machine whose player steers the body, and nowhere else — Unreal's are the local player's subsystem,
 * which a server and another player's copy do not have. There they do nothing.
 */
public final class EsMappingContextNodes {

    private static final String GROUP = "es_input";
    /** The context asset. */
    public static final String CONTEXT_PIN = "mappingContext";

    private EsMappingContextNodes() {
    }

    /** Class-load trigger; the registry scan finds the nested classes by annotation. */
    public static void init() {
    }

    private static void defineContextPin(IPortDefinitionContext ctx) {
        ctx.addInputPort(CONTEXT_PIN, EsAssetTypeHandles.of(ESAssetKinds.INPUT_CONTEXT))
                .withDefaultValue("")
                .build();
    }

    /**
     * The context and {@link #IGNORE_HELD_PIN}, when this is the machine whose player steers the script's body.
     */
    private static void locally(ExecContext ctx, BiConsumer<String, Boolean> request) {
        ScriptContext script = EsScriptEnv.contextOf(ctx);
        String ref = ctx.getInput(CONTEXT_PIN, String.class, "");
        if (script != null && script.isClient() && script.isLocallyControlled() && ref != null && !ref.isEmpty()) {
            Boolean ignore = ctx.getInput(IGNORE_HELD_PIN, Boolean.class, true);
            request.accept(ref, ignore == null || ignore);
        }
    }

    /**
     * Unreal's {@code FModifyContextOptions::bIgnoreAllPressedKeysUntilRelease}, on by default there too: a key
     * already down as the change takes effect means nothing to an on/off action it newly binds until let go.
     */
    public static final String IGNORE_HELD_PIN = "ignoreAllPressedKeysUntilRelease";

    /** Unreal's {@code AddMappingContext}: the context's keys mean what it says, above lower-priority ones. */
    @NodeAttribute(name = "es_add_mapping_context", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AddMappingContext extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** See {@link #IGNORE_HELD_PIN}. */
        @InputPort
        public boolean ignoreAllPressedKeysUntilRelease = true;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContextPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            locally(ctx, MappingContexts::add);
            ctx.flow("next");
        }
    }

    /** Unreal's {@code RemoveMappingContext}: one of the times it was added. */
    @NodeAttribute(name = "es_remove_mapping_context", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveMappingContext extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** See {@link #IGNORE_HELD_PIN}. */
        @InputPort
        public boolean ignoreAllPressedKeysUntilRelease = true;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineContextPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            locally(ctx, MappingContexts::remove);
            ctx.flow("next");
        }
    }
}
