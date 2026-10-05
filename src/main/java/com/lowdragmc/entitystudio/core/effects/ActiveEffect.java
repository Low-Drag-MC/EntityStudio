package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

/**
 * <b>An effect that is currently on somebody</b> — Unreal's {@code FActiveGameplayEffect}
 * ({@code GameplayEffect.h:1489}).
 *
 * <p>{@link EffectDef} is the asset, {@link EffectSpec} is one use of it being prepared, and this is
 * that use <i>living on a body</i>: with a handle, a clock, a stack count, and the modifiers it put
 * into the target's aggregators so that they can be taken out again.
 *
 * <h2>⚠️⚠️⚠️ Three states, not two</h2>
 *
 * <p>Applied, <b>inhibited</b>, removed. Unreal's header is explicit about the middle one
 * ({@code GameplayEffectComponent.h:45-52}): an inhibited effect is <b>not removed</b> — it stays on
 * the body, dormant, with its modifiers pulled out of the aggregators, and may be un-inhibited later
 * without being reapplied. That is how "your regeneration is suspended while you are stunned" works
 * without the regeneration losing its remaining duration, its stacks, or its identity.
 *
 * <p>Treating inhibition as removal is the natural mistake and produces a game where a stun resets
 * every buff's timer.
 */
public final class ActiveEffect {

    private final int handle;
    /**
     * The application it is made of — <b>the latest one</b> for a stacked effect: Unreal replaces it with every
     * stack that lands ({@code ExistingStackableGE->Spec = Spec}, {@code GameplayEffect.cpp:4280}), so a second
     * application at a higher level or with a new Set By Caller number is what the effect is worth from then on.
     * Always the same effect: a stack only ever lands on one of its own.
     */
    private EffectSpec spec;
    /** Who applied it, for {@link Stacking.Type#AGGREGATE_BY_SOURCE}; {@code 0} for nobody. */
    private final int sourceId;

    private float remainingSeconds;
    private float untilNextTick;
    private int stacks = 1;
    private boolean inhibited;
    /**
     * The magnitudes currently installed on the body, for an effect that re-reads its captures
     * ({@link EffectDef#readsLiveAttributes()}).
     *
     * <p>⚠️⚠️ Held so that a live effect can be re-evaluated every tick and <b>reinstalled only when
     * the answer moved</b>. Reinstalling unconditionally would work, and would mark every attribute
     * it touches dirty on every tick — which this layer replicates declaratively, so it would put a
     * packet on the wire per live effect per tick for a number that had not changed.
     *
     * <p>⚠️ Null until the first install, and null for the overwhelming majority of effects, which
     * snapshot and therefore never need it.
     */
    @Nullable
    private float[] installedMagnitudes;
    /**
     * What each modifier row comes to for <b>one</b> stack — Unreal's {@code FModifierSpec::EvaluatedMagnitude}:
     * the authority's working, and all a client's copy has to go on. NaN for a row that does not qualify.
     */
    @Nullable
    private float[] evaluatedMagnitudes;
    /** How long the duration clock was set for when it last started — Unreal's {@code Spec.Duration}. */
    private float durationSeconds;
    /**
     * The game tick the duration clock last started on — Unreal's {@code StartServerWorldTime}. A client's copy
     * counts from it: what crosses the wire is <i>when</i>, not how long is left, which would change every tick.
     */
    private long startTick;
    /** The period as last worked out — Unreal's {@code Spec.Period}. */
    private float periodSeconds;
    /** The authority's handle, on a client's copy of one of its effects; 0 on an effect this copy holds itself. */
    private int replicationId;
    /** The stack count the authority last sent, on a copy — Unreal's {@code ClientCachedStackCount}. */
    private int replicatedStacks;
    /** And the clock it last sent — what a prediction that restarted the copy's clock goes back to. */
    private float replicatedDurationSeconds;
    private long replicatedStartTick;
    /** Whether a client made this in a prediction, and takes it back when the key resolves. */
    private boolean predicted;
    /** Whether it has come off — Unreal's {@code IsPendingRemove}: what is part-way through it leaves it be. */
    private boolean removed;
    /** Whether it is still going on — see {@link #askRemoval}. */
    private boolean goingOn;
    /** Whether something asked for it to come off while it was going on, and how. */
    private boolean removalAsked;
    private boolean removalPremature;
    private boolean removalRejected;
    /** A predicted instant effect held until its key resolves: it played its execution and plays nothing else. */
    private boolean cueless;
    /** A prediction whose cues the authority's copy took over when it arrived — its removal plays nothing. */
    private boolean cuesHandedOver;
    /** A copy's cues, waiting for the rest of the list it came in — Unreal's {@code bPendingRep…GC}. */
    private boolean pendingOnActiveCue;
    private boolean pendingWhileActiveCue;
    /**
     * The tags its application grants on top of its effect's ({@link EffectSpec#dynamicGrantedTags}) that this effect
     * holds on the body right now — what it lets go of is what it took, whichever application it is made of by then.
     */
    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer heldDynamicTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    public ActiveEffect(int handle, EffectSpec spec, int sourceId, float durationSeconds, float periodSeconds) {
        this.handle = handle;
        this.spec = spec;
        this.sourceId = sourceId;
        this.remainingSeconds = durationSeconds;
        this.durationSeconds = durationSeconds;
        this.untilNextTick = periodSeconds;
        this.periodSeconds = periodSeconds;
    }

