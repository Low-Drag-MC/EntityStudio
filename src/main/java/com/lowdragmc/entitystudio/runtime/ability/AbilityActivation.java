package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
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
 * <b>An ability's instance, and the run going on in it</b> — Unreal's instanced {@code UGameplayAbility}, which is
 * the object its Blueprint graph runs on.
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
 * <h2>One instance, one run or many</h2>
 *
 * <p>What the ability's {@code InstancingPolicy} says, as Unreal's: an {@code InstancedPerExecution} grant (the
 * default, {@code GameplayAbility.cpp:102}) makes one of these for every activation, and several may run at once; an
 * {@code InstancedPerActor} grant makes one as it is granted and runs it again and again, one run at a time, keeping
 * what its graph or its fields hold between runs. So this object is the <b>instance</b>, and a run is a span of its
 * life: {@link #beginRun} starts one — what the last run left behind is put back as it was — and {@link #end} ends
 * it. Between runs it waits, ended; the instance a Per Execution grant is asked questions on never runs at all.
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
     * Told when this run ends, however it ended, and then emptied — Unreal's {@code OnGameplayAbilityEnded}
     * ({@code GameplayAbility.cpp:839-840}): after its {@code On End}, before its tasks go. "Listeners can re-register when
     * we become active again" — a Per Actor instance's next run tells only those added for it.
     */
    public final MulticastDelegate<AbilityActivation> onGameplayAbilityEnded = new MulticastDelegate<>();

    /**
     * The same, with whether it was cancelled and whether its end was told to the other side — Unreal's
     * {@code OnGameplayAbilityEndedWithData} ({@code :842-843}): a cancel is told to the other side as a cancel, so its
     * end says it was not.
     */
    public final MulticastDelegate<AbilitySystemComponent.AbilityEndedData> onGameplayAbilityEndedWithData =
            new MulticastDelegate<>();

    /**
     * The event that started this, when a trigger did — Unreal's {@code CurrentEventData}
     * ({@code GameplayAbility.cpp:980}), read by {@code Get Triggering Event}.
     */
    @Nullable
    private GameplayEventData event;

    /**
     * Whether it is not running — true until a run begins and again once that run has ended: a Per Actor grant's
     * instance waits like this between activations, and so does the one a Per Execution grant is asked things on.
     */
    private boolean ended = true;
    private boolean cancelled;
    /** ⚠️ True only while the end entries are running — see {@link #end}. */
    private boolean ending;
    /** Whether the ability system has let go of the current run — see {@link #takeFinish}. */
    private boolean finished = true;
    /** True from {@link #beginRun} until its body is entered — the run is being set up. */
    private boolean starting;
    /**
     * Which run of this instance is the current one — a Per Actor instance runs many times. What a run of the graph
     * queued behind another carries, so that one asked for by an earlier run does not go on in a later one.
     */
    private int serial;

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
     *
     * <p>⚠️ Throws what making a Java one throws — its factory, its constructor, a class it reaches that is not there, a
     * factory that makes nothing ({@link GameplayAbilities#create}). The ability system catches it where it asked
     * ({@code AbilitySystemComponent.couldNotMake}).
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
        return runner == null ? null
                : new AbilityActivation(system, spec, new GraphAbilityBody(runner, spec.def(), system.side()));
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
        } catch (Exception | LinkageError e) {
            WarnOnce.warn("ability-respond-threw-" + system.threwAt(spec.def().id(), e), e,
                    "the ability '{}' threw while deciding whether to respond to an event; it does not", spec.def().id());
            return false;
        }
    }

    /**
     * Tells the body the ability was given — {@link AbilityBody#onGiveAbility}. A Java hook that throws is said once
     * and the grant stands: what the body does about being given is not what makes it given.
     *
     * <p>⚠️ What each of the body's hooks keeps here is an exception and a {@link LinkageError} — a Java ability that
     * reaches a class that is not there (an optional mod missing) is that ability broken and nothing else — said once
     * for this side, the ability and where it threw ({@code AbilitySystemComponent.threwAt}). Any other {@code Error}
     * goes on out.
     */
    void onGiveAbility() {
        try {
            body.onGiveAbility(this);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn("ability-give-threw-" + system.threwAt(spec.def().id(), e), e,
                    "the ability '{}' threw while being given; it is given all the same", spec.def().id());
        }
    }

    /** Tells the body the ability was taken away — {@link AbilityBody#onRemoveAbility}; a throw is said once, as above. */
    void onRemoveAbility() {
        try {
            body.onRemoveAbility(this);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn("ability-remove-threw-" + system.threwAt(spec.def().id(), e), e,
                    "the ability '{}' threw while being taken away; it is taken away all the same", spec.def().id());
        }
    }

    /**
     * Whether a body of this kind is told it was given and taken away at all — a Java ability's, as a C++ one is in
     * Unreal; a graph's never, as a Blueprint has no such event. Asked before an instance is made only to tell it.
     */
    static boolean hearsGiveAndRemove(AbilitySpec spec) {
        return GameplayAbilities.has(spec.def().id());
    }

    /** Whether asking it about an event can answer anything but yes — {@link AbilityBody#asksAboutEvents}. */
    boolean asksAboutEvents() {
        return body.asksAboutEvents();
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

    /**
     * <b>A run begins on this instance</b> — the instance's half of Unreal's {@code PreActivate}
     * ({@code GameplayAbility.cpp:963-985}): it is running, its event is this run's ({@code CurrentEventData}), the
     * other side's run has not ended ({@code RemoteInstanceEnded = false}), and nothing a run before it left behind is
     * still here. How it stands with the other side — its mode and key — is set just before, by whoever started it.
     *
     * <p>⚠️ What a run leaves behind is swept as it ends — its waits, tasks, timers and cues ({@link #end},
     * {@link #abandon}). What is put back here is the rest: who waits on the server's confirmation, the task names
     * queued for the next tick, the bindings ({@code Unbind} closed the last run's for good), and how many of its
     * owned tags the last run got as far as holding.
     */
    void beginRun(@Nullable GameplayEventData event) {
        serial++;
        ended = false;
        cancelled = false;
        ending = false;
        finished = false;
        starting = true;
        this.event = event;
        remoteInstanceEnded = false;
        confirmListeners.clear();
        endTaskInstanceNames.clear();
        cancelTaskInstanceNames.clear();
        // ⚠️ the one it replaces closed first: a Per Actor instance's first is bound into before any run (Should Respond
        // To Event), and nothing else would ever close it — what it bound would fire into every run after
        boundEvents.close();
        boundEvents = new BoundEvents(this::side);
        ownedTagsHeld = 0;
        // "bIsActive = true; bIsBlockingOtherAbilities = true; bIsCancelable = true" (GameplayAbility.cpp:963-968) — not
        // put back as it ends, as Unreal's are not
        cancelable = true;
        blockingOtherAbilities = true;
        blocksCounted = false;
        toldActivated = false;
        active = true;
    }

    /**
     * Unreal's {@code IsActive} ({@code GameplayAbility.cpp:210-226}) — see {@link #isActive}. Set as a run begins
     * ({@code bIsActive = true}, {@code :963-968}), and still set through its own end: a Per Actor instance's until its end
     * entries and who waits on its end have run ({@code bIsActive = false} comes after {@code K2_OnEndAbility} and the
     * ended broadcasts, {@code :819-849}); a Per Execution one's until the ability system lets go of it, Unreal's
     * {@code MarkAsGarbage} in {@code NotifyAbilityEnded} ({@code AbilitySystemComponent_Abilities.cpp:1282}).
     */
    private boolean active;

    /**
     * Whether a run of this instance is under way — Unreal's {@code IsActive}, what {@code Is Active} answers: from its
     * begin through its own end entries and who hears it end. ⚠️ Not {@link #hasEnded}, which is already true while it
     * ends.
     */
    public boolean isActive() {
        return active;
    }

    // ---- whether it may be cancelled, whether it blocks (doc 33 §35.28 D) ----

    /** Unreal's {@code bIsCancelable} — see {@link #canBeCanceled}. */
    private boolean cancelable = true;
    /** Unreal's {@code bIsBlockingOtherAbilities} — see {@link #isBlockingOtherAbilities}. */
    private boolean blockingOtherAbilities = true;
    /**
     * Whether this run's block set is counted on the ability system right now — what is taken off is what this says, not
     * what the flag says, so nothing is taken off that was not put on, and nothing put on is left behind.
     */
    private boolean blocksCounted;
    /** Whether who hears of starts was told of this run — and so is told of its end. */
    private boolean toldActivated;

    /**
     * Whether a cancel reaches this run — Unreal's {@code CanBeCanceled} ({@code GameplayAbility.cpp:691-700}): yes as it
     * begins, until its {@link #setCanBeCanceled} says otherwise. One that may not be cancelled runs on through every
     * cancel — by tag, by grant, its own Cancel Ability, a body dying — and is still ended by what is not a cancel: an
     * End Ability, a revoke, its body switched off, the other side's cancel ({@code ForceCancelAbilityDueToReplication}).
     */
    public boolean canBeCanceled() {
        return cancelable;
    }

    /**
     * Lets a cancel reach this ability, or not — Unreal's {@code SetCanBeCanceled} ({@code GameplayAbility.cpp:702-714}):
     * the part of a swing past the point of no return. While it may not be cancelled, every cancel passes it by — by tag,
     * by another ability, its own Cancel Ability — and End Ability still ends it.
     *
     * <p>Who listens on the ability system ({@code AbilitySystemComponent.onAbilityCanBeCanceledChanged}) is told when it
     * changes.
     *
     * @param canBeCanceled whether a cancel may end it
     */
    @ScriptCallable
    public void setCanBeCanceled(boolean canBeCanceled) {
        if (canBeCanceled != cancelable) {
            cancelable = canBeCanceled;
            system.handleChangeAbilityCanBeCanceled(this, canBeCanceled);
        }
    }

    /**
     * Whether its Block Abilities With Tag holds right now — Unreal's {@code IsBlockingOtherAbilities}
     * ({@code GameplayAbility.cpp:716-725}): yes as it begins, until its {@link #setShouldBlockOtherAbilities} says
     * otherwise.
     */
    public boolean isBlockingOtherAbilities() {
        return blockingOtherAbilities;
    }

    /**
     * Stops blocking what its Block Abilities With Tag names, or blocks it again — Unreal's
     * {@code SetShouldBlockOtherAbilities} ({@code GameplayAbility.cpp:727-739}): only while it runs (its {@code On End}
     * included), and it cancels nothing. What a combo's recovery window is made of: the next swing may start once this
     * one stops blocking it.
     *
     * <p>⚠️ What it takes off is what it counted. Unreal counts by the flag, so one turned off by something told of its
     * start, before its blocks go on, takes off one that was never put on, puts its own on, and leaves them on for good
     * as it ends no longer blocking; this one does not put them on at all.
     *
     * @param shouldBlockAbilities whether it blocks
     */
    @ScriptCallable
    public void setShouldBlockOtherAbilities(boolean shouldBlockAbilities) {
        if (!isRunnable() || shouldBlockAbilities == blockingOtherAbilities) {
            return;
        }
        blockingOtherAbilities = shouldBlockAbilities;
        system.countBlocks(this, shouldBlockAbilities);
    }

    /** Its blocks are counted now — false when they already were. */
    boolean putBlocksOn() {
        if (blocksCounted) {
            return false;
        }
        blocksCounted = true;
        return true;
    }

    /** Its blocks are no longer counted — false when they were not. */
    boolean takeBlocks() {
        if (!blocksCounted) {
            return false;
        }
        blocksCounted = false;
        return true;
    }

    /** Who hears of starts is being told of this run. */
    void markToldActivated() {
        toldActivated = true;
    }

    /** Whether who hears of starts was told of this run. */
    boolean toldActivated() {
        return toldActivated;
    }

    /**
     * <b>Cancels it, if it may be cancelled</b> — Unreal's {@code CancelAbility} ({@code GameplayAbility.cpp:741-769}):
     * nothing at all when it may not ({@link #canBeCanceled}); otherwise its end, cancelled — the other side told first
     * when {@code replicate}, then who waits on its cancel, then its end ({@link #end(boolean, boolean)}).
     *
     * @return whether it was cancelled — false when it may not be, had ended, has not begun yet, or what heard its cancel
     *         ended it first
     */
    public boolean cancel(boolean replicate) {
        return cancelable && end(true, replicate);
    }

    /**
     * How many of its {@code ActivationOwnedTags}, in order, this run has put on the body — all of them once it is
     * set up, fewer only when an {@code Error} what one of them set off threw stopped the rest (an exception or a
     * {@link LinkageError} is kept where it was thrown, {@code AbilitySystemComponent.triggeredThrew}). What its end
     * takes off again: a tag it never got as far as holding is one some other holder has.
     */
    private int ownedTagsHeld;

    /** One more of its owned tags is on the body. */
    void heldOwnedTag() {
        ownedTagsHeld++;
    }

    /** How many of its owned tags it holds — see {@link #ownedTagsHeld}. */
    int ownedTagsHeld() {
        return ownedTagsHeld;
    }

    /**
     * Whether the ability system is letting go of the current run now — true once per run, so that the run that
     * started it and the end that reached it cannot both give back what it held.
     */
    boolean takeFinish() {
        if (finished) {
            return false;
        }
        finished = true;
        return true;
    }

    /** Which run of this instance is the current one — see {@link #serial}. */
    int serial() {
        return serial;
    }

    /**
     * Whether a run has begun on this instance and its body has not been entered yet — what is set up first (its
     * owned tags, its cancel and block sets) can start other abilities, and this one, again, from inside.
     */
    public boolean isStarting() {
        return starting;
    }

    /**
     * <b>Gives up on a run whose start did not go through</b> — its body's own start threw (a Java {@code onActivate}),
     * or an {@code Error} came out of what its setting up set off (an exception or a {@link LinkageError} is kept where
     * it was thrown), or its grant or its body went, or its ability system was switched off, while it was being set up:
     * what {@link #end} does, without its end entries, as the run never got as far as an end of its own. A Per Actor
     * instance runs again, and a task or timer of this run left in place would fire into that one.
     *
     * <p>⚠️ Told to the other side all the same, as an end is — Unreal's ended instance replicates its end
     * ({@code GameplayAbility.cpp:864-867}), and its other half hears its remote instance went
     * ({@code SetRemoteInstanceHasEnded}): the server may already have told the player's client the run started
     * ({@code CLIENT_ACTIVATE_SUCCEED} goes before the body is entered), a client's own predicted run the server is
     * starting too, and a server's run waiting on its player's data would wait for ever on a copy that is gone. ⚠️ Not
     * while the body is being let go of ({@code tellsTheOtherSide}): a client copy switched off does not end the server's
     * run, and a tree thrown away tells nobody — but the authority switched off as it set the run up tells its owner,
     * whose mirror was told the run started and would run on with nothing to end it.
     *
     * <p>And let go of by the ability system, with what was sent about it — once: a run that ended already was let go of
     * by its end.
     */
    void abandon() {
        if (ended) {
            return;
        }
        ended = true;
        starting = false;
        clearWaits();
        tellEnded(true, false);
        boolean perActor = spec.def().settings().net().instancedPerActor();
        if (perActor) {
            active = false;
        }
        sweepRest(false);
        system.replicateEndOrCancelAbility(this, false);
        event = null;
        system.onActivationEnded(this);
        if (!perActor) {
            active = false;
        }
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

    /** The tasks running under it, as they are now — Unreal's {@code ActiveTasks}, what its debug display lists. */
    public List<ScriptTask> activeTasks() {
        return List.copyOf(tasks);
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
     * confirmed, and whoever waits on the confirmation is told, once — each whatever another throws
     * ({@code AbilitySystemComponent.listenerThrew}).
     */
    void confirmActivateSucceed() {
        mode = ActivationMode.CONFIRMED;
        canBeEndedByOtherInstance = true;
        List<Runnable> listeners = List.copyOf(confirmListeners);
        confirmListeners.clear();
        // the last added first, as Unreal's native broadcast (MulticastDelegateBase.h:299)
        for (int i = listeners.size() - 1; i >= 0; i--) {
            try {
                listeners.get(i).run();
            } catch (Exception | LinkageError e) {
                system.listenerThrew("'" + spec.def().id() + "' confirmed", e);
            }
        }
    }

    /** The server said no. */
    void setActivationRejected() {
        mode = ActivationMode.REJECTED;
    }

    /**
     * Hears the server confirm this predicted run; nothing if it is not predicting. Told the last added first, as Unreal's
     * native broadcast is, and dead once taken back — the confirm clears its list before it tells anybody, and one
     * taken back by a listener told before it is not told after (Unreal broadcasts in place,
     * {@code GameplayAbility.cpp:1035-1036}, and skips what was unbound).
     *
     * <p>⚠️ One added while the confirm tells is kept for its run, where Unreal's {@code Clear} after the broadcast drops
     * it — and with it the confirm wait of a Per Actor run started again inside the broadcast.
     */
    public Runnable onConfirm(Runnable listener) {
        return AbilitySystemComponent.waitOn(confirmListeners, listener);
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

    /**
     * Whether this is the server's run — Unreal's {@code K2_HasAuthority} ({@code GameplayAbility.cpp:1989-1997}), which
     * reads the activation mode, not the side: a client's run is never one, predicted or confirmed. A graph asks it with
     * the {@code Has Authority} branch node, as Unreal's is one.
     */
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
            if (task instanceof AbilityTask waiting && waitsOnRemotePlayerData(waiting)) {
                system.forceCancelAbilityDueToReplication(this);
                break;
            }
        }
    }

    /**
     * A task's {@code isWaitingOnRemotePlayerData} — Unreal's virtual {@code IsWaitingOnRemotePlayerdata}
     * ({@code AbilityTask.h:166}) — a throw (a mod's task) a no, said once: it used to go out to the other side's message
     * that the run ended, leaving this run neither ended nor cancelled.
     */
    private boolean waitsOnRemotePlayerData(AbilityTask task) {
        try {
            return task.isWaitingOnRemotePlayerData();
        } catch (Exception | LinkageError e) {
            WarnOnce.warn("ability-task-check-threw-" + system.threwAt(spec.def().id(), e), e,
                    "a task of the ability '{}' threw as it was asked whether it waits on the player's data; taken as no",
                    spec.def().id());
            return false;
        }
    }

    /** Whether its run was cancelled rather than ended — what {@code On End} reads. */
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

    /** Runs the body — once for each run, by the ability system. */
    void start() {
        starting = false;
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

    /**
     * The whole commit went through — runs the body's {@code On Commit Execute}; nothing once ended. A Java one that
     * throws is said, as its other hooks are ({@link #hookThrew}), and the commit goes on to tell who listens — Unreal's
     * {@code NotifyAbilityCommit} always follows {@code K2_CommitExecute} ({@code GameplayAbility.cpp:603}, {@code :606}).
     */
    void commitExecute() {
        if (!ended) {
            try {
                body.onCommitExecute(this);
            } catch (Exception | LinkageError e) {
                hookThrew("commit", "committed", e);
            }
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
     * @param cancelled whether it is cancelled rather than ended — {@code On End}'s pin
     * @return false when it had already ended or has not begun yet, or when what heard its cancel ended it first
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
     * {@code EndAbility} only once the tasks are gone ({@code :864-867}). The other side gets a cancel
     * before anything this side's teardown sends it, and an end after.
     *
     * <p>⚠️ Not a run still being set up ({@link #isStarting}) — it begins, and can be ended once it runs. Unreal's
     * {@code IsEndAbilityValid} refuses it while its grant is not counted active yet ({@code GameplayAbility.cpp:791-797},
     * the count comes at {@code :1012}); but it asks the grant, so with another run of a Per Execution grant counted it
     * lets the end through and the end takes that other run's count — not copied: refused here whatever else runs.
     *
     * @return false when it had already ended or has not begun yet, or when what heard its cancel ended it first
     */
    public boolean end(boolean cancelled, boolean replicate) {
        if (ended || starting) {
            return false;
        }
        int run = serial;
        if (cancelled && replicate) {
            system.replicateEndOrCancelAbility(this, true);
        }
        if (cancelled && !onGameplayAbilityCancelled.isEmpty()) {
            // while it is still whole, before its end — Unreal's CancelAbility (GameplayAbility.cpp:759-761)
            onGameplayAbilityCancelled.broadcast(null);
            // ⚠️⚠️ What heard it may have ended the run already — a montage task's On Interrupted reaching End Ability,
            // as the examples wire it — and Unreal's own EndAbility after the broadcast is then refused
            // (IsEndAbilityValid, :775): On End runs once, told what the End Ability that came first told it. It used to
            // run a second time here, cancelled.
            if (ended) {
                return false;
            }
            // ⚠️ And when it started it again in there — a Per Actor run, its instance going again — Unreal's EndAbility
            // finds that run active and ends it, cancelled (:767): the cancel lands on whatever the ability is running.
            // So does this one, and tells the other side of the run it ends now, which Unreal leaves out
            // (bReplicateEndAbility is false there: the cancel it replicated was the first run's). Whether or not this
            // cancel came from the other side: that one heard of the new run as it started, and nothing else would tell
            // it the run is over — its copy would run on with nobody to end it
            if (serial != run) {
                system.replicateEndOrCancelAbility(this, true);
            }
        }
        ended = true;
        tearingDown = true;
        this.cancelled = cancelled;
        // ⚠️ Always, even for a body with no teardown: one path beats a test for "does this body
        // have an end", and `ending` being true around a no-op is unobservable.
        ending = true;
        try {
            body.onEnd(this, cancelled);
        } catch (Exception | LinkageError e) {
            // ⚠️ Said once, and the run ends all the same: a teardown that throws (a Java onEnd; a graph's own throws
            // stay in its flow) must not leave a run nobody can end and a grant nobody can take away. Its waits are
            // swept, the other side is told, the ability system lets go — as a graph's broken On End leaves them.
            WarnOnce.warn("ability-end-threw-" + system.threwAt(spec.def().id(), e), e,
                    "the ability '{}' threw while ending; it has ended all the same", spec.def().id());
        } finally {
            ending = false;
        }
        // its waits, then who waits on its end, then the rest — Unreal's order (GameplayAbility.cpp:828-860)
        clearWaits();
        tellEnded(!cancelled && replicate, cancelled);
        // Unreal's bIsActive = false, after the ended broadcasts (:845-849); a Per Execution instance stays valid until
        // the ability system lets go of it, below
        boolean perActor = spec.def().settings().net().instancedPerActor();
        if (perActor) {
            active = false;
        }
        sweepRest(true);
        // what the graph published is let go only now: a task's last word in the sweep still read it
        tearingDown = false;
        EsScriptRunner runner = body.runner();
        if (runner != null) {
            runner.settle();
        }
        if (!cancelled && replicate) {
            system.replicateEndOrCancelAbility(this, false);
        }
        // Unreal resets CurrentEventData as it ends (GameplayAbility.cpp:897-900) — before the ability system lets go
        // of the run here, as a Per Actor instance may begin its next run from inside that
        event = null;
        // ⚠️ Last, not first: the grant is only ready again once the end entries have run, or an
        // On End that presses the same key would re-activate into the middle of its own teardown.
        system.onActivationEnded(this);
        // ⚠️ Not for a Per Actor instance: its next run may have begun in there
        if (!perActor) {
            active = false;
        }
        return true;
    }

    /**
     * Everything a run was waiting on, let go — its timers, waits, tasks, bindings and the cues it put on to last as
     * long as it did; what {@link #end} does after the end entries — telling who waits on its end in between, as Unreal
     * does — and {@link #abandon} does instead of them.
     *
     * <p>⚠️ Every one of them, whatever another throws ({@link #letGo}): a wait's cancel, a task's, an event binding's
     * unsubscribe, a cue's removal are code of their own, and one that threw used to leave the rest in place — firing
     * into the instance's next run — and the run itself never let go of, its grant counted active for good.
     */
    private void clearWaits() {
        // ⚠️ Unreal's bStopWhenAbilityEnds, and the reason a task has to know its ability: a
        // cancelled cast must not deliver its payoff a second later.
        ESTimers timers = timers();
        if (timers != null) {
            timers.clearAll(this);
        }
        if (!latentActions.isEmpty()) {
            List<LatentAction> pending = List.copyOf(latentActions.values());
            latentActions.clear();
            for (LatentAction action : pending) {
                letGo(action::cancel);
            }
        }
    }

    /**
     * Who waits on this run's end, told once and let go — Unreal's {@code OnGameplayAbilityEnded} and
     * {@code OnGameplayAbilityEndedWithData}, broadcast and cleared ({@code GameplayAbility.cpp:839-843}); each listener
     * whatever another throws ({@link MulticastDelegate}).
     */
    private void tellEnded(boolean replicated, boolean wasCancelled) {
        if (!onGameplayAbilityEnded.isEmpty()) {
            onGameplayAbilityEnded.broadcast(this);
            onGameplayAbilityEnded.clear();
        }
        if (!onGameplayAbilityEndedWithData.isEmpty()) {
            onGameplayAbilityEndedWithData.broadcast(
                    new AbilitySystemComponent.AbilityEndedData(this, spec.handle(), replicated, wasCancelled));
            onGameplayAbilityEndedWithData.clear();
        }
    }

    /**
     * The rest of {@link #clearWaits}: its tasks, bindings and cues.
     *
     * @param ending whether this is {@link #end}'s sweep, in which a task's own end still runs its chain in the graph
     *               ({@link #sweeping}) — not {@link #abandon}'s, which runs none of the run's ending
     */
    private void sweepRest(boolean ending) {
        // ⚠️⚠️ The subscriptions, which the timer sweep above cannot reach. Copied first: a task's
        // cancel is allowed to end another one (a montage stopped here tells its own watcher), and
        // a ConcurrentModificationException inside `end` would leave the ability half-ended.
        if (!tasks.isEmpty()) {
            List<ScriptTask> running = new ArrayList<>(tasks);
            tasks.clear();
            sweeping = ending;
            try {
                // the last started first, as Unreal walks its ActiveTasks from the back (GameplayAbility.cpp:852)
                for (int i = running.size() - 1; i >= 0; i--) {
                    ScriptTask task = running.get(i);
                    letGo(() -> cancelLettingGo(task));
                }
            } finally {
                sweeping = false;
            }
            // and a timer what they said as they went set under this run (Set Timer by Event), which the sweep of the run's
            // timers came too early for, as Unreal's does (GameplayAbility.cpp:831-835, then :852) — for a Per Execution
            // instance, which is gone once it has ended: Unreal marks it garbage (AbilitySystemComponent_Abilities.cpp:1282)
            // and a timer whose object is gone never fires (TimerManager.cpp:417-430; a looping one is dropped,
            // :1344-1356). A Per Actor instance lives on, and so does its timer, as Unreal's
            ESTimers timers = timers();
            if (timers != null && !spec.def().settings().net().instancedPerActor()) {
                timers.clearAll(this);
            }
        }
        // and what its graph bound with Bind Event, for good — what On End bound too, which would outlive the run:
        // there is no graph left to call back into. Each binding goes whatever another's unsubscribe throws (close)
        boundEvents.close();
        // the cues it put on to last as long as it did (GameplayAbility.cpp:872-877)
        if (!trackedCues.isEmpty()) {
            List<GameplayTag> tracked = List.copyOf(trackedCues);
            trackedCues.clear();
            for (GameplayTag cue : tracked) {
                letGo(() -> system.removeGameplayCue(cue));
            }
        }
    }

    /**
     * One step of letting a run go — said once, with where it threw, and the rest goes on, as {@link #end} goes on past
     * an {@code On End} that throws: Unreal's teardown has no exception to stop it half-way, and a Blueprint's broken
     * handler costs its broadcast nothing.
     */
    private void letGo(Runnable step) {
        try {
            step.run();
        } catch (Exception | LinkageError e) {
            WarnOnce.warn("ability-let-go-threw-" + system.threwAt(spec.def().id(), e), e,
                    "something the ability '{}' was letting go of threw; the rest is let go all the same", spec.def().id());
        }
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
            try {
                body.onWaitingForConfirmInputBegin(this);
            } catch (Exception | LinkageError e) {
                hookThrew("confirm-wait", "began waiting on a confirm", e);
            }
        }
    }

    /** And stopped — Unreal's {@code OnWaitingForConfirmInputEnd}. */
    public void onWaitingForConfirmInputEnd() {
        try {
            body.onWaitingForConfirmInputEnd(this);
        } catch (Exception | LinkageError e) {
            hookThrew("confirm-wait", "stopped waiting on a confirm", e);
        }
    }

    /** The grant's input was pressed while this runs — Unreal's instance {@code InputPressed}. */
    void inputPressed() {
        if (!ended) {
            try {
                body.onInputPressed(this);
            } catch (Exception | LinkageError e) {
                hookThrew("input", "heard its input", e);
            }
        }
    }

    /** And released — Unreal's instance {@code InputReleased}. */
    void inputReleased() {
        if (!ended) {
            try {
                body.onInputReleased(this);
            } catch (Exception | LinkageError e) {
                hookThrew("input", "heard its input", e);
            }
        }
    }

    /**
     * A Java body's hook it is told something in threw — its input ({@code onInputPressed} / {@code onInputReleased}),
     * a task's waiting on the player's confirm: said once, as its other hooks are ({@link #onGiveAbility}), and what told
     * it goes on — the press still reaches the other runs, the other grants on the input and the run's own
     * {@code Wait Input Press}; the wait still starts or stops — as Unreal's are code that cannot stop them.
     */
    private void hookThrew(String hook, String as, Throwable thrown) {
        WarnOnce.warn("ability-" + hook + "-threw-" + system.threwAt(spec.def().id(), thrown), thrown,
                "the ability '{}' threw as it {}; what told it goes on all the same", spec.def().id(), as);
    }

    /**
     * A task ending itself — Unreal's {@code EndTask}, which takes it off the ability's list as well. ⚠️ Only one still
     * held: Unreal's does nothing to a task already finished ({@code GameplayTask.cpp:171}), and one is asked twice
     * whenever it ends itself inside what was going to end it anyway — a wait that answers as it is confirmed by name and
     * asked to end, a task the run's end swept up that ends itself after. It used to be cancelled again each time.
     */
    @Override
    public void endTask(ScriptTask task) {
        if (tasks.removeIf(running -> running == task)) {
            cancelLettingGo(task);
        }
    }

    /** The task being let go of right now — see {@link ScriptTaskHost#isLettingGo}. */
    @Nullable
    private ScriptTask lettingGo;

    /** {@code task}'s cancel, known to be its letting go while it runs — one it lets go of in there after it. */
    private void cancelLettingGo(ScriptTask task) {
        ScriptTask outer = lettingGo;
        lettingGo = task;
        try {
            task.cancel();
        } finally {
            lettingGo = outer;
        }
    }

    @Override
    public boolean isLettingGo(ScriptTask task) {
        return lettingGo == task;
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

    /**
     * Runs the node's delegate chain there and then — see {@link ScriptTaskHost#fireTask}. Also while {@link #end} sweeps
     * the run's tasks ({@link #sweeping}): Unreal's tasks go after its ability is no longer active
     * ({@code GameplayAbility.cpp:845-859}), and what one says as it goes still runs the Blueprint's chain — Start
     * Ability State's {@code On State Ended} / {@code Interrupted}, which asks whether its ability is still there, not
     * whether it is active. Every other task asks {@link #shouldBroadcastTaskDelegates} first, which says no by then.
     */
    @Override
    public void fireTask(NodeModel node, Object extra) {
        if (isRunnable() || sweeping) {
            body.resumeNow(this, node, extra);
        }
    }

    /** True while {@link #end} lets go of the run's tasks — see {@link #fireTask}. */
    private boolean sweeping;

    /**
     * True from the moment {@link #end} marks the run ended until its tasks are let go of: what its graph published stays
     * readable for the chains its tasks' last words run ({@link GraphAbilityBody#bind}), as Unreal's ubergraph frame
     * outlives the end.
     */
    private boolean tearingDown;

    /** See {@link #tearingDown}. */
    boolean isTearingDown() {
        return tearingDown;
    }

    // ---- ability states: Unreal's StartAbilityState / EndAbilityState ----

    /**
     * Told when a state of this ability ends, by its name — empty for every state — Unreal's
     * {@code OnGameplayAbilityStateEnded} ({@code GameplayAbility.h:252-253}): what a Start Ability State task listens to.
     */
    public final MulticastDelegate<String> onGameplayAbilityStateEnded = new MulticastDelegate<>();

    /**
     * Ends a state this ability is in, or every one — Unreal's {@code EndAbilityState}
     * ({@code GameplayAbility.cpp:1688-1696}): its Start Ability State tasks hear it, the one of that name or all of
     * them, and say {@code On State Ended}.
     *
     * @param optionalStateNameToEnd the state; none for every state
     */
    @ScriptCallable
    public void endAbilityState(String optionalStateNameToEnd) {
        onGameplayAbilityStateEnded.broadcast(optionalStateNameToEnd == null ? "" : optionalStateNameToEnd);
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

    /** Whether it holds a task that ticks — see {@link #tickTasks}. */
    boolean hasTickingTasks() {
        for (ScriptTask running : tasks) {
            if (running.isTickingTask()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ticks the tasks it holds that tick — Unreal's tasks component ticking its ticking tasks
     * ({@code GameplayTasksComponent.cpp:258-307}), from the ability system's tick. Over a copy, as Unreal's: a task
     * this run's ticks start is ticked from the next one, and one another's tick ended is not ticked. ⚠️ The copy is
     * this run's, taken as its turn comes, where Unreal's is the whole component's: one another run's tick starts here
     * before this run's turn is ticked in the same tick — when this run already held a ticking task as the ability
     * system gathered its runs. ⚠️ One that throws is said once and ended, as a task whose wait broke: it would throw
     * again every tick.
     */
    void tickTasks(float deltaSeconds) {
        if (tasks.isEmpty() || !isRunnable()) {
            return;
        }
        for (ScriptTask task : List.copyOf(tasks)) {
            if (!hasTask(task) || !task.isTickingTask()) {
                continue;
            }
            try {
                task.tickTask(deltaSeconds);
            } catch (Exception | LinkageError e) {
                WarnOnce.warn("ability-task-tick-threw-" + system.threwAt(spec.def().id(), e), e,
                        "a task of the ability '{}' threw as it ticked; it has ended", spec.def().id());
                endTask(task);
            }
        }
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

    /** A new one for every run — {@link #end} closes the last for good. */
    private BoundEvents boundEvents = new BoundEvents(this::side);

    /** Which copy runs this — "server" or "client" — for what its bindings say. */
    private String side() {
        return system.side();
    }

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
        // ⚠️ Only for the run it was asked in: a Per Actor instance can begin its next run while a chain of the last
        // one still waits behind the run under way — the next run would otherwise carry it on as its own
        int run = serial;
        return askingContext(extra).whileLive(() -> serial == run);
    }

    /**
     * The same for what is wanted only while its run is still going — a wait coming back, the run's own start: a chain
     * still queued when its run ended would otherwise go on with no ability left to act for. Unreal's latent actions
     * are removed as the ability ends ({@code GameplayAbility.cpp:828-836}), and its {@code ActivateAbility} is called
     * there and then, never after an end that came first.
     */
    ScriptContext runningContext(@Nullable Object extra) {
        int run = serial;
        // and while its end lets go of its tasks: what one says as it goes runs its chain through ({@link #fireTask})
        return askingContext(extra).whileLive(() -> serial == run && (isRunnable() || sweeping));
    }

    /**
     * The same for a question asked of this instance before any run of it — whether an event should start it — which
     * is answered there and then, of an instance that may well be waiting between runs, and so is never too late.
     */
    ScriptContext askingContext(@Nullable Object extra) {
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
        return system.commitAbility(this);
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
        return system.commitAbilityCost(this, broadcastCommitEvent);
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
        return system.commitAbilityCooldown(this, broadcastCommitEvent, forceCooldown);
    }

    /**
     * Whether the body could pay the cost now — Unreal's {@code CheckAbilityCost}: always, while the cheats ignore costs
     * ({@code GameplayAbility.cpp:1446-1450}).
     */
    @ScriptCallable
    public boolean checkAbilityCost() {
        return AbilitySystemCheats.ignoreCosts || checkCost(null);
    }

    /**
     * Whether the ability is off cooldown — true when it is not cooling down: Unreal's {@code CheckAbilityCooldown}; always,
     * while the cheats ignore cooldowns ({@code :1440-1444}).
     */
    @ScriptCallable
    public boolean checkAbilityCooldown() {
        return AbilitySystemCheats.ignoreCooldowns || checkCooldown(null);
    }

    /**
     * Seconds left on the ability's cooldown, 0 when it is not cooling down and -1 for one that never runs out — Unreal's
     * {@code GetCooldownTimeRemaining}, what a cooldown bar is drawn from: of the effects carrying one of its cooldown
     * tags — what its cooldown effect grants, unless a Java ability says otherwise — the one with the most time left. On
     * the owner's client it reads the prediction too, so the bar starts the moment the ability commits.
     */
    @ScriptCallable(pure = true)
    public float getCooldownTimeRemaining() {
        return system.cooldownTimeRemaining(getCooldownTags()).remaining();
    }

    /**
     * How long the running cooldown was set for, 0 when it is not cooling down — the other half of Unreal's
     * {@code GetCooldownTimeRemainingAndDuration}, which its Blueprints do not have: a bar's length.
     */
    @ScriptCallable(pure = true)
    public float getCooldownDuration() {
        return system.cooldownTimeRemaining(getCooldownTags()).duration();
    }

    // ---- what a Java ability may answer for itself (doc 33 §35.28 I–K): Unreal's C++ virtuals on UGameplayAbility ----
    //
    // Each asked of the body — a Java ability's override when it has one; otherwise, and always for a graph, what is
    // built in (AbilitySystemComponent), as Unreal's Blueprint cannot override them.

    /**
     * Whether it is off cooldown — Unreal's {@code CheckCooldown} ({@code GameplayAbility.cpp:1064-1104}): built in, while
     * the body holds none of its cooldown tags. What the start's gates and every commit ask.
     *
     * @param optionalRelevantTags given why it is not: {@code ActivateFailCooldownTag} when set, and the cooldown tags held
     */
    public boolean checkCooldown(@Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer optionalRelevantTags) {
        return body.checkCooldown(this, optionalRelevantTags);
    }

    /** Starts its cooldown — Unreal's {@code ApplyCooldown} ({@code :1106-1113}): built in, its cooldown effect. */
    public void applyCooldown() {
        body.applyCooldown(this);
    }

    /**
     * Whether the body could pay — Unreal's {@code CheckCost} ({@code :1115-1136}): built in, its cost effect and its
     * Additional Costs.
     *
     * @param optionalRelevantTags given why it could not: {@code ActivateFailCostTag} when set
     */
    public boolean checkCost(@Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer optionalRelevantTags) {
        return body.checkCost(this, optionalRelevantTags);
    }

    /** Spends its cost — Unreal's {@code ApplyCost} ({@code :1138-1145}): built in, its cost effect and the extras. */
    public void applyCost() {
        body.applyCost(this);
    }

    /**
     * The tags it is cooling down by — Unreal's {@code GetCooldownTags} ({@code :1216-1220}): built in, what its cooldown
     * effect grants; null with no cooldown effect.
     */
    @Nullable
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer getCooldownTags() {
        return body.getCooldownTags(this);
    }

    /** Its cooldown effect — Unreal's {@code GetCooldownGameplayEffect} ({@code :1040-1050}): built in, the one it names. */
    @Nullable
    public EffectDef getCooldownGameplayEffect() {
        return body.getCooldownGameplayEffect(this);
    }

    /** Its cost effect — Unreal's {@code GetCostGameplayEffect} ({@code :1052-1062}): built in, the one it names. */
    @Nullable
    public EffectDef getCostGameplayEffect() {
        return body.getCostGameplayEffect(this);
    }

    /**
     * Whether its tags let it start — Unreal's {@code DoesAbilitySatisfyTagRequirements}
     * ({@code GameplayAbility.cpp:349-443}); built in, {@code AbilitySystemComponent.doesAbilitySatisfyTagRequirements}.
     */
    public boolean doesAbilitySatisfyTagRequirements(
            @Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer sourceTags,
            @Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer targetTags,
            @Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer optionalRelevantTags) {
        return body.doesAbilitySatisfyTagRequirements(this, sourceTags, targetTags, optionalRelevantTags);
    }

    /**
     * The ability's own answer to whether it may start — a graph's {@code Can Activate Ability} entry, a Java ability's
     * {@link GameplayAbility#canActivateAbility} — asked once every built-in gate passed
     * ({@code GameplayAbility.cpp:549-573}). A graph's flow that breaks says no; what a Java answer throws goes to the
     * one asking.
     *
     * @param relevantTags what it gives as why it says no — a fresh container, Unreal's {@code K2FailTags}
     */
    boolean ownCanActivateAbility(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer relevantTags) {
        return body.canActivateAbility(this, relevantTags);
    }

    /**
     * Whether it has any question to answer before a run of it begins — {@link AbilityBody#asksAboutEvents} or
     * {@link AbilityBody#asksCanActivate}: what decides whether a Per Execution grant keeps an instance to ask.
     */
    boolean asksAnything() {
        return body.asksAboutEvents() || body.asksCanActivate();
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
        EffectDef effect = effectNamed(gameplayEffectClass, "Apply Gameplay Effect To Target");
        // Unreal's ApplyGameplayEffectToTarget (GameplayAbility.cpp:2081-2121): no spec is made — and so no Edit Spec
        // Values asked — for an application that could not go on
        if (effect == null || targetData == null || targetData.isEmpty() || !system.mayApplyToTargets()) {
            return handles;
        }
        EffectSpec spec = makeOutgoingGameplayEffectSpec(effect, gameplayEffectLevel, system.scriptEffectContext(context))
                .withStacks(stacks);
        system.applySpecToTargets(targetData, spec, handles);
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
        EffectDef effect = effectNamed(gameplayEffectClass, "Apply Gameplay Effect To Owner");
        // Unreal's ApplyGameplayEffectToOwner (GameplayAbility.cpp:2040-2054): no spec is made — and so no Edit Spec
        // Values asked — for an application that could not go on
        if (effect == null || !system.mayApplyFromScript(context, "Apply Gameplay Effect To Owner")) {
            return -1;
        }
        EffectSpec spec = makeOutgoingGameplayEffectSpec(effect, gameplayEffectLevel, system.scriptEffectContext(context))
                .withStacks(stacks);
        return system.applyGameplayEffectSpecToSelf(context, spec);
    }

    /**
     * A spec of an effect from this ability, to be filled in before it is applied — Unreal's
     * {@code MakeOutgoingGameplayEffectSpec}: its context names this ability and its level, and this ability's own
     * {@code Edit Spec Values} has been through it.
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
        EffectDef effect = effectNamed(gameplayEffectClass, "Make Outgoing Spec");
        return effect == null ? null : makeOutgoingGameplayEffectSpec(effect, level, system.scriptEffectContext(context));
    }

    /** The effect a graph names, through this body's library; nothing — said once — when the library has none. */
    @Nullable
    private EffectDef effectNamed(@Nullable String ref, String what) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        EffectDef effect = GameplayAssets.get(ESAssetKinds.EFFECT, system, ref);
        if (effect == null) {
            ESRpc.warnOnce("ability-effect-missing:" + ref, "{} names '{}', which is not an effect in the library",
                    what, ref);
        }
        return effect;
    }

    /**
     * Where an effect this ability makes comes from — Unreal's {@code MakeEffectContext}
     * ({@code GameplayAbility.cpp:1907-1928}): this body as instigator and causer, this ability and its level, and what
     * its grant came from ({@link AbilitySpec#sourceObject}).
     */
    public EffectContext makeEffectContext() {
        Entity body = system.hostEntity();
        return withGrantSource(EffectContext.from(body, body).withAbility(spec.def().id(), level()));
    }

    /** {@code context} saying it came from what this run's grant came from — {@code AddSourceObject} (:1922). */
    EffectContext withGrantSource(EffectContext context) {
        AbilitySpec grant = system.ability(spec.handle());
        Object source = grant == null ? null : grant.sourceObject();
        return source == null ? context : context.withSourceObject(source);
    }

    /**
     * <b>A spec of an effect from this ability</b> — Unreal's {@code MakeOutgoingGameplayEffectSpec}
     * ({@code GameplayAbility.cpp:1349-1379}): the ability system's spec ({@link AbilitySystemComponent#makeOutgoingSpec}),
     * then this ability's own {@code Edit Spec Values} ({@code :1376}). Every effect the ability makes passes here — the
     * Make Outgoing Gameplay Effect Spec node, Apply Gameplay Effect To Owner and To Target, its cost and its cooldown —
     * as each of Unreal's does ({@code :2044}, {@code :2109}, {@code :1106-1145}).
     *
     * <p>⚠️ A spec made from inside Edit Spec Values itself — an Apply, a Commit or a Make reached from there — is not
     * edited again, and that is said once: editing it would make another, for ever, and the stack overflow is an
     * {@code Error} that nothing on the way catches. Unreal's cannot get there — its Edit Spec Values is {@code const},
     * which cannot call Apply or Commit on its ability — and its VM stops a {@code const} Make reached from it at the
     * recursion limit ({@code ScriptCore.cpp:1241-1260}).
     *
     * @param context where it comes from — {@link #makeEffectContext}, or a graph's (which adds the hit its run answers)
     */
    public EffectSpec makeOutgoingGameplayEffectSpec(EffectDef effect, int level, @Nullable EffectContext context) {
        EffectSpec made = system.makeOutgoingSpec(effect, level, context);
        // the grant's part (GameplayAbility.cpp:1366-1375): its tags, then its set-by-callers in place of the spec's
        AbilitySpec grant = system.ability(spec.handle());
        try {
            body.applyAbilityTagsToGameplayEffectSpec(this, made, grant);
        } catch (Exception | LinkageError e) {
            hookThrew("ability-tags", "put its tags on a spec", e);
        }
        if (grant != null) {
            made.callerMagnitudes().replaceTags(grant.setByCallerTagMagnitudes());
        }
        if (editingSpecValues > 0) {
            WarnOnce.warn("ability-edit-spec-values-nested-" + spec.def().id(), "the ability '{}' made a gameplay effect "
                    + "spec from inside its own Edit Spec Values; that spec is not edited again", spec.def().id());
            return made;
        }
        editingSpecValues++;
        try {
            body.editSpecValues(this, made);
        } catch (Exception | LinkageError e) {
            hookThrew("edit-spec-values", "edited a spec's values", e);
        } finally {
            editingSpecValues--;
        }
        return made;
    }

    /** How deep this instance is inside its own Edit Spec Values — see {@link #makeOutgoingGameplayEffectSpec}. */
    private int editingSpecValues;

    /**
     * <b>What a spec this ability makes carries from it</b> — the built-in {@code ApplyAbilityTagsToGameplayEffectSpec}
     * ({@code GameplayAbility.cpp:1381-1403}), which a Java ability may replace
     * ({@link GameplayAbility#applyAbilityTagsToGameplayEffectSpec}): as its source's own tags (Unreal's
     * {@code CapturedSourceTags.SpecTags}, here {@link EffectSpec#sourceSpecTags}) the ability's asset tags, then — when
     * the grant is still here — the grant's dynamic source tags and its source object's tags (when it owns any:
     * {@link com.lowdragmc.entitystudio.core.tags.GameplayTagAssetInterface}), and the grant's set-by-caller numbers the
     * spec does not have yet.
     *
     * @param effectSpec the spec being made
     * @param grant      this run's grant, or null when it has gone
     */
    public void applyAbilityTagsToSpec(EffectSpec effectSpec, @Nullable AbilitySpec grant) {
        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer sourceTags = effectSpec.sourceSpecTags();
        sourceTags.addAll(spec.def().settings().assetTags());
        if (grant == null) {
            return;
        }
        sourceTags.addAll(grant.dynamicSpecSourceTags());
        if (grant.sourceObject() instanceof com.lowdragmc.entitystudio.core.tags.GameplayTagAssetInterface owner) {
            com.lowdragmc.entitystudio.core.tags.GameplayTagContainer theirs =
                    new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
            owner.getOwnedGameplayTags(theirs);
            sourceTags.addAll(theirs);
        }
        effectSpec.callerMagnitudes().mergeTags(grant.setByCallerTagMagnitudes());
    }

    /**
     * Puts an effect on the body this ability runs on, from it — Unreal's C++ {@code ApplyGameplayEffectToOwner}
     * ({@code GameplayAbility.cpp:2040-2054}): the server's, or a prediction inside this body's window; nothing — and no
     * spec made — otherwise. What the built-in cost and cooldown are put on with.
     *
     * @return the active effect's handle; 0 for an instant one, -1 when it did not apply
     */
    public int applyGameplayEffectToOwner(@Nullable EffectDef effect, int level, int stacks) {
        if (effect == null || !system.mayApplyToSelf()) {
            return -1;
        }
        Entity body = system.hostEntity();
        return system.applyEffect(makeOutgoingGameplayEffectSpec(effect, level, makeEffectContext()).withStacks(stacks),
                body == null ? 0 : body.getId(), system.predictionKeyForNewAction());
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
     *                 of it unwired, is this body, and its own tag is sent when the call's is left empty (ours: Unreal
     *                 passes it on as it is, under the call's tag)
     */
    @ScriptCallable
    public void sendGameplayEvent(ScriptContext context, GameplayTag eventTag, @Nullable GameplayEventData payload) {
        system.handleGameplayEvent(AbilitySystemLibrary.eventFor(context, system.hostEntity(), eventTag, payload));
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

    /**
     * The ability gives up — Unreal's {@code K2_CancelAbility} ({@code GameplayAbility.cpp:451-455}): its end, with On End
     * Ability's Was Cancelled set — unless Set Can Be Canceled made it uncancellable, which this cancel honours too: then
     * nothing happens.
     */
    @ScriptCallable
    public void cancelAbility() {
        cancel(true);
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

    // ---- the montage it plays (doc 33 §35.31) ----

    /** Unreal's {@code CurrentMontage}: what this instance last played through the ability system, as the library names it. */
    private String currentMontage = "";
    /** And which play of it — what {@code Play Montage And Wait} tells its own play from another of the same montage by. */
    @Nullable
    private MontageInstance currentMontagePlay;

    /**
     * The montage this ability is playing — Unreal's {@code GetCurrentMontage} ({@code GameplayAbility.cpp:1515-1520}):
     * what its last Play Montage And Wait played, emptied once the body lets this ability go as the one its montage
     * belongs to — its run ending, or its montage blending out as Play Montage And Wait says. Empty for none.
     *
     * <p>⚠️ Not emptied when another ability's montage cuts this one off. Unreal's Play Montage And Wait hears that cut
     * at once — unless the other ability started from an anim notify — while this ability is still the one animating,
     * and empties it; ours hears it at the montages' next advance, when the other ability is already the one animating
     * (doc 33 §35.33). Nor, as Unreal's, by an end while another ability's montage is the body's: it then still names
     * what this one last played.
     */
    @ScriptCallable(pure = true)
    @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID)
    public String getCurrentMontage() {
        return currentMontage;
    }

    /**
     * Sets {@link #getCurrentMontage} — Unreal's {@code SetCurrentMontage} ({@code GameplayAbility.cpp:1506-1513}), "to
     * allow hooking up montage events to ability events": what a Java task that plays a montage of its own says. The
     * ability system sets it as it plays one for this instance ({@code AbilitySystemComponent.playMontage}) and clears
     * it as it lets this instance go as the animating ability.
     *
     * @param montage the montage, as the library names it; null or empty for none
     */
    public void setCurrentMontage(@Nullable String montage) {
        setCurrentMontage(montage, null);
    }

    /** The same, with the play — see {@link #currentMontagePlay}. */
    void setCurrentMontage(@Nullable String montage, @Nullable MontageInstance play) {
        currentMontage = montage == null ? "" : montage;
        currentMontagePlay = currentMontage.isEmpty() ? null : play;
    }

    /** Which play {@link #getCurrentMontage} is — the one the ability system last played for this instance — or null. */
    @Nullable
    public MontageInstance currentMontagePlay() {
        return currentMontagePlay;
    }

    /**
     * Jumps the montage this ability is playing to a section — Unreal's {@code MontageJumpToSection}
     * ({@code GameplayAbility.cpp:1470-1481}): only while it is the ability whose montage the body is playing, and
     * nothing at all otherwise. Done here and asked of the server; a client steering the body plays on from the section
     * at once, and the server's older word does not pull it back.
     *
     * <p>⚠️ An ability that runs on both sides jumps on both, and the server then jumps again when the client's request
     * arrives — Unreal's own way. The second jump starts the section over: what opens at its start opens twice. Jump on
     * one side only where that matters.
     *
     * @param sectionName the section
     */
    @ScriptCallable
    public void montageJumpToSection(String sectionName) {
        if (system.isAnimatingAbility(this)) {
            system.currentMontageJumpToSection(sectionName);
        }
    }

    /**
     * Relinks which section plays after another in the montage this ability is playing — Unreal's
     * {@code MontageSetNextSectionName} ({@code GameplayAbility.cpp:1483-1492}): only while it is the ability whose montage
     * the body is playing. A combo's next swing, queued while this one plays. A next section the montage has not got
     * unlinks.
     *
     * <p>⚠️ An ability that runs on both sides relinks on both; if the server has already gone into the section relinked
     * when the client's request arrives, it is moved back to where the client was and plays that stretch again —
     * Unreal's own way.
     *
     * @param fromSectionName the section whose next one changes
     * @param toSectionName   what plays after it
     */
    @ScriptCallable
    public void montageSetNextSectionName(String fromSectionName, String toSectionName) {
        if (system.isAnimatingAbility(this)) {
            system.currentMontageSetNextSectionName(fromSectionName, toSectionName);
        }
    }

    /**
     * Stops the montage this ability is playing — Unreal's {@code MontageStop} ({@code GameplayAbility.cpp:1494-1504}):
     * only while it is the ability whose montage the body is playing, and only on this side.
     *
     * @param overrideBlendOutTime how long its blend-out takes, in seconds; below zero, the montage's own
     */
    @ScriptCallable
    public void montageStop(@ScriptPin(defaultValue = "-1") float overrideBlendOutTime) {
        if (system.isAnimatingAbility(this)) {
            system.currentMontageStop(overrideBlendOutTime);
        }
    }

    // ---- the rest of Unreal's ability surface (doc 33 §35.35) ----

    /**
     * What this ability acts through — Unreal's {@code GetActorInfo} ({@code GameplayAbility.h:149-150}): the body and
     * the parts of it an ability reaches for, each found as it is asked. Its controller only while a player steers it, as
     * Unreal's {@code PlayerController} is the pawn's controller only when that is a player's
     * ({@code GameplayAbilityTypes.cpp:35-52}).
     */
    @ScriptCallable(pure = true)
    public GameplayAbilityActorInfo getActorInfo() {
        Entity body = system.hostEntity();
        var controller = body == null || com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.controllingPlayer(body) == null
                ? null : bodyComponent(com.lowdragmc.entitystudio.runtime.control.ControllerComponent.class);
        return new GameplayAbilityActorInfo(body, body, controller, system, getOwningComponentFromActorInfo(),
                com.lowdragmc.entitystudio.runtime.script.MontagePlays.blueprintOf(system.owner()),
                bodyComponent(com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class));
    }

    /**
     * The body's skinned mesh — Unreal's {@code GetOwningComponentFromActorInfo} ({@code GameplayAbility.h:161-162}),
     * which is its first skeletal mesh component; null for a body with none.
     */
    @Nullable
    @ScriptCallable(pure = true, displayName = "Get Skeletal Mesh Component From Actor Info")
    public com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent getOwningComponentFromActorInfo() {
        return bodyComponent(com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent.class);
    }

    /** A component of the body this ability acts through: on its entity's trees, else on the ability system's own. */
    @Nullable
    private <T> T bodyComponent(Class<T> type) {
        Entity body = system.hostEntity();
        com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime runtime = body == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.of(body);
        T found = runtime == null ? null : runtime.find(type);
        if (found == null && system.owner() != null) {
            found = system.owner().root().getComponentInChildren(type);
        }
        return found;
    }

    /**
     * The context of the effect that granted this ability — Unreal's {@code GetGrantedByEffectContext}
     * ({@code GameplayAbility.cpp:1849-1861}): who put the effect on, from where, with what; an empty context for an
     * ability no effect granted, or whose effect has gone.
     */
    @ScriptCallable(pure = true)
    public EffectContext getGrantedByEffectContext() {
        com.lowdragmc.entitystudio.core.effects.ActiveEffect effect =
                system.effects().byHandle(system.findActiveGameplayEffectHandle(spec.handle()));
        return effect == null ? EffectContext.NONE : effect.spec().context();
    }

    /**
     * What this ability's grant came from — Unreal's {@code GetCurrentSourceObject} ({@code GameplayAbility.cpp:1897-1905}):
     * a weapon, a pickup, what the effect that granted it came from; nothing for a grant given from nothing, or gone.
     */
    @Nullable
    @ScriptCallable(pure = true)
    public Object getCurrentSourceObject() {
        AbilitySpec grant = system.ability(spec.handle());
        return grant == null ? null : grant.sourceObject();
    }

    /**
     * What a grant came from — Unreal's {@code GetSourceObject_BP}, "Get Source Object Non Instanced"
     * ({@code GameplayAbility.cpp:1875-1895}): asked of the ability system the actor info names; nothing for a grant it
     * has not got, or actor info with none.
     *
     * @param handle    the grant
     * @param actorInfo whose — Get Actor Info for this body's
     */
    @Nullable
    @ScriptCallable(pure = true, displayName = "Get Source Object Non Instanced")
    public Object getSourceObjectNonInstanced(int handle, @Nullable GameplayAbilityActorInfo actorInfo) {
        AbilitySystemComponent asc = actorInfo == null ? null : actorInfo.abilitySystemComponent();
        AbilitySpec grant = asc == null ? null : asc.ability(handle);
        return grant == null ? null : grant.sourceObject();
    }

    /**
     * A context of this ability's own, with what the target data says written on it — Unreal's
     * {@code GetContextFromOwner} ({@code GameplayAbility.cpp:1789-1803}): the ability's own context — this body as
     * instigator and causer, this ability and its level, what its grant came from — then each entry's bodies, its hit (the
     * first only) and its origin.
     *
     * @param optionalTargetData what to write on it; nothing for none
     */
    @ScriptCallable(pure = true)
    public EffectContext getContextFromOwner(@Nullable TargetDataHandle optionalTargetData) {
        EffectContext context = makeEffectContext();
        if (optionalTargetData != null) {
            for (TargetData entry : optionalTargetData.entries()) {
                context = entry.addTo(context, true);
            }
        }
        return context;
    }

    /**
     * Whether this body is steered from this side — Unreal's {@code IsLocallyControlled} ({@code GameplayAbility.cpp:1978-1987}).
     * A graph asks it with the {@code Is Locally Controlled} branch node, as Unreal's is one; {@link #hasAuthority} with
     * {@code Has Authority}.
     */
    public boolean isLocallyControlled() {
        return system.isLocallyControlled();
    }

    /**
     * How this run stands with the other side — Unreal's {@code CurrentActivationInfo}, which a Blueprint reads
     * ({@code GameplayAbility.h:706-707}).
     */
    @ScriptProperty
    public GameplayAbilityActivationInfo currentActivationInfo() {
        return new GameplayAbilityActivationInfo(mode);
    }

    /**
     * The level of a grant — Unreal's {@code GetAbilityLevel_BP}, "Get Ability Level Non Instanced"
     * ({@code GameplayAbility.cpp:1816-1835}): the grant's level on the ability system the actor info names; 1, said
     * once, for a grant it has not got, or actor info with no ability system — an unwired pin.
     *
     * @param handle    the grant
     * @param actorInfo whose — Get Actor Info for this body's
     */
    @ScriptCallable(pure = true)
    public int getAbilityLevelNonInstanced(int handle, @Nullable GameplayAbilityActorInfo actorInfo) {
        AbilitySystemComponent asc = actorInfo == null ? null : actorInfo.abilitySystemComponent();
        AbilitySpec grant = asc == null ? null : asc.ability(handle);
        if (grant == null) {
            WarnOnce.warn("ability-level-no-grant", "Get Ability Level Non Instanced was asked about a grant its ability "
                    + "system has not got - taken away, or the actor info unwired; it answers 1");
            return 1;
        }
        return grant.level();
    }

    /**
     * Takes away the effect that granted this ability — Unreal's {@code RemoveGrantedByEffect}
     * ({@code GameplayAbility.cpp:1863-1873}); the ability goes with it as the effect's grant says: at once, once this run
     * ends, or not at all. The server's, as every removal is; nothing for an ability no effect granted.
     */
    @ScriptCallable
    public void removeGrantedByEffect() {
        int effect = system.findActiveGameplayEffectHandle(spec.handle());
        if (effect > 0) {
            system.removeEffect(effect);
        }
    }

    /**
     * Puts a spec on every body the target data names — Unreal's {@code K2_ApplyGameplayEffectSpecToTarget}
     * ({@code GameplayAbility.cpp:2126-2154}): a copy for each entry, its context given the entry's bodies' hit and origin,
     * put on each of its bodies. The server's — or the owning client's inside the ability's prediction window.
     *
     * @param effectSpecHandle the spec
     * @param targetData       who
     * @return the active effects' handles — one per body with an Ability System component that took it
     */
    @ScriptCallable
    public List<Integer> applyGameplayEffectSpecToTarget(@Nullable EffectSpec effectSpecHandle,
                                                         @Nullable TargetDataHandle targetData) {
        List<Integer> handles = new ArrayList<>(2);
        system.applySpecToTargets(targetData, effectSpecHandle, handles);
        return handles;
    }

    /**
     * Where this body is, as a targeting location — Unreal's {@code MakeTargetLocationInfoFromOwnerActor}
     * ({@code GameplayAbility.cpp:1522-1529}): its own place, turned as it faces, wherever it goes next.
     */
    @ScriptCallable(pure = true)
    public TargetingLocation makeTargetLocationInfoFromOwnerActor() {
        Entity body = system.hostEntity();
        return TargetingLocation.of(body);
    }

    /**
     * Where a socket of this body's skinned mesh is, as a targeting location — Unreal's
     * {@code MakeTargetLocationInfoFromOwnerSkeletalMeshComponent} ({@code GameplayAbility.cpp:1531-1539}): the object of
     * that name in the mesh's rig — a bone, or what hangs under one: a hand, a muzzle — read wherever it is when asked;
     * or the mesh itself when its rig has none of that name, as Unreal's socket transform falls back to the component's.
     * ⚠️ Unreal's also names the ability ({@code SourceAbility}), which nothing of Unreal's reads; ours does not.
     *
     * @param socketName a bone of the mesh's rig or an object under one, by name, or by path from the rig's root
     */
    @ScriptCallable(pure = true)
    public TargetingLocation makeTargetLocationInfoFromOwnerSkeletalMeshComponent(String socketName) {
        var mesh = getOwningComponentFromActorInfo();
        com.lowdragmc.entitystudio.runtime.prefab.ESObject meshObject = mesh == null ? null : mesh.owner();
        com.lowdragmc.entitystudio.runtime.prefab.ESObject rig = meshObject == null ? null
                : mesh.rootBone().resolve(meshObject.root());
        com.lowdragmc.entitystudio.runtime.prefab.ESObject socket = rig == null || socketName == null
                || socketName.isEmpty() ? null : rig.findByPath(socketName);
        return TargetingLocation.of(socket != null ? socket : meshObject);
    }

    // ---- tasks by name ----

    /**
     * Confirms every task of this run named {@code instanceName} — Unreal's {@code ConfirmTaskByInstanceName}
     * ({@code GameplayAbility.cpp:1591-1611}). What that means is the task's: a {@code Wait Target Data} hands back its
     * data. Now, not next tick.
     *
     * <p>⚠️ Every one, whatever another's confirm throws, and each ended when asked whatever its own confirm threw — as
     * Unreal's {@code ExternalConfirm(bEndTask)} always ends it ({@code GameplayTask.cpp:185-195}): one that threw used to
     * stop the rest unconfirmed and itself not ended. The first throw goes to the caller once all are through; what an
     * end throws is said once.
     *
     * @param instanceName the name its factory was given
     * @param endTask      end it as well
     */
    @ScriptCallable
    public void confirmTaskByInstanceName(String instanceName, boolean endTask) {
        Throwable thrown = null;
        for (ScriptTask task : named(instanceName)) {
            if (hasTask(task)) {
                try {
                    task.externalConfirm();
                } catch (Exception | LinkageError e) {
                    thrown = com.lowdragmc.entitystudio.core.util.Thrown.first(thrown, e);
                } finally {
                    if (endTask) {
                        letGo(() -> endTask(task));
                    }
                }
            }
        }
        com.lowdragmc.entitystudio.core.util.Thrown.handOn(thrown);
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
     *
     * <p>⚠️ As Unreal's: each list walked as it stands — a name a task's end adds is ended in this same pass — and then
     * emptied; it used to walk a copy and then empty the list, dropping such a name for good. And each task let go of
     * whatever another's end throws ({@link #letGo}): one that threw used to stop the pass, leaving the rest running and
     * both lists full, so a later End Task By Instance Name ended the stale names — a newer task of one of them included.
     */
    private void endOrCancelTasksByInstanceName() {
        for (int j = 0; j < endTaskInstanceNames.size(); j++) {
            for (ScriptTask task : named(endTaskInstanceNames.get(j))) {
                letGo(() -> endTask(task));
            }
        }
        endTaskInstanceNames.clear();
        for (int j = 0; j < cancelTaskInstanceNames.size(); j++) {
            for (ScriptTask task : named(cancelTaskInstanceNames.get(j))) {
                if (hasTask(task)) {
                    // each on its own: Unreal's ExternalCancel ends the task whatever (GameplayTask.cpp:197-204)
                    letGo(task::externalCancel);
                    letGo(() -> endTask(task));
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
            if (wanted.equalsIgnoreCase(nameOf(task))) {
                found.add(task);
            }
        }
        return found;
    }

    /**
     * A task's {@code instanceName}, a throw (a mod's task) taken as a name nothing asks for, said once — it used to stop
     * a confirm by name before any task was confirmed, and the next tick's pass with both name lists left full.
     */
    @Nullable
    private String nameOf(ScriptTask task) {
        try {
            return task.instanceName();
        } catch (Exception | LinkageError e) {
            WarnOnce.warn("ability-task-name-threw-" + system.threwAt(spec.def().id(), e), e,
                    "a task of the ability '{}' threw as it was asked its name; it answers to none", spec.def().id());
            return null;
        }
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
        return "AbilityActivation{" + spec.def().id() + " #" + spec.handle() + " run " + serial
                + (serial == 0 ? " idle" : ended ? (cancelled ? " cancelled" : " ended") : " running") + "}";
    }
}
