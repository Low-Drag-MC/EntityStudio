package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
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
     * What this ability does — a graph, or Java, and <b>this class does not know which</b>.
     *
     * <p>⚠️⚠️ That is load-bearing, not tidiness. See {@link AbilityBody} for what was here before
     * and why four branches on the answer were worse than one field.
     */
    private final AbilityBody body;

    /** The timer each waiting node has pending, by node — what tells a re-trigger apart. */
    private final Map<UUID, ESTimers.Handle> latentTimers = new HashMap<>();

    /**
     * The {@link AbilityTask} each waiting node has running, by node — Unreal's task list on
     * {@code UGameplayAbility}.
     *
     * <p>⚠️ Separate from {@link #latentTimers} because the two are given back differently: a timer
     * is cleared by owner in one sweep, a subscription has to be handed its own listener back. Both
     * are keyed by node for the same reason — one node waits on one thing at a time.
     */
    private final Map<UUID, AbilityTask> tasks = new HashMap<>();

    /**
     * The event that started this, when a trigger did — Unreal's {@code CurrentEventData}
     * ({@code GameplayAbility.cpp:980}), read by {@code Get Triggering Event}.
     */
    @Nullable
    private GameplayEventData event;

    private boolean ended;
    private boolean cancelled;
    /** ⚠️ True only while the end entries are running — see {@link #end}. */
    private boolean ending;

    /**
     * How this run stands with the other side — Unreal's {@code EGameplayAbilityActivationMode}
     * ({@code GameplayAbilitySpec.h:113–161}).
     */
    public enum ActivationMode {
        /** The server's run, or one no server will ever hear of. */
        AUTHORITY,
        /** A client's run the server started (or never will). */
        NON_AUTHORITY,
        /** A client's run the server has not answered yet. */
        PREDICTING,
        /** A client's run the server said yes to. */
        CONFIRMED,
        /** A client's run the server said no to — it is being undone. */
        REJECTED
    }

    private ActivationMode mode = ActivationMode.AUTHORITY;
    /** The key this run was started under — what the other side's messages about it name. */
    private PredictionKey activationKey = PredictionKey.NONE;
    /** Whether the other side's run ending may end this one — Unreal's {@code bCanBeEndedByOtherInstance}. */
    private boolean canBeEndedByOtherInstance;
    /** Whether the other side's run has ended — Unreal's {@code RemoteInstanceEnded}. */
    private boolean remoteInstanceEnded;
    /** Told once when the server confirms a predicted run — Unreal's {@code OnConfirmDelegate}, what {@code Wait Confirm} waits on. */
    private final List<Runnable> confirmListeners = new ArrayList<>(0);

    private AbilityActivation(AbilitySystemComponent system, AbilitySpec spec, AbilityBody body) {
        this.system = system;
        this.spec = spec;
        this.body = body;
        body.bind(this);
    }

    /**
     * Builds an activation for the ability, or null when there is no body to run.
     *
     * <p>Null is not an error only in the sense that it cannot crash: an ability whose asset carries
     * no graph and whose name nothing registered is an ability that does nothing, and the caller
     * says so out loud rather than leaving a body with an ability that silently never fires.
     */
    @Nullable
    public static AbilityActivation of(AbilitySystemComponent system, AbilitySpec spec) {
        // ⚠️ Registry first, asset second — the rule Executions follows, for the same reason: a file
        // dropped into a pack must not silently take over behaviour a mod registered under that name.
        GameplayAbility written = GameplayAbilities.create(spec.def().id());
        if (written != null) {
            return new AbilityActivation(system, spec, new JavaAbilityBody(written));
        }
        EsScriptRunner runner = EsScriptRunner.of(spec.def().graph(), EsAbilityGraph::new);
        return runner == null ? null : new AbilityActivation(system, spec, new GraphAbilityBody(runner));
    }

    /** Whether there is anything to run at all — {@link AbilityBody#hasEntry}. */
    public boolean hasEntry() {
        return body.hasEntry();
    }

    /** What this activation runs. ⚠️ Nothing in the runtime may ask what <i>kind</i> it is. */
    public AbilityBody body() {
        return body;
    }

    /** The Java ability this activation is running, or null when it is not one. ⚠️ Tests only. */
    @Nullable
    public GameplayAbility written() {
        return body.written();
    }

    /** The event that triggered this, or null when something activated it by name. */
    @Nullable
    public GameplayEventData event() {
        return event;
    }

    void setEvent(@Nullable GameplayEventData event) {
        this.event = event;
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

    // ---- how this run stands with the other side (doc 41 §17.10) ----

    public ActivationMode mode() {
        return mode;
    }

    public PredictionKey activationKey() {
        return activationKey;
    }

    public boolean canBeEndedByOtherInstance() {
        return canBeEndedByOtherInstance;
    }

    /** The server's run, or a client's that nobody will answer — started with {@code key}. */
    void setActivated(ActivationMode mode, PredictionKey key,
                      boolean endableByOtherInstance) {
        this.mode = mode;
        this.activationKey = key;
        this.canBeEndedByOtherInstance = endableByOtherInstance;
    }

    /** A client's run under {@code key}, not answered yet — Unreal's {@code SetPredicting}, which also makes it endable. */
    void setPredicting(PredictionKey key) {
        setActivated(ActivationMode.PREDICTING, key, true);
    }

    /**
     * The server said yes — Unreal's {@code ConfirmActivateSucceed} ({@code GameplayAbility.cpp:1026–1037}):
     * confirmed, and whoever waits on the confirmation is told, once.
     */
    void confirmActivateSucceed() {
        mode = ActivationMode.CONFIRMED;
        canBeEndedByOtherInstance = true;
        List<Runnable> listeners = List.copyOf(confirmListeners);
        confirmListeners.clear();
        listeners.forEach(Runnable::run);
    }

    /** The server said no. */
    void setActivationRejected() {
        mode = ActivationMode.REJECTED;
    }

    /** Hears the server confirm this predicted run; nothing if it is not predicting. */
    public Runnable onConfirm(Runnable listener) {
        confirmListeners.add(listener);
        return () -> confirmListeners.remove(listener);
    }

    /**
     * Whether this is a client's run of an ability that also runs on the server — Unreal's
     * {@code IsPredictingClient} ({@code GameplayAbility.cpp:1943–1959}), which is true for a
     * server-initiated run on the client as well: both may open prediction windows of their own.
     */
    public boolean isPredictingClient() {
        var policy = spec.def().settings().net().executionPolicy();
        return !system.isAuthority() && system.isLocallyControlled()
                && (policy == NetExecutionPolicy.LOCAL_PREDICTED
                || policy == NetExecutionPolicy.SERVER_INITIATED);
    }

    /**
     * Whether this is the server's run of a body a player steers from their client — Unreal's
     * {@code IsForRemoteClient} ({@code GameplayAbility.cpp:1961-1976}): what the player does arrives from there.
     */
    public boolean isForRemoteClient() {
        return system.isAuthority() && !system.isLocallyControlled();
    }

    /**
     * <b>The key a montage this run plays is filed under</b> — the same number on both copies, which is
     * what lets the owner's client recognise the server's record of a play as the one it already made
     * ({@code MontageReplication}) and the server match the travel the client sends for it.
     *
     * <p>The window's key when one is open (Unreal's {@code GetPredictionKeyForNewAction}, which is
     * what its {@code PlayMontage} files a predicted play under), and otherwise the run's own
     * activation key when a client made it. ⚠️ The second half is ours: Unreal's owning client never
     * applies the server's montage state at all ({@code OnRep_ReplicatedAnimMontage} returns for a
     * locally controlled body), so it has no need for the two plays to share a number outside a
     * window; our montage records are applied to every copy, and a play filed under nothing on one side
     * would be played a second time on the other.
     *
     * <p>⚠️ A run the server started and the owner mirrors ({@code ServerInitiated}) is under a key the
     * <b>server</b> made, whose number can equal one this client made for something else — so it is
     * filed under the <b>negated</b> number, which no client key ever is. A server-only run has no mirror,
     * and is filed under nothing, so that the owner plays it from the record like any other copy.
     *
     * @return 0 when there is no mirrored run to agree with
     */
    public int montagePredictionKey() {
        PredictionKey scoped = system.scopedPredictionKey();
        if (scoped.isLocalClientKey()) {
            return scoped.current();
        }
        if (activationKey.isLocalClientKey()) {
            return activationKey.current();
        }
        boolean mirrored = spec.def().settings().net().executionPolicy()
                == NetExecutionPolicy.SERVER_INITIATED;
        return mirrored && activationKey.isServerInitiated() ? -activationKey.current() : 0;
    }

    /**
     * <b>Whether {@code context} is a client's run of an ability</b> — the copy that predicts, or mirrors
     * a server-started run, while the server runs the same graph.
     *
     * <p>⚠️ What a node the server alone may carry out (an effect, damage, a replicated tag) asks before
     * it warns "this ran on a client and did nothing — gate it on Has Authority": inside an ability that
     * advice is wrong. Unreal's graph runs on both copies and its server-only calls simply do nothing on
     * the client; the server's run does them.
     */
    public static boolean isClientRun(@Nullable ScriptContext context) {
        return context != null && context.latent() instanceof AbilityActivation run && !run.system().isAuthority();
    }

    public boolean hasRemoteInstanceEnded() {
        return remoteInstanceEnded;
    }

    /** Whether this is the server's run — Unreal's {@code K2_HasAuthority}, which reads the activation mode. */
    public boolean hasAuthority() {
        return mode == ActivationMode.AUTHORITY;
    }

    /**
     * A task of this run has just started waiting on something the player's client will send —
     * Unreal's {@code NotifyAbilityTaskWaitingOnPlayerData} ({@code GameplayAbility.cpp:2291–2301}):
     * if that client's run has already ended, nothing is coming, and the run is cancelled rather than
     * left waiting for ever.
     */
    public void notifyTaskWaitingOnPlayerData() {
        if (remoteInstanceEnded && !ended) {
            system.forceCancelAbilityDueToReplication(this);
        }
    }

    /**
     * The other side's run has ended — Unreal's {@code SetRemoteInstanceHasEnded}
     * ({@code GameplayAbility.cpp:2241–2268}): a task still waiting on that side's data will never
     * get it, so the run is cancelled.
     */
    void setRemoteInstanceHasEnded() {
        remoteInstanceEnded = true;
        for (AbilityTask task : List.copyOf(tasks.values())) {
            if (task.isWaitingOnRemotePlayerData()) {
                system.forceCancelAbilityDueToReplication(this);
                break;
            }
        }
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

    /** Runs the body. Called once, by the ability system. */
    void start() {
        body.onActivate(this);
    }

    /**
     * Whether a body may run something right now — still going, or inside its own teardown.
     *
     * <p>⚠️ {@code ending} is included on purpose: an {@code On End} chain is allowed to call this
     * ability's own events, and gating on {@code !ended} alone would make a teardown unable to use
     * the ability it is tearing down.
     */
    public boolean isRunnable() {
        return !ended || ending;
    }

    /** The whole commit went through — runs the body's {@code On Commit Execute}; nothing once ended. */
    void commitExecute() {
        if (!ended) {
            body.onCommitExecute(this);
        }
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
        return end(cancelled, true);
    }

    /**
     * The same, saying whether the other side is told — false for an end that came <i>from</i> the
     * other side, as Unreal's {@code bReplicateEndAbility} / {@code bReplicateCancelAbility}.
     *
     * <p>⚠️ A cancel is told <b>first</b> and an end <b>last</b>, Unreal's two orders:
     * {@code CancelAbility} replicates before it does anything else ({@code GameplayAbility.cpp:741–769}),
     * {@code EndAbility} only once the tasks are gone ({@code :880–884}). The other side gets a cancel
     * before anything this side's teardown sends it, and an end after.
     */
    public boolean end(boolean cancelled, boolean replicate) {
        if (ended) {
            return false;
        }
        if (cancelled && replicate) {
            system.replicateEndOrCancelAbility(this, true);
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
        // ⚠️⚠️ The subscriptions, which the timer sweep above cannot reach. Copied first: a task's
        // cancel is allowed to end another one (a montage stopped here tells its own watcher), and
        // a ConcurrentModificationException inside `end` would leave the ability half-ended.
        if (!tasks.isEmpty()) {
            List<AbilityTask> running = new ArrayList<>(tasks.values());
            tasks.clear();
            for (AbilityTask task : running) {
                task.cancel();
            }
        }
        // and what its graph bound with Bind Event, for good — On End binding more would outlive the run —
        // and what its nodes wait on outside it: there is no graph left to call back into
        boundEvents.close();
        if (!externalWaits.isEmpty()) {
            List<Runnable> cancels = List.copyOf(externalWaits);
            externalWaits.clear();
            cancels.forEach(Runnable::run);
        }
        // ⚠️ Always, even for a body with no teardown: one path beats a test for "does this body
        // have an end", and `ending` being true around a no-op is unobservable.
        ending = true;
        try {
            body.onEnd(this, cancelled);
        } finally {
            ending = false;
        }
        if (!cancelled && replicate) {
            system.replicateEndOrCancelAbility(this, false);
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
        if (!ended) {
            body.resume(this, node, extra);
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

    // ---- ability tasks: the waits that are subscriptions rather than timers ----

    /**
     * <b>Starts a task under {@code node}</b>, cancelling whatever that node was waiting on.
     *
     * <p>⚠️ Refused, and the task cancelled on the spot, once the ability has ended — otherwise a
     * node reached from inside {@code On End Ability} could install a listener onto an activation
     * that is never going to clear it. Unreal's tasks are equally unable to start after
     * {@code EndAbility}.
     *
     * @return false when the activation had already ended, so nothing is waiting
     */
    public boolean beginTask(UUID node, AbilityTask task) {
        if (task == null) {
            return false;
        }
        if (ended) {
            task.cancel();
            return false;
        }
        AbilityTask previous = tasks.put(node, task);
        if (previous != null) {
            previous.cancel();
        }
        task.activate();
        return true;
    }

    /**
     * A task has started waiting on the player's confirm or cancel — Unreal's
     * {@code OnWaitingForConfirmInputBegin}, told to a Java ability ({@link GameplayAbility#onWaitingForConfirmInputBegin}).
     */
    public void onWaitingForConfirmInputBegin() {
        if (!ended) {
            body.onWaitingForConfirmInputBegin(this);
        }
    }

    /** And stopped — Unreal's {@code OnWaitingForConfirmInputEnd}. */
    public void onWaitingForConfirmInputEnd() {
        body.onWaitingForConfirmInputEnd(this);
    }

    /** The grant's input was pressed while this runs — Unreal's instance {@code InputPressed}. */
    void inputPressed() {
        if (!ended) {
            body.onInputPressed(this);
        }
    }

    /** And released — Unreal's instance {@code InputReleased}. */
    void inputReleased() {
        if (!ended) {
            body.onInputReleased(this);
        }
    }

    /** Ends the task {@code node} started, if it is still running. What a task calls when it fires. */
    public void endTask(UUID node) {
        AbilityTask task = tasks.remove(node);
        if (task != null) {
            task.cancel();
        }
    }

    /**
     * A task ending itself — Unreal's {@code EndTask}, which takes it off the ability's list as well: a node
     * whose wait ended this way may start it again.
     */
    public void endTask(AbilityTask task) {
        tasks.values().removeIf(running -> running == task);
        task.cancel();
    }

    /** Whether {@code node} is waiting on a task right now — what tells a re-trigger apart. */
    public boolean hasTask(UUID node) {
        return tasks.containsKey(node);
    }

    /**
     * Runs this <b>ability's</b> custom script events — not the character's. An ability that factors a
     * chain out into a named event keeps it to itself, which is the other half of "its variables are
     * its own". A Java ability hears it in {@link GameplayAbility#onCustomScriptEvent}.
     */
    @Override
    public boolean callCustomScriptEvent(String name, @Nullable Map<String, Object> args) {
        return body.onCustomScriptEvent(this, name, args == null ? Map.of() : args);
    }

    private final BoundEvents boundEvents = new BoundEvents();

    /** What this run's graph bound with {@code Bind Event} — let go when the run ends. */
    @Override
    public BoundEvents boundEvents() {
        return boundEvents;
    }

    /** What this run's nodes wait on outside the graph, each by what takes it back. */
    private final List<Runnable> externalWaits = new ArrayList<>(0);

    /** Held until the run ends, which keeps every output anyway; taken back then. Refused once ended. */
    @Override
    public Runnable holdExternalWait(Runnable cancel) {
        if (ended) {
            cancel.run();
            return () -> {
            };
        }
        externalWaits.add(cancel);
        return () -> externalWaits.remove(cancel);
    }

    /**
     * The run's context: the body the ability is on, the ability system that granted it, and
     * <b>this</b> as the latent host — which is how every node in the graph reaches the activation.
     */
    ScriptContext context(@Nullable Object extra) {
        // ⚠️ The prediction key in force now, put back around the run whenever it happens: a resume asked for inside
        // a run of this graph — an instant Wait Target Data, a Target Confirm — is queued behind it, and would run
        // after the window it was asked in had closed, filed under another key than the server's
        PredictionKey key = system.scopedPredictionKey();
        return ScriptContext.of(system.owner(), system, ScriptContext.timeOf(extra), extra, this)
                .withScope(() -> {
                    ScopedPredictionWindow window = ScopedPredictionWindow.reinstall(system, key);
                    return window::close;
                });
    }

    /**
     * For tests and {@code /es attr}: the runner, so a variable it set can be read back.
     *
     * <p>⚠️ Null for a Java ability, which has no blackboard — its state is its own fields.
     */
    @Nullable
    public EsScriptRunner runner() {
        return body.runner();
    }

    @Override
    public String toString() {
        return "AbilityActivation{" + spec.def().id() + " #" + spec.handle()
                + (ended ? (cancelled ? " cancelled" : " ended") : " running") + "}";
    }
}