    public int handle() {
        return handle;
    }

    public EffectSpec spec() {
        return spec;
    }

    /**
     * Takes {@code latest} as what this effect is made of — see {@link #spec}. Package-private: only the container
     * swaps it, because what the old spec granted has to come off and the new one's go on.
     *
     * <p>⚠️ The same <b>definition</b>, as Unreal's stack search compares the definition itself
     * ({@code GameplayEffect.cpp:3690}): an asset edited while its effect is on a body is a new definition, and the tags
     * and components the old one put on came off under the old one. By value, as the search does. And the stack count
     * stays this effect's — the application that landed says how many it adds, not how many there are
     * ({@code OurCopyOfSpec}'s count).
     */
    void adoptSpec(EffectSpec latest) {
        if (latest.def() != spec.def() && !latest.def().equals(spec.def())) {
            throw new IllegalArgumentException("a stack of " + latest.def().id() + " cannot land on another definition");
        }
        latest.withStacks(stacks);
        this.spec = latest;
    }

    /**
     * Whether the period's first tick is owed on the next tick — Unreal's {@code SetTimerForNextTick} for an effect that
     * executes on application whose period a stack started over ({@code GameplayEffect.cpp:4494-4507}). Not run where
     * the stack lands: the stack's cues and the body's {@code applied} come first, and an execution that applies the
     * same effect again would otherwise recurse.
     */
    private boolean periodicExecutionOwed;

    boolean periodicExecutionOwed() {
        return periodicExecutionOwed;
    }

    void setPeriodicExecutionOwed(boolean owed) {
        this.periodicExecutionOwed = owed;
    }

    /**
     * The context as it last crossed the wire, on a copy — what a new list is compared with to see whether a stack brought
     * a context of its own. ⚠️ Bytes, not the decoded context: a context holding a hit decodes to a new hit each time,
     * which compares unequal, and every list would re-make every copy.
     */
    @Nullable
    private byte[] replicatedContext;

    @Nullable
    public byte[] replicatedContext() {
        return replicatedContext;
    }

    public void setReplicatedContext(@Nullable byte[] bytes) {
        this.replicatedContext = bytes;
    }

    /**
     * The grants this effect made — Unreal's {@code FActiveGameplayEffect::GrantedAbilityHandles}
     * ({@code GameplayEffect.h:1425-1427}): replicated with it, so a client's copy says which effect granted an ability
     * as the authority's does ({@code FindActiveGameplayEffectHandle}, {@code AbilitySystemComponent.cpp:1401-1423}).
     */
    private java.util.List<Integer> grantedAbilityHandles = java.util.List.of();

    public java.util.List<Integer> grantedAbilityHandles() {
        return grantedAbilityHandles;
    }

    /**
     * One more grant this effect made — Unreal's {@code AddUnique} as the grant is given
     * ({@code AbilitySystemComponent_Abilities.cpp:560-572}).
     */
    public void addGrantedAbilityHandle(int handle) {
        if (!grantedAbilityHandles.contains(handle)) {
            java.util.List<Integer> more = new java.util.ArrayList<>(grantedAbilityHandles);
            more.add(handle);
            grantedAbilityHandles = java.util.List.copyOf(more);
        }
    }

