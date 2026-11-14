package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptAnswer;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * An ability whose body is the graph on its asset — Unreal's Blueprint route.
 *
 * <p>The entries are read once, here, rather than searched for on every activation: a graph's
 * shape does not change while it runs, and {@code entriesOf} walks every node.
 */
public final class GraphAbilityBody implements AbilityBody {

    private final EsScriptRunner runner;
    private final List<NodeModel> activateEntries;
    private final List<NodeModel> activateFromEventEntries;
    private final List<NodeModel> editSpecValuesEntries;
    private final List<NodeModel> endEntries;
    private final List<NodeModel> commitEntries;
    private final List<NodeModel> respondEntries;
    private final List<NodeModel> canActivateEntries;
    private final List<NodeModel> comboMoveStartingEntries;
    private final List<NodeModel> comboMoveStartedEntries;
    private final List<NodeModel> comboMoveNotifyEntries;
    private final List<NodeModel> comboMoveEndedEntries;
    private final Map<String, List<NodeModel>> customScriptEvents;

    /**
     * The runner keeps a failure in the flow it happened in ({@link EsScriptRunner#keepFailuresInTheirFlow}): a
     * character's script retires its runner at the first throw, but an ability's runner lives as long as its instance,
     * and a Blueprint's VM goes on after a runtime error — a retired runner would refuse every later event, skip a
     * broken run's On End and drop what was queued. (Unreal's VM goes on past the failing node in the same flow, which a
     * KilaGraph node that throws cannot — the flow stops there.)
     *
     * @param ability what a failure of its flows is said under, once for each definition of it
     * @param side    which copy it runs on — said apart, as a world played alone runs both in one game
     */
    public GraphAbilityBody(EsScriptRunner runner, AbilityDef ability, String side) {
        this.runner = runner;
        runner.keepFailuresInTheirFlow(ability.id(), ability, side);
        // once per graph, not per start: every instance of an ability shares its graph
        Entries entries = runner.graph().derived(Entries.class, Entries::of);
        activateEntries = entries.activate;
        activateFromEventEntries = entries.activateFromEvent;
        editSpecValuesEntries = entries.editSpecValues;
        endEntries = entries.end;
        commitEntries = entries.commit;
        respondEntries = entries.respond;
        canActivateEntries = entries.canActivate;
        comboMoveStartingEntries = entries.comboMoveStarting;
        comboMoveStartedEntries = entries.comboMoveStarted;
        comboMoveNotifyEntries = entries.comboMoveNotify;
        comboMoveEndedEntries = entries.comboMoveEnded;
        customScriptEvents = entries.customScriptEvents;
    }

    private record Entries(
            List<NodeModel> activate,
            List<NodeModel> activateFromEvent,
            List<NodeModel> editSpecValues,
            List<NodeModel> end,
            List<NodeModel> commit,
            List<NodeModel> respond,
            List<NodeModel> canActivate,
            List<NodeModel> comboMoveStarting,
            List<NodeModel> comboMoveStarted,
            List<NodeModel> comboMoveNotify,
            List<NodeModel> comboMoveEnded,
            Map<String, List<NodeModel>> customScriptEvents) {

        static Entries of(EsScriptGraph graph) {
            Map<String, List<NodeModel>> events = new HashMap<>();
            for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
                if (node instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event
                        && !event.eventName().isEmpty()) {
                    events.computeIfAbsent(event.eventName(), key -> new ArrayList<>())
                            .add(node);
                }
            }
            Map<String, List<NodeModel>> frozen = new HashMap<>();
            events.forEach((name, nodes) -> frozen.put(name, List.copyOf(nodes)));
            return new Entries(
                    entries(graph, EsAbilityGraphNodes.OnActivate.class),
                    entries(graph, EsAbilityGraphNodes.OnActivateFromEvent.class),
                    entries(graph, EsAbilityGraphNodes.EditSpecValues.class),
                    entries(graph, EsAbilityGraphNodes.OnEnd.class),
                    entries(graph, EsAbilityGraphNodes.OnCommitExecute.class),
                    entries(graph, EsAbilityGraphNodes.ShouldRespondToEvent.class),
                    entries(graph, EsAbilityGraphNodes.CanActivateAbility.class),
                    entries(graph, EsAbilityGraphNodes.OnComboMoveStarting.class),
                    entries(graph, EsAbilityGraphNodes.OnComboMoveStarted.class),
                    entries(graph, EsAbilityGraphNodes.OnComboMoveNotify.class),
                    entries(graph, EsAbilityGraphNodes.OnComboMoveEnded.class),
                    frozen.isEmpty() ? Map.of() : Map.copyOf(frozen));
        }

