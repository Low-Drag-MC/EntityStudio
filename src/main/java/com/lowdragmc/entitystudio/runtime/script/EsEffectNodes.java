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

    /** The pin every node that names an effect carries. */
    public static final String EFFECT_PIN = "effect";
    /** The pin every node that names an attribute carries. */
    public static final String ATTRIBUTE_PIN = "attribute";

    private EsEffectNodes() {
    }

    /**
     * The effect pin — an <b>input of the effect asset type</b>, so a variable or another node can
     * feed it and the library picker is its editor while it is unwired.
     *
     * <p>⚠️ Not a String pin. A String is what an author has to type exactly and cannot be offered a
     * list of, and it was a String here until this was pointed out; every other asset a node names
     * in this project — a montage, a clip — is an asset-typed pin, and this is the same thing.
     */
    static void defineEffectPin(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
        ctx.addInputPort(EFFECT_PIN, EsAssetTypeHandles
                        .of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.EFFECT))
                .withDefaultValue("")
                .build();
    }

    /** Loaded by {@link EsScriptGraph}'s static init, like every other node family here. */
    public static void init() {
    }

    @Nullable
    private static AbilitySystemComponent systemOf(ExecContext ctx, String node) {
        return ScriptTargets.abilitySystem(ctx, EsScriptEnv.contextOf(ctx), node);
    }

    @Nullable
    private static AbilitySystemComponent systemOf(EvalContext ctx, String node) {
        return ScriptTargets.abilitySystem(ctx, EsScriptEnv.contextOf(ctx), node);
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
        /**
         * Who to put it on, as an <b>entity</b> — what a hit gives you.
         *
         * <p>⚠️ Unwired, the target of the hit this run is answering, if it is answering one. Same
         * ladder as {@code Apply Damage}, and the reason is the same: inside an {@code On Hit}
         * handler the victim is what the handler is about, and making an author wire it would make
         * the commonest graph in the game the one with the most wires. The {@code target} pin is
         * the fallback below that, so a graph with neither changes its own body.
         */
        @InputPort
        public net.minecraft.world.entity.Entity entity;
        /**
         * Which effect — <b>a library reference with the picker on it</b>, defined in
         * {@link #onDefineDynamicPorts} rather than here, because a pin an author picks an asset on
         * is a pin of that asset's <i>type</i> ({@code EsAssetTypeHandles}), not a String. Same as
         * {@code Play Montage}'s. Declared here only so the field exists for the node's reflection.
         */
        @SuppressWarnings("unused")
        public String effect = "";
        /** Whether it went on. False on a client, on a body with no ability system, or for a lasting effect. */
        @OutputPort
        public boolean applied;

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineEffectPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = victimOf(ctx);
            String ref = ctx.getInput(EFFECT_PIN, String.class, "");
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

        /**
         * The ability system the effect lands on: the {@code entity} pin, else the hit this run is
         * answering, else the {@code target} pin (which unwired is the script's own body).
         *
         * <p>⚠️ An entity that was named and has no ability system answers <b>null</b> rather than
         * falling through to the script's own body. Quietly hurting yourself because the target you
         * pointed at cannot be hurt is the worst of the available wrong answers.
         */
        @Nullable
        private static AbilitySystemComponent victimOf(ExecContext ctx) {
            var named = ctx.getInput("entity", net.minecraft.world.entity.Entity.class, null);
            if (named == null) {
                ScriptContext context = EsScriptEnv.contextOf(ctx);
                com.lowdragmc.entitystudio.runtime.combat.Hit hit =
                        context == null ? null
                                : context.extra(com.lowdragmc.entitystudio.runtime.combat.Hit.class);
                named = hit == null ? null : hit.target();
            }
            if (named != null) {
                AbilitySystemComponent system = AbilitySystems.of(named);
                if (system == null) {
                    ESRpc.warnOnce("apply-effect-victim-no-asc:" + named.getType(),
                            "Apply Effect was aimed at a {}, which carries no Ability System "
                                    + "component; it has no attributes to change", named.getType());
                }
                return system;
            }
            return ScriptTargets.abilitySystem(ctx, EsScriptEnv.contextOf(ctx), "Apply Effect");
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
