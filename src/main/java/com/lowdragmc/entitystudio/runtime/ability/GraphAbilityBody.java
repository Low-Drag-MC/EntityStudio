package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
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
    private final Map<String, List<NodeModel>> customEvents;

    public GraphAbilityBody(EsScriptRunner runner) {
        this.runner = runner;
        EsScriptGraph graph = runner.graph();
        activateEntries = graph.entriesOf(EsAbilityGraphNodes.OnActivate.class);
        endEntries = graph.entriesOf(EsAbilityGraphNodes.OnEnd.class);
        commitEntries = graph.entriesOf(EsAbilityGraphNodes.OnCommitExecute.class);
        Map<String, List<NodeModel>> events = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomEvent event
                    && !event.eventName().isEmpty()) {
                events.computeIfAbsent(event.eventName(), key -> new ArrayList<>()).add(node);
            }
        }
        customEvents = events.isEmpty() ? Map.of() : events;
    }

    /**
     * ⚠️ The chains a wait will resume read their entry's outputs, so those have to survive the run
     * that set them — the same retention a {@code ScriptComponent} gives its own latent nodes.
     */
    @Override
    public void bind(AbilityActivation run) {
        runner.retainExecOutputsWhile(run::isWaiting);
    }

    @Override
    public boolean hasEntry() {
        return !activateEntries.isEmpty();
    }

    @Override
    public void onActivate(AbilityActivation run) {
        runner.execute(run.context(null), activateEntries);
    }

    @Override
    public void onEnd(AbilityActivation run, boolean cancelled) {
        if (!endEntries.isEmpty()) {
            runner.execute(run.context(null), endEntries);
        }
    }

    @Override
    public void onCommitExecute(AbilityActivation run) {
        if (!commitEntries.isEmpty() && run.isRunnable()) {
            runner.execute(run.context(null), commitEntries);
        }
    }

    @Override
    public boolean onEvent(AbilityActivation run, String name, Map<String, Object> args) {
        List<NodeModel> entries = customEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        // ⚠️ True even when it was refused: the caller asked "is there such an event", and a graph
        // that owns one but has ended is a different answer from a graph that never had one.
        if (run.isRunnable()) {
            runner.execute(run.context(new EsLatentNodes.EventCall(name, args)), entries);
        }
        return true;
    }

    @Override
    public void resume(AbilityActivation run, NodeModel node, @Nullable Object extra) {
        runner.execute(run.context(extra), List.of(node));
    }

    @Override
    public EsScriptRunner runner() {
        return runner;
    }
}
