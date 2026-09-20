package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>One running ability</b> — Unreal's instanced {@code UGameplayAbility}, which is the object its
 * Blueprint graph runs on.
 *
 * <p>⚠️⚠️ <b>This class is the thing the first cut of the layer did not have</b>, and every gap it
 * left came from that. An ability whose body was a custom event on the character's script had no
 * object with a lifetime, so: a task could not know which ability it was inside (Unreal's
 * {@code bStopWhenAbilityEnds} had nothing to hang on); there was no {@code On End} to run when
 * something interrupted it; an ability's own variables were the character's; and "this ability" had
 * no meaning inside the graph. All four are properties of an <i>activation</i>, and this is it.
 *
 * <h2>It is the run's {@link LatentHost}</h2>
 *
 * <p>Which is the load-bearing consequence. A {@code Wait Delay} inside an ability comes back
 * <b>here</b> — into the ability's own graph, at the node that waited — rather than into the
 * character's script, where that node does not exist. And {@link #end} clears every timer set under
 * this activation, which is exactly {@code bStopWhenAbilityEnds}: a cancelled ability does not get
 * its cast time's payoff a second later.
 *
 * <h2>One activation per grant, at a time</h2>
 *
 * <p>Unreal's default for a Blueprint ability is {@code InstancedPerActor}: one instance per body,
 * reused, and a re-activation while it runs is refused unless the ability opts in
 * ({@code bRetriggerInstancedAbility}). We refuse it, in {@code AbilitySystemComponent}. The other
 * two policies are fields on the asset when the machinery that reads them lands.
 */
public final class AbilityActivation implements LatentHost {

    private final AbilitySystemComponent system;
    private final AbilitySpec spec;
    /**
     * The graph this activation runs, or null when the ability is {@linkplain GameplayAbility
     * written in Java}.
     *
     * <p>⚠️⚠️ Exactly one of {@code runner} and {@link #java} is set. Both routes end up acting on
     * this same object — every node in the ability library is a thin call onto it — so nothing below
     * these two fields has to know which kind it is running.
     */
    @Nullable
    private final EsScriptRunner runner;
    @Nullable
    private final GameplayAbility java;

    private final List<NodeModel> activateEntries;
    private final List<NodeModel> endEntries;
    private final Map<String, List<NodeModel>> customEvents;

    /** The timer each waiting node has pending, by node — what tells a re-trigger apart. */
    private final Map<UUID, ESTimers.Handle> latentTimers = new HashMap<>();

    private boolean ended;
    private boolean cancelled;
    /** ⚠️ True only while the end entries are running — see {@link #end}. */
    private boolean ending;

    /** The Java route: no graph, no entries, and {@link #hasEntry()} is true by construction. */
    private AbilityActivation(AbilitySystemComponent system, AbilitySpec spec, GameplayAbility java) {
        this.system = system;
        this.spec = spec;
        this.runner = null;
        this.java = java;
        this.activateEntries = List.of();
        this.endEntries = List.of();
        this.customEvents = Map.of();
    }

