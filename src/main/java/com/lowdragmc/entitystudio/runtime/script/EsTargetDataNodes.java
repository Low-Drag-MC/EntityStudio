package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>Targeting</b> — Unreal's {@code Perform Targeting Async Action} (doc 41 §10.6), and the preset pin it shares with
 * the ability task that waits on one. Making, filtering and reading the target data it hands over are
 * {@link AbilitySystemLibrary}'s functions, as they are Unreal's {@code UAbilitySystemBlueprintLibrary}'s.
 */
public final class EsTargetDataNodes {

    public static final String TARGETING_GROUP = "es_targeting";

    private EsTargetDataNodes() {
    }

    /** Loaded by {@link EsScriptGraph}'s constructor, like every other node family here. */
    public static void init() {
    }

    /** The preset pin both targeting nodes carry. */
    static final String PRESET_PIN = "preset";

    static void definePresetPin(IPortDefinitionContext ctx) {
        ctx.addInputPort(PRESET_PIN, EsAssetTypeHandles.of(ESAssetKinds.TARGETING_PRESET))
                .withDefaultValue("").build();
    }

    /** The preset a reference names through the running tree's library, or null — said once. */
    @Nullable
    static TargetingPreset presetOf(@Nullable ScriptContext context, @Nullable String ref, String what) {
        if (context == null || context.tree() == null || ref == null || ref.isEmpty()) {
            return null;
        }
        TargetingPreset preset = context.tree().assets().get(ESAssetKinds.TARGETING_PRESET, ref);
        if (preset == null) {
            ESRpc.warnOnce("targeting-preset-missing:" + ref,
                    "{} names a targeting preset the library cannot resolve: '{}'", what, ref);
        }
        return preset;
    }

    static void writeResults(ExecContext ctx, @Nullable TargetingRequest request) {
        ctx.setOutput("targets", request == null ? List.of() : request.actors());
        ctx.setOutput("hitResults", request == null ? List.of() : request.hitResults());
        ctx.setOutput("targetData", request == null ? TargetDataHandle.EMPTY : request.toTargetData());
    }

    /** What an async search resumes its node with — taken once ({@link NodeResume}). */
    static final class Targeted extends NodeResume {
        private final TargetingRequest request;

        Targeted(NodeModel node, TargetingRequest request) {
            super(node);
            this.request = request;
        }

        TargetingRequest request() {
            return request;
        }
    }

    /**
     * <b>Perform Targeting</b> — Unreal's {@code Perform Targeting Async Action}
     * ({@code AsyncAction_PerformTargeting}): runs a preset from a body and hands over what it found.
     *
     * <p>{@code Next} continues at once; {@code Targeted} fires with the results — before {@code Next} when the
     * search runs now, from a later server tick with {@code Use Async Targeting}. With {@code Initial Targets}
     * wired it is Unreal's {@code Perform Filtering}: the preset's filters and sorts run over those bodies.
     */
    @NodeAttribute(name = "es_perform_targeting", group = TARGETING_GROUP, graphTypes = EsScriptGraph.class)
    public static class PerformTargeting extends AnnotatedNode {

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            definePresetPin(ctx);
        }

        /** Read by reflection for the pin's constant — the pin itself is defined above. */
        public String preset = "";
        @ExecInputPort
        public ExecutionFlow trigger;
        /** The body to search from. Unwired is this script's own — Unreal's {@code DefaultToSelf}. */
        @InputPort
        public Entity sourceActor;
        /** Who is responsible, when that is someone else — what "ignore the instigator" leaves out. */
        @InputPort
        public Entity instigator;
        @InputPort
        public List<Entity> initialTargets;
        /** Unreal's {@code bUseAsyncTargeting}: spread over server ticks, answering later. */
        @InputPort
        public boolean useAsyncTargeting = false;
        @ExecOutputPort
        public ExecutionFlow next;
        @ExecOutputPort
        public ExecutionFlow targeted;
        @OutputPort
        public List<Entity> targets;
        @OutputPort
        public List<HitResult> hitResults;
        @OutputPort
        public TargetDataHandle targetData;

        @Override
        @SuppressWarnings("unchecked")
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            Targeted done = context == null ? null : context.extra(Targeted.class);
            if (done != null && done.take(ctx.getNode())) {
                writeResults(ctx, done.request());
                ctx.flow("targeted");
                return;
            }
            Entity source = ctx.getInput("sourceActor", Entity.class, null);
            if (source == null && context != null) {
                source = context.hostEntity();
            }
            Entity instigator = ctx.getInput("instigator", Entity.class, null);
            Vec3 from = null;
            var tree = context == null ? null : context.tree();
            if (source == null && tree != null && tree.isPlaced()) {
                // a tree put in the level by itself is no actor: it searches from where it stands, for whoever it
                // was spawned for — the level comes from them, as Unreal's context has no world of its own
                from = tree.levelOrigin(1f);
                if (instigator == null) {
                    instigator = tree.instigator();
                }
            }
            TargetingSourceContext searching = new TargetingSourceContext(source, instigator, from, "", null);
            List<Entity> initial = ctx.getInput("initialTargets", List.class, null);
            TargetingPreset found = presetOf(context, ctx.getInput(PRESET_PIN, String.class, ""), "Perform Targeting");
            Boolean async = ctx.getInput("useAsyncTargeting", Boolean.class, false);
            var host = context == null ? null : context.latent();
            if (async != null && async && host != null) {
                NodeModel node = ctx.getNode();
                // held by the host until it answers — so the chain it resumes can read what ran before it — and
                // taken back with the graph
                AtomicReference<TargetingRequest> started = new AtomicReference<>();
                Runnable back = host.holdExternalWait(() -> Targeting.remove(started.get()));
                started.set(Targeting.startAsync(found, searching, initial == null ? List.of() : initial, request -> {
                    back.run();
                    host.resume(node, new Targeted(node, request));
                }));
                writeResults(ctx, null);
                ctx.flow("next");
                return;
            }
            writeResults(ctx, Targeting.execute(found, searching, initial == null ? List.of() : initial));
            ctx.pushSequence(List.of("targeted", "next"));
        }
    }
}
