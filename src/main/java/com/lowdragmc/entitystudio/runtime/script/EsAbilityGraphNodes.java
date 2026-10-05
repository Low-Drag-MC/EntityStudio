package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where an ability's graph is run from</b> — the entries an activation starts (doc 33 §4.4). What the graph then
 * does to the activation itself — commit, end, apply an effect to its targets — is {@link AbilityActivation}'s script
 * functions, Unreal's {@code UGameplayAbility} Blueprint functions (doc 47).
 *
 * <p>Every one of them is declared against {@link EsAbilityGraph} rather than {@link EsScriptGraph},
 * which is the whole reason that type exists: an ability's entry in a character's script has no activation to be run
 * by, and a node that compiles, runs and does nothing is the failure this layer is least able to afford.
 *
 * <p>⚠️ Everything <i>else</i> an ability graph can do — apply an effect, read an attribute, ask about a tag, play a
 * montage, branch, do arithmetic — is the script library, which {@link EsAbilityGraph#getSupportNodes()} includes
 * whole. An ability is not a different language.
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
        ScriptContext context = EsScriptEnv.contextOf(ctx);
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
        /**
         * True when it was cancelled — interrupted, cancelled by another ability or an effect, by its own Cancel
         * Ability — rather than ended. One taken away by a revoke while it runs is ended, as Unreal ends it.
         */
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
     * <b>Should Ability Respond To Event</b> — Unreal's {@code K2_ShouldAbilityRespondToEvent}
     * ({@code GameplayAbility.h:530}): asked before an event starts this ability, with the event, and answered by a
     * {@link ReturnNode}. A graph without this entry responds to every event its triggers name.
     *
     * <p>⚠️ An answer, not a run: it is asked before any run begins, and before the ability's tags, cost and cooldown
     * are looked at — of the instance a Per Actor grant keeps, which may be running, or of the one a Per Execution
     * grant is asked things on, as Unreal asks its {@code AbilitySource} ({@code AbilitySystemComponent_Abilities.cpp:1796-1829})
     * — so nothing here should commit, wait or end anything: Unreal's "has no side effects". And a flow that reaches no
     * {@code Return Node}, or breaks, refuses, as Unreal's override returns its result's default.
     */
    @NodeAttribute(name = "es_ability_should_respond_to_event", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class ShouldRespondToEvent extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The event asking — its instigator, its target, its tags and the rest. */
        @OutputPort
        public GameplayEventData payload;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ScriptAnswer answer = context == null ? null : context.extra(ScriptAnswer.class);
            ctx.setOutput("payload", answer != null && answer.question() instanceof GameplayEventData event ? event : null);
            ctx.flow("next");
        }
    }

    /**
     * <b>Can Activate Ability</b> — Unreal's {@code K2_CanActivateAbility} ({@code GameplayAbility.h:543-545}): the
     * ability's own say in whether it may start, answered by a {@link ReturnNode} — true lets it start, false refuses it,
     * and the Return Node's {@code Relevant Tags} say why. A graph without this entry has no say of its own.
     *
     * <p>⚠️ Asked <b>last</b>, only once every built-in gate passed — its cooldown, its cost, its tags, its input
     * ({@code GameplayAbility.cpp:549-573}) — and of no run: of the instance a Per Actor grant keeps, which may be running,
     * or of the one a Per Execution grant keeps for questions, as Unreal asks its {@code AbilitySource}. Asked also by the
     * attribute debugger, as Unreal's {@code showdebug abilitysystem} asks it. So nothing here should commit, wait or end
     * anything; and a flow that reaches no {@code Return Node}, or breaks, refuses.
     */
    @NodeAttribute(name = "es_ability_can_activate", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class CanActivateAbility extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The grant asking — Unreal's {@code Handle}. */
        @OutputPort
        public int handle;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("handle", activation == null ? -1 : activation.spec().handle());
            ctx.flow("next");
        }
    }

    /**
     * <b>Return Node</b> — where a run that is asked something gives its answer: Unreal's function result node.
     * The first one reached answers; unlike Unreal's, the flow is not stopped there (see {@link ScriptAnswer}).
     * Reached anywhere else it answers nobody, and says so once.
     *
     * <p>⚠️ One node for every question, so it carries what any of them gives back: {@code Relevant Tags} is
     * {@link CanActivateAbility}'s — Unreal's out parameter, on its own function's result node — and is ignored after
     * {@link ShouldRespondToEvent}, whose result node in Unreal has no such pin.
     */
    @NodeAttribute(name = "es_ability_return", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class ReturnNode extends AnnotatedNode {
        /** The pin a Can Activate Ability's answer gives its tags on. */
        public static final String RELEVANT_TAGS = "relevantTags";

        @ExecInputPort
        public ExecutionFlow trigger;
        @InputPort(display = "es.node.member.return_value")
        public boolean returnValue;

        /**
         * Why it says no — what Can Activate Ability gives back with a false: a tag container, drawn and wired as every
         * other is (the tag type's own pin, which a field of the Java type would not get).
         */
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            // no build(): an input builder is registered as it is made — see SetScriptVariable
            ctx.addInputPort(RELEVANT_TAGS, EsTagTypeHandles.TAG_CONTAINER)
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin." + RELEVANT_TAGS));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ScriptAnswer answer = context == null ? null : context.extra(ScriptAnswer.class);
            if (answer == null) {
                WarnOnce.warn("ability-return-unasked", "a Return Node was reached in a run nothing asked a question "
                        + "of — it belongs after Should Ability Respond To Event or Can Activate Ability; it does "
                        + "nothing here");
                return;
            }
            Object tags = ctx.getInputRaw(RELEVANT_TAGS);
            answer.answer(ctx.getBool("returnValue", false), tags instanceof GameplayTagContainer container ? container
                    : tags == null ? null : GameplayTagContainer.parse(tags.toString()));
        }
    }
}