        private static List<NodeModel> entries(EsScriptGraph graph, Class<?> type) {
            return List.copyOf(graph.entriesOf(type));
        }
    }

    /**
     * What every node of the run published stays readable until the run ends — Unreal's ubergraph frame, which
     * lives as long as the ability instance: a node after a task reads what an earlier task handed back, not only
     * while a {@code Delay} is pending.
     *
     * <p>And through the end, until the run has let go of its tasks: a Start Ability State's last word runs its chain
     * then, and reads what came before as Unreal's does — the frame is let go after ({@link AbilityActivation#end}).
     */
    @Override
    public void bind(AbilityActivation run) {
        runner.retainExecOutputsWhile(() -> !run.hasEnded() || run.isTearingDown());
    }

    /** Either entry: Unreal's {@code bHasBlueprintActivate || bHasBlueprintActivateFromEvent}. */
    @Override
    public boolean hasEntry() {
        return !activateEntries.isEmpty() || !activateFromEventEntries.isEmpty();
    }

    /**
     * Now, even from inside a run of this graph that is under way — a Per Actor instance started again from inside its
     * own flow — as Unreal's {@code CallActivateAbility} is {@code PreActivate} and then {@code ActivateAbility}, there
     * and then: the rest of the flow that started it goes on afterwards.
     *
     * <p>Which entry is Unreal's {@code ActivateAbility}: {@code Activate Ability From Event} when an event started it
     * and the graph has one; else {@code Activate Ability}; and a start with no event in a graph with only the first is
     * ended at once — cancelled, the other side not told — with a warning.
     */
    @Override
    public void onActivate(AbilityActivation run) {
        if (run.event() != null && !activateFromEventEntries.isEmpty()) {
            runner.executeNow(run.runningContext(null), activateFromEventEntries);
        } else if (!activateEntries.isEmpty()) {
            runner.executeNow(run.runningContext(null), activateEntries);
        } else {
            WarnOnce.warn(
                    "ability-from-event-without-event-" + run.spec().def().id(),
                    "the ability '{}' expects event data but none is being supplied: it has only Event Activate Ability "
                            + "From Event, and was started by name. Use Event Activate Ability instead; it was ended",
                    run.spec().def().id());
            run.end(true, false);
        }
    }

    /**
     * Now, from inside whatever made the spec — a pure node of this graph being worked out, a commit — as Unreal calls
     * {@code BP_EditSpecValues} from inside {@code MakeOutgoingGameplayEffectSpec}.
     */
    @Override
    public void editSpecValues(AbilityActivation run, EffectSpec spec) {
        if (!editSpecValuesEntries.isEmpty()) {
            runner.executeNow(run.askingContext(spec), editSpecValuesEntries);
        }
    }

    /** Every event, without the entry; with it, what its first {@code Return Node} said — no, if it said nothing, or threw. */
    @Override
    public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        if (respondEntries.isEmpty()) {
            return true;
        }
        ScriptAnswer answer = new ScriptAnswer(payload);
        boolean threw = runner.executeNow(run.askingContext(answer), respondEntries);
        return answer.yes() && !threw;
    }

    /** Whether it has a {@code Should Respond To Event} entry — a question to ask of an event at all. */
    @Override
    public boolean asksAboutEvents() {
        return !respondEntries.isEmpty();
    }

    /**
     * Yes, without the entry; with it, what its first {@code Return Node} said — no, if it said nothing, or threw — and
     * the {@code Relevant Tags} that Return Node gave.
     */
    @Override
    public boolean canActivateAbility(AbilityActivation instance, GameplayTagContainer relevantTags) {
        if (canActivateEntries.isEmpty()) {
            return true;
        }
        ScriptAnswer answer = new ScriptAnswer(instance.spec().handle());
        boolean threw = runner.executeNow(instance.askingContext(answer), canActivateEntries);
        relevantTags.addAll(answer.relevantTags());
        return answer.yes() && !threw;
    }

    /** Whether it has a {@code Can Activate Ability} entry — a say of its own in whether it may start. */
    @Override
    public boolean asksCanActivate() {
        return !canActivateEntries.isEmpty();
    }

    /**
     * Now, even from inside this graph's own run — an {@code End Ability} reached from {@code On Activate} — as Unreal
     * calls {@code K2_OnEndAbility} there and then; queued, it would run after the ability let go of its tags and
     * tasks.
     */
    @Override
    public void onEnd(AbilityActivation run, boolean cancelled) {
        if (!endEntries.isEmpty()) {
            runner.executeNow(run.context(null), endEntries);
        }
    }

    /**
     * Now, inside the {@code Commit Ability} that went through — Unreal calls {@code K2_CommitExecute} from inside
     * {@code CommitAbility}, before it returns, so an ability that commits and ends in one flow runs it before its end.
     */
    @Override
    public void onCommitExecute(AbilityActivation run) {
        if (!commitEntries.isEmpty() && run.isRunnable()) {
            runner.executeNow(run.context(null), commitEntries);
        }
    }

    /** Now, from inside the combo going on, before the move's montage plays. */
    @Override
    public void onComboMoveStarting(AbilityActivation run, String move, String from) {
        if (!comboMoveStartingEntries.isEmpty() && run.isRunnable()) {
            runner.executeNow(
                    run.context(new EsAbilityGraphNodes.ComboMoveCall(move, from, false)), comboMoveStartingEntries);
        }
    }

    /** Now, from inside the combo going on — as a task's delegate runs inside its broadcast. */
    @Override
    public void onComboMoveStarted(AbilityActivation run, String move, String from) {
        if (!comboMoveStartedEntries.isEmpty() && run.isRunnable()) {
            runner.executeNow(
                    run.context(new EsAbilityGraphNodes.ComboMoveCall(move, from, false)), comboMoveStartedEntries);
        }
    }

    @Override
    public void onComboMoveNotify(AbilityActivation run, String move, String notify) {
        if (!comboMoveNotifyEntries.isEmpty() && run.isRunnable()) {
            runner.executeNow(
                    run.context(new EsAbilityGraphNodes.ComboMoveCall(move, notify, false)), comboMoveNotifyEntries);
        }
    }

    @Override
    public void onComboMoveEnded(AbilityActivation run, String move, boolean interrupted) {
        if (!comboMoveEndedEntries.isEmpty() && run.isRunnable()) {
            runner.executeNow(
                    run.context(new EsAbilityGraphNodes.ComboMoveCall(move, "", interrupted)), comboMoveEndedEntries);
        }
    }

    @Override
    public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
        List<NodeModel> entries = customScriptEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        // true even when refused — see AbilityBody#onCustomScriptEvent; there and then, from inside a flow of the run
        // too, as Unreal's call
        if (run.isRunnable()) {
            runner.executeNow(run.context(new EsLatentNodes.CustomScriptEventCall(name, args)), entries);
        }
        return true;
    }

    /**
     * A wait coming back — queued behind a run under way, and then only while the run it was waiting in is still
     * going: Unreal removes an ability's latent actions as it ends.
     */
    @Override
    public void resume(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        runner.execute(run.runningContext(extra), List.of(node));
    }

    @Override
    public void resumeNow(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        runner.executeNow(run.runningContext(extra), List.of(node));
    }

    @Override
    public EsScriptRunner runner() {
        return runner;
    }
}
