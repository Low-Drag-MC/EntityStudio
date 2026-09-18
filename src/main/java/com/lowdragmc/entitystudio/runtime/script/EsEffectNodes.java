package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Gameplay effects and attributes in a script</b> — Unreal's
 * {@code ApplyGameplayEffectToTarget} and {@code GetNumericAttribute}, as nodes.
 *
 * <p>Two of them, which is the whole of M1's authoring surface for the layer (doc 33 §6.1b):
 * apply an effect to a body, and read a number off one.
 *
 * <p>⚠️⚠️ <b>Applying is the authority's business.</b> An attribute is the server's answer and
 * reaches every other copy over the wire; a client that applied its own effect would be overwritten
 * by the next update and would have shown a wrong number in between. The node says so once rather
 * than swallowing it — a graph that looks like it deals damage and does not is the hardest kind of
 * nothing to debug. Reading is fine anywhere: a health bar is drawn on the client.
 */
public final class EsEffectNodes {

    public static final String GROUP = "es_effects";

    private EsEffectNodes() {
    }

    /** Loaded by {@link EsScriptGraph}'s static init, like every other node family here. */
    public static void init() {
    }

    @Nullable
    private static AbilitySystemComponent systemOf(ExecContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget target = ScriptTargets.aimedAt(ctx, context, node);
        AbilitySystemComponent system = AbilitySystems.of(target);
        if (system == null) {
            warnNoSystem(node, target);
        }
        return system;
    }

    @Nullable
    private static AbilitySystemComponent systemOf(EvalContext ctx, String node) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        ESTarget target = ScriptTargets.aimedAt(ctx, context, node);
        AbilitySystemComponent system = AbilitySystems.of(target);
        if (system == null) {
            warnNoSystem(node, target);
        }
        return system;
    }

    private static void warnNoSystem(String node, @Nullable ESTarget target) {
        Object object = target == null ? null : target.targetObject();
        ESRpc.warnOnce("effect-node-no-asc:" + node + ":" + System.identityHashCode(object),
                "{} asked a body with no Ability System component about its attributes; it has none — "
                        + "add the component to the prefab whose numbers this is meant to change", node);
    }

    /**
     * <b>Apply Effect</b> — puts an authored {@code es_effect} on a body.
     *
     * <p>The effect is named by library reference, the same way {@code Play Montage} names a
     * montage, and is resolved through the tree's own asset resolver — so the server reads it off
     * disk and the editor preview sees the copy an author is currently typing into.
     *
     * <p>⚠️ Only instant effects apply in this build; a lasting one is refused with a warning rather
     * than applied as if it were instant, because a ten-second buff that silently became permanent
     * looks like a balance problem rather than a missing feature.
     */
    @NodeAttribute(name = "es_apply_effect", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyEffect extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Who to put it on; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** The {@code es_effect} asset's library reference. */
        @InputPort
        public String effect = "";
        /** Whether it went on. False on a client, on a body with no ability system, or for a lasting effect. */
        @OutputPort
        public boolean applied;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Apply Effect");
            String ref = ctx.getInput("effect", String.class, "");
            boolean applied = false;
            if (system != null && ref != null && !ref.isEmpty()) {
                EffectDef def = resolve(system, ref);
                if (def == null) {
                    ESRpc.warnOnce("apply-effect-missing:" + ref,
                            "Apply Effect names '{}', which is not an effect in the library", ref);
                } else if (!system.isAuthority()) {
                    // ⚠️ Said once, not swallowed — see the class note
                    ESRpc.warnOnce("apply-effect-client:" + ref,
                            "Apply Effect ran on a client and did nothing: attributes are the "
                                    + "server's. Gate the graph on Has Authority.");
                } else {
                    applied = system.applyEffectToSelf(def);
                }
            }
            ctx.setOutput("applied", applied);
            ctx.flow("next");
        }

        @Nullable
        private static EffectDef resolve(AbilitySystemComponent system, String ref) {
            PrefabInstance tree = system.owner() == null ? null : system.owner().tree();
            return tree == null ? null : tree.assets().effect(ref);
        }
    }

    /**
     * <b>Get Attribute</b> — the number gameplay reads: the base seen through every modifier on it.
     *
     * <p>Pure, and fine on either side: a client draws a health bar from the value the server sent.
     * A body with no ability system, or one without that attribute, reads 0 — the same answer the
     * tag nodes give, and the one that makes a missing component visible without crashing a graph.
     */
    @NodeAttribute(name = "es_get_attribute", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetAttribute extends AnnotatedNode {
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** Which, {@code es:health} style. */
        @InputPort
        public String attribute = "";
        @OutputPort
        public float value;
        /** What a permanent change has left it at, before any modifier. */
        @OutputPort
        public float base;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Get Attribute");
            String id = AttributeRef.of(ctx.getInput("attribute", String.class, "")).id();
            ctx.setOutput("value", system == null ? 0f : system.attributes().current(id));
            ctx.setOutput("base", system == null ? 0f : system.attributes().base(id));
        }
    }
}
