package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The nodes only an ability has</b> — the entries an activation is run from, and the calls that
 * act on the activation itself (doc 33 §4.4).
 *
 * <p>Every one of them is declared against {@link EsAbilityGraph} rather than {@link EsScriptGraph},
 * which is the whole reason that type exists: {@code End Ability} in a character's {@code On Tick}
 * has no activation to end, and a node that compiles, runs and does nothing is the failure this
 * layer is least able to afford.
 *
 * <p>⚠️ Everything <i>else</i> an ability graph can do — apply an effect, read an attribute, ask
 * about a tag, play a montage, branch, do arithmetic — is the script library, which
 * {@link EsAbilityGraph#getSupportNodes()} includes whole. An ability is not a different language.
 */
public final class EsAbilityGraphNodes {

    public static final String GROUP = "es_ability_graph";

    private EsAbilityGraphNodes() {
    }

    /** Class-load trigger — {@link EsAbilityGraph}'s constructor calls it. */
    public static void init() {
    }

    /**
     * The activation this run belongs to, or null when the graph is being run by something else —
     * the editor drawing a pin, a test driving the graph directly.
     *
     * <p>⚠️ Read off the run's <b>latent host</b> rather than its {@code extra}. The extra is taken:
     * it carries the resume marker for a waiting node and the arguments for a custom event, so an
     * ability's nodes would stop finding their activation the moment the run came back from a wait
     * — which is precisely the run in which they most need it.
     */
    @Nullable
    static AbilityActivation activationOf(ExecContext ctx) {
        return activationOf(EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    static AbilityActivation activationOf(EvalContext ctx) {
        return activationOf(EsScriptEnv.contextOf(ctx));
    }

    @Nullable
    private static AbilityActivation activationOf(@Nullable ScriptContext context) {
        return context != null && context.latent() instanceof AbilityActivation activation
                ? activation : null;
    }

    /**
     * <b>Event Activate Ability</b> — where an ability begins. Unreal's {@code Event
     * ActivateAbility}, and the node a new {@code es_ability} is created holding.
     *
     * <p>⚠️⚠️ <b>Reaching this pin does not commit the ability and returning from it does not end
     * it.</b> Both are Unreal's contract and both are the point: an ability that ended when its flow
     * returned could not wait for anything, and waiting — for a montage, for a target, for the key
     * to come back up — is what most abilities do. An activation that never reaches
     * {@code End Ability} stays running and goes on blocking whatever it blocks, which is a sharp
     * edge Unreal also leaves sharp.
     */
    @NodeAttribute(name = "es_ability_activate", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnActivate extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** What it was granted at — the same number every scalable magnitude in an effect reads. */
        @OutputPort(display = "es.pin.level")
        public int level;

        /**
         * ⚠️ <b>No options.</b> The ability's class defaults — its tags, its cost, its cooldown —
         * are the <b>asset's</b>, and they live on {@code AbilityDocument} and are edited in the
         * ability editor's Details pane, exactly as Unreal's are.
         *
         * <p>They were options on this node for one commit, which was wrong twice over: an asset's
         * properties hung off a node an author is free to delete, and nothing about a graph node
         * says "these apply before the graph runs at all" — which is the one thing a gate is.
         */
        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("level", activation == null ? 1 : activation.level());
            ctx.flow("next");
        }

    }

    /**
     * <b>Event On End Ability</b> — Unreal's {@code Event OnEndAbility}, run once when the
     * activation finishes however it finished.
     *
     * <p>⚠️ <b>One entry with a flag, not two entries.</b> Unreal folds cancellation into this node
     * as {@code WasCancelled}, and the reason is that almost everything an ability has to undo — a
     * tag it took, a camera it moved, a mover it owns — has to be undone <b>both</b> ways. Two
     * separate entries make "undo it whatever happened" the thing an author has to remember to write
     * twice, and the half they forget is always the interrupted one.
     */
    @NodeAttribute(name = "es_ability_ended", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnEnd extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** True when something took it away rather than the ability finishing of its own accord. */
        @OutputPort
        public boolean wasCancelled;

        @Override
        public void execute(ExecContext ctx) {
            // ⚠️ Read off the run's extra rather than a pin, because an end has no caller inside
            // the graph: the activation sets it before entering here.
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("wasCancelled", activation != null && activation.wasCancelled());
            ctx.flow("next");
        }
    }

    /**
     * <b>Commit Ability</b> — spend the cost, start the cooldown. Unreal's {@code CommitAbility}.
     *
     * <p>⚠️⚠️ <b>Why this is a node an author places rather than something activation does.</b> An
     * ability is allowed to begin, look around, and decide not to happen — a targeted spell whose
     * target walked away, a combo step whose window closed. Committing at activation would charge
     * for all of those. So the gates are <b>checked</b> before the graph runs and <b>paid</b> when
     * the graph says so, and an ability that never commits never pays. It is Unreal's split and it
     * is the one thing about ability cost that surprises people.
     *
     * <p>⚠️ {@code committed} is false when the check failed between activation and here — the body
     * spent its stamina on something else in the meantime. <b>Nothing is applied</b> in that case,
     * and the ability is expected to end itself down the false branch, as Unreal's is.
     */
    @NodeAttribute(name = "es_ability_commit", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class Commit extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Whether it went through; false means the cost was not paid and the cooldown did not start. */
        @OutputPort
        public boolean committed;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            boolean committed = activation != null
                    && activation.system().commitAbility(activation.spec().handle());
            ctx.setOutput("committed", committed);
            ctx.flow("next");
        }
    }

    /**
     * <b>Event Commit Execute</b> — Unreal's {@code K2_CommitExecute}: runs when a whole
     * {@code Commit Ability} went through, after the cooldown and the cost were applied.
     *
     * <p>⚠️ Not after {@code Commit Ability Cost} or {@code Commit Ability Cooldown} alone — Unreal calls it
     * from {@code CommitAbility} only ({@code GameplayAbility.cpp:600–603}).
     */
    @NodeAttribute(name = "es_ability_on_commit_execute", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnCommitExecute extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            ctx.flow("next");
        }
    }

    /**
     * <b>Commit Ability Cost</b> — Unreal's {@code K2_CommitAbilityCost}: spends the cost alone, the
     * cooldown left for later or never.
     *
     * <p>What "the mana goes when the blow lands" is made of: activation <b>checks</b> the cost, the ability
     * swings, and this runs from the hit — a swing that misses costs nothing. {@code committed} is false
     * when the body can no longer pay, and then nothing was spent.
     */
    @NodeAttribute(name = "es_ability_commit_cost", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CommitCost extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** Tell the body's committed listeners — before the check, as Unreal does. */
        @InputPort
        public boolean broadcastCommitEvent = false;
        @OutputPort
        public boolean committed;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            Boolean broadcast = ctx.getInput("broadcastCommitEvent", Boolean.class, false);
            ctx.setOutput("committed", activation != null && activation.system().commitAbilityCost(
                    activation.spec().handle(), broadcast != null && broadcast));
            ctx.flow("next");
        }
    }

    /**
     * <b>Commit Ability Cooldown</b> — Unreal's {@code K2_CommitAbilityCooldown}: starts the cooldown
     * alone; {@code forceCooldown} starts it even over one already running.
     */
    @NodeAttribute(name = "es_ability_commit_cooldown", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CommitCooldown extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public boolean broadcastCommitEvent = false;
        @InputPort
        public boolean forceCooldown = false;
        @OutputPort
        public boolean committed;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            Boolean broadcast = ctx.getInput("broadcastCommitEvent", Boolean.class, false);
            Boolean force = ctx.getInput("forceCooldown", Boolean.class, false);
            ctx.setOutput("committed", activation != null && activation.system().commitAbilityCooldown(
                    activation.spec().handle(), broadcast != null && broadcast, force != null && force));
            ctx.flow("next");
        }
    }

    /** <b>Check Ability Cost</b> — Unreal's {@code K2_CheckAbilityCost}: whether the body could pay now. */
    @NodeAttribute(name = "es_ability_check_cost", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CheckCost extends AnnotatedNode {
        @OutputPort
        public boolean canPay;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("canPay", activation != null
                    && activation.system().checkAbilityCost(activation.spec().handle()));
        }
    }

    /**
     * <b>Check Ability Cooldown</b> — Unreal's {@code K2_CheckAbilityCooldown}: true when it is
     * <b>not</b> cooling down.
     */
    @NodeAttribute(name = "es_ability_check_cooldown", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CheckCooldown extends AnnotatedNode {
        @OutputPort
        public boolean ready;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("ready", activation != null
                    && activation.system().checkAbilityCooldown(activation.spec().handle()));
        }
    }

    /**
     * <b>Get Cooldown Time Remaining</b> — Unreal's {@code GetCooldownTimeRemaining}, with the duration its C++
     * form hands back beside it: what a cooldown bar is drawn from. 0 and 0 when it is not cooling down. On the
     * owner's client it reads the prediction too, so the bar starts the moment the ability commits.
     */
    @NodeAttribute(name = "es_ability_cooldown_time_remaining", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CooldownTimeRemaining extends AnnotatedNode {
        @OutputPort
        public float remaining;
        @OutputPort
        public float duration;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            AbilitySystemComponent.EffectTime time = activation == null ? AbilitySystemComponent.EffectTime.NONE
                    : activation.system().cooldownTimeRemaining(activation.spec().handle());
            ctx.setOutput("remaining", time.remaining());
            ctx.setOutput("duration", time.duration());
        }
    }

    /**
     * <b>Apply Gameplay Effect To Target</b> — Unreal's {@code BP_ApplyGameplayEffectToTarget}: one effect
     * on every body the target data names, from this ability.
     *
     * <p>Each body gets its own context carrying its own entry — its hit, its origin — so a hit event's
     * target data wired straight in gives the calculation the part that body was struck in
     * ({@link AbilitySystemComponent#applyEffectToTargets}). The context names this ability and its level.
     */
    @NodeAttribute(name = "es_ability_apply_effect_to_target", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class ApplyEffectToTarget extends AnnotatedNode {

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            EsEffectNodes.defineEffectPin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        @InputPort
        public TargetDataHandle targetData;
        /** Unreal's {@code GameplayEffectLevel}. */
        @InputPort(display = "es.pin.level")
        public int level = 1;
        @InputPort
        public int stacks = 1;
        /** One per body that has an ability system and took it — Unreal's return value. */
        @OutputPort
        public List<Integer> handles;
        /** How many bodies took it, those without an ability system included. */
        @OutputPort
        public int applied;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            List<Integer> handles = new ArrayList<>(2);
            int applied = 0;
            TargetDataHandle targets = ctx.getInput("targetData", TargetDataHandle.class, null);
            String ref = ctx.getInput(EsEffectNodes.EFFECT_PIN, String.class, "");
            if (activation != null && targets != null && ref != null && !ref.isEmpty()) {
                AbilitySystemComponent system = activation.system();
                EffectDef effect = GameplayAssets.get(ESAssetKinds.EFFECT, system, ref);
                if (effect == null) {
                    ESRpc.warnOnce("apply-to-target-missing:" + ref,
                            "Apply Gameplay Effect To Target found no effect at '{}'", ref);
                } else {
                    Integer level = ctx.getInput("level", Integer.class, 1);
                    Integer stacks = ctx.getInput("stacks", Integer.class, 1);
                    applied = system.applyEffectToTargets(targets, effect, level == null ? 1 : level,
                            stacks == null ? 1 : stacks,
                            EsEffectNodes.contextFrom(system, EsScriptEnv.contextOf(ctx)), handles);
                }
            }
            ctx.setOutput("handles", handles);
            ctx.setOutput("applied", applied);
            ctx.flow("next");
        }
    }

    /**
     * <b>End Ability</b> — the ability says it is finished. Unreal's {@code EndAbility}.
     *
     * <p>⚠️ Not the same node as the script's {@code End Ability}, which ends an ability <i>named</i>
     * on another body. This one ends the activation it is inside and takes no argument, because
     * inside an ability there is exactly one thing "this ability" can mean.
     */
    @NodeAttribute(name = "es_ability_end_self", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class EndSelf extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            if (activation != null) {
                activation.end(false);
            }
            // ⚠️ The flow continues. Unreal's EndAbility does not stop the node chain either — the
            // ability is over, but the statements after the call still run, and an author relying on
            // that is relying on Unreal's behaviour.
            ctx.flow("next");
        }
    }

    /**
     * <b>Cancel Ability</b> — the ability gives up. The same end as {@link EndSelf} with
     * {@code wasCancelled} set, which is what {@link OnEnd} reads.
     */
    @NodeAttribute(name = "es_ability_cancel_self", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CancelSelf extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            if (activation != null) {
                activation.end(true);
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>End Ability Locally</b> — Unreal's {@code K2_EndAbilityLocally}: this copy's run ends and the
     * other side is <b>not</b> told, so the server's run (or the client's) goes on until it ends itself.
     * What an ability that ends on the client the moment it has sent what the server needs is made of.
     */
    @NodeAttribute(name = "es_ability_end_locally", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class EndLocally extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            if (activation != null) {
                activation.end(false, false);
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Invalidate Client Prediction Key</b> — Unreal's {@code InvalidateClientPredictionKey}: the key
     * in force is dropped, so nothing done from here on in this window is filed as predicted. For the
     * server doing something only it can, and then something a client would otherwise have predicted.
     */
    @NodeAttribute(name = "es_ability_invalidate_prediction_key", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class InvalidateClientPredictionKey extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            if (activation != null) {
                activation.system().invalidateClientPredictionKey();
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Get Ability Level</b> — Unreal's {@code GetAbilityLevel}. Pure, so a magnitude or a branch
     * can read it without an exec wire.
     *
     * <p>Reads {@code 1} outside an activation, which is what the editor's pin preview is and what a
     * spec granted without a level would say.
     */
    @NodeAttribute(name = "es_ability_get_level", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class GetLevel extends AnnotatedNode {
        @OutputPort(display = "es.pin.level")
        public int level;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("level", activation == null ? 1 : activation.level());
        }
    }

    /**
     * <b>Get Triggering Event</b> — the event that started this ability, when one did.
     *
     * <p>Unreal's {@code CurrentEventData} ({@code GameplayAbility.cpp:980}), which its
     * {@code ActivateAbilityFromEvent} entry hands the graph. {@code triggered} is false when
     * something activated the ability by name instead, and the other pins read empty.
     *
     * <p>A tag trigger fills it too: the tag that crossed zero, with its new count as the magnitude
     * (Unreal does the same), so "how many stacks of poison started this" is a pin.
     */
    @NodeAttribute(name = "es_ability_triggering_event", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class GetTriggeringEvent extends AnnotatedNode {
        /** False when the ability was activated by name rather than by an event. */
        @OutputPort
        public boolean triggered;
        @OutputPort
        public String tag = "";
        @OutputPort
        public float magnitude;
        @OutputPort
        public net.minecraft.world.entity.Entity instigator;
        @OutputPort
        public net.minecraft.world.entity.Entity target;
        /** All of it — Unreal's {@code TriggerEventData}; {@code Break Gameplay Event Data} reads the rest. */
        @OutputPort
        public GameplayEventData payload;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            var event = activation == null ? null : activation.event();
            ctx.setOutput("payload", event);
            ctx.setOutput("triggered", event != null);
            ctx.setOutput("tag", event == null ? "" : event.tag().name());
            ctx.setOutput("magnitude", event == null ? 0f : event.magnitude());
            ctx.setOutput("instigator", event == null ? null : event.instigator());
            ctx.setOutput("target", event == null ? null : event.target());
        }
    }

    /**
     * <b>Is Ability Ending</b> — true once something has ended this activation.
     *
     * <p>The reading a chain that is still unwinding needs: a wait that resumes after the ability was
     * cancelled finds this true, and an author who wants "do nothing more if it is over" has a pin
     * to branch on rather than a symptom to guess at.
     */
    @NodeAttribute(name = "es_ability_is_ending", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class IsEnding extends AnnotatedNode {
        @OutputPort
        public boolean ending;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("ending", activation != null && activation.hasEnded());
        }
    }
}
