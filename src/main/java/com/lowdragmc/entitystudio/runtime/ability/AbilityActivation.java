package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.LatentAction;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.world.entity.Entity;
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
@ScriptClass(category = "es_ability_graph")
public final class AbilityActivation implements LatentHost, ScriptTaskHost {

    private final AbilitySystemComponent system;
    private final AbilitySpec spec;
    /**
     * What this ability does — a graph, or Java, and <b>this class does not know which</b>.
     *
     * <p>⚠️⚠️ That is load-bearing, not tidiness. See {@link AbilityBody} for what was here before
     * and why four branches on the answer were worse than one field.
     */
    private final AbilityBody body;

    /** The action each waiting node has pending, by node — Unreal's FLatentActionManager, for this run. */
    private final Map<UUID, LatentAction> latentActions = new HashMap<>();

    /**
     * The tasks running under this run — Unreal's {@code ActiveTasks} on {@code UGameplayAbility}: as many as were
     * started, a node reached twice holding two. Separate from {@link #latentActions}: a latent node waits on one
     * action at a time, a task node starts another on every run through it.
     */
    private final List<ScriptTask> tasks = new ArrayList<>();

    /**
     * Told when the ability is cancelled, before it ends — Unreal's {@code OnGameplayAbilityCancelled}: what a task that
     * must answer a cancel its own way listens to ({@code Play Montage And Wait} stops its montage and says
     * {@code On Interrupted}).
     */
    public final MulticastDelegate<Void> onGameplayAbilityCancelled = new MulticastDelegate<>();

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

