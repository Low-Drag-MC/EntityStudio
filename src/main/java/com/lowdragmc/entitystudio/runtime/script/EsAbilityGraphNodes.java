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
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where an ability's graph is run from</b> — the entries an activation starts (doc 33 §4.4). What the graph then
 * does to the activation itself — commit, end, apply an effect to its targets — is {@link AbilityActivation}'s script
 * functions, Unreal's {@code UGameplayAbility} Blueprint functions (doc 47).
 *
 * <p>Every one is declared against {@link EsAbilityGraph} rather than {@link EsScriptGraph}: in a character's script
 * there is no activation to run it. Everything else an ability graph can do is the script library, which
 * {@link EsAbilityGraph#getSupportNodes()} includes whole.
 */
public final class EsAbilityGraphNodes {

    public static final String GROUP = "es_ability_graph";

    private EsAbilityGraphNodes() {}

    /** Class-load trigger — {@link EsAbilityGraph}'s constructor calls it. */
    public static void init() {}

    /**
     * The activation this run belongs to, or null when the graph is being run by something else —
     * the editor drawing a pin, a test driving the graph directly.
     *
     * <p>⚠️ Read off the run's latent host, not its {@code extra}: the extra carries a waiting node's
     * resume marker and a custom event's arguments, so it no longer holds the activation after a wait.
     */
    @Nullable
    static AbilityActivation activationOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context != null && context.latent() instanceof AbilityActivation activation ? activation : null;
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
         * No options: the ability's class defaults (tags, cost, cooldown) are the asset's, on
         * {@code AbilityDocument}, edited in the ability editor's Details pane as Unreal's are — they
         * apply before the graph runs, so they do not hang off a node an author may delete.
         */
        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("level", activation == null ? 1 : activation.level());
            ctx.flow("next");
        }
    }

    /**
     * <b>Event Activate Ability From Event</b> — Unreal's {@code K2_ActivateAbilityFromEvent}
     * ({@code GameplayAbility.h:567-568}): where an ability an event started begins, with the event.
     *
     * <p>Which entry a start runs is Unreal's choice ({@code GameplayAbility.cpp:904-938}): this one when an event started
     * it — a gameplay event, or a tag its triggers name coming on — and the graph has it; otherwise
     * {@link OnActivate}; and a start with no event in a graph that has only this one is ended there and then, cancelled,
     * with a warning — the other side is not told. Neither entry commits or ends anything by being reached.
     */
    @NodeAttribute(name = "es_ability_activate_from_event", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnActivateFromEvent extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The event that started it — its tag, instigator, target, magnitude and the rest. */
        @OutputPort
        public GameplayEventData eventData;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("eventData", activation == null ? null : activation.event());
            ctx.flow("next");
        }
    }

    /**
     * <b>Edit Spec Values</b> — Unreal's {@code BP_EditSpecValues} ({@code GameplayAbility.h:623-625}): run on every spec
     * this ability makes, before anything is done with it — {@code Make Outgoing Gameplay Effect Spec}, {@code Apply
     * Gameplay Effect To Owner} and {@code To Target}, its cost and its cooldown ({@code GameplayAbility.cpp:1376}). A
     * set-by-caller number, a dynamic tag. ⚠️ Not its stacks, but for a spec the Make node made: Apply To Owner and To
     * Target set their Stacks after it, as Unreal's do ({@code :2047}, {@code :2112}).
     *
     * <p>⚠️ Run there and then, from inside whatever node made the spec, and answered by nothing: change the spec. Unreal's
     * is a {@code const} function, which cannot wait and cannot change the ability — so nothing here should commit, wait
     * or end anything; a spec made in here is not edited again.
     */
    @NodeAttribute(name = "es_ability_edit_spec_values", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class EditSpecValues extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The spec — Unreal's {@code SpecHandle}. */
        @OutputPort
        public com.lowdragmc.entitystudio.core.effects.EffectSpec specHandle;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            ctx.setOutput(
                    "specHandle",
                    context == null ? null : context.extra(com.lowdragmc.entitystudio.core.effects.EffectSpec.class));
            ctx.flow("next");
        }
    }

    /**
     * <b>Is Locally Controlled</b> — Unreal's ability {@code IsLocallyControlled} ({@code GameplayAbility.h:227-229}), a
     * branch as Unreal's is ({@code ExpandBoolAsExecs}): on down {@code True} where this body is steered from — the
     * player's own client, or the server for a body no player steers.
     */
    @NodeAttribute(name = "es_ability_is_locally_controlled", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class IsLocallyControlled extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort(display = "es.pin.true")
        public ExecutionFlow trueExec;

        @ExecOutputPort(display = "es.pin.false")
        public ExecutionFlow falseExec;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.flow(activation != null && activation.isLocallyControlled() ? "trueExec" : "falseExec");
        }
    }

    /**
     * <b>Has Authority</b> — Unreal's ability {@code K2_HasAuthority} ({@code GameplayAbility.h:234-235}), a branch as
     * Unreal's is: on down {@code True} for the server's run of this ability. Its activation mode, not the side
     * ({@code GameplayAbility.cpp:1989-1997}) — a client's run is never one, predicted or confirmed; {@code Switch Has
     * Authority} asks the side.
     */
    @NodeAttribute(name = "es_ability_has_authority", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class HasAuthority extends AnnotatedNode {
        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort(display = "es.pin.true")
        public ExecutionFlow trueExec;

        @ExecOutputPort(display = "es.pin.false")
        public ExecutionFlow falseExec;

        @Override
        public void execute(ExecContext ctx) {
            AbilityActivation activation = activationOf(ctx);
            ctx.flow(activation != null && activation.hasAuthority() ? "trueExec" : "falseExec");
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
            // read off the activation rather than a pin: an end has no caller inside the graph, and
            // the activation sets it before entering here
            AbilityActivation activation = activationOf(ctx);
            ctx.setOutput("wasCancelled", activation != null && activation.wasCancelled());
            ctx.flow("next");
        }
    }

    /** What a combo move's events are run with: the move, the one it went on from, whether it was cut short. */
    public record ComboMoveCall(String move, String from, boolean interrupted) {}

    /**
     * <b>Event On Combo Move Starting</b> — ours (doc 57 §11.4): a move of the ability's combo graph is about to start, the
     * one before it ended and its montage not yet played — what the play is played with is the ability's to say here (an
     * aim, and Set Combo Move Turn for one it found something for).
     *
     * <p>⚠️ Heard outside the move's own prediction key — the first move's inside the activation's window, a later one's
     * in whatever window is about: an effect or a cue predicted here is not filed under the move, and is not taken back
     * with it.
     */
    @NodeAttribute(name = "es_ability_combo_move_starting", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnComboMoveStarting extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The move's name. */
        @OutputPort
        public String move;
        /** The name of the move it goes on from; empty for the first. */
        @OutputPort
        public String from;

        @Override
        public void execute(ExecContext ctx) {
            ComboMoveCall call = callOf(ctx);
            ctx.setOutput("move", call == null ? "" : call.move());
            ctx.setOutput("from", call == null ? "" : call.from());
            ctx.flow("next");
        }
    }

    /**
     * <b>Event On Combo Move Started</b> — ours (doc 57 §11.4): a move of the ability's combo graph began, after its
     * montage, its cooldown, its start effects and its tags. What differs by move beside what the move says — an aim, a
     * heal.
     */
    @NodeAttribute(name = "es_ability_combo_move_started", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnComboMoveStarted extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The move's name. */
        @OutputPort
        public String move;
        /** The name of the move it went on from; empty for the first. */
        @OutputPort
        public String from;

        @Override
        public void execute(ExecContext ctx) {
            ComboMoveCall call = callOf(ctx);
            ctx.setOutput("move", call == null ? "" : call.move());
            ctx.setOutput("from", call == null ? "" : call.from());
            ctx.flow("next");
        }
    }

    /**
     * <b>Event On Combo Move Notify</b> — ours: a Montage Notify of the combo move playing fired; Play Montage And Wait's
     * {@code On Notify Begin}, for a montage the combo plays.
     */
    @NodeAttribute(name = "es_ability_combo_move_notify", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnComboMoveNotify extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The move's name. */
        @OutputPort
        public String move;
        /** The notify's name. */
        @OutputPort
        public String notifyName;

        @Override
        public void execute(ExecContext ctx) {
            ComboMoveCall call = callOf(ctx);
            ctx.setOutput("move", call == null ? "" : call.move());
            // the call carries the notify where a start carries the move it went on from
            ctx.setOutput("notifyName", call == null ? "" : call.from());
            ctx.flow("next");
        }
    }

    /**
     * <b>Event On Combo Move Ended</b> — ours: the move gave way to the next, the combo played out, or the ability ended
     * under it.
     */
    @NodeAttribute(name = "es_ability_combo_move_ended", group = GROUP, graphTypes = EsAbilityGraph.class)
    public static class OnComboMoveEnded extends AnnotatedNode {
        @ExecOutputPort
        public ExecutionFlow next;
        /** The move's name. */
        @OutputPort
        public String move;
        /** True when the ability was ended or cancelled under it, rather than the combo going on or playing out. */
        @OutputPort
        public boolean interrupted;

        @Override
        public void execute(ExecContext ctx) {
            ComboMoveCall call = callOf(ctx);
            ctx.setOutput("move", call == null ? "" : call.move());
            ctx.setOutput("interrupted", call != null && call.interrupted());
            ctx.flow("next");
        }
    }

    @Nullable
    private static ComboMoveCall callOf(ExecContext ctx) {
        var context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(ComboMoveCall.class);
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
            ctx.setOutput(
                    "payload", answer != null && answer.question() instanceof GameplayEventData event ? event : null);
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
                WarnOnce.warn(
                        "ability-return-unasked",
                        "a Return Node was reached in a run nothing asked a question "
                                + "of — it belongs after Should Ability Respond To Event or Can Activate Ability; it does "
                                + "nothing here");
                return;
            }
            Object tags = ctx.getInputRaw(RELEVANT_TAGS);
            answer.answer(
                    ctx.getBool("returnValue", false),
                    tags instanceof GameplayTagContainer container
                            ? container
                            : tags == null ? null : GameplayTagContainer.parse(tags.toString()));
        }
    }
}