    private AbilityActivation(AbilitySystemComponent system, AbilitySpec spec, EsScriptRunner runner) {
        this.system = system;
        this.spec = spec;
        this.runner = runner;
        this.java = null;
        EsScriptGraph graph = runner.graph();
        activateEntries = graph.entriesOf(EsAbilityGraphNodes.OnActivate.class);
        endEntries = graph.entriesOf(EsAbilityGraphNodes.OnEnd.class);
        Map<String, List<NodeModel>> events = new HashMap<>();
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomEvent.class)) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsLatentNodes.CustomEvent event
                    && !event.eventName().isEmpty()) {
                events.computeIfAbsent(event.eventName(), key -> new ArrayList<>()).add(node);
            }
        }
        customEvents = events.isEmpty() ? Map.of() : events;
        // the chains a wait will resume read their entry's outputs, so those have to survive the
        // run that set them — the same retention a ScriptComponent gives its own latent nodes
        runner.retainExecOutputsWhile(() -> !latentTimers.isEmpty());
    }

    /**
     * Builds an activation from the ability's graph, or null when there is no graph to run.
     *
     * <p>Null is not an error only in the sense that it cannot crash: an ability whose asset carries
     * no graph is an ability that does nothing, and the caller says so out loud rather than leaving
     * a body with an ability that silently never fires.
     */
    @Nullable
    public static AbilityActivation of(AbilitySystemComponent system, AbilitySpec spec) {
        // ⚠️ Registry first, asset second — the rule Executions follows, for the same reason: a file
        // dropped into a pack must not silently take over behaviour a mod registered under that name.
        GameplayAbility written = GameplayAbilities.create(spec.def().id());
        if (written != null) {
            return new AbilityActivation(system, spec, written);
        }
        EsScriptRunner runner = EsScriptRunner.of(spec.def().graph(), EsAbilityGraph::new);
        return runner == null ? null : new AbilityActivation(system, spec, runner);
    }

    /**
     * Whether there is anything to run at all — an {@code Activate Ability} entry in the graph, or a
     * Java ability.
     *
     * <p>⚠️ A Java one always has one: the interface's {@code onActivate} is not optional, which is
     * the whole difference between "an ability that does nothing" and "an ability somebody wrote".
     */
    public boolean hasEntry() {
        return java != null || !activateEntries.isEmpty();
    }

    /** The Java ability this activation is running, or null when it is running a graph. */
    @Nullable
    public GameplayAbility written() {
        return java;
    }

    public AbilitySpec spec() {
        return spec;
    }

    public AbilitySystemComponent system() {
        return system;
    }

    /** What it was granted at — what {@code Get Ability Level} reads and every spec is made with. */
    public int level() {
        return spec.level();
    }

    public boolean hasEnded() {
        return ended;
    }

    /** Whether something took it away rather than it finishing — what {@code On End} reads. */
    public boolean wasCancelled() {
        return cancelled;
    }

    /**
     * Whether a node in this ability's graph is waiting on a timer right now.
     *
     * <p>The reading that separates "the wind-up is running" from "the graph stopped": an ability
     * that is active with nothing pending has reached a dead end, which is a different bug from one
     * whose wait is simply not up yet, and from outside the two look the same.
     */
    public boolean isWaiting() {
        return !latentTimers.isEmpty();
    }

    /** Runs the {@code Activate Ability} entries. Called once, by the ability system. */
    void start() {
        if (java != null) {
            java.onActivate(this);
            return;
        }
        runner.execute(context(null), activateEntries);
    }

    /**
     * <b>Ends it, once</b>, runs the {@code On End Ability} entries, and sweeps up everything it was
     * waiting on.
     *
     * <p>⚠️ <b>The order is Unreal's and it matters</b> ({@code GameplayAbility.cpp:802-902}): the
     * waits are cleared <b>before</b> the end entries run, so a {@code Wait Delay} cannot fire into
     * a graph that is already unwinding; and the flag is set before either, so an {@code End
     * Ability} reached from inside the end entries finds it already ended and does nothing rather
     * than recursing.
     *
     * @param cancelled whether something took it away — {@code On End}'s pin
     * @return false when it had already ended
     */
    public boolean end(boolean cancelled) {
        if (ended) {
            return false;
        }
        ended = true;
        this.cancelled = cancelled;
        // ⚠️ Unreal's bStopWhenAbilityEnds, and the reason a task has to know its ability: a
        // cancelled cast must not deliver its payoff a second later.
        ESTimers timers = timers();
        if (timers != null) {
            timers.clearAll(this);
        }
        latentTimers.clear();
        if (java != null) {
            ending = true;
            try {
                java.onEnd(this, cancelled);
            } finally {
                ending = false;
            }
        } else if (!endEntries.isEmpty()) {
            ending = true;
            try {
                runner.execute(context(null), endEntries);
            } finally {
                ending = false;
            }
        }
        // ⚠️ Last, not first: the grant is only ready again once the end entries have run, or an
        // On End that presses the same key would re-activate into the middle of its own teardown.
        system.onActivationEnded(this);
        return true;
    }

    // ---- the latent host: this is where an ability's waits come back ----

    @Override
    @Nullable
    public ESTimers timers() {
        return system.timers();
    }

    /**
     * ⚠️ <b>The activation, not the component.</b> Every timer a waiting node sets is owned by this
     * object, so {@link #end} can clear exactly this ability's waits and nobody else's — two
     * abilities running at once on the same body do not sweep each other up.
     */
    @Override
    public Object timerOwner() {
        return this;
    }

    @Override
    public void resume(NodeModel node, Object extra) {
        // ⚠️ An ability that has ended still gets its timers cleared above, but a resume can also
        // arrive from a montage callback or an event; refusing it here is the second gate, and the
        // one that covers anything whose cancellation is not a timer.
        if (!ended && runner != null) {
            runner.execute(context(extra), List.of(node));
        }
    }

    @Override
    @Nullable
    public ESTimers.Handle latentHandle(UUID node) {
        return latentTimers.get(node);
    }

    @Override
    public void rememberLatent(UUID node, ESTimers.Handle handle) {
        if (handle == null || !handle.isSet()) {
            latentTimers.remove(node);
        } else {
            latentTimers.put(node, handle);
        }
    }

    /**
     * Runs this <b>ability's</b> custom events — not the character's. An ability that factors a
     * chain out into a named event keeps it to itself, which is the other half of "its variables are
     * its own".
     */
    @Override
    public boolean callEvent(String name, @Nullable Map<String, Object> args) {
        if (java != null) {
            return (!ended || ending)
                    && java.onEvent(this, name, args == null ? Map.of() : args);
        }
        List<NodeModel> entries = customEvents.get(name);
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        if (!ended || ending) {
            runner.execute(context(new EsLatentNodes.EventCall(name, args == null ? Map.of() : args)), entries);
        }
        return true;
    }

    /**
     * The run's context: the body the ability is on, the ability system that granted it, and
     * <b>this</b> as the latent host — which is how every node in the graph reaches the activation.
     */
    private ScriptContext context(@Nullable Object extra) {
        return ScriptContext.of(system.owner(), system, 0f, extra, this);
    }

    /**
     * For tests and {@code /es attr}: the runner, so a variable it set can be read back.
     *
     * <p>⚠️ Null for a Java ability, which has no blackboard — its state is its own fields.
     */
    @Nullable
    public EsScriptRunner runner() {
        return runner;
    }

    @Override
    public String toString() {
        return "AbilityActivation{" + spec.def().id() + " #" + spec.handle()
                + (ended ? (cancelled ? " cancelled" : " ended") : " running") + "}";
    }
}