    /**
     * Whether {@code event} should start this cast — {@link AbilityBody#shouldRespondToEvent}, asked before it
     * begins. A Java answer that throws is a no, said once: an event that cannot be judged does not start anything.
     * A graph's never reaches here — its runner catches it, logs it and the body answers no.
     */
    public boolean shouldRespondToEvent(GameplayEventData event) {
        try {
            return body.shouldRespondToEvent(this, event);
        } catch (RuntimeException e) {
            WarnOnce.warn("ability-respond-threw-" + spec.def().id(),
                    "the ability '{}' threw while deciding whether to respond to an event; it does not: {}",
                    spec.def().id(), e.toString());
            return false;
        }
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

    /**
     * Whether something has ended this activation — what a chain still unwinding asks: a wait that resumes after the
     * ability was cancelled finds this true.
     */
    @ScriptCallable(name = "isAbilityEnding", pure = true)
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
        for (ScriptTask task : List.copyOf(tasks)) {
            if (task instanceof AbilityTask waiting && waiting.isWaitingOnRemotePlayerData()) {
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
        return !latentActions.isEmpty();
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
     * <p>⚠️ <b>The order is Unreal's and it matters</b> ({@code GameplayAbility.cpp:802-901}):
     * <ol>
     *   <li>the flag, first — Unreal's {@code bIsAbilityEnding} ({@code :815}) — so an {@code End Ability}
     *       reached from inside the end entries finds it already ended and does nothing rather than recursing;</li>
     *   <li>the end entries, <b>while the ability is still whole</b> — {@code K2_OnEndAbility} ({@code :819}) runs
     *       before its latent actions and timers are cleared ({@code :828-836}), before its tasks end
     *       ({@code :852-860}), before its {@code ActivationOwnedTags} come off ({@code :870}) and before its blocks
     *       are lifted ({@code :885-889}); and it runs <b>there and then</b>, even when the {@code End Ability} that
     *       asked for it is a node of this same graph ({@link EsScriptRunner#executeNow});</li>
     *   <li>then the waits, the tasks, what the graph bound — including anything the end entries started, which
     *       Unreal's sweep after them takes too;</li>
     *   <li>and last the ability system's half: tags, blocks, the grant ready again.</li>
     * </ol>
     *
     * <p>It used to clear the waits first and queue the end entries behind a run of the graph that was under way,
     * so an {@code On End} reached from the graph's own {@code End Ability} ran after all of that — reading a body
     * whose {@code ActivationOwnedTags} were already gone.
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
        if (cancelled && !onGameplayAbilityCancelled.isEmpty()) {
            // while it is still whole, before its end — Unreal's CancelAbility (GameplayAbility.cpp:759-761)
            onGameplayAbilityCancelled.broadcast(null);
        }
        ended = true;
        this.cancelled = cancelled;
        // ⚠️ Always, even for a body with no teardown: one path beats a test for "does this body
        // have an end", and `ending` being true around a no-op is unobservable.
        ending = true;
        try {
            body.onEnd(this, cancelled);
        } finally {
            ending = false;
        }
        // ⚠️ Unreal's bStopWhenAbilityEnds, and the reason a task has to know its ability: a
        // cancelled cast must not deliver its payoff a second later.
        ESTimers timers = timers();
        if (timers != null) {
            timers.clearAll(this);
        }
        if (!latentActions.isEmpty()) {
            List<LatentAction> pending = List.copyOf(latentActions.values());
            latentActions.clear();
            pending.forEach(LatentAction::cancel);
        }
        // ⚠️⚠️ The subscriptions, which the timer sweep above cannot reach. Copied first: a task's
        // cancel is allowed to end another one (a montage stopped here tells its own watcher), and
        // a ConcurrentModificationException inside `end` would leave the ability half-ended.
        if (!tasks.isEmpty()) {
            List<ScriptTask> running = new ArrayList<>(tasks);
            tasks.clear();
            for (ScriptTask task : running) {
                task.cancel();
            }
        }
        // and what its graph bound with Bind Event, for good — what On End bound too, which would outlive the run:
        // there is no graph left to call back into
        boundEvents.close();
        // the cues it put on to last as long as it did (GameplayAbility.cpp:872-877)
        if (!trackedCues.isEmpty()) {
            List<GameplayTag> tracked = List.copyOf(trackedCues);
            trackedCues.clear();
            tracked.forEach(system::removeGameplayCue);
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
        } else if (extra instanceof com.lowdragmc.entitystudio.runtime.script.LatentInfo.Resume finished) {
            finished.completes();   // the node will not go on, so its finished wait is let go here
        }
    }

    @Override
    @Nullable
    public LatentAction latentAction(UUID node) {
        return latentActions.get(node);
    }

    /**
     * ⚠️ Not once it has ended: a wait started after {@link #end} swept them — {@code End Ability} then a
     * {@code Delay} — would sit here unswept, nothing ever taking it back. Let go at once instead, as
     * {@link #beginTask} lets a task go.
     */
    @Override
    public void putLatentAction(UUID node, @Nullable LatentAction action) {
        if (action == null) {
            latentActions.remove(node);
        } else if (!isRunnable()) {
            action.cancel();
        } else {
            latentActions.put(node, action);
        }
    }

    // ---- ability tasks: the waits that are subscriptions rather than timers ----

    /**
     * <b>Holds a task and starts it</b> — Unreal's {@code ReadyForActivation}, which adds it to the ability's
     * {@code ActiveTasks}.
     *
     * <p>Inside {@code On End} too, as Unreal's: {@code K2_OnEndAbility} runs while the ability is still active
     * ({@code GameplayAbility.cpp:819}, {@code bIsActive = false} at {@code :847}), so a task it starts activates —
     * one answered at once answers — and the sweep right after ({@code :852-860}) takes it with the rest.
     * ⚠️ Refused, and cancelled on the spot, once the end is through: nothing would ever take it back.
     *
     * @return false when the activation had already ended, so nothing is waiting
     */
    @Override
    public boolean beginTask(ScriptTask task) {
        if (task == null) {
            return false;
        }
        if (!isRunnable()) {
            task.cancel();
            return false;
        }
        tasks.add(task);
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

    /** A task ending itself — Unreal's {@code EndTask}, which takes it off the ability's list as well. */
    @Override
    public void endTask(ScriptTask task) {
        tasks.removeIf(running -> running == task);
        task.cancel();
    }

    /**
     * Whether a task this activation holds broadcasts what it heard — Unreal's
     * {@code ShouldBroadcastAbilityTaskDelegates}, {@code Ability->IsActive()} ({@code AbilityTask.cpp:197-207}): while
     * it runs, and still inside {@code On End}, where Unreal's ability is active until {@code K2_OnEndAbility} has
     * returned ({@code GameplayAbility.cpp:819}, {@code bIsActive = false} at {@code :847}) — an {@code On End} that
     * takes off the effect its own task waits on hears it come off. Not once the end is through.
     */
    public boolean shouldBroadcastTaskDelegates() {
        return isRunnable();
    }

    /** Runs the node's delegate chain there and then — see {@link ScriptTaskHost#fireTask}. */
    @Override
    public void fireTask(NodeModel node, Object extra) {
        if (isRunnable()) {
            body.resumeNow(this, node, extra);
        }
    }

    @Override
    public boolean hasTask(ScriptTask task) {
        for (ScriptTask running : tasks) {
            if (running == task) {
                return true;
            }
        }
        return false;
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

    // ---- the ability's own functions, from its graph (doc 47): Unreal's UGameplayAbility BlueprintCallable surface ----
    //
    // Called on the activation the run belongs to — there is no pin to aim them anywhere else, as Unreal's are the
    // ability Blueprint's own — and offered in an ability's graph alone (BuiltInMemberTargets).

    /**
     * Spends the cost and starts the cooldown — Unreal's {@code CommitAbility}. The gates were checked before the
     * graph began; this is where they are paid, so an ability may look around first and decide not to happen, for
     * free. False when the body can no longer pay — it spent its stamina on something else meanwhile — and then
     * nothing is applied, and the ability is expected to end itself.
     *
     * @return whether it went through
     */
    @ScriptCallable
    public boolean commitAbility() {
        return system.commitAbility(spec.handle());
    }

    /**
     * Spends the cost alone, the cooldown left for later or never — Unreal's {@code CommitAbilityCost}: what "the mana
     * goes when the blow lands" is made of. False when the body can no longer pay, and then nothing was spent.
     *
     * @param broadcastCommitEvent tell the body's committed listeners — ⚠️ before the check, as Unreal does, so they hear
     *                             it even when the body could not pay
     * @return whether it went through
     */
    @ScriptCallable
    public boolean commitAbilityCost(boolean broadcastCommitEvent) {
        return system.commitAbilityCost(spec.handle(), broadcastCommitEvent);
    }

    /**
     * Starts the cooldown alone — Unreal's {@code CommitAbilityCooldown}. False when it was already cooling down, unless
     * {@code forceCooldown} starts it again over the running one.
     *
     * @param broadcastCommitEvent tell the body's committed listeners — before the check, as for the cost
     * @param forceCooldown        start it even over one already running
     * @return whether it was started
     */
    @ScriptCallable
    public boolean commitAbilityCooldown(boolean broadcastCommitEvent, boolean forceCooldown) {
        return system.commitAbilityCooldown(spec.handle(), broadcastCommitEvent, forceCooldown);
    }

    /** Whether the body could pay the cost now — Unreal's {@code CheckAbilityCost}. */
    @ScriptCallable
    public boolean checkAbilityCost() {
        return system.checkAbilityCost(spec.handle());
    }

    /** Whether the ability is off cooldown — true when it is not cooling down: Unreal's {@code CheckAbilityCooldown}. */
    @ScriptCallable
    public boolean checkAbilityCooldown() {
        return system.checkAbilityCooldown(spec.handle());
    }

    /**
     * Seconds left on the ability's cooldown, 0 when it is not cooling down and -1 for one that never runs out — Unreal's
     * {@code GetCooldownTimeRemaining}, what a cooldown bar is drawn from: of the effects carrying a tag the cooldown
     * effect grants, the one with the most time left. On the owner's client it reads the prediction too, so the bar
     * starts the moment the ability commits.
     */
    @ScriptCallable(pure = true)
    public float getCooldownTimeRemaining() {
        return system.cooldownTimeRemaining(spec.handle()).remaining();
    }

    /**
     * How long the running cooldown was set for, 0 when it is not cooling down — the other half of Unreal's
     * {@code GetCooldownTimeRemainingAndDuration}, which its Blueprints do not have: a bar's length.
     */
    @ScriptCallable(pure = true)
    public float getCooldownDuration() {
        return system.cooldownTimeRemaining(spec.handle()).duration();
    }

    /**
     * One effect on every body the target data names, from this ability — Unreal's {@code ApplyGameplayEffectToTarget}.
     * Each body gets its own context carrying its own entry — its hit, its origin — so a hit event's target data wired
     * straight in gives the calculation the part that body was struck in. The context names this ability and its level.
     *
     * <p>⚠️ Nobody is left out on purpose — not the caster either, as in Unreal: Filter Target Data with No Self does
     * that. The server's — or the owning client's inside the ability's prediction window, which predicts it as Unreal's
     * {@code ApplyGameplayEffectSpecToTarget} does.
     *
     * @param targetData          who
     * @param gameplayEffectClass the effect
     * @param gameplayEffectLevel the effect's level
     * @param stacks              how many stacks each body takes at once
     * @return the active effects' handles — one per body with an Ability System component that took it
     */
    @ScriptCallable
    public List<Integer> applyGameplayEffectToTarget(ScriptContext context, TargetDataHandle targetData,
                                                     @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID)
                                                     String gameplayEffectClass,
                                                     @ScriptPin(defaultValue = "1") int gameplayEffectLevel,
                                                     @ScriptPin(defaultValue = "1") int stacks) {
        List<Integer> handles = new ArrayList<>(2);
        if (gameplayEffectClass == null || gameplayEffectClass.isEmpty()) {
            return handles;
        }
        EffectDef effect = GameplayAssets.get(ESAssetKinds.EFFECT, system, gameplayEffectClass);
        if (effect == null) {
            ESRpc.warnOnce("apply-to-target-missing:" + gameplayEffectClass,
                    "Apply Gameplay Effect To Target found no effect at '{}'", gameplayEffectClass);
            return handles;
        }
        system.applyEffectToTargets(targetData, effect, gameplayEffectLevel, stacks,
                system.scriptEffectContext(context), handles);
        return handles;
    }

    /**
     * Puts an effect on the body this ability is running on, from it — Unreal's {@code ApplyGameplayEffectToOwner}.
     *
     * @param gameplayEffectClass the effect
     * @param gameplayEffectLevel the effect's level
     * @param stacks              how many stacks this one application is worth
     * @return the active effect's handle; 0 for an instant one, -1 when it did not apply
     */
    @ScriptCallable
    public int applyGameplayEffectToOwner(ScriptContext context,
                                          @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
                                          @ScriptPin(defaultValue = "1") int gameplayEffectLevel,
                                          @ScriptPin(defaultValue = "1") int stacks) {
        return system.applyGameplayEffectToSelf(context, gameplayEffectClass, gameplayEffectLevel, stacks);
    }

    /**
     * A spec of an effect from this ability, to be filled in before it is applied — Unreal's
     * {@code MakeOutgoingGameplayEffectSpec}: its context names this ability and its level.
     *
     * @param gameplayEffectClass the effect
     * @param level               the effect's level
     * @return the spec; nothing when the effect is not in the library
     */
    @Nullable
    @ScriptCallable(pure = true)
    public EffectSpec makeOutgoingGameplayEffectSpec(ScriptContext context,
                                                     @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID)
                                                     String gameplayEffectClass,
                                                     @ScriptPin(defaultValue = "1") int level) {
        return system.makeOutgoingSpecFromScript(context, gameplayEffectClass, level);
    }

    /**
     * Puts a spec on the body this ability is running on — Unreal's {@code ApplyGameplayEffectSpecToOwner}.
     *
     * @param effectSpecHandle the spec
     * @return the active effect's handle; 0 for an instant one, -1 when it did not apply
     */
    @ScriptCallable
    public int applyGameplayEffectSpecToOwner(ScriptContext context, @Nullable EffectSpec effectSpecHandle) {
        return system.applyGameplayEffectSpecToSelf(context, effectSpecHandle);
    }

    // ---- cues on the owner (Unreal's K2_ExecuteGameplayCue … K2_RemoveGameplayCue, GameplayAbility.cpp:1719-1787) ----

    /** The cues this run put on and takes off as it ends — Unreal's {@code TrackedGameplayCues}. */
    private final List<GameplayTag> trackedCues = new ArrayList<>(0);

    /**
     * Plays a cue's execution on the body this ability runs on — Unreal's {@code Execute GameplayCue On Owner}: sent to
     * everybody from the authority, played at once as a prediction on the client that runs the ability.
     *
     * @param gameplayCueTag the cue
     * @param effectContext  where it came from; unwired, this ability on its body
     */
    @ScriptCallable(displayName = "Execute GameplayCue On Owner", category = "es_gameplay_cue")
    public void executeGameplayCueOnOwner(ScriptContext context, GameplayTag gameplayCueTag,
                                          @Nullable EffectContext effectContext) {
        system.executeGameplayCue(gameplayCueTag, contextFor(context, effectContext));
    }

    /**
     * The same with the parameters given — Unreal's {@code Execute GameplayCueWithParams On Owner}, which sets the
     * ability's level on them.
     *
     * @param gameplayCueTag        the cue
     * @param gameplayCueParameters what it is told — Make Gameplay Cue Parameters
     */
    @ScriptCallable(displayName = "Execute GameplayCueWithParams On Owner", category = "es_gameplay_cue")
    public void executeGameplayCueWithParamsOnOwner(GameplayTag gameplayCueTag,
                                                    @Nullable GameplayCueParameters gameplayCueParameters) {
        system.executeGameplayCue(gameplayCueTag, paramsFor(gameplayCueParameters).withAbilityLevel(level()));
    }

    /**
     * Puts a cue on the body this ability runs on until it is taken off — Unreal's {@code Add GameplayCue To Owner}.
     *
     * @param gameplayCueTag     the cue
     * @param effectContext      where it came from; unwired, this ability on its body
     * @param removeOnAbilityEnd take it off as the ability ends
     */
    @ScriptCallable(displayName = "Add GameplayCue To Owner", category = "es_gameplay_cue")
    public void addGameplayCueToOwner(ScriptContext context, GameplayTag gameplayCueTag,
                                      @Nullable EffectContext effectContext,
                                      @ScriptPin(defaultValue = "true") boolean removeOnAbilityEnd) {
        system.addGameplayCue(gameplayCueTag, GameplayCueParameters.of(contextFor(context, effectContext)));
        track(gameplayCueTag, removeOnAbilityEnd);
    }

    /**
     * The same with the parameters given — Unreal's {@code Add GameplayCueWithParams To Owner}.
     *
     * @param gameplayCueTag        the cue
     * @param gameplayCueParameters what it is told — Make Gameplay Cue Parameters
     * @param removeOnAbilityEnd    take it off as the ability ends
     */
    @ScriptCallable(displayName = "Add GameplayCueWithParams To Owner", category = "es_gameplay_cue")
    public void addGameplayCueWithParamsToOwner(GameplayTag gameplayCueTag,
                                                @Nullable GameplayCueParameters gameplayCueParameters,
                                                @ScriptPin(defaultValue = "true") boolean removeOnAbilityEnd) {
        system.addGameplayCue(gameplayCueTag, paramsFor(gameplayCueParameters));
        track(gameplayCueTag, removeOnAbilityEnd);
    }

    /**
     * Takes a cue off the body this ability runs on — Unreal's {@code Remove GameplayCue From Owner}.
     *
     * @param gameplayCueTag the cue
     */
    @ScriptCallable(displayName = "Remove GameplayCue From Owner", category = "es_gameplay_cue")
    public void removeGameplayCueFromOwner(GameplayTag gameplayCueTag) {
        system.removeGameplayCue(gameplayCueTag);
        trackedCues.removeIf(tracked -> tracked.equals(gameplayCueTag));   // every one, as TArray::Remove
    }

    private void track(@Nullable GameplayTag tag, boolean removeOnAbilityEnd) {
        if (removeOnAbilityEnd && tag != null && tag.isValid()) {
            trackedCues.add(tag);
        }
    }

    /** Unreal's {@code K2_AddGameplayCue}: no context given ⇒ one made for this ability ({@code :1744-1750}). */
    private EffectContext contextFor(ScriptContext context, @Nullable EffectContext given) {
        EffectContext made = given == null || given == EffectContext.NONE ? system.scriptEffectContext(context) : given;
        return made.withAbility(spec.def().id(), level());
    }

    private static GameplayCueParameters paramsFor(@Nullable GameplayCueParameters given) {
        return given == null ? GameplayCueParameters.NONE : given;
    }

    /**
     * Tells this ability's own Ability System component that something happened — Unreal's {@code SendGameplayEvent},
     * which hands it to the ability's ASC rather than finding one on the body ({@code GameplayAbility.cpp:173-188}):
     * what an ability triggers the next one of its body's by.
     *
     * @param eventTag what happened
     * @param payload  everything to carry — Make Gameplay Event Data; an instigator or a target it leaves empty, or all
     *                 of it unwired, is this body (ours: Unreal passes it on as it is)
     */
    @ScriptCallable
    public void sendGameplayEvent(ScriptContext context, GameplayTag eventTag, @Nullable GameplayEventData payload) {
        GameplayEventData event = AbilitySystemLibrary.eventFor(context, system.hostEntity(), eventTag, payload);
        if (event != null) {
            system.handleGameplayEvent(event);
        }
    }

    /**
     * Says the ability is finished — Unreal's {@code EndAbility}. The flow goes on after it, as Unreal's does: the
     * ability is over, but what the graph does next still runs. An ability that is never ended stays running and goes
     * on blocking whatever it blocks.
     */
    @ScriptCallable
    public void endAbility() {
        end(false);
    }

    /** The ability gives up — Unreal's {@code CancelAbility}: its end, with On End Ability's Was Cancelled set. */
    @ScriptCallable
    public void cancelAbility() {
        end(true);
    }

    /**
     * This copy's run ends and the other side is not told — Unreal's {@code EndAbilityLocally}: the server's run (or
     * the client's) goes on until it ends itself. What an ability that ends on the client once it has sent what the
     * server needs is made of.
     */
    @ScriptCallable
    public void endAbilityLocally() {
        end(false, false);
    }

    /**
     * Drops the prediction key in force, so nothing done from here on in this window is filed as predicted — Unreal's
     * {@code InvalidateClientPredictionKey}: for the server doing something only it can, and then something a client
     * would otherwise have predicted.
     */
    @ScriptCallable
    public void invalidateClientPredictionKey() {
        system.invalidateClientPredictionKey();
    }

    // ---- tasks by name ----

    /**
     * Confirms every task of this run named {@code instanceName} — Unreal's {@code ConfirmTaskByInstanceName}
     * ({@code GameplayAbility.cpp:1591-1611}). What that means is the task's: a {@code Wait Target Data} hands back its
     * data. Now, not next tick.
     *
     * @param instanceName the name its factory was given
     * @param endTask      end it as well
     */
    @ScriptCallable
    public void confirmTaskByInstanceName(String instanceName, boolean endTask) {
        for (ScriptTask task : named(instanceName)) {
            if (hasTask(task)) {
                task.externalConfirm();
                if (endTask) {
                    endTask(task);
                }
            }
        }
    }

    /**
     * Ends every task of this run named {@code instanceName} — not cancels — on the next tick: Unreal's
     * {@code EndTaskByInstanceName}, delayed "to avoid race condition" ({@code GameplayAbility.cpp:1674-1679}).
     *
     * @param instanceName the name its factory was given
     */
    @ScriptCallable
    public void endTaskByInstanceName(String instanceName) {
        addUnique(endTaskInstanceNames, instanceName);
        endOrCancelNextTick();
    }

    /**
     * Cancels every task of this run named {@code instanceName} on the next tick — Unreal's
     * {@code CancelTaskByInstanceName} ({@code GameplayAbility.cpp:1681-1686}): a {@code Wait Target Data} says
     * {@code Cancelled}.
     *
     * @param instanceName the name its factory was given
     */
    @ScriptCallable
    public void cancelTaskByInstanceName(String instanceName) {
        addUnique(cancelTaskInstanceNames, instanceName);
        endOrCancelNextTick();
    }

    /** The names to end, and to cancel, on the next tick — Unreal's {@code EndTaskInstanceNames} / {@code CancelTaskInstanceNames}. */
    private final List<String> endTaskInstanceNames = new ArrayList<>(0);
    private final List<String> cancelTaskInstanceNames = new ArrayList<>(0);

    private static void addUnique(List<String> names, @Nullable String name) {
        String named = name == null ? "" : name;
        for (String held : names) {
            if (held.equalsIgnoreCase(named)) {
                return;
            }
        }
        names.add(named);
    }

    private void endOrCancelNextTick() {
        ESTimers timers = timers();
        if (timers != null && !ended) {
            timers.setForNextTick(this, this::endOrCancelTasksByInstanceName);
        }
    }

    /**
     * Unreal's {@code EndOrCancelTasksByInstanceName} ({@code GameplayAbility.cpp:1613-1672}): every name to end first,
     * then every name to cancel — so a task both ended and cancelled in one tick is ended, and says nothing.
     */
    private void endOrCancelTasksByInstanceName() {
        for (String name : List.copyOf(endTaskInstanceNames)) {
            for (ScriptTask task : named(name)) {
                endTask(task);
            }
        }
        endTaskInstanceNames.clear();
        for (String name : List.copyOf(cancelTaskInstanceNames)) {
            for (ScriptTask task : named(name)) {
                if (hasTask(task)) {
                    task.externalCancel();
                    endTask(task);
                }
            }
        }
        cancelTaskInstanceNames.clear();
    }

    /**
     * This run's tasks named {@code instanceName}, last first, as Unreal walks them — a copy, since each may end others.
     * Compared as Unreal compares an {@code FName}, case aside; an empty name is the name of every task given none, as
     * {@code NAME_None} is.
     */
    private List<ScriptTask> named(@Nullable String instanceName) {
        String wanted = instanceName == null ? "" : instanceName;
        List<ScriptTask> found = new ArrayList<>(2);
        for (int i = tasks.size() - 1; i >= 0; i--) {
            ScriptTask task = tasks.get(i);
            if (wanted.equalsIgnoreCase(task.instanceName())) {
                found.add(task);
            }
        }
        return found;
    }

    /**
     * The level the ability was granted at — Unreal's {@code GetAbilityLevel}: the number every scalable magnitude an
     * effect it applies reads.
     */
    @ScriptCallable(name = "getAbilityLevel", pure = true)
    public int abilityLevel() {
        return level();
    }

    /**
     * The event that started this ability, when one did — what Unreal hands its {@code ActivateAbilityFromEvent}. A tag
     * trigger fills one in too: the tag that crossed zero, with its new count as the magnitude.
     *
     * @return the event; nothing when the ability was activated by name
     */
    @Nullable
    @ScriptCallable(pure = true)
    public GameplayEventData getTriggeringEventData() {
        return event;
    }

    /** The body this ability is running on — Unreal's {@code GetAvatarActorFromActorInfo}. */
    @Nullable
    @ScriptCallable(pure = true)
    public Entity getAvatarActorFromActorInfo() {
        return system.hostEntity();
    }

    /**
     * Who owns the ability — Unreal's {@code GetOwningActorFromActorInfo}: here the same body as the avatar, as there
     * is no player state to own it apart from the body.
     */
    @Nullable
    @ScriptCallable(pure = true)
    public Entity getOwningActorFromActorInfo() {
        return system.hostEntity();
    }

    /** The ability system this ability was granted by — Unreal's {@code GetAbilitySystemComponentFromActorInfo}. */
    @ScriptCallable(pure = true)
    public AbilitySystemComponent getAbilitySystemComponentFromActorInfo() {
        return system;
    }

    @Override
    public String toString() {
        return "AbilityActivation{" + spec.def().id() + " #" + spec.handle()
                + (ended ? (cancelled ? " cancelled" : " ended") : " running") + "}";
    }
}
