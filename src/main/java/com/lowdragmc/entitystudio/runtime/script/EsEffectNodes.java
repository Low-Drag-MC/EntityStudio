package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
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
 * <p>Five, which is M2's authoring surface for the layer (doc 33 §6.1c): apply an effect to a body
 * at a level, take one off by handle, take off everything matching a query — the shape a cure is —
 * ask how many stacks of one a body is carrying, and read a number off one.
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
     * Where an effect a graph applies came from: this body as instigator and causer, the ability the
     * run is inside when it is inside one — Unreal's {@code MakeEffectContext}, which sets the ability and
     * its level — and the hit it is answering if it is answering one.
     *
     * <p>⚠️⚠️ <b>The ability is read off the run's activation, and that is why it is right
     * across a wait.</b> While an ability's body was a custom event on the character's script
     * there was no honest answer here — the run that resumed after a montage or a delay had no
     * way back to "which ability am I inside", so the field was left empty rather than filled
     * with the wrong one. An activation has a lifetime and is the run's latent host, so the
     * effect a cast applies three seconds later still names the ability that cast it, which is
     * what "slain by" and every aggro rule are written against.
     */
    static EffectContext contextFrom(@Nullable AbilitySystemComponent source, @Nullable ScriptContext context) {
        net.minecraft.world.entity.Entity body = bodyOf(source);
        com.lowdragmc.entitystudio.runtime.combat.Hit hit =
                context == null ? null : context.extra(com.lowdragmc.entitystudio.runtime.combat.Hit.class);
        var activation = context != null
                && context.latent() instanceof com.lowdragmc.entitystudio.runtime.ability.AbilityActivation running
                ? running : null;
        // ⚠️ instigator == causer here and will not always be: the causer is what physically did
        // it, which for a thrown weapon is the projectile. The day a projectile applies an effect
        // it names itself here, and everything downstream already reads the two apart.
        EffectContext made = EffectContext.from(body, body);
        if (activation != null) {
            made = made.withAbility(activation.spec().def().id(), activation.level());
        }
        return hit == null ? made : made.withHit(hit);
    }

    /** The world entity a component's prefab is mounted on, or null when it is not on one. */
    @Nullable
    static net.minecraft.world.entity.Entity bodyOf(@Nullable AbilitySystemComponent system) {
        var owner = system == null ? null : system.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        var runtime = tree == null ? null : tree.entity();
        return runtime == null ? null : runtime.entity();
    }

    /**
     * The effect a reference names — see {@code GameplayAssets}, which is where both routes and the
     * reason for their order live.
     */
    @Nullable
    private static EffectDef resolve(AbilitySystemComponent system, String ref) {
        return com.lowdragmc.entitystudio.runtime.ability.GameplayAssets.get(ESAssetKinds.EFFECT, system, ref);
    }

    /**
     * <b>Apply Effect</b> — puts an authored {@code es_effect} on a body, at a level, from here.
     *
     * <p>The effect is named by library reference, the same way {@code Play Montage} names a
     * montage, and is resolved through the tree's own asset resolver — so the server reads it off
     * disk and the editor preview sees the copy an author is currently typing into.
     *
     * <p>⚠️⚠️ <b>This is Unreal's {@code ApplyGameplayEffectToTarget}, not {@code ToSelf}.</b> The
     * two are the same call with the arrow pointed differently, and the difference is <i>not</i> who
     * receives it: it is who counts as the <b>source</b>. "Damage scales with the attacker's attack
     * power" reads the source's number, so a node that applied everything as if the receiver were
     * also the sender would quietly make every such effect read the victim's stats. Here the source
     * is always the script's own body and the receiver is the {@code entity}/{@code target} ladder
     * below — so unwired, the node <i>is</i> {@code ToSelf}, with both roles landing on one body.
     *
     * <p>⚠️ The {@code level} is the effect's, not the ability's — Unreal's
     * {@code MakeOutgoingSpec(class, level, context)}. Every scalable magnitude in the asset reads
     * it, which is what makes one {@code GE_Damage} serve a level-1 and a level-20 version of the
     * same attack.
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
        /**
         * Which level to apply it at — 1 unless something says otherwise.
         *
         * <p>⚠️ Clamped up to 1 by {@code EffectSpec}: level 0 is not "no effect", it is an
         * un-set pin, and a scalable magnitude evaluated at 0 is a silent zero.
         */
        @InputPort(display = "es.pin.level")
        public int level = 1;
        /**
         * How many stacks this one application is worth — Unreal's {@code Stacks}.
         *
         * <p>⚠️⚠️ <b>Not the same as running this node three times.</b> One application of three
         * stacks asks the effect's stacking rules once: one duration refresh, one period reset, one
         * overflow decision. Three applications ask them three times — a different answer wherever
         * any of those policies is not idempotent, and a shape the loop cannot express.
         */
        @InputPort
        public int stacks = 1;
        /**
         * Whether it went on — on a client, as a prediction inside a window. False on a client outside one, on a
         * body with no ability system, or when refused.
         */
        @OutputPort
        public boolean applied;
        /**
         * What {@code Remove Effect} takes: the active effect's handle, {@code 0} for an instant one
         * that applied and left nothing behind, {@code -1} when it did not apply at all.
         */
        @OutputPort
        public int handle;

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineEffectPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = victimOf(ctx);
            String ref = ctx.getInput(EFFECT_PIN, String.class, "");
            int handle = -1;
            if (system != null && ref != null && !ref.isEmpty()) {
                // ⚠️⚠️ Resolved through the SOURCE's library, not the receiver's. The reference was
                // typed into a graph that lives on this prefab, so the asset is this prefab's; the
                // receiver may be a mob from another mod with no EntityStudio library at all, and
                // looking the effect up there would make "who did I hit" decide whether the attack
                // exists. Found by the two-body game test, where it read as "nothing happened".
                AbilitySystemComponent source = sourceOf(ctx);
                EffectDef def = resolve(source != null ? source : system, ref);
                AbilitySystemComponent from = source != null ? source : system;
                // the applier's window: its own key on itself, and on somebody else only when the project
                // predicts effects on targets (Unreal's ApplyGameplayEffectToOwner / ...ToTarget)
                PredictionKey key = from == system ? from.predictionKeyForNewAction() : from.targetPredictionKey();
                if (def == null) {
                    ESRpc.warnOnce("apply-effect-missing:" + ref,
                            "Apply Effect names '{}', which is not an effect in the library", ref);
                } else if (!system.isAuthority() && !key.isValidForMorePrediction()) {
                    // ⚠️ Said once, not swallowed — see the class note. Not for an ability's client
                    // run, where the server's run of the same graph applies it (AbilityActivation.isClientRun)
                    if (!com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx))) {
                        ESRpc.warnOnce("apply-effect-client:" + ref,
                                "Apply Effect ran on a client outside a prediction window and did nothing: "
                                        + "attributes are the server's. Gate the graph on Has Authority.");
                    }
                } else {
                    ScriptContext context = EsScriptEnv.contextOf(ctx);
                    handle = system.applyEffect(new EffectSpec(def,
                            ctx.getInput("level", Integer.class, 1),
                            contextFrom(source, context),
                            source == null ? null : source.attributes())
                            // ⚠️ And the library it came out of travels with it, so the effects and
                            // the formulas this one names are looked up where this one was
                            .fromLibrary(ref2 -> resolve(from, ref2), from::calculation)
                            .withStacks(ctx.getInput("stacks", Integer.class, 1)),
                            sourceId(source), key);
                }
            }
            ctx.setOutput("applied", handle >= 0);
            ctx.setOutput("handle", handle);
            ctx.flow("next");
        }

        /**
         * <b>Who is applying it</b> — the script's own body, always, never the receiver.
         *
         * <p>⚠️ Read off {@link ScriptContext#owner()} rather than through the {@code target} pin,
         * which is the receiver. They are the same object in the common case and that is exactly why
         * this has to be written down: the day they differ is the day a source-side capture starts
         * reading the wrong stats, and nothing about the graph would look different.
         */
        @Nullable
        private static AbilitySystemComponent sourceOf(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            return context == null ? null : AbilitySystems.of(context.owner());
        }

        /**
         * The number {@code AGGREGATE_BY_SOURCE} stacking counts by: the applier's entity id, or
         * {@code 0} for "nobody", which is what an effect with no identifiable source gets.
         */
        private static int sourceId(@Nullable AbilitySystemComponent source) {
            net.minecraft.world.entity.Entity body = bodyOf(source);
            return body == null ? 0 : body.getId();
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
    }

    // ---- a spec, filled in before it is applied ----

    /**
     * <b>Make Outgoing Spec</b> — Unreal's {@code UAbilitySystemComponent::MakeOutgoingSpec}
     * ({@code AbilitySystemComponent.h:370-372}): the effect made ready from this body, for what only the
     * graph knows to go into it before it is applied — {@link AssignSetByCallerMagnitude}, then
     * {@link ApplyEffectSpec}.
     *
     * <p>The source is this script's own body, as {@link ApplyEffect}'s is: its numbers, its library, the
     * ability the run is inside and the hit it is answering ({@link #contextFrom}).
     */
    @NodeAttribute(name = "es_make_outgoing_spec", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MakeOutgoingSpec extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Which effect — the asset pin {@link #onDefineDynamicPorts} defines, as {@link ApplyEffect}'s. */
        @SuppressWarnings("unused")
        public String effect = "";
        /** The effect's level — what every scalable magnitude in it reads. */
        @InputPort
        public int level = 1;
        /** Null when the effect is not in the library, or this body has no ability system to make it from. */
        @OutputPort
        public EffectSpec spec;

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineEffectPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            AbilitySystemComponent source = context == null ? null : AbilitySystems.of(context.owner());
            String ref = ctx.getInput(EFFECT_PIN, String.class, "");
            EffectSpec made = null;
            if (source == null) {
                ESRpc.warnOnce("make-spec-no-asc", "Make Outgoing Spec ran on a body with no Ability System "
                        + "component; there is nothing to make an effect from");
            } else if (ref != null && !ref.isEmpty()) {
                EffectDef def = resolve(source, ref);
                if (def == null) {
                    ESRpc.warnOnce("make-spec-missing:" + ref,
                            "Make Outgoing Spec names '{}', which is not an effect in the library", ref);
                } else {
                    Integer level = ctx.getInput("level", Integer.class, 1);
                    made = source.makeOutgoingSpec(def, level == null ? 1 : level, contextFrom(source, context));
                }
            }
            ctx.setOutput("spec", made);
            ctx.flow("next");
        }
    }

    /**
     * <b>Assign Tag Set By Caller Magnitude</b> — Unreal's {@code AssignTagSetByCallerMagnitude}
     * ({@code AbilitySystemBlueprintLibrary.h:425-427}): the number a Set By Caller magnitude in the effect
     * reads under {@code tag} — the blow a guard took, the distance a charge covered.
     *
     * <p>Into the spec itself, which it hands on: every node the spec reaches afterwards sees the number.
     */
    @NodeAttribute(name = "es_assign_set_by_caller_magnitude", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class AssignSetByCallerMagnitude extends AnnotatedNode {
        public static final String TAG_PIN = "tag";

        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public EffectSpec spec;
        @InputPort
        public float magnitude;
        /** The same spec, with the number in it. */
        @OutputPort
        public EffectSpec out;

        /** Unreal's {@code DataTag}, picked from the tag list as every tag pin is. */
        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG).withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            EffectSpec spec = ctx.getInput("spec", EffectSpec.class, null);
            com.lowdragmc.entitystudio.core.tags.GameplayTag tag =
                    com.lowdragmc.entitystudio.core.tags.GameplayTag.tryOf(ctx.getInput(TAG_PIN, String.class, ""));
            if (spec != null && tag != null && tag.isValid()) {
                Float magnitude = ctx.getInput("magnitude", Float.class, 0f);
                spec.setByCaller(tag.name(), magnitude == null ? 0f : magnitude);
            } else if (spec != null) {
                ESRpc.warnOnce("assign-set-by-caller-no-tag",
                        "Assign Set By Caller Magnitude has no tag, so the number it was given goes nowhere");
            }
            ctx.setOutput("out", spec);
            ctx.flow("next");
        }
    }

    /**
     * <b>Apply Effect Spec</b> — Unreal's {@code ApplyGameplayEffectSpecToTarget} and {@code …ToSelf}
     * ({@code AbilitySystemComponent.h:335-343}): puts a spec {@link MakeOutgoingSpec} made on a body. The
     * same receiver ladder as {@link ApplyEffect} — the {@code entity} pin, else the hit this run answers,
     * else the {@code target} pin, which unwired is this body — and the same authority rule.
     */
    @NodeAttribute(name = "es_apply_effect_spec", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyEffectSpec extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public EffectSpec spec;
        /** Who to put it on; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** Who to put it on, as an entity — see {@link ApplyEffect#entity}. */
        @InputPort
        public net.minecraft.world.entity.Entity entity;
        @OutputPort
        public boolean applied;
        /** What {@code Remove Effect} takes — see {@link ApplyEffect#handle}. */
        @OutputPort
        public int handle;

        @Override
        public void execute(ExecContext ctx) {
            EffectSpec spec = ctx.getInput("spec", EffectSpec.class, null);
            AbilitySystemComponent system = spec == null ? null : ApplyEffect.victimOf(ctx);
            int handle = -1;
            if (system != null) {
                AbilitySystemComponent source = ApplyEffect.sourceOf(ctx);
                AbilitySystemComponent from = source != null ? source : system;
                PredictionKey key = from == system ? from.predictionKeyForNewAction() : from.targetPredictionKey();
                if (!system.isAuthority() && !key.isValidForMorePrediction()) {
                    if (!com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx))) {
                        ESRpc.warnOnce("apply-effect-spec-client", "Apply Effect Spec ran on a client outside a "
                                + "prediction window and did nothing: attributes are the server's. Gate the graph "
                                + "on Has Authority.");
                    }
                } else {
                    handle = system.applyEffect(spec, ApplyEffect.sourceId(source), key);
                }
            }
            ctx.setOutput("applied", handle >= 0);
            ctx.setOutput("handle", handle);
            ctx.flow("next");
        }
    }

    /**
     * <b>Remove Effect</b> — takes one off by the handle {@code Apply Effect} handed back.
     *
     * <p>Unreal's {@code RemoveActiveGameplayEffect}. By handle rather than by reference because
     * that is the only form that can mean <i>this</i> one: two copies of the same asset from two
     * casters are two active effects, and a graph that dispels "the poison" without saying which has
     * picked one at random.
     */
    @NodeAttribute(name = "es_remove_effect", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveEffect extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** The handle {@code Apply Effect} gave out. */
        @InputPort
        public int handle;
        /** Whether there was one with that handle to take off. */
        @OutputPort
        public boolean removed;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Remove Effect");
            int handle = ctx.getInput("handle", Integer.class, 0);
            boolean removed = false;
            if (system != null && handle > 0) {
                if (!system.isAuthority()) {
                    if (!com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx))) {
                        ESRpc.warnOnce("remove-effect-client",
                                "Remove Effect ran on a client and did nothing: the effect list is the "
                                        + "server's. Gate the graph on Has Authority.");
                    }
                } else {
                    removed = system.removeEffect(handle);
                }
            }
            ctx.setOutput("removed", removed);
            ctx.flow("next");
        }
    }

    /**
     * <b>Cure</b> — takes off every effect whose <b>asset tags</b> match a query.
     *
     * <p>Unreal's {@code RemoveActiveEffectsWithGrantedTags} family, and the node an antidote is
     * made of. ⚠️ The query runs against the effect's own {@code AssetTags} component, not against
     * what it grants the body: "cure poison" is a statement about which effects are poisons, and an
     * effect that merely happens to grant {@code state.poisoned} while being a curse is not one.
     */
    @NodeAttribute(name = "es_remove_effects_matching", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class RemoveEffectsMatching extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** How many came off. */
        @OutputPort
        public int removed;

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            ctx.addInputPort(EsTagNodes.QUERY_PIN, EsTagTypeHandles.TAG_QUERY).withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Remove Effects Matching");
            var query = com.lowdragmc.entitystudio.core.tags.GameplayTagQuery
                    .tryParse(ctx.getInput(EsTagNodes.QUERY_PIN, String.class, ""));
            int removed = 0;
            if (system != null && query != null) {
                if (!system.isAuthority()) {
                    if (!com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.isClientRun(EsScriptEnv.contextOf(ctx))) {
                        ESRpc.warnOnce("remove-effects-client",
                                "Remove Effects Matching ran on a client and did nothing: the effect "
                                        + "list is the server's. Gate the graph on Has Authority.");
                    }
                } else {
                    removed = system.removeEffectsMatching(query);
                }
            }
            ctx.setOutput("removed", removed);
            ctx.flow("next");
        }
    }

    /**
     * <b>Effect Stacks</b> — how many stacks of one effect a body is carrying, {@code 0} for none.
     *
     * <p>Unreal's {@code GetGameplayEffectCount}, and the "has it?" predicate as well: an author who
     * only wants the yes/no compares it to zero, which is one node fewer than a pair that disagree
     * about what "has" means when there are two copies of it.
     *
     * <p>⚠️ Pure and fine on either side — but a client's list is only what the authority last told
     * it: every client under Full, the owner under Mixed, nobody under Minimal (the body's replication
     * mode). A client that is not told reads 0 for an effect the server knows is there.
     */
    @NodeAttribute(name = "es_effect_stacks", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class EffectStacks extends AnnotatedNode {
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** Which effect — the same asset pin {@code Apply Effect} carries. */
        @SuppressWarnings("unused")
        public String effect = "";
        @OutputPort
        public int stacks;

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineEffectPin(ctx);
        }

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Effect Stacks");
            String ref = ctx.getInput(EFFECT_PIN, String.class, "");
            // ⚠️ Through the component, not by comparing the reference to an id here: an id is the
            // reference CASE-FOLDED (EffectDef.idOf), so the obvious equals() is silently false for
            // every asset an author named with a capital letter.
            ctx.setOutput("stacks", system == null || ref == null ? 0 : system.effectStacks(ref));
        }
    }

    /**
     * <b>Effect Time Remaining</b> — Unreal's {@code GetActiveGameplayEffectRemainingDuration} and
     * {@code GetActiveGameplayEffectTotalDuration}, for the handle {@code Apply Effect} gave back. -1 for an effect
     * that never runs out, 0 for no such effect. On a client it counts from when the server started the clock.
     *
     * <p>⚠️ A handle is the copy's own, as in Unreal: a client's {@code Apply Effect} hands back its prediction's,
     * which is gone once the server's answer arrives under a handle of its own. A timer a client draws follows tags
     * instead — {@code Get Cooldown Time Remaining} is that, for a cooldown.
     */
    @NodeAttribute(name = "es_effect_time_remaining", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class EffectTimeRemaining extends AnnotatedNode {
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** The active effect — what {@code Apply Effect} gave back. */
        @InputPort
        public int handle;
        @OutputPort
        public float remaining;
        @OutputPort
        public float duration;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Effect Time Remaining");
            int handle = ctx.getInput("handle", Integer.class, 0);
            ctx.setOutput("remaining", system == null ? 0f : system.effectTimeRemaining(handle));
            ctx.setOutput("duration", system == null ? 0f : system.effectDuration(handle));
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
        @OutputPort(display = "es.pin.base")
        public float base;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Get Attribute");
            String id = AttributeRef.of(ctx.getInput("attribute", String.class, "")).id();
            ctx.setOutput("value", system == null ? 0f : system.attributes().current(id));
            ctx.setOutput("base", system == null ? 0f : system.attributes().base(id));
        }
    }

    /**
     * <b>Puts one effect on every body in a list</b> — Unreal's
     * {@code FGameplayAbilityTargetData::ApplyGameplayEffectSpec}, and the node an area attack is
     * made of (doc 33 §28).
     *
     * <p>Wire an {@code Overlap Collider}, an {@code Attack Sweep} or a {@code Trace} straight in.
     * What it is over a {@code For Each} around {@code Apply Effect} is in the lang keys; the
     * mechanism is {@link AbilitySystemComponent#applyEffectToTargets}.
     */
    @NodeAttribute(name = "es_apply_effect_to_targets", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ApplyEffectToTargets extends AnnotatedNode {

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineEffectPin(ctx);
        }

        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose ability system applies it — the SOURCE. Unwired is this script's own body. */
        @InputPort
        public com.lowdragmc.entitystudio.runtime.prefab.ESTarget target;
        /** The bodies to put it on — an Overlap Sphere's, a Trace's, a Sweep's. */
        @InputPort
        public java.util.List<net.minecraft.world.entity.Entity> targets;
        @InputPort(display = "es.pin.level")
        public int level = 1;
        /** How many stacks each body takes at once — see {@code Apply Effect}'s pin of this name. */
        @InputPort
        public int stacks = 1;
        /** How many bodies took it. */
        @OutputPort
        public int applied;

        @Override
        @SuppressWarnings("unchecked")
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Apply Effect To Targets");
            java.util.List<net.minecraft.world.entity.Entity> list =
                    ctx.getInput("targets", java.util.List.class, null);
            Integer level = ctx.getInput("level", Integer.class, 1);
            String ref = ctx.getInput(EFFECT_PIN, String.class, "");
            int applied = 0;
            if (system != null && list != null && !list.isEmpty() && ref != null && !ref.isEmpty()) {
                // ⚠️ Through THIS script's library — the reference was typed into a graph on this
                // prefab, so the asset is this prefab's. Same rule Apply Effect states, and the same
                // bug it exists to make unwritable.
                EffectDef effect = resolve(system, ref);
                if (effect == null) {
                    ESRpc.warnOnce("apply-to-targets-missing:" + ref,
                            "Apply Effect To Targets found no effect at '{}'", ref);
                } else {
                    Integer stacks = ctx.getInput("stacks", Integer.class, 1);
                    applied = system.applyEffectToTargets(
                            com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle.fromActors(list, false),
                            effect, level == null ? 1 : level, stacks == null ? 1 : stacks,
                            contextFrom(system, EsScriptEnv.contextOf(ctx)), null);
                }
            }
            ctx.setOutput("applied", applied);
            ctx.flow("next");
        }
    }

    /**
     * <b>Tells a body that something happened</b>, named by a tag — Unreal's
     * {@code SendGameplayEventToActor} (doc 33 §27).
     *
     * <p>Abilities triggered by the tag start, then whoever was waiting on it is told — Unreal's
     * order. ⚠️ On whichever copy it is sent on, as Unreal's ({@code AbilitySystemBlueprintLibrary.cpp:82–99}
     * checks no authority): which of the abilities it triggers may start <i>there</i> is the ability
     * system's rule ({@code hasNetworkAuthorityToActivateTriggeredAbility}) — a player's predicted ability
     * on their own client, a server-run one on the server — and a {@code Wait Gameplay Event} hears it on
     * the copy it was sent to. It used to refuse every client, which left a predicting client's waits
     * deaf and its event-triggered abilities unstartable anywhere.
     */
    @NodeAttribute(name = "es_send_gameplay_event", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SendGameplayEvent extends AnnotatedNode {
        public static final String TAG_PIN = "tag";

        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose ability system to tell. Unwired is this script's own body. */
        @InputPort
        public com.lowdragmc.entitystudio.runtime.prefab.ESTarget target;
        /** A number to carry — how hard, how far, how many. Ignored when a payload is wired. */
        @InputPort
        public float magnitude;
        /**
         * Everything to carry — Unreal's {@code Payload}, made by {@code Make Gameplay Event Data}. The tag is
         * still this node's, as Unreal's {@code EventTag} is its own argument; an empty tag here sends the
         * payload's.
         */
        @InputPort
        public com.lowdragmc.entitystudio.core.ability.GameplayEventData payload;
        /** How many answered: abilities started plus waits told. */
        @OutputPort
        public int answered;

        /** Unreal's {@code EventTag} argument. */
        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            ctx.addInputPort(TAG_PIN, EsTagTypeHandles.TAG)
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("es.event.param.tag"))
                    .build();
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = systemOf(ctx, "Send Gameplay Event");
            String written = ctx.getInput(TAG_PIN, String.class, "");
            com.lowdragmc.entitystudio.core.tags.GameplayTag tag =
                    written == null || written.isEmpty()
                            ? com.lowdragmc.entitystudio.core.tags.GameplayTag.NONE
                            : com.lowdragmc.entitystudio.core.tags.GameplayTag.of(written);
            var payload = ctx.getInput("payload", com.lowdragmc.entitystudio.core.ability.GameplayEventData.class, null);
            if (tag.isNone() && payload != null) {
                tag = payload.tag();
            }
            int answered = 0;
            if (system != null && !tag.isNone()) {
                var context = EsScriptEnv.contextOf(ctx);
                net.minecraft.world.entity.Entity sender =
                        context == null ? null : bodyOf(AbilitySystems.of(context.owner()));
                com.lowdragmc.entitystudio.core.ability.GameplayEventData event;
                if (payload != null) {
                    // the payload as it was made, under this node's tag — who is left empty stays empty
                    event = new com.lowdragmc.entitystudio.core.ability.GameplayEventData(tag,
                            payload.instigator(), payload.target(), payload.magnitude(), payload.instigatorTags(),
                            payload.targetTags(), payload.context(), payload.targetData(), payload.optionalObject(),
                            payload.optionalObject2());
                } else {
                    Float carried = ctx.getInput("magnitude", Float.class, 0f);
                    event = com.lowdragmc.entitystudio.core.ability.GameplayEventData.of(tag, sender,
                            bodyOf(system), carried == null ? 0f : carried);
                }
                answered = system.handleGameplayEvent(event);
            }
            ctx.setOutput("answered", answered);
            ctx.flow("next");
        }
    }
}