    /** A grant this effect made is gone — Unreal's {@code Remove} in {@code OnRemoveAbility} ({@code :721-735}). */
    public void removeGrantedAbilityHandle(int handle) {
        if (grantedAbilityHandles.contains(handle)) {
            java.util.List<Integer> fewer = new java.util.ArrayList<>(grantedAbilityHandles);
            fewer.remove(Integer.valueOf(handle));
            grantedAbilityHandles = java.util.List.copyOf(fewer);
        }
    }

    /** A client's copy's, as the authority last sent them. */
    public void setGrantedAbilityHandles(@Nullable java.util.List<Integer> handles) {
        grantedAbilityHandles = handles == null ? java.util.List.of() : java.util.List.copyOf(handles);
    }

    public EffectDef def() {
        return spec.def();
    }

    public int sourceId() {
        return sourceId;
    }

    /** Seconds left; meaningless for an infinite effect, which never reads it. */
    public float remainingSeconds() {
        return remainingSeconds;
    }

    public void setRemainingSeconds(float seconds) {
        this.remainingSeconds = seconds;
    }

    public void tickDown(float seconds) {
        remainingSeconds -= seconds;
    }

    /** How long the duration clock runs from {@link #startTick()}. */
    public float durationSeconds() {
        return durationSeconds;
    }

    /** The game tick the duration clock last started on. */
    public long startTick() {
        return startTick;
    }

    /** Starts the duration clock over — Unreal's {@code RestartActiveGameplayEffectDuration}. */
    public void restartDuration(float seconds, long tick) {
        this.durationSeconds = seconds;
        this.remainingSeconds = seconds;
        this.startTick = tick;
    }

    /** Lengthens the running clock without starting it over. */
    public void extendDuration(float seconds) {
        this.durationSeconds += seconds;
        this.remainingSeconds += seconds;
    }

    public float periodSeconds() {
        return periodSeconds;
    }

    public void setPeriodSeconds(float seconds) {
        this.periodSeconds = seconds;
    }

    /** Seconds until the next periodic execution. */
    public float untilNextTick() {
        return untilNextTick;
    }

    public void setUntilNextTick(float seconds) {
        this.untilNextTick = seconds;
    }

    public int stacks() {
        return stacks;
    }

    /** Its spec says the same, as Unreal's {@code Spec.StackCount} is the active effect's count. */
    public void setStacks(int count) {
        this.stacks = Math.max(0, count);
        spec.withStacks(stacks);
    }

    /** What is installed right now, or null if nothing has been — see {@link #installedMagnitudes}. */
    @Nullable
    float[] installedMagnitudes() {
        return installedMagnitudes;
    }

    void setInstalledMagnitudes(@Nullable float[] magnitudes) {
        this.installedMagnitudes = magnitudes;
    }

    /** Each row for one stack, or null before the first working — see {@link #evaluatedMagnitudes}. Read only. */
    @Nullable
    public float[] evaluatedMagnitudes() {
        return evaluatedMagnitudes;
    }

    void setEvaluatedMagnitudes(@Nullable float[] magnitudes) {
        this.evaluatedMagnitudes = magnitudes;
    }

    /** The authority's handle, on a client's copy of one of its effects; 0 otherwise. */
    public int replicationId() {
        return replicationId;
    }

    /**
     * Whether this is a client's copy of an effect the authority holds — Unreal's replicated
     * {@code FActiveGameplayEffect}: its numbers and its clock are the authority's, and only whether it is
     * inhibited is decided here.
     */
    public boolean isMirror() {
        return replicationId != 0;
    }

    void setReplicationId(int id) {
        this.replicationId = id;
    }

    /** The stack count the authority last sent, on a copy; what a prediction's stacks go back to. */
    public int replicatedStacks() {
        return replicatedStacks;
    }

    /** What the authority last sent of a copy's stacks and clock — see {@link #replicatedStacks()}. */
    void rememberReplicated(int stacks, float durationSeconds, long startTick) {
        this.replicatedStacks = stacks;
        this.replicatedDurationSeconds = durationSeconds;
        this.replicatedStartTick = startTick;
    }

    /** Puts a copy's stacks and clock back to what the authority last sent. */
    void restoreReplicated() {
        setStacks(replicatedStacks);
        restartDuration(replicatedDurationSeconds, replicatedStartTick);
    }

