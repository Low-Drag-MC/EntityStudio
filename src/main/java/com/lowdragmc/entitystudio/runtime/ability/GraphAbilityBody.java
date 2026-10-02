package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptAnswer;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>An ability whose body is the graph on its asset</b> — Unreal's Blueprint route.
 *
 * <p>The entries are read once, here, rather than searched for on every activation: a graph's
 * shape does not change while it runs, and {@code entriesOf} walks every node.
 */
public final class GraphAbilityBody implements AbilityBody {

    private final EsScriptRunner runner;
    private final List<NodeModel> activateEntries;
    private final List<NodeModel> endEntries;
    private final List<NodeModel> commitEntries;
    private final List<NodeModel> respondEntries;
    private final Map<String, List<NodeModel>> customScriptEvents;

    public GraphAbilityBody(EsScriptRunner runner) {
        this.runner = runner;
        EsScriptGraph graph = runner.graph();
        activateEntries = graph.entriesOf(EsAbilityGraphNodes.OnActivate.class);
        endEntries = graph.entriesOf(EsAbilityGraphNodes.OnEnd.class);
        commitEntries = graph.entriesOf(EsAbilityGraphNodes.OnCommitExecute.class);
        respondEntries = graph.entriesOf(EsAbilityGraphNodes.ShouldRespondToEvent.class);
        Map<String, List<NodeModel>> events = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event
                    && !event.eventName().isEmpty()) {
                events.computeIfAbsent(event.eventName(), key -> new ArrayList<>()).add(node);
            }
        }
        customScriptEvents = events.isEmpty() ? Map.of() : events;
    }

    /**
     * ⚠️ <b>What every node of the run published stays readable until the run ends</b> — Unreal's ubergraph
     * frame, which lives as long as the ability instance: a node after a task reads what an earlier task handed
     * back, as the blast reads where its circle was put down when its montage blends in.
     *
     * <p>It used to be kept only while a {@code Delay} was pending ({@link AbilityActivation#isWaiting}), so a
     * chain resumed by a task — a montage's pins, a wait's answer — read nothing of what came before it: the
     * blast searched round the world's origin.
     */
    @Override
    public void bind(AbilityActivation run) {
        runner.retainExecOutputsWhile(() -> !run.hasEnded());
    }

    @Override
    public boolean hasEntry() {
        return !activateEntries.isEmpty();
    }

    @Override
    public void onActivate(AbilityActivation run) {
        runner.execute(run.context(null), activateEntries);
    }

    /**
     * Every event, without the entry; with it, what its first {@code Return Node} said — no, if it said nothing.
     *
     * <p>⚠️ No, too, when the run failed, whatever it answered first: a node that throws disables the runner (it logs
     * the failure itself), and an activation started on a disabled runner would run nothing and never end.
     */
    @Override
    public boolean shouldRespondToEvent(AbilityActivation run, GameplayEventData payload) {
        if (respondEntries.isEmpty()) {
            return true;
        }
        ScriptAnswer answer = new ScriptAnswer(payload);
        runner.executeNow(run.context(answer), respondEntries);
        return answer.yes() && !runner.hasFailed();
    }

    /**
     * ⚠️ Now, even from inside this graph's own run — an {@code End Ability} reached from {@code On Activate} — as
     * Unreal calls {@code K2_OnEndAbility} there and then ({@code GameplayAbility.cpp:819}). Queued behind the run, it
     * ran after the ability had let go of its tags and its tasks, and read a body it was no longer on.
     */
    @Override
    public void onEnd(AbilityActivation run, boolean cancelled) {
        if (!endEntries.isEmpty()) {
            runner.executeNow(run.context(null), endEntries);
        }
    }

    @Override
    public void onCommitExecute(AbilityActivation run) {
        if (!commitEntries.isEmpty() && run.isRunnable()) {
            runner.execute(run.context(null), commitEntries);
        }
    }

    @Override
    public boolean onCustomScriptEvent(AbilityActivation run, String name, Map<String, Object> args) {
        List<NodeModel> entries = customScriptEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        // ⚠️ True even when it was refused: the caller asked "is there such an event", and a graph
        // that owns one but has ended is a different answer from a graph that never had one.
        if (run.isRunnable()) {
            runner.execute(run.context(new EsLatentNodes.CustomScriptEventCall(name, args)), entries);
        }
        return true;
    }

    @Override
    public void resume(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        runner.execute(run.context(extra), List.of(node));
    }

    @Override
    public void resumeNow(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        runner.executeNow(run.context(extra), List.of(node));
    }

    @Override
    public EsScriptRunner runner() {
        return runner;
    }
}