    void setStartTick(long tick) {
        this.startTick = tick;
    }

    /**
     * Whether a client made this in a prediction — Unreal's AGE under a local client key: it lasts until the key
     * is caught up or rejected, by which time the authority's own answer has arrived or never will.
     */
    public boolean isPredicted() {
        return predicted;
    }

    void setPredicted(boolean predicted) {
        this.predicted = predicted;
    }

    /** Whether it has come off this body — Unreal's {@code IsPendingRemove}. */
    public boolean isRemoved() {
        return removed;
    }

    void markRemoved() {
        this.removed = true;
    }

    boolean isGoingOn() {
        return goingOn;
    }

    void setGoingOn(boolean goingOn) {
        this.goingOn = goingOn;
    }

    /**
     * ⚠️ Asks for it to come off once it has finished going on. Its modifiers, its tags and what its components hold go
     * on one after another, and each can start something — a tag-triggered cure — that takes it off again: undone then,
     * it would release what it had not taken yet, and then take it for good.
     *
     * @return false when it was asked already
     */
    boolean askRemoval(boolean premature, boolean predictionRejected) {
        if (removalAsked) {
            return false;
        }
        removalAsked = true;
        removalPremature = premature;
        removalRejected = predictionRejected;
        return true;
    }

    boolean removalAsked() {
        return removalAsked;
    }

    /**
     * Whether it is off, or asked to come off as soon as it is whole — what a search for an effect to stack onto, or
     * for an immunity, passes over, as Unreal's iterator passes over one pending removal
     * ({@code ActiveGameplayEffectIterator.h:125-129}): an application in that moment is a new effect, not a stack on
     * one about to go.
     */
    boolean comingOff() {
        return removed || removalAsked;
    }

    boolean removalPremature() {
        return removalPremature;
    }

    boolean removalRejected() {
        return removalRejected;
    }

    /** See the field — the container's to keep, one tag at a time. */
    com.lowdragmc.entitystudio.core.tags.GameplayTagContainer heldDynamicTags() {
        return heldDynamicTags;
    }

    boolean isCueless() {
        return cueless;
    }

    void setCueless(boolean cueless) {
        this.cueless = cueless;
    }

    boolean cuesHandedOver() {
        return cuesHandedOver;
    }

    void handOverCues() {
        this.cuesHandedOver = true;
    }

    boolean pendingOnActiveCue() {
        return pendingOnActiveCue;
    }

    boolean pendingWhileActiveCue() {
        return pendingWhileActiveCue;
    }

    void setPendingCues(boolean onActive, boolean whileActive) {
        this.pendingOnActiveCue = onActive;
        this.pendingWhileActiveCue = whileActive;
    }

    /**
     * What happens to this effect, for whoever wants to hear it — Unreal's {@code FActiveGameplayEffect::EventSet},
     * reached as its {@code OnGameplayEffectRemoved_InfoDelegate} / {@code OnGameplayEffectStackChangeDelegate} /
     * {@code …TimeChangeDelegate} / {@code …InhibitionChangeDelegate} are. Made the first time it is asked for: most
     * effects come and go with nobody listening.
     */
    public ActiveEffectEvents events() {
        ActiveEffectEvents made = events;
        if (made == null) {
            made = new ActiveEffectEvents();
            events = made;
        }
        return made;
    }

    /** The events, or null while nobody has asked for them — what the container tells without making them. */
    @Nullable
    ActiveEffectEvents eventsIfAny() {
        return events;
    }

    @Nullable
    private ActiveEffectEvents events;

    /**
     * ⚠️ Dormant, not gone. Its modifiers are out of the aggregators and its ticks do nothing, but its
     * clocks run on, and its stacks and its handle are all still here.
     */
    public boolean isInhibited() {
        return inhibited;
    }

    public void setInhibited(boolean inhibited) {
        this.inhibited = inhibited;
    }

    @Override
    public String toString() {
        return "ActiveEffect{" + def().id() + " #" + handle
                + (stacks > 1 ? " ×" + stacks : "")
                + (inhibited ? " inhibited" : "")
                + (def().duration() == EffectDuration.HAS_DURATION ? " " + remainingSeconds + "s left" : "")
                + "}";
    }
}
