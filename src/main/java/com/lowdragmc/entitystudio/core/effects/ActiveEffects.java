package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.*;
import java.util.function.Function;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.Nullable;

/**
 * Every effect on one body, and everything that happens to them — Unreal's
 * {@code FActiveGameplayEffectsContainer}: applying, refusing, stacking, ticking, inhibiting, expiring and removing.
 * One class, because every one of those has to agree about what "the same effect" means.
 *
 * <p>The order of an application:
 *
 * <ol>
 *   <li>Immunity — anything already on the body may turn this away.</li>
 *   <li>canApply — every component may refuse. Chance-to-apply is rolled here.</li>
 *   <li>Instant? Execute against the base values, then step 6. An instant effect has no active entry.</li>
 *   <li>Stacking — if this is "the same effect" as one already here, ask the overflow when it would take the stack
 *       past its limit, add a stack, take the application that landed and apply the three stack policies, rather
 *       than making a second entry.</li>
 *   <li>Add — components' {@code onAdded}; any of them returning false makes it inhibited rather than removed.
 *       Modifiers go into the aggregators unless it is.</li>
 *   <li>OnApplied — every component, in the order the effect lists them, Additional Effects among them: for
 *       an instant effect, a lasting one and a stack alike, and never for one that was refused.</li>
 * </ol>
 *
 * <p>Modifiers are keyed by handle, so removing the effect removes exactly its own — not another effect's
 * identical-looking one.
 */
public final class ActiveEffects {

    /** One game tick — what {@link #setClock the clock} counts. */
    private static final float TICK_SECONDS = 1f / 20f;

    /**
     * How near zero a clock counts as run out: a millisecond, a fiftieth of a tick. A four-second duration and a
     * one-second period are both due on the eightieth tick, and which of them reached zero there used to be chance:
     * summed a tick at a time in floats they land a few millionths either side of it (and a long clock drifts by more
     * than a tick), and an author's 0.3 is not 0.3 as a float either. The clocks are doubles now
     * ({@link ActiveEffect}), and what is left within a millisecond counts as due, so both are due on that tick; the
     * period is ticked first, so a bite that falls on the expiry bites, then the effect expires. Small enough that a
     * duration between two ticks still ends on the later one, as it always did.
     */
    private static final double DUE = 1e-3;

    private final EffectComponent.EffectTarget target;
    private final List<ActiveEffect> active = new ArrayList<>(0);
    /**
     * What each effect with tag requirements, or modifier rows asking the target for tags, listens on, to stop as it
     * comes off — see {@link #watchTags}.
     */
    private final Map<ActiveEffect, List<Subscription>> tagWatches = new IdentityHashMap<>(0);
    /** The effects being asked again right now — see {@link #reconsider}. */
    private final Set<ActiveEffect> reconsidering = Collections.newSetFromMap(new IdentityHashMap<>(0));
    /** The effects whose rows are being asked again right now — see {@link #requalify}. */
    private final Set<ActiveEffect> requalifying = Collections.newSetFromMap(new IdentityHashMap<>(0));
    /** The effects whose tags moved while they were going on — asked again once they are whole ({@link #settleTags}). */
    private final Set<ActiveEffect> owedTagCheck = Collections.newSetFromMap(new IdentityHashMap<>(0));

    private int nextHandle = 1;

    @Nullable
    private MetaSink metaSink;

    private LongSupplier clock = () -> 0L;

    public ActiveEffects(EffectComponent.EffectTarget target) {
        this.target = target;
    }

    /**
     * The game time a duration clock is stamped with, in ticks — set by whoever owns this container. Both sides
     * read the same world's time, so a client's copy of a clock can count from the authority's stamp.
     */
    public void setClock(@Nullable LongSupplier ticks) {
        this.clock = ticks == null ? () -> 0L : ticks;
    }

    /**
     * Seconds until {@code effect} runs out — Unreal's {@code GetTimeRemaining}; -1 for one that never does. A client's
     * copy counts from the stamp the authority started the clock at ({@code RecomputeStartWorldTime}).
     */
    public float timeRemaining(ActiveEffect effect) {
        if (effect.def().duration() != EffectDuration.HAS_DURATION) {
            return -1f;
        }
        if (!effect.isMirror()) {
            return Math.max(0f, effect.remainingSeconds());
        }
        return Math.max(0f, effect.durationSeconds() - (clock.getAsLong() - effect.startTick()) * TICK_SECONDS);
    }

    /**
     * Seconds until a body that holds {@code tag}, or tags under it, {@code count} times over is let go of it by the
     * last of the awake effects granting it: -1 when one of them never runs out, and when not only they have it held.
     */
    public float timeRemaining(GameplayTag tag, int count) {
        float left = -1f;
        int granted = 0;
        for (ActiveEffect effect : active) {
            if (effect.isRemoved() || effect.isInhibited()) {
                continue;
            }
            int before = granted;
            for (GameplayTag its : effect.spec().allGrantedTags()) {
                granted += its.matches(tag) ? 1 : 0;
            }
            if (granted == before) {
                continue;
            }
            float its = timeRemaining(effect);
            if (its < 0f) {
                return -1f;
            }
            left = Math.max(left, its);
        }
        return granted < count ? -1f : left;
    }

    /** Where a meta attribute goes instead of into the body — see {@link #applyInto}. */
    public interface MetaSink {
        /** @return as {@link EffectComponent.EffectTarget#damage}: false when it was refused */
        boolean damage(float amount, EffectSpec spec);

        void heal(float amount, EffectSpec spec);
    }

    /**
     * Applies an effect whose damage and healing go to {@code sink} rather than to the body.
     *
     * <p>This is what lets Minecraft's own damage sequence be taken over: vanilla is already inside a
     * {@code hurt()} when it asks what the hit is worth, and applying normally would run the answer back through
     * {@code hurt()} and recurse forever. With a sink the effect does everything else — its conditional effects, the
     * tags it grants, its cues — and only the step that moves health is handed to the caller.
     *
     * <p>The sink is in force for the whole application, including any effect this one brings with it: a
     * conditional "and also burn them" is part of the same hit, and belongs in the same number.
     */
    public int applyInto(EffectSpec spec, int sourceId, MetaSink sink) {
        MetaSink previous = metaSink;
        metaSink = sink;
        try {
            return apply(spec, sourceId);
        } finally {
            metaSink = previous;
        }
    }

    /**
     * What happens to any effect on this body — the container's half of the ability system's effect delegates, told by
     * whoever owns it. What happens to one effect is on that effect ({@link ActiveEffect#events()}).
     *
     * <p>Each is told where Unreal tells it, on the copies Unreal tells it on: an application only where it is
     * made — the authority, or a client predicting it — never for a client's copy of the authority's; the rest on every
     * copy that holds the effect.
     */
    public interface Listener {

        /**
         * An application went through — Unreal's {@code OnGameplayEffectAppliedDelegateToSelf}: an instant one, a new
         * effect, or a stack onto one already here; after what it brought with it. Not a periodic execution, and never
         * a client's copy.
         *
         * @param handle the active effect's handle, or {@code 0} for an instant one — which Unreal's invalid
         *               {@code InstantExecutedHandle} is
         */
        default void applied(EffectSpec spec, int handle) {}

        /**
         * An effect's tags and modifiers went on — Unreal's {@code OnActiveGameplayEffectAddedDelegateToSelf}: a new
         * effect that is awake, and every time one wakes; not a stack, and not an effect that arrives dormant. On a
         * client's copy too.
         */
        default void added(ActiveEffect effect) {}

        /**
         * One periodic execution — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnSelf}.
         *
         * @param executed the spec that ran, with what its formula marked it with — the effect's own unless a stack
         *                 its damage landed on this same effect replaced that since
         */
        default void periodicExecuted(ActiveEffect effect, EffectSpec executed) {}

        /** An effect came off — Unreal's {@code OnAnyGameplayEffectRemovedDelegate}. */
        default void removed(ActiveEffect effect, EffectRemovalInfo info) {}

        /**
         * A tag an effect's requirements read came or went, and the effect went to sleep, woke or came off with nobody
         * calling in — Unreal's {@code UTargetTagRequirementsGameplayEffectComponent::OnTagChanged}: what
         * {@link #tick}'s return says of a change the clock made, told as it is made.
         */
        default void changedByTags() {}

        /**
         * An immunity on this body turned an application away — Unreal's {@code OnImmunityBlockGameplayEffectDelegate}.
         */
        default void immunityBlocked(EffectSpec blocked, ActiveEffect immunity) {}

        /**
         * One event for the effect's cues — Unreal's {@code InvokeGameplayCueEvent(Spec, Event)}, told once per event:
         * the listener plays each of {@link EffectDef#cues()} once. Only for an effect that has cues.
         *
         * <p>Where Unreal invokes it: going on and waking ({@link GameplayCueEvent#ON_ACTIVE} then
         * {@link GameplayCueEvent#WHILE_ACTIVE}), coming off and going to sleep ({@link GameplayCueEvent#REMOVED}),
         * an instant effect and each periodic tick ({@link GameplayCueEvent#EXECUTED}, when
         * {@link EffectDef#requireModifierSuccessToTriggerCues()} lets it through), a stack landing on one already
         * here (the first two again, unless {@link EffectDef#suppressStackingCues()}). A client's copy hears its own
         * going on and coming off — when it arrived new, and after the rest of its list ({@link #flushMirrorCues}).
         *
         * @param handle   the active effect it is one of, or {@code 0} for an instant one
         * @param modified what this application or execution did to each attribute, by id — a cue's raw magnitude
         * @param sent     whether this is one the copies cannot see for themselves — an execution, a stack landing
         *                 again — which Unreal's authority multicasts (from {@code ApplyGameplayEffectSpecToSelf} and
         *                 {@code ExecuteActiveEffectsFrom}); the rest every copy derives from the effect list
         */
        default void gameplayCue(
                EffectSpec spec, int handle, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {}
    }

    private static final Listener NO_LISTENER = new Listener() {};
    private Listener listener = NO_LISTENER;

    /** Who hears what happens to every effect here — the owner; nobody by default. */
    public void setListener(@Nullable Listener listener) {
        this.listener = listener == null ? NO_LISTENER : listener;
    }

    /** What a client's prediction is told, so that it can take back what it made when its key resolves. */
    public interface PredictionSink {
        /** An entry the prediction made. */
        void added(ActiveEffect effect);

        /** Stacks the prediction put on an entry that was already here. */
        void stacked(ActiveEffect effect, int stacks);
    }

    @Nullable
    private PredictionSink predicting;

    /**
     * Applies {@code spec} as a client's prediction — Unreal's {@code ApplyGameplayEffectSpecToSelf} under a local
     * key: a periodic effect is not predicted at all; an instant one is held as if it lasted for ever — its modifiers
     * in the aggregators, nothing executed — so the number moves now and the server's answer replaces it; and
     * {@code sink} hears of every entry made and every stack added. What the application brings along, its additional
     * effects, is predicted with it, as Unreal's is.
     */
    public int applyPredicted(EffectSpec spec, int sourceId, PredictionSink sink) {
        PredictionSink previous = predicting;
        predicting = sink;
        try {
            return apply(spec, sourceId);
        } finally {
            predicting = previous;
        }
    }

    /**
     * Takes back the stacks a prediction put on {@code effect} — Unreal's
     * {@code OnPredictiveGameplayEffectStackCaughtUp}: a copy goes back to the count the authority last sent, which
     * already holds the stack if the server agreed; anything else loses what was added.
     *
     * <p>A copy's clock goes back too: the prediction restarted or lengthened it, and a server that did not
     * agree sends nothing that would put it right. Unreal leaves it running on the prediction's clock until the
     * server's copy next changes.
     */
    public void unpredictStacks(ActiveEffect effect, int stacks) {
        if (!active.contains(effect)) {
            return;
        }
        int before = effect.stacks();
        if (effect.isMirror()) {
            long startTick = effect.startTick();
            float duration = effect.durationSeconds();
            boolean moved = effect.stacks() != effect.replicatedStacks();
            effect.restoreReplicated();
            if (moved) {
                reinstallModifiers(effect);
            }
            tellStacks(effect, before);
            if (effect.startTick() != startTick || Float.compare(effect.durationSeconds(), duration) != 0) {
                tellTime(effect);
            }
            return;
        }
        int count = effect.stacks() - stacks;
        if (count >= effect.stacks()) {
            return;
        }
        effect.setStacks(Math.max(1, count));
        reinstallModifiers(effect);
        tellStacks(effect, before);
    }

    public List<ActiveEffect> list() {
        return active;
    }

    @Nullable
    public ActiveEffect byHandle(int handle) {
        for (ActiveEffect effect : active) {
            if (effect.handle() == handle) {
                return effect;
            }
        }
        return null;
    }

    // ---- applying ---------------------------------------------------------------------------

    /**
     * Puts an effect on this body.
     *
     * @param sourceId who applied it, for {@link Stacking.Type#AGGREGATE_BY_SOURCE}; {@code 0} for nobody
     * @return the handle of the active effect, {@code 0} for an instant one that applied, and
     *         {@code -1} when it was refused
     */
    public int apply(EffectSpec spec, int sourceId) {
        if (spec == null || spec.def() == null) {
            return -1;
        }
        // The same spec applied from inside its own application — a blow that jumps on to the next body from inside
        // its damage — puts back what the outer one captured of its receiver as it ends, so the outer body's cues, its
        // components and whoever is told of it hear their own
        GameplayTagContainer outerReceiver =
                spec.isExecuting() ? spec.capturedTargetTags().copy() : null;
        // From the first question on, so nothing is asked with what an execution around it, or the application a
        // script was told of and applies again, was marked with
        GameplayTagContainer outer = spec.openExecution();
        try {
            return applyOpened(spec, sourceId);
        } finally {
            spec.closeExecution(outer);
            if (outerReceiver != null) {
                spec.captureTargetTags(outerReceiver);
            }
        }
    }

    private int applyOpened(EffectSpec spec, int sourceId) {
        EffectDef def = spec.def();
        if (predicting != null && def.isPeriodic()) {
            return -1; // "Don't allow prediction of periodic effects" (Unreal's ApplyGameplayEffectSpecToSelf)
        }
        ActiveEffect immunity = immunityTo(spec);
        if (immunity != null) {
            listener.immunityBlocked(spec, immunity);
            return -1;
        }
        for (EffectComponent component : def.components()) {
            if (!component.canApply(target, spec)) {
                return -1;
            }
        }
        // what the receiver held before any of this effect's own tags went on, where Unreal's ApplyGameplayEffectSpec
        // captures it
        spec.captureTargetTags(target.ownedTags());

        // A predicted instant effect is not executed: it is held as an entry that lasts until the key resolves
        // (Unreal's bTreatAsInfiniteDuration), so the number moves now and the server's answer replaces it
        if (def.duration() == EffectDuration.INSTANT && predicting == null) {
            // the spec's count, not one: both of Unreal's execute paths read GetModifierMagnitude(idx), which factors
            // the stack count in
            executeAndCue(spec, spec.stacks(), 0);
            for (EffectComponent component : def.components()) {
                component.onExecuted(target, spec);
            }
            onApplied(spec);
            listener.applied(spec, 0);
            return 0;
        }

        ActiveEffect existing = def.stacking() == Stacking.Type.NONE ? null : findStack(def, sourceId);
        if (existing != null) {
            return landOnStack(existing, spec, true);
        }
        // A first application worth more stacks than the effect may hold overflows too — Unreal 5.8's
        // HandleOverflowingStacksAlways. Only then, though: Unreal asks the overflow on every first application, which
        // fires the overflow effects on the first hit and refuses a first Deny + Clear outright.
        if (def.stacking() != Stacking.Type.NONE && def.stackLimit() > 0 && spec.stacks() > def.stackLimit()) {
            applyOverflow(spec);
            if (def.denyOverflowApplication() && def.clearStackOnOverflow()) {
                // short of the limit Unreal applies what fits — unless the stack is to burst
                // (HandleActiveGameplayEffectStackOverflow)
                return -1;
            }
            // What the overflow set off may have put this same effect on. Unreal's entry exists before its overflow is
            // asked, so an application nested in the overflow stacks onto it; this one lands on what the nested one
            // made the same way, its overflow asked already — not as a second entry beside it
            existing = findStack(def, sourceId);
            if (existing != null) {
                return landOnStack(existing, spec, false);
            }
        }

        float duration = lastingOf(spec);
        float period = spec.periodSeconds(target.attributes());
        // A spec of its own, as Unreal's FActiveGameplayEffect holds: what the caller does with theirs afterwards —
        // Add Granted Tag, a second application — is not what this effect is made of
        ActiveEffect effect = new ActiveEffect(nextHandle++, spec.copy(), sourceId, duration, period);
        effect.restartDuration(duration, clock.getAsLong());
        // clamped on the first application too, not only when stacking, as Unreal's ApplyGameplayEffectSpec does
        effect.setStacks(capStacks(def, spec.stacks()));
        effect.setPredicted(predicting != null);
        // A predicted instant effect plays its execution and nothing else: Unreal holds it with OnActive and
        // WhileActive off — and then plays Removed when the key takes it back (InternalRemoveActiveGameplayEffect),
        // for a cue that never went on. That last is not copied.
        effect.setCueless(predicting != null && def.duration() == EffectDuration.INSTANT);
        active.add(effect);
        if (predicting != null) {
            predicting.added(effect);
        }

        // Every component is asked, not just until one says no — each has its say, and none of them holds anything
        // yet: what a component holds for the effect's awake life goes on when it is told the effect is awake
        boolean allowed = true;
        for (EffectComponent component : def.components()) {
            allowed &= component.onAdded(target, effect);
        }
        if (allowed) {
            wake(effect, true);
            // the execution a predicted instant effect stands in for — Unreal's bTreatAsInfiniteDuration branch in
            // ApplyGameplayEffectSpecToSelf, ungated: nothing executed to gate it on
            if (effect.isCueless() && !effect.isRemoved()) {
                cue(effect.spec(), effect.handle(), GameplayCueEvent.EXECUTED, modifiedBy(effect), true);
            }
            // Not for one that came off while it went on: Unreal's runs next tick (SetTimerForNextTick), against a
            // handle that by then names nothing — a poison cured as it lands does not bite. And a period's own
            // execution, told as every later one is: Unreal's is ExecutePeriodicEffect
            if (!effect.isRemoved() && def.isPeriodic() && def.executeOnApplication()) {
                executePeriod(effect);
            }
        } else {
            // Arrived dormant, and nothing is told, not even the components that it sleeps: Unreal's
            // SetActiveGameplayEffectInhibit goes from inhibited to inhibited
            effect.setInhibited(true);
            // nothing is installed, but a client's copy may decide otherwise and needs the numbers
            evaluate(effect);
        }
        // from here, what its tag requirements read is heard as it moves
        watchTags(effect);
        // the effect's own spec — Unreal's OurCopyOfSpec
        onApplied(effect.spec());
        listener.applied(effect.spec(), effect.handle());
        return effect.handle();
    }

    /**
     * A stack landing, and what follows it — the rest of Unreal's {@code ApplyGameplayEffectSpecToSelf} once its
     * container answered with an effect it found: the cues again, the components' {@code OnApplied}, and the body
     * told.
     *
     * @param askOverflow see {@link #stackOnto}
     */
    private int landOnStack(ActiveEffect existing, EffectSpec spec, boolean askOverflow) {
        EffectDef def = spec.def();
        int before = existing.stacks();
        int handle = stackOnto(existing, spec, predicting != null, askOverflow);
        if (predicting != null && existing.stacks() > before) {
            predicting.stacked(existing, existing.stacks() - before);
        }
        // refused, or taken off by what its overflow set off before it could land: nothing of it landed, so nothing is
        // played or told — Unreal returns before its re-trigger and OnApplied
        if (handle < 0) {
            return -1;
        }
        // what the stack is made of now — Unreal's OurCopyOfSpec, the effect's own spec with the count it has now. A
        // client's prediction does not swap its own (see land), so it is told the application that landed, at the
        // count it made — what Unreal's swapped spec would say
        EffectSpec landed = predicting != null ? spec.copy().withStacks(existing.stacks()) : existing.spec();
        // the cues again, as the stack lands — Unreal's re-trigger: the copies have no way to see it, so it is sent.
        // Not for one that came off as it landed: its Removed has played, and a While Active after it would have
        // nothing to end it
        if (!existing.isRemoved()
                && !def.suppressStackingCues()
                && !existing.isInhibited()
                && !existing.isCueless()
                && existing.stacks() >= spec.stacks()) {
            Map<String, Float> modified = modifiedBy(existing);
            cue(landed, existing.handle(), GameplayCueEvent.ON_ACTIVE, modified, true);
            cue(landed, existing.handle(), GameplayCueEvent.WHILE_ACTIVE, modified, true);
        }
        // A stack that landed is an application that landed, even one that came off as it did: Unreal runs OnApplied
        // and tells the body for it as for a first one
        onApplied(landed);
        listener.applied(landed, handle);
        return handle;
    }

    /**
     * Every component told the application landed, in the order the effect lists them — Unreal's
     * {@code UGameplayEffect::OnApplied}: for an instant one, a lasting one and a stack alike, and never for one that
     * was refused. Additional Effects' on-application list is this moment's too (its
     * {@code OnGameplayEffectApplied}): each whose required source tags the applier holds, made afresh from the
     * application's context and level, or from the application itself when the component says so (see
     * {@link #applyByRef}).
     */
    private void onApplied(EffectSpec spec) {
        for (EffectComponent component : spec.def().components()) {
            if (component instanceof EffectComponents.AdditionalEffects additional) {
                GameplayTagContainer applier = additional.onApplication().isEmpty() ? null : applierTags(spec);
                for (ConditionalEffect conditional : additional.onApplication()) {
                    if (conditional.canApply(applier)) {
                        applyByRef(conditional.effect(), spec, additional.onApplicationCopyDataFromOriginalSpec());
                    }
                }
            } else {
                component.onApplied(target, spec);
            }
        }
    }

    /** The awake immunity on this body that turns {@code incoming} away, or null. */
    @Nullable
    private ActiveEffect immunityTo(EffectSpec incoming) {
        for (ActiveEffect effect : active) {
            if (effect.isInhibited() || effect.comingOff()) {
                continue; // a dormant immunity does not protect, nor one that is on its way off
            }
            for (var immunity : EffectComponents.of(effect.def(), EffectComponents.Immunity.class)) {
                if (immunity.blocks(incoming)) {
                    return effect;
                }
            }
        }
        return null;
    }

    /**
     * Brings the tags this effect holds on top of its effect's own — its application's
     * {@link EffectSpec#dynamicGrantedTags}, which Unreal puts on and takes off beside the effect's own
     * ({@code Add/RemoveActiveGameplayEffectGrantedTagsAndModifiers}) — to what it should hold: every one its
     * application grants while it is on and awake ({@code hold}), none otherwise.
     *
     * <p>Held one tag at a time, written down before the body hears it, and both sides asked again after: the body
     * hearing a tag can stack this same effect with an application that grants others ({@link #adopt}), and that
     * nested swap has to see what is held now — or it takes off a tag this has not put on yet, which this then puts on,
     * held by nobody, for good.
     *
     * <p>All of them let go of — the effect coming off or going to sleep — they come off together, as Unreal's
     * {@code UpdateTagMap(DynamicGrantedTags, -1)}: written down as gone first, and the body hears once all are off
     * ({@link EffectComponent.EffectTarget#removeTags}).
     */
    private void holdDynamicTags(ActiveEffect effect, boolean hold) {
        var held = effect.heldDynamicTags();
        if (!hold) {
            if (!held.isEmpty()) {
                var letGo = new GameplayTagContainer();
                for (GameplayTag tag : held) {
                    letGo.add(tag);
                }
                for (GameplayTag tag : letGo) {
                    held.remove(tag);
                }
                target.removeTags(letGo);
            }
            return;
        }
        while (true) {
            GameplayTag change = null;
            boolean add = false;
            for (GameplayTag tag : effect.spec().dynamicGrantedTags()) {
                if (!held.hasTagExact(tag)) {
                    change = tag;
                    add = true;
                    break;
                }
            }
            if (change == null) {
                for (GameplayTag tag : held) {
                    if (!effect.spec().dynamicGrantedTags().hasTagExact(tag)) {
                        change = tag;
                        break;
                    }
                }
            }
            if (change == null) {
                return;
            }
            if (add) {
                held.add(change);
                target.addTag(change, 1);
            } else {
                held.remove(change);
                target.removeTag(change, 1);
            }
        }
    }

    // ---- cues ----

    /**
     * Holds or lets go of the effect's cue tags while it is awake — Unreal's pseudo-{@code AddGameplayCue}
     * ({@code UpdateTagMap(Cue.GameplayCueTags, ±1)}): the body holds {@code GameplayCue.Poison} while the poison is on
     * it, which is what lets a looping notify keep going when one of two effects that play it comes off.
     */
    private void grantCueTags(ActiveEffect effect, boolean grant) {
        if (effect.isCueless()) {
            return;
        }
        for (EffectCue cue : effect.def().cues()) {
            if (!grant) {
                target.removeCueTags(cue.tags()); // a cue's tags together, as Unreal's come off
                continue;
            }
            for (GameplayTag tag : cue.tags()) {
                target.addCueTag(tag);
            }
        }
    }

    private void cue(EffectSpec spec, int handle, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
        if (!spec.def().cues().isEmpty()) {
            listener.gameplayCue(spec, handle, event, modified, sent);
        }
    }

    /**
     * One of an active effect's own: what every copy sees for itself. Nothing for a predicted instant effect, or for a
     * prediction the authority's copy has taken over — the cue goes on under that copy, and comes off with it (Unreal's
     * {@code HasReceivedEffectWithPredictedKey}).
     */
    private void cue(ActiveEffect effect, GameplayCueEvent event, Map<String, Float> modified) {
        if (!effect.isCueless() && !effect.cuesHandedOver()) {
            cue(effect.spec(), effect.handle(), event, modified, false);
        }
    }

    private void cueCameOff(ActiveEffect effect) {
        cue(effect, GameplayCueEvent.REMOVED, modifiedBy(effect));
    }

    /**
     * What a lasting effect does to each attribute, for one stack — what Unreal's {@code ApplyGameplayEffectSpec}
     * builds its {@code ModifiedAttributes} from for a cue.
     */
    public static Map<String, Float> modifiedBy(ActiveEffect effect) {
        List<EffectModifier> rows = effect.def().modifiers();
        float[] single = effect.evaluatedMagnitudes();
        if (rows.isEmpty() || single == null || effect.def().cues().isEmpty()) {
            return Map.of();
        }
        Map<String, Float> totals = new HashMap<>();
        for (int i = 0; i < rows.size() && i < single.length; i++) {
            if (!Float.isNaN(single[i])) {
                totals.merge(rows.get(i).attribute().id(), single[i], Float::sum);
            }
        }
        return totals;
    }

    /**
     * One execution, and its cues — Unreal's gate in {@code ExecuteActiveEffectsFrom}: played when the effect has
     * nothing to execute, or does not ask for success, or something it did landed; never when a calculation played them
     * itself.
     *
     * <p>After the effects its executions brought along, where Unreal plays them just before: those go on inside the
     * execution here, ahead of the damage they belong with ({@link #runExecutions}).
     */
    private void executeAndCue(EffectSpec spec, int stacks, int handle) {
        Executed done = execute(spec, stacks);
        EffectDef def = spec.def();
        if (def.cues().isEmpty() || done.cuesHandledManually) {
            return;
        }
        boolean hasWork = !def.modifiers().isEmpty() || !def.executions().isEmpty();
        if (!hasWork || !def.requireModifierSuccessToTriggerCues() || done.landed()) {
            cue(spec, handle, GameplayCueEvent.EXECUTED, done.modified, true);
        }
    }

    /**
     * What one execution did, for its cues — Unreal's {@code ModifierSuccessfullyExecuted},
     * {@code GameplayCuesWereManuallyHandled} and the spec's {@code ModifiedAttributes} for that execution.
     */
    private static final class Executed {
        boolean cuesHandledManually;
        final Map<String, Float> modified = new HashMap<>(2);

        void wrote(String attribute, float magnitude) {
            modified.merge(attribute, magnitude, Float::sum);
        }

        /**
         * The body refused what was written — Unreal's {@code PreGameplayEffectExecute} answering false, which here is
         * known only once Minecraft has been asked: that attribute was not modified after all.
         */
        void refused(String attribute) {
            modified.remove(attribute);
        }

        boolean landed() {
            return !modified.isEmpty();
        }
    }

    // ---- telling what happened to one effect ----

    private void tellStacks(ActiveEffect effect, int before) {
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null && effect.stacks() != before) {
            events.onStackChanged.broadcast(
                    new ActiveEffectEvents.StackChange(effect.handle(), effect.stacks(), before));
        }
    }

    private void tellTime(ActiveEffect effect) {
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null) {
            events.onTimeChanged.broadcast(
                    new ActiveEffectEvents.TimeChange(effect.handle(), effect.startTick(), effect.durationSeconds()));
        }
    }

    /**
     * The active effect a second application would stack onto, or null.
     *
     * <p>The same definition, not just the same name, as Unreal's {@code FindStackableActiveGameplayEffect} compares
     * the effect class itself: an asset edited while its effect is on a body makes the next application an effect of
     * its own, rather than a stack that swaps the definition under what the old one granted. By value — a definition
     * read again from an unchanged file, or built again by the same Java, is the same definition.
     *
     * <p>Not one on its way off ({@link ActiveEffect#comingOff}): an application in that moment — a "consume it and
     * start again" — is an effect of its own, as Unreal's is, not a stack that goes off with the one it landed on.
     */
    @Nullable
    private ActiveEffect findStack(EffectDef def, int sourceId) {
        for (ActiveEffect effect : active) {
            if (effect.comingOff()
                    || !effect.def().id().equals(def.id())
                    || effect.def() != def && !effect.def().equals(def)) {
                continue;
            }
            if (def.stacking() == Stacking.Type.AGGREGATE_BY_SOURCE && effect.sourceId() != sourceId) {
                continue;
            }
            return effect;
        }
        return null;
    }

    /**
     * A second application landing on one that is already here — Unreal's stacking half of
     * {@code ApplyGameplayEffectSpec}.
     *
     * @param predicted    whether a client is predicting this stack — see the spec swap in {@link #land}
     * @param askOverflow  whether this application's overflow is still to be asked; not for one whose overflow was asked
     *                     as it arrived, and whose stack its overflow effects put on (see {@link #apply})
     * @return the existing handle, or {@code -1} when the limit refused it or what its overflow set off took the stack
     *         off before it landed
     */
    private int stackOnto(ActiveEffect effect, EffectSpec spec, boolean predicted, boolean askOverflow) {
        EffectDef def = spec.def();
        int before = effect.stacks();
        int limit = def.stackLimit();
        // Asked whenever this application would take the stack past its limit, not only when it already stands there —
        // Unreal 5.8's overflow behaviour (EActiveGameplayEffectOverflowBehavior::Current): a hit worth two stacks onto
        // a body one short of five overflows
        if (limit > 0 && before + spec.stacks() > limit) {
            if (askOverflow) {
                applyOverflow(spec);
                if (effect.comingOff()) {
                    return -1; // what the overflow set off takes the stack off: there is nothing left to land on
                }
                // the stack bursts with it — never on a client's prediction, as Unreal's
                // HandleActiveGameplayEffectStackOverflow does not let a client predict this removal
                if (def.denyOverflowApplication() && def.clearStackOnOverflow()) {
                    if (target.hasAuthority()) {
                        remove(effect, true, false);
                    }
                    return -1;
                }
            }
            // short of the limit, what fits lands — Unreal's ApplyRemainingStacksWhenOverflow
            if (def.denyOverflowApplication() && before >= limit) {
                return -1;
            }
        }
        // from here the stack has landed, and nothing takes the effect off part-way — see whileGoingOn
        whileGoingOn(effect, () -> land(effect, spec, predicted, before));
        return effect.handle();
    }

    /**
     * Applies {@code spec}'s overflow effects — fired whether or not the application is then denied: "at five stacks it
     * detonates" has to happen on the sixth hit even if the sixth stack is refused. Each one linked to the application
     * that overflowed, as Unreal's is ({@code InitializeFromLinkedSpec}): its Set By Caller numbers are what the
     * detonation reads.
     */
    private void applyOverflow(EffectSpec spec) {
        for (String ref : spec.def().overflowEffects()) {
            applyByRef(ref, spec, true);
        }
    }

    /**
     * Runs {@code change} with nothing able to take {@code effect} off part-way: a removal asked for meanwhile — by a
     * listener to the tags it grants, to the attributes its modifiers move, to its count — is done once {@code change}
     * is done, or by whoever was already doing this when it is nested in them.
     *
     * <p>Done at once, the rest would go on regardless: modifiers installed under a handle nobody holds, or tags
     * released that were never taken. A deviation, for the reason {@link #wake} gives: Unreal undoes an effect at once
     * even inside its container's lock ({@code InternalOnActiveGameplayEffectRemoved}) and only frees its slot later.
     * Meanwhile the effect is
     * {@linkplain ActiveEffect#comingOff on its way off}: nothing stacks onto it and it shields nothing.
     */
    private void whileGoingOn(ActiveEffect effect, Runnable change) {
        boolean wasGoingOn = effect.isGoingOn();
        effect.setGoingOn(true);
        try {
            change.run();
        } finally {
            effect.setGoingOn(wasGoingOn);
        }
        if (!wasGoingOn && effect.removalAsked()) {
            remove(effect, effect.removalPremature(), effect.removalRejected());
        }
        if (!wasGoingOn) {
            settleTags(effect);
        }
    }

    /**
     * Takes the effect's modifiers out and puts them back, worth what they are worth now — a count, a level, a live
     * capture that moved — unless it is asleep, when it holds none. With nothing able to take it off part-way
     * ({@link #whileGoingOn}): an attribute listener that removes the effect on the dip between the two would leave the
     * second half installing under a handle nobody holds.
     */
    private void reinstallModifiers(ActiveEffect effect) {
        whileGoingOn(effect, () -> {
            if (!effect.isInhibited()) {
                removeModifiers(effect);
                addModifiers(effect);
            }
        });
    }

    /** What a stack that is let through does to the effect it lands on — see {@link #stackOnto}. */
    private void land(ActiveEffect effect, EffectSpec spec, boolean predicted, int before) {
        EffectDef def = spec.def();
        // existing + incoming, then clamped to the limit, as Unreal's ApplyGameplayEffectSpec
        effect.setStacks(capStacks(def, before + spec.stacks()));
        // The stack that landed is what the effect is made of from now on — its level, its Set By Caller numbers, its
        // context — as Unreal replaces the spec on every stack. A copy, as on first application.
        //
        // Not on a client's prediction: its copy is the authority's, which compares what crosses the wire to what it
        // was last sent — a spec swapped here would stick past a rejection. The authority's list brings the new one.
        if (!predicted) {
            adopt(effect, spec.copy());
        }

        // Told whenever the clock is started over or lengthened, as Unreal's OnDurationChange is — not "when its
        // numbers differ": started over within the same game tick, a refresh leaves the stamp as it was and still
        // gives the effect back its whole time
        boolean clockMoved = def.duration() == EffectDuration.HAS_DURATION;
        switch (def.stackDuration()) {
            case REFRESH_ON_SUCCESSFUL_APPLICATION -> effect.restartDuration(lastingOf(spec), clock.getAsLong());
            // what is left and what the stack brings, on a clock started over — Unreal's CarryOverDuration and its
            // rebased start — held to the new application's Max Duration, which may take time off as well
            case EXTEND_DURATION ->
                effect.restartDuration(
                        heldToMax(spec, timeRemaining(effect) + spec.durationSeconds(target.attributes())),
                        clock.getAsLong());
            case NEVER_REFRESH -> clockMoved = false;
        }
        if (def.stackPeriod() == Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION) {
            float period = spec.periodSeconds(target.attributes());
            effect.setUntilNextTick(period);
            effect.setPeriodSeconds(period);
            // A period started over starts as one does on application: for an effect that executes on application,
            // Unreal sets its first tick for the next frame — owed, not run here (ActiveEffect#periodicExecutionOwed)
            if (def.isPeriodic() && def.executeOnApplication()) {
                effect.setPeriodicExecutionOwed(true);
            }
        }
        // the stack count and the spec changed, so every modifier this effect owns is worth a different amount
        reinstallModifiers(effect);
        // the clock first, then the count — Unreal's OnDurationChange before its OnStackCountChange
        if (clockMoved) {
            tellTime(effect);
        }
        tellStacks(effect, before);
    }

    /**
     * Swaps the application an effect is made of — see {@link ActiveEffect#adoptSpec} — and, while it is awake, what it
     * holds on top of its effect's: the tags the new application grants go on first, then the ones only the old one
     * granted come off. A tag both grant is never touched.
     *
     * <p>Diffed, not taken off and put back: every change to a body's tags is heard at once, so a tag that left and
     * came back would cancel an ability that runs while it is held, and start it again, on every stack. Unreal's
     * intent, which it leaves as a {@code @todo} in {@code ApplyGameplayEffectSpec} ("we'll actually have to diff them
     * and cause a removal and add of only the ones that have changed") — see {@link #holdDynamicTags}.
     *
     * <p>Nothing takes the effect off part-way ({@link #whileGoingOn}) — a half-swapped effect taken off would release
     * the wrong tags.
     */
    private void adopt(ActiveEffect effect, EffectSpec latest) {
        whileGoingOn(effect, () -> {
            effect.adoptSpec(latest);
            if (!effect.isInhibited() && !effect.isRemoved()) {
                holdDynamicTags(effect, true);
            }
        });
    }

    /**
     * How long {@code spec} lasts on this body: its duration, held to its effect's Max Duration — Unreal's clamp as an
     * application lands ({@code ApplyGameplayEffectSpec}).
     */
    private float lastingOf(EffectSpec spec) {
        return heldToMax(spec, spec.durationSeconds(target.attributes()));
    }

    /**
     * {@code seconds}, no longer than {@code spec}'s Max Duration when that says one. Never below a duration
     * {@link EffectSpec#setDuration} locked: Unreal's clamp writes the spec's duration, which a lock keeps
     * ({@code FGameplayEffectSpec::SetDuration}), and its expiry ({@code CheckDuration}) asks that duration again and
     * waits the rest out — a locked duration outlasts a shorter Max Duration.
     */
    private float heldToMax(EffectSpec spec, float seconds) {
        float max = spec.maxDurationSeconds(target.attributes());
        float held = max > 0f && seconds > max ? max : seconds;
        return spec.hasLockedDuration() ? Math.max(held, spec.durationSeconds(target.attributes())) : held;
    }

    /** {@code count}, never above the effect's limit and never below one. {@code 0} means no limit. */
    private static int capStacks(EffectDef def, int count) {
        int capped = Math.max(1, count);
        return def.stackLimit() > 0 ? Math.min(capped, def.stackLimit()) : capped;
    }

    /**
     * What a removal brings along — Unreal's Additional Effects {@code OnActiveGameplayEffectRemoved}: first what comes
     * on, by how it ended ({@link EffectComponents.AdditionalEffects#onComplete}), each linked to the effect that came
     * off (Unreal's {@code InitializeFromLinkedSpec}) so what a poison leaves behind reads its Set By Caller numbers;
     * then what its applications brought that goes with it.
     *
     * <p>As Unreal's, "what goes with it" is every effect of that definition on this body, whoever applied it — a query
     * by definition, not a list of what this one put on. What an application brings is {@link #onApplied}'s.
     */
    private void applyOnRemoval(EffectSpec spec, boolean premature) {
        for (var additional : EffectComponents.of(spec.def(), EffectComponents.AdditionalEffects.class)) {
            for (String ref : additional.onComplete(premature)) {
                applyByRef(ref, spec, true);
            }
            for (ConditionalEffect conditional : additional.onApplication()) {
                if (conditional.removedWithItsApplier() && !conditional.isEmpty()) {
                    removeDefinition(conditional.effect(), spec, conditional.stackCountToRemove());
                }
            }
        }
    }

    /**
     * Takes {@code stacks} off every awake-or-asleep effect on this body that {@code ref} names — Unreal's
     * {@code RemoveActiveEffects} with a query by definition, newest first.
     *
     * <p>Off the list as it was, not the live one by index: a removal can set off another that takes an effect lower
     * down, and every index above it moves — one already taken a stack off would be come to again. Unreal holds the
     * list still with a scope lock for the same reason.
     */
    private void removeDefinition(String ref, EffectSpec from, int stacks) {
        EffectDef def = definitionOf(ref, from);
        if (def != null) {
            removeMatching(EffectQuery.ofDefinition(def.id()), stacks);
        }
    }

    /**
     * Applies an additional or overflow effect by reference. The reference is resolved by the spec's library or the
     * owner's {@link #setResolver resolver} — this class never looks an asset up itself, so it stays testable without
     * a library.
     *
     * @param linked whether the new spec inherits from {@code from} as Unreal's linked spec does — see
     *               {@link EffectSpec#linkFrom}; otherwise it is made afresh from the context and the level, as
     *               Unreal's {@code FConditionalGameplayEffect::CreateSpec} is
     */
    private void applyByRef(String ref, EffectSpec from, boolean linked) {
        EffectSpec derived = resolve(ref, from);
        if (derived != null) {
            if (linked) {
                derived.linkFrom(from);
            }
            target.apply(derived, from.context().instigatorId());
        }
    }

    /**
     * A reference one effect made, as a spec.
     *
     * <p>The applier's library first, this body's only as a fallback: the reference was typed into an asset that
     * belongs to whoever is applying it. Looking it up here would make "who did I hit" decide whether the follow-up
     * exists — a fire strike that ignites another player and silently does nothing to a vanilla zombie. The fallback
     * serves an effect the receiver applied to itself, and a spec made by a test.
     */
    @Nullable
    private EffectSpec resolve(String ref, EffectSpec from) {
        EffectDef def = definitionOf(ref, from);
        if (def == null) {
            return null;
        }
        // The live source, not the origin's snapshot: Unreal makes a conditional effect's spec fresh from the context
        // and the level (FConditionalGameplayEffect::CreateSpec), so a live capture inside the follow-up is live
        EffectSpec derived = new EffectSpec(def, from.level(), from.context(), from.liveSource())
                .fromLibrary(from.library(), from.calculationLibrary());
        // The applier's tags as it holds them now: Unreal captures them again, from the context's instigator, for every
        // spec it makes (Initialize → CaptureDataFromSource → RecaptureSourceActorTags) — the same thing in the frame
        // the original lands in; not for an effect a removal brings long after, whose applier may have come to hold
        // what it did not. What the original captured only when this body cannot look the applier up
        GameplayTagContainer now = target.instigatorTags(from.context());
        if (now != null) {
            derived.captureSourceTags(now);
        } else if (from.hasCapturedSourceTags()) {
            derived.captureSourceTags(from.capturedSourceTags());
        }
        return derived;
    }

    /** The effect {@code ref} names, looked up as {@link #resolve} says — or null, said once. */
    @Nullable
    private EffectDef definitionOf(String ref, EffectSpec from) {
        EffectDef def = from.library() == null ? null : from.library().apply(ref);
        if (def == null && resolver != null) {
            def = resolver.apply(ref);
        }
        if (def == null) {
            WarnOnce.warn(
                    "effect-ref-" + ref,
                    "the effect '%s' names '%s', which is not an effect in the library",
                    from.def().id(),
                    ref);
        }
        return def;
    }

    @Nullable
    private Function<String, EffectDef> resolver;

    /** How this container turns a reference into an effect — set by whoever owns it. */
    public void setResolver(@Nullable Function<String, EffectDef> resolver) {
        this.resolver = resolver;
    }

    // ---- tag requirements, asked again as their tags move -------------------------------------

    /**
     * From now on {@code effect}'s tag requirements are asked again each time a tag they read comes or goes — Unreal's
     * binding as the effect goes on (the tag requirements component's {@code OnActiveGameplayEffectAdded}): the tags of
     * its ongoing requirement, and of its removal one where taking it off is this copy's to do. Bound once the effect
     * is wholly on, and asked once there and then: what its own going on moved is heard as Unreal's binding, made
     * first, hears it.
     */
    private void watchTags(ActiveEffect effect) {
        if (effect.isRemoved()) {
            return;
        }
        // every one of them binds its own, as each of Unreal's components does
        Set<GameplayTag> tags = new LinkedHashSet<>();
        for (var requirements : EffectComponents.of(effect.def(), EffectComponents.TargetTagRequirements.class)) {
            tags.addAll(requirements.listenedTags(mayRemoveByTags(effect)));
        }
        Set<GameplayTag> rowTags = rowTargetTags(effect);
        if (tags.isEmpty() && rowTags.isEmpty()) {
            return;
        }
        List<Subscription> stops = new ArrayList<>(tags.size() + rowTags.size());
        for (GameplayTag tag : tags) {
            stops.add(target.onTagNewOrRemoved(tag, () -> reconsider(effect)));
        }
        for (GameplayTag tag : rowTags) {
            stops.add(target.onTagNewOrRemoved(tag, () -> requalify(effect)));
        }
        tagWatches.put(effect, stops);
        if (!tags.isEmpty()) {
            reconsider(effect);
        }
        if (!rowTags.isEmpty()) {
            requalify(effect);
        }
    }

    /**
     * The tags {@code effect}'s modifier rows ask whoever has it for ({@link EffectModifier#targetTags}) — heard as they
     * move, so a row starts and stops counting with them ({@link #requalify}). None for a periodic effect, whose rows
     * are asked at each execution, nor for a client's copy, which keeps the authority's numbers.
     */
    private static Set<GameplayTag> rowTargetTags(ActiveEffect effect) {
        if (effect.isMirror() || effect.def().isPeriodic()) {
            return Set.of();
        }
        Set<GameplayTag> tags = null;
        for (EffectModifier modifier : effect.def().modifiers()) {
            if (!modifier.targetTags().isEmpty()) {
                if (tags == null) {
                    tags = new LinkedHashSet<>();
                }
                tags.addAll(modifier.targetTags().explicit());
            }
        }
        return tags == null ? Set.of() : tags;
    }

    /**
     * A tag one of {@code effect}'s rows asks whoever has it for came or went: each row asked again, and the modifiers
     * put back when one starts or stops counting. Whoever applied it is asked as it was when the effect was made
     * ({@link #sourceTags}) — it is not this body's to follow. One that is going on is asked as soon as it is whole
     * ({@link #settleTags}); not again from inside its own asking, as {@link #reconsider} is not.
     *
     * @implNote Unreal re-qualifies a lasting effect's modifier rows on every evaluation of the attribute's aggregator
     *           ({@code FAggregatorMod::UpdateQualifies}, {@code GameplayEffectAggregator.cpp:28-75}), but evaluates
     *           the target's own value with no tags at all ({@code OnAttributeAggregatorDirty},
     *           {@code GameplayEffect.cpp:3456-3461}) and nothing dirties it as tags move: a row with a target
     *           condition counts there only in a capture, against the capturing spec's tags. Ours follows the
     *           target's tags for its own value, which is what the row says (user, 12-01).
     */
    private void requalify(ActiveEffect effect) {
        if (effect.isRemoved()
                || requalifying.contains(effect)
                || rowTargetTags(effect).isEmpty()) {
            return;
        }
        if (effect.isGoingOn()) {
            owedTagCheck.add(effect);
            return;
        }
        float[] installed = effect.installedMagnitudes();
        if (installed == null) {
            return; // asleep, periodic, or a copy: nothing installed to follow
        }
        requalifying.add(effect);
        try {
            GameplayTagContainer source = sourceTags(effect.spec());
            GameplayTagContainer owned = target.ownedTags();
            List<EffectModifier> modifiers = effect.def().modifiers();
            for (int i = 0; i < modifiers.size() && i < installed.length; i++) {
                if (modifiers.get(i).qualifies(source, owned) == Float.isNaN(installed[i])) {
                    reinstallModifiers(effect);
                    listener.changedByTags();
                    return;
                }
            }
        } finally {
            requalifying.remove(effect);
        }
    }

    /** No longer heard — Unreal's unbinding as the effect comes off ({@code OnGameplayEffectRemoved}). */
    private void unwatchTags(ActiveEffect effect) {
        owedTagCheck.remove(effect);
        List<Subscription> stops = tagWatches.remove(effect);
        if (stops != null) {
            stops.forEach(Subscription::close);
        }
    }

    /**
     * {@code effect} whole again: what its tags did while it was going on — a stack landing, its modifiers put back,
     * its waking — is asked now ({@link #reconsider}), where it is told a removal it was asked for meanwhile.
     */
    private void settleTags(ActiveEffect effect) {
        if (owedTagCheck.remove(effect) && !effect.isRemoved()) {
            reconsider(effect);
            requalify(effect);
        }
    }

    /**
     * Whether its tags may take {@code effect} off here: the authority's to do, a client's prediction's never — as
     * Unreal's {@code CanGameplayEffectApply} and {@code OnTagChanged} ask the removal requirement.
     */
    private boolean mayRemoveByTags(ActiveEffect effect) {
        return !effect.isMirror() && target.hasAuthority();
    }

    /**
     * A tag {@code effect}'s requirements read came or went — Unreal's {@code OnTagChanged}: its removal requirement
     * met takes it off for good; else its ongoing one puts it to sleep or wakes it, there and then. One that is going
     * on — a stack landing, its modifiers put back — is asked as soon as it is whole ({@link #settleTags}), as a
     * removal asked of it then is.
     *
     * <p>Not asked again from inside its own asking: an effect whose waking moves a tag its own requirement reads
     * would wake and sleep without end — where Unreal recurses until the stack gives out, the first answer stands here.
     */
    private void reconsider(ActiveEffect effect) {
        if (effect.isRemoved() || reconsidering.contains(effect)) {
            return;
        }
        if (effect.isGoingOn()) {
            owedTagCheck.add(effect);
            return;
        }
        reconsidering.add(effect);
        try {
            var all = EffectComponents.of(effect.def(), EffectComponents.TargetTagRequirements.class);
            if (all.isEmpty()) {
                return;
            }
            if (mayRemoveByTags(effect) && all.stream().anyMatch(requirements -> requirements.shouldRemove(target))) {
                if (remove(effect, true, false)) {
                    listener.changedByTags();
                }
                return;
            }
            // Asleep while any of them is unmet, as it went on (OnAddedToActiveContainer asks every one); Unreal's own
            // asking afterwards (OnTagChanged) lets the component whose tag moved decide alone, waking an effect
            // another one still holds asleep
            boolean inhibited = !all.stream().allMatch(requirements -> requirements.ongoingMet(target));
            if (inhibited == effect.isInhibited()) {
                return;
            }
            // waking resets its period (periodAwake, from wake)
            setInhibited(effect, inhibited);
            listener.changedByTags();
        } finally {
            reconsidering.remove(effect);
        }
    }

    /**
     * A periodic effect awake — Unreal's period as an effect is woken
     * ({@code AddActiveGameplayEffectGrantedTagsAndModifiers}), the authority's: unless it never resets, its period
     * starts over from now, and Execute And Reset Period executes it on the next tick too (Unreal's
     * {@code SetTimerForNextTick}).
     *
     * <p>Its first waking too — the effect arriving awake — as Unreal's: every effect starts inhibited and is woken
     * ({@code InternalOnActiveGameplayEffectAdded}), so Execute And Reset Period executes a new one on its next tick as
     * well.
     */
    private void periodAwake(ActiveEffect effect) {
        EffectDef def = effect.def();
        if (!def.isPeriodic()
                || effect.isMirror()
                || !target.hasAuthority()
                || def.periodInhibitionPolicy() == PeriodInhibitionPolicy.NEVER_RESET) {
            return;
        }
        if (def.periodInhibitionPolicy() == PeriodInhibitionPolicy.EXECUTE_AND_RESET_PERIOD) {
            effect.setPeriodicExecutionOwed(true);
        }
        effect.setUntilNextTick(effect.periodSeconds());
    }

    // ---- the clock --------------------------------------------------------------------------

    /**
     * A tick.
     *
     * <p>Whether an effect sleeps, wakes or is cured by its tags is not the clock's: that is decided as the tags move
     * ({@link #reconsider}), as Unreal's is — so an effect suspended or cured mid-tick has no tick after it.
     *
     * <p>The return value matters: replication is announced rather than diffed, and a periodic effect moves a
     * replicated number without anybody calling a method on the component — a tick that says nothing happened when it
     * executed something leaves every client's health frozen.
     *
     * @param seconds how long since the last one
     * @return whether anything happened that the owner has to announce
     */
    public boolean tick(float seconds) {
        if (active.isEmpty()) {
            return false;
        }
        boolean changed = false;
        long now = clock.getAsLong();
        for (ActiveEffect effect : List.copyOf(active)) {
            if (effect.isRemoved()) {
                continue; // something earlier in this tick removed it
            }
            EffectDef def = effect.def();
            if (effect.isMirror()) {
                // A client's copy of the authority's effect: its clocks and its ticks are the authority's — a client
                // that ran them would end a buff a moment before or after the server did. Whether it sleeps is the one
                // thing a copy decides, as its tags move (Unreal's tag requirements component binds on every copy)
                continue;
            }
            // An inhibited effect's clocks run on, as Unreal's timers do — inhibition touches neither
            // (InternalExecutePeriodicGameplayEffect only skips the execution). It keeps its place, not its time: a
            // ten-second buff stunned for four has six left.

            // before the periodic clock: a live capture feeds a lasting modifier, and a periodic effect has none
            if (!effect.isInhibited() && def.readsLiveAttributes()) {
                changed |= refreshLiveModifiers(effect);
            }

            if (def.isPeriodic() && tickPeriod(effect, seconds)) {
                changed = true;
            }
            if (effect.isRemoved()) {
                continue; // a bite that killed, a cure it started
            }

            if (def.duration() == EffectDuration.HAS_DURATION) {
                effect.tickDown(seconds);
                if (effect.remainingExact() <= DUE) {
                    expire(effect);
                    changed = true;
                } else if (target.hasAuthority() && restamp(effect, now)) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * The periodic clock. It runs while the effect is inhibited and skips the ticks that fall due, as Unreal's
     * period timer does ({@code InternalExecutePeriodicGameplayEffect}); on waking, the effect's
     * {@link PeriodInhibitionPolicy} says whether it starts over ({@link #periodAwake}).
     *
     * @return whether it executed, or the period it is replicated with moved
     */
    private boolean tickPeriod(ActiveEffect effect, float seconds) {
        EffectDef def = effect.def();
        float period = effect.spec().periodSeconds(target.attributes());
        boolean moved = Float.compare(period, effect.periodSeconds()) != 0;
        effect.setPeriodSeconds(period);
        // Said and skipped, never clamped: a period that evaluated to nothing (a forgotten set-by-caller, an
        // attribute) clamped to a millisecond would execute a thousand times a second
        if (period <= 0f) {
            WarnOnce.warn(
                    "period-zero-" + def.id(),
                    "'%s' declares a period that evaluated to %s, so it cannot tick — "
                            + "set it, or make the effect a plain lasting one",
                    def.id(),
                    period);
            effect.setPeriodicExecutionOwed(false);
            return moved;
        }
        // the first tick a stack's restarted period owes — see land. Skipped for an inhibited effect, as every
        // periodic execution is (Unreal's InternalExecutePeriodicGameplayEffect)
        boolean owed = false;
        if (effect.periodicExecutionOwed()) {
            effect.setPeriodicExecutionOwed(false);
            if (!effect.isInhibited()) {
                executePeriod(effect);
                owed = true;
                if (effect.isRemoved()) {
                    return true;
                }
            }
        }
        boolean executed = moved || owed;
        effect.advancePeriodClock(-seconds);
        // a while, not an if: a long frame must not swallow ticks
        while (effect.untilNextTickExact() <= DUE && !effect.isRemoved()) {
            if (!effect.isInhibited()) {
                executePeriod(effect);
                executed = true;
            }
            effect.advancePeriodClock(period);
        }
        return executed;
    }

    private void executePeriod(ActiveEffect effect) {
        // what the receiver holds now, for this execution's requirements — Unreal's ExecuteActiveEffectsFrom captures
        // them for each
        EffectSpec spec = effect.spec();
        spec.captureTargetTags(target.ownedTags());
        GameplayTagContainer outer = spec.openExecution();
        try {
            executeAndCue(spec, effect.stacks(), effect.handle());
            for (EffectComponent component : effect.def().components()) {
                component.onExecuted(target, spec);
            }
            // the spec that ran, which a stack its own damage landed may have replaced as the effect's since
            listener.periodicExecuted(effect, spec);
        } finally {
            spec.closeExecution(outer);
        }
    }

    /**
     * Moves the stamp a client counts from to where this clock actually is. The clock runs by this body's ticks, and
     * a body that did not tick for a while (out of simulation distance) kept its time — a stamp left behind would
     * have every client count past it to zero, and stay there.
     *
     * <p>Unreal's clock is a world timer and does not stop with the actor; ours does, and this keeps the copies
     * agreeing with it rather than with the world.
     *
     * @return whether the stamp moved, which the owner announces
     */
    private boolean restamp(ActiveEffect effect, long now) {
        long start = now - Math.round((effect.durationSeconds() - effect.remainingSeconds()) / TICK_SECONDS);
        // only forward — the world went on while the clock did not; a clock run faster than the world (a test
        // ticking by hand, a fixture with no world) is left where it was stamped
        if (start - effect.startTick() <= 1) {
            return false;
        }
        effect.setStartTick(start);
        return true;
    }

    /** What happens when a lasting effect's clock runs out. */
    private void expire(ActiveEffect effect) {
        EffectDef def = effect.def();
        // By its expiration policy whatever its stack count, as Unreal's CheckDuration: Refresh Duration starts the
        // clock over even at one stack, and nothing is removed. Not premature when it does come off: it ran its
        // course. Started over on the duration it was given when its clock last started, as Unreal restarts on the
        // duration it stored then — an extended one's extended length, held to its Max Duration
        switch (def.stackExpiration()) {
            case CLEAR_ENTIRE_STACK -> remove(effect, false, false);
            case REMOVE_SINGLE_STACK_AND_REFRESH_DURATION -> {
                if (effect.stacks() <= 1) {
                    remove(effect, false, false);
                    return;
                }
                int before = effect.stacks();
                effect.setStacks(effect.stacks() - 1);
                effect.restartDuration(effect.durationSeconds(), clock.getAsLong());
                // an inhibited effect's clock runs out too, and has nothing installed to re-scale
                reinstallModifiers(effect);
                tellTime(effect);
                tellStacks(effect, before);
            }
            case REFRESH_DURATION -> {
                effect.restartDuration(effect.durationSeconds(), clock.getAsLong());
                tellTime(effect);
            }
        }
    }

    // ---- removing ---------------------------------------------------------------------------

    /**
     * Takes an effect off before it ran out — Unreal's {@code RemoveActiveGameplayEffect}, a premature removal.
     *
     * @return true if there was one to take off
     */
    public boolean remove(int handle) {
        ActiveEffect effect = byHandle(handle);
        return effect != null && remove(effect, true, false);
    }

    /**
     * Takes {@code stacks} stacks off the effect with this handle — the whole effect when that is all it has or more, or
     * when {@code stacks} is 0 or less: Unreal's {@code RemoveActiveGameplayEffect(Handle, StacksToRemove)}.
     *
     * @return true when the whole effect came off; a count only taken down is no removal, as Unreal's
     *         {@code InternalRemoveActiveGameplayEffect} says. Not what the ability system's
     *         {@code RemoveActiveGameplayEffect} says, which is whether there was one to take anything off
     */
    public boolean remove(int handle, int stacks) {
        ActiveEffect effect = byHandle(handle);
        return effect != null && removeStacks(effect, stacks);
    }

    // ---- by query (Unreal's FGameplayEffectQuery) ----

    /**
     * Every effect on the body that answers {@code query} — awake or asleep, not one on its way off — in the order they
     * went on: Unreal's {@code GetActiveEffects}. The empty query answers them all.
     */
    public List<ActiveEffect> matching(EffectQuery query) {
        List<ActiveEffect> found = new ArrayList<>();
        for (ActiveEffect effect : List.copyOf(active)) {
            if (!effect.isRemoved() && !effect.comingOff() && query.matches(effect)) {
                found.add(effect);
            }
        }
        return found;
    }

    /**
     * Takes {@code stacks} off every effect that answers {@code query}, or the whole of each with 0 or less — Unreal's
     * {@code RemoveActiveEffects(Query, StacksToRemove)}, newest first.
     *
     * @return how many matched, a count taken down included, as Unreal's
     */
    public int removeMatching(EffectQuery query, int stacks) {
        int matched = 0;
        for (ActiveEffect effect : matching(query).reversed()) {
            if (!effect.isRemoved()) {
                removeStacks(effect, stacks);
                matched++;
            }
        }
        return matched;
    }

    // ---- changing one that is on ----

    /**
     * Sets an effect's level — Unreal's {@code SetActiveGameplayEffectLevel}: what it is made of from now on is at that
     * level, and its modifiers are worth what they are worth there.
     *
     * <p>Its clock is left as it was. Unreal's {@code SetLevel} works the duration and period out again into the spec
     * while the timers set at application keep running on the old ones, so what it reports and when it ends disagree;
     * ours keeps both as they were (doc 33 §38.2).
     *
     * @return whether there was such an effect to change — a copy of the server's is never changed here: the server's
     *         next word on it would put it back
     */
    public boolean setLevel(int handle, int level) {
        ActiveEffect effect = byHandle(handle);
        if (effect == null || effect.isMirror() || effect.isRemoved()) {
            return false;
        }
        if (effect.spec().level() != Math.max(1, level)) {
            adopt(effect, effect.spec().copyWithLevel(level));
            reworkModifiers(effect);
        }
        return true;
    }

    /**
     * Its modifiers worked out again — installed again while it is awake; asleep, only their numbers, as Unreal works them
     * out whatever the inhibition ({@code CalculateModifierMagnitudes}) and a client's copy, deciding its own sleep,
     * installs what it is sent.
     */
    private void reworkModifiers(ActiveEffect effect) {
        if (effect.isInhibited()) {
            evaluate(effect);
        } else {
            reinstallModifiers(effect);
        }
    }

    /**
     * What one stack of the first modifier on {@code attributeId} of the effect under {@code handle} is worth — Unreal's
     * {@code GetGameplayEffectMagnitude}, which works out every row whatever its tag requirements
     * ({@code CalculateModifierMagnitudes}). A copy of the server's has only the numbers it was sent, and a row that
     * did not qualify there was sent none. -1 when there is no such effect or modifier, or no number to give.
     */
    public float magnitudeOf(int handle, String attributeId) {
        ActiveEffect effect = byHandle(handle);
        if (effect == null || attributeId == null) {
            return -1f;
        }
        List<EffectModifier> modifiers = effect.def().modifiers();
        for (int i = 0; i < modifiers.size(); i++) {
            if (!modifiers.get(i).attribute().id().equals(attributeId)) {
                continue;
            }
            if (!effect.isMirror()) {
                return effect.spec().magnitudeOf(modifiers.get(i), target.attributes());
            }
            float[] sent = effect.evaluatedMagnitudes();
            return sent == null || i >= sent.length || Float.isNaN(sent[i]) ? -1f : sent[i];
        }
        return -1f;
    }

    /**
     * Sets Set By Caller numbers on an effect that is on — Unreal's {@code UpdateActiveGameplayEffectSetByCallerMagnitude}
     * and its plural: its modifiers are worked out again with them.
     *
     * @return whether there was such an effect to change — never a copy of the server's, as {@link #setLevel}
     */
    public boolean setSetByCaller(int handle, Map<GameplayTag, Float> values) {
        ActiveEffect effect = byHandle(handle);
        if (effect == null || effect.isMirror() || effect.isRemoved()) {
            return false;
        }
        EffectSpec updated = effect.spec().copy();
        for (Map.Entry<GameplayTag, Float> value : values.entrySet()) {
            if (value.getKey() != null && value.getValue() != null) {
                updated.setByCaller(value.getKey(), value.getValue());
            }
        }
        adopt(effect, updated);
        reworkModifiers(effect);
        return true;
    }

    /**
     * A count taken down is not a removal: nothing a removal sets off — what comes on as it comes off, "removed" — is
     * set off, only what a changed count does (Unreal's {@code OnStackCountChange}): its modifiers worth the new count,
     * and the count's listeners told.
     */
    private boolean removeStacks(ActiveEffect effect, int stacks) {
        if (effect.isRemoved()) {
            return false;
        }
        if (stacks > 0 && effect.stacks() > stacks) {
            int before = effect.stacks();
            effect.setStacks(before - stacks);
            reinstallModifiers(effect);
            tellStacks(effect, before);
            return false;
        }
        return remove(effect, true, false);
    }

    /**
     * Takes {@code effect} off: its modifiers, what its components hold, and then tells whoever listens — Unreal's
     * {@code InternalOnActiveGameplayEffectRemoved}: the tags and the modifiers are gone by the time
     * {@code OnEffectRemoved} and then {@code OnAnyGameplayEffectRemovedDelegate} are told.
     */
    private boolean remove(ActiveEffect effect, boolean premature, boolean predictionRejected) {
        if (effect.isRemoved()) {
            return false;
        }
        if (effect.isGoingOn()) {
            return effect.askRemoval(premature, predictionRejected); // once it is whole — see wake
        }
        if (effect.isMirror()) {
            return removeMirror(effect); // a copy comes off as a copy: what removal brings is the authority's
        }
        if (!active.remove(effect)) {
            return false;
        }
        effect.markRemoved();
        unwatchTags(effect);
        boolean awake = !effect.isInhibited();
        if (awake) {
            removeModifiers(effect);
            holdDynamicTags(effect, false);
            grantCueTags(effect, false);
        }
        for (EffectComponent component : effect.def().components()) {
            component.onRemoved(target, effect);
        }
        if (awake) {
            cueCameOff(effect);
        }
        tellRemoved(effect, EffectRemovalInfo.of(effect, premature, predictionRejected));
        // what a removal brings is the authority's to apply: Unreal's Additional Effects component listens for the
        // removal only there
        if (target.hasAuthority()) {
            applyOnRemoval(effect.spec(), premature);
        }
        return true;
    }

    private void tellRemoved(ActiveEffect effect, EffectRemovalInfo info) {
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null) {
            events.onEffectRemoved.broadcast(info);
        }
        listener.removed(effect, info);
    }

    /**
     * Takes off every effect that answers {@code query}, but none of {@code sparedId}'s — what Remove Other Effects
     * does, which never takes off its own (see {@link EffectComponent.EffectTarget#removeMatching}). An empty query
     * takes off nothing here.
     */
    public int removeMatching(EffectQuery query, @Nullable String sparedId) {
        if (query == null || query.isEmpty()) {
            return 0;
        }
        int removed = 0;
        for (ActiveEffect effect : List.copyOf(active)) {
            if (sparedId != null && effect.def().id().equals(sparedId)) {
                continue;
            }
            if (query.matches(effect) && remove(effect, true, false)) {
                removed++;
            }
        }
        return removed;
    }

    /** Everything off — the body is going away. */
    public void clear() {
        for (ActiveEffect effect : List.copyOf(active)) {
            remove(effect, true, false);
        }
    }

    // ---- a client's copies of the authority's effects ------------------------------------------

    /**
     * Holds a copy of an effect the authority holds — Unreal's {@code FActiveGameplayEffect::PostReplicatedAdd}: a
     * handle of this copy's own, inhibition decided here by the same components, and the authority's numbers. Nothing
     * is rolled, executed, stacked or brought along with it — the authority did all of that, and its results arrive on
     * their own.
     *
     * @param evaluated each modifier row for one stack; NaN for a row that does not qualify
     */
    public ActiveEffect addMirror(
            int replicationId,
            EffectSpec spec,
            int sourceId,
            int stacks,
            float durationSeconds,
            long startTick,
            float periodSeconds,
            float[] evaluated) {
        ActiveEffect effect = new ActiveEffect(nextHandle++, spec, sourceId, durationSeconds, periodSeconds);
        effect.setReplicationId(replicationId);
        effect.setStacks(stacks);
        effect.rememberReplicated(stacks, durationSeconds, startTick);
        effect.restartDuration(durationSeconds, startTick);
        effect.setEvaluatedMagnitudes(evaluated);
        // its cues wait for the rest of the list (flushMirrorCues): OnActive only for one that is new, and neither for
        // one this copy already plays as a prediction — Unreal's PostReplicatedAdd
        boolean predictedHere = handOverPrediction(spec.def());
        boolean fresh = Math.abs(clock.getAsLong() - startTick) < FRESH_CUE_TICKS;
        effect.setPendingCues(!predictedHere && fresh, !predictedHere);
        active.add(effect);
        boolean allowed = true;
        for (EffectComponent component : spec.def().components()) {
            allowed &= component.onAdded(target, effect);
        }
        // Unreal's PostReplicatedAdd goes through the same add (InternalOnActiveGameplayEffectAdded)
        if (allowed) {
            wake(effect, false);
        } else {
            effect.setInhibited(true);
        }
        watchTags(effect);
        return effect;
    }

    /**
     * How new a copy has to be for this copy to have seen it go on — Unreal's {@code MAX_DELTA_TIME} of three seconds
     * (in {@code PostReplicatedAdd}); older is a body that came into view with it on, and only hears it is on.
     */
    private static final long FRESH_CUE_TICKS = 60L;

    /**
     * Whether this copy holds a prediction of {@code def} whose cues the authority's copy now takes over — and if so,
     * marks it, so that its going takes nothing off.
     *
     * <p>Matched by the effect, where Unreal matches the prediction key ({@code HasPredictedEffectWithPredictedKey}): a
     * copy here does not carry the key it was predicted under.
     */
    private boolean handOverPrediction(EffectDef def) {
        for (ActiveEffect held : active) {
            if (held.isPredicted()
                    && !held.isMirror()
                    && !held.isRemoved()
                    && !held.isCueless()
                    && !held.cuesHandedOver()
                    && held.def().id().equals(def.id())) {
                held.handOverCues();
                return true;
            }
        }
        return false;
    }

    /**
     * Plays the cues of the copies the last list brought, now that all of it is in and each knows whether it is
     * inhibited — Unreal's {@code HandleDeferredGameplayCues} after {@code PostReplicatedReceive}. Whoever reads the
     * list calls it after.
     */
    public void flushMirrorCues() {
        for (ActiveEffect effect : List.copyOf(active)) {
            if (!effect.isMirror()
                    || effect.isRemoved()
                    || !(effect.pendingOnActiveCue() || effect.pendingWhileActiveCue())) {
                continue;
            }
            boolean onActive = effect.pendingOnActiveCue();
            boolean whileActive = effect.pendingWhileActiveCue();
            effect.setPendingCues(false, false);
            if (effect.isInhibited()) {
                continue; // its waking plays them, when it wakes
            }
            Map<String, Float> modified = modifiedBy(effect);
            if (onActive) {
                cue(effect.spec(), effect.handle(), GameplayCueEvent.ON_ACTIVE, modified, false);
            }
            if (whileActive) {
                cue(effect.spec(), effect.handle(), GameplayCueEvent.WHILE_ACTIVE, modified, false);
            }
        }
    }

    /**
     * Takes in what changed on the authority's copy — Unreal's {@code PostReplicatedChange}: the clock, the stack
     * count, the numbers. Whether it is inhibited is not re-decided here.
     *
     * @return whether anything moved
     */
    public boolean updateMirror(
            ActiveEffect effect,
            int stacks,
            float durationSeconds,
            long startTick,
            float periodSeconds,
            float[] evaluated) {
        boolean started =
                effect.startTick() != startTick || Float.compare(effect.durationSeconds(), durationSeconds) != 0;
        boolean clock = started || Float.compare(effect.periodSeconds(), periodSeconds) != 0;
        boolean numbers = effect.stacks() != stacks || !Arrays.equals(effect.evaluatedMagnitudes(), evaluated);
        int before = effect.stacks();
        effect.restartDuration(durationSeconds, startTick);
        effect.setPeriodSeconds(periodSeconds);
        effect.rememberReplicated(stacks, durationSeconds, startTick);
        if (numbers) {
            effect.setStacks(stacks);
            effect.setEvaluatedMagnitudes(evaluated);
            reinstallModifiers(effect);
        }
        // what the copy saw move, as Unreal's PostReplicatedChange tells it
        if (started) {
            tellTime(effect);
        }
        tellStacks(effect, before);
        return clock || numbers;
    }

    /**
     * Takes the authority's latest application for a copy — a stack that landed at another level, with other tags, from
     * another context. Unreal replicates the spec with the effect and a copy simply holds the new one
     * ({@code PostReplicatedChange}); in place, not removed and added again, which would play its cues as if it
     * had just gone on. The numbers that come with it are {@link #updateMirror}'s.
     */
    public void respecMirror(ActiveEffect effect, EffectSpec latest) {
        if (!effect.isMirror() || effect.isRemoved()) {
            return;
        }
        adopt(effect, latest);
    }

    /**
     * Lets go of a copy the authority no longer holds — Unreal's {@code PreReplicatedRemove}: its modifiers and what
     * its components hold come off, and nothing it would do on the authority happens — no effects on removal.
     */
    public boolean removeMirror(ActiveEffect effect) {
        if (!effect.isMirror() || effect.isRemoved()) {
            return false;
        }
        if (effect.isGoingOn()) {
            return effect.askRemoval(false, false);
        }
        if (!active.remove(effect)) {
            return false;
        }
        effect.markRemoved();
        unwatchTags(effect);
        boolean awake = !effect.isInhibited();
        if (awake) {
            removeModifiers(effect);
            holdDynamicTags(effect, false);
            grantCueTags(effect, false);
        }
        for (EffectComponent component : effect.def().components()) {
            component.onRemoved(target, effect);
        }
        // Unreal's PreReplicatedRemove plays it for a copy that is awake — but not for one whose cues were still
        // waiting: it never played them
        boolean played = !(effect.pendingOnActiveCue() || effect.pendingWhileActiveCue());
        effect.setPendingCues(false, false);
        if (awake && played) {
            cueCameOff(effect);
        }
        // Never premature: the copy comes off when the authority's does and never learns why — Unreal's client copy
        // (PreReplicatedRemove) only calls it premature with a duration timer, which a client never sets
        tellRemoved(effect, EffectRemovalInfo.of(effect, false, false));
        return true;
    }

    // ---- the two ways a modifier reaches an attribute ----------------------------------------

    /**
     * Puts it to sleep or wakes it — Unreal's {@code SetActiveGameplayEffectInhibit}, for an effect that is changing:
     * its tags and modifiers come off or go back, its components are told, and whoever listens to the effect hears the
     * change.
     */
    private void setInhibited(ActiveEffect effect, boolean inhibited) {
        if (inhibited) {
            effect.setInhibited(true);
            removeModifiers(effect);
            holdDynamicTags(effect, false);
            grantCueTags(effect, false);
            for (EffectComponent component : effect.def().components()) {
                component.onInhibitionChanged(target, effect, true);
            }
            // asleep, its cues come off as if it had, as Unreal's do — unless a copy's had not been played yet
            boolean played = !(effect.pendingOnActiveCue() || effect.pendingWhileActiveCue());
            effect.setPendingCues(false, false);
            if (played) {
                cueCameOff(effect);
            }
        } else {
            wake(effect, true);
        }
        // not for one its waking took off — Unreal tells only an effect that is not pending removal
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null && !effect.isRemoved()) {
            events.onInhibitionChanged.broadcast(new ActiveEffectEvents.InhibitionChange(effect.handle(), inhibited));
        }
    }

    /**
     * Its tags and modifiers go on — a new effect that arrives awake, a copy of one, one that wakes: Unreal's
     * {@code AddActiveGameplayEffectGrantedTagsAndModifiers} and then its {@code OnInhibitionChanged(false)}. The
     * components are told it is awake before the body's listener hears it was added, so what they grant — the effect's
     * own tags among it — is on by then; Unreal's ability grant comes a moment after that listener, ours a moment
     * before.
     *
     * <p>Taken off while it goes on, it comes off once it is on — a tag it grants starts a cure, the cure takes it off.
     * Unreal grants an effect's tags in one batch whose delegates run after every count moved
     * ({@code FGameplayTagCountContainer::UpdateTagCount}), so its removal undoes a whole effect; ours go on one
     * component at a time, and undone part-way the effect would release what it had not taken yet and then take it for
     * good. So the removal is held ({@link ActiveEffect#askRemoval}) and done here, still inside the application.
     * Inside, the cure's own graph reads it as still on until the application gets back here, where Unreal's reads it
     * gone at once.
     */
    private void wake(ActiveEffect effect, boolean cues) {
        effect.setGoingOn(true);
        try {
            effect.setInhibited(false);
            addModifiers(effect);
            holdDynamicTags(effect, true);
            grantCueTags(effect, true);
            for (EffectComponent component : effect.def().components()) {
                component.onInhibitionChanged(target, effect, false);
            }
            // its period, as Unreal's AddActiveGameplayEffectGrantedTagsAndModifiers starts it on every waking
            periodAwake(effect);
        } finally {
            effect.setGoingOn(false);
        }
        // its cues, before the body hears it was added — Unreal's order in
        // AddActiveGameplayEffectGrantedTagsAndModifiers
        if (cues) {
            Map<String, Float> modified = modifiedBy(effect);
            cue(effect, GameplayCueEvent.ON_ACTIVE, modified);
            cue(effect, GameplayCueEvent.WHILE_ACTIVE, modified);
        }
        listener.added(effect);
        if (effect.removalAsked()) {
            remove(effect, effect.removalPremature(), effect.removalRejected());
        }
        settleTags(effect);
    }

    /**
     * A periodic effect's modifiers never enter the aggregators: they are what each tick executes, as Unreal's
     * ("their mods are not persistent on attribute aggregators", {@code UpdateAllAggregatorModMagnitudes}; doc 33
     * §4.3). Doing both double-counts — a poison whose tick takes two health would also hold a standing −2.
     */
    private void addModifiers(ActiveEffect effect) {
        evaluate(effect);
        if (effect.def().isPeriodic()) {
            return;
        }
        AttributeContainer attributes = target.attributes();
        List<EffectModifier> modifiers = effect.def().modifiers();
        float[] single = effect.evaluatedMagnitudes();
        float[] installed = new float[modifiers.size()];
        for (int i = 0; i < modifiers.size(); i++) {
            EffectModifier modifier = modifiers.get(i);
            if (single == null || i >= single.length || Float.isNaN(single[i])) {
                // NaN = "not installed": a row that starts qualifying never compares equal to it, so it is always seen
                // as a change (refreshLiveModifiers)
                installed[i] = Float.NaN;
                continue;
            }
            float magnitude = scaledByStacks(effect.def(), single[i], modifier.op(), effect.stacks());
            installed[i] = magnitude;
            attributes.addModifier(effect.handle(), modifier.attribute().id(), modifier.op(), magnitude);
        }
        effect.setInstalledMagnitudes(installed);
    }

    /**
     * Works out what each row comes to for one stack, and whether it qualifies at all — Unreal's
     * {@code CalculateModifierMagnitudes}. Afresh at every install; a client's copy
     * keeps the authority's numbers, which it has no way to work out for itself (no source snapshot, no
     * set-by-caller values, not the same tags).
     */
    private void evaluate(ActiveEffect effect) {
        if (effect.isMirror()) {
            return;
        }
        EffectSpec spec = effect.spec();
        List<EffectModifier> modifiers = effect.def().modifiers();
        float[] single = new float[modifiers.size()];
        for (int i = 0; i < modifiers.size(); i++) {
            EffectModifier modifier = modifiers.get(i);
            single[i] = modifier.qualifies(sourceTags(spec), target.ownedTags())
                    ? spec.magnitudeOf(modifier, target.attributes())
                    : Float.NaN;
        }
        effect.setEvaluatedMagnitudes(single);
    }

    private void removeModifiers(ActiveEffect effect) {
        target.attributes().removeSource(effect.handle());
        effect.setInstalledMagnitudes(null);
    }

    /**
     * Re-reads a live capture and reinstalls the modifiers if the answer moved — what a capture with
     * {@code snapshot = false} means: read it again while the effect is on the body. Asked each tick of the effects
     * that say they re-read ({@link EffectDef#readsLiveAttributes()}); reinstalling only on a change keeps a live effect
     * from marking its attributes dirty every tick, which this layer would turn into a packet.
     *
     * @return whether anything was reinstalled — the caller announces it
     */
    private boolean refreshLiveModifiers(ActiveEffect effect) {
        float[] installed = effect.installedMagnitudes();
        if (installed == null) {
            return false; // inhibited, periodic, or never installed: nothing to keep in step
        }
        AttributeContainer attributes = target.attributes();
        EffectSpec spec = effect.spec();
        List<EffectModifier> modifiers = effect.def().modifiers();
        for (int i = 0; i < modifiers.size() && i < installed.length; i++) {
            EffectModifier modifier = modifiers.get(i);
            float now = modifier.qualifies(sourceTags(spec), target.ownedTags())
                    ? scaledByStacks(
                            effect.def(), spec.magnitudeOf(modifier, attributes), modifier.op(), effect.stacks())
                    : Float.NaN;
            if (Float.compare(now, installed[i]) != 0) {
                // all of this effect's modifiers out and back, not just the one that moved: a source's modifiers
                // are held by source id, not per row
                reinstallModifiers(effect);
                return true;
            }
        }
        return false;
    }

    @Nullable
    private GameplayTagContainer sourceTags(EffectSpec spec) {
        // The applier's tags as they were when the spec was made — Unreal's CapturedSourceTags, a copy rather than a
        // reference, because an active effect outlives the frame it was applied in and another body's live tags may
        // be gone by then. A spec an ability system made has them (EffectSpec.captureSourceTags).
        //
        // One that nobody captured for — a test's, a spec made by hand — counts the receiver's tags when it has an
        // applier at all, which is the case a self-applied buff is.
        //
        // What the spec says about ITSELF does count, always: Unreal aggregates the spec's tags into the source's
        // (CapturedSourceTags.GetSpecTags), which is how an attack's own tags — attack.heavy — reach a formula
        // (FGameplayEffectCustomExecutionParameters). And a modifier's tag requirement here, which is not Unreal's for
        // an instant or periodic one: it asks the applier's actor tags alone (ExecuteActiveEffectsFrom,
        // PredictivelyExecuteEffectSpec). Doc 33 §32.2 — the user's to rule on before it is changed either way. (The
        // lasting rows' target half is ruled: they follow the target's tags, requalify.)
        if (spec.hasCapturedSourceTags()) {
            return spec.aggregatedSourceTags();
        }
        var own = spec.source() == null ? null : target.ownedTags();
        var specTags = spec.specTags();
        if (specTags.isEmpty()) {
            return own;
        }
        var all = new GameplayTagContainer();
        all.addAll(own);
        all.addAll(specTags);
        return all;
    }

    /**
     * One execution — an instant effect, or one tick of a periodic one.
     *
     * <p>Against the base values and with the instant arithmetic, not the aggregation formula: see
     * {@link EffectApplication#applyToBase}. A periodic tick is an instant application that repeats, so a
     * damage-over-time takes health permanently.
     */
    private Executed execute(EffectSpec spec, int stacks) {
        Executed done = new Executed();
        AttributeContainer attributes = target.attributes();
        for (EffectModifier modifier : spec.def().modifiers()) {
            String id = modifier.attribute().id();
            if (!attributes.has(id)) {
                continue;
            }
            if (!modifier.qualifies(sourceTags(spec), target.ownedTags())) {
                continue;
            }
            float magnitude = scaledByStacks(spec.def(), spec.magnitudeOf(modifier, attributes), modifier.op(), stacks);
            // Through the target, not straight into the container — see EffectComponent.EffectTarget#writeBase:
            // for es:health on a LivingEntity the container is a view of Minecraft's health bar. Still not
            // target.damage(): a plain "−1 health" modifier is not a damage event (no attacker, no red flash, no
            // aggro). Damage is the meta-attribute path (doc 33 §17.4).
            writeBase(spec, id, EffectApplication.applyToBase(attributes.base(id), modifier.op(), magnitude), true);
            done.wrote(id, magnitude);
        }
        runExecutions(spec, stacks, done);
        // After both, and once: the modifiers and the executions may each have written a meta attribute, and their
        // sum is the change to health — handed to the target (EffectComponent.EffectTarget#damage), as Minecraft owns
        // a LivingEntity's health.
        MetaSink sink = metaSink;
        AttributeSets.consumeMeta(
                attributes,
                amount -> {
                    if (!(sink == null ? target.damage(amount, spec) : sink.damage(amount, spec))) {
                        done.refused(AttributeSets.DAMAGE);
                    }
                },
                amount -> {
                    if (sink == null) {
                        target.heal(amount, spec);
                    } else {
                        sink.heal(amount, spec);
                    }
                });
        return done;
    }

    /**
     * One execution's write to a base value, with the spec it came from the current mod callback while it happens —
     * Unreal's {@code ApplyModToAttribute} setting {@code CurrentModcallbackData}.
     * A modifier's goes through the target ({@code throughTarget}), an execution's straight into the container.
     */
    private void writeBase(EffectSpec spec, String id, float value, boolean throughTarget) {
        ModCallback outer = modCallback;
        modCallback = new ModCallback(spec, id);
        try {
            if (throughTarget) {
                target.writeBase(id, value);
            } else {
                target.attributes().setBase(id, value);
            }
        } finally {
            modCallback = outer;
        }
    }

    /**
     * The execution writing an attribute right now — Unreal's {@code FGameplayEffectModCallbackData}, handed to an
     * attribute's change delegate as {@code GEModData} (in {@code InternalUpdateNumericalAttribute}): the spec, and the
     * attribute it is writing. Null while no execution writes — a duration effect's modifier coming or going, a clamp,
     * a write from code — as Unreal's is.
     *
     * <p>Only for the attribute it names. Unreal's is consumed by the attribute update that follows the write — the
     * written attribute's — but cleared only after that update's broadcast, so a listener's own write to another
     * attribute inside the broadcast still sees it there; here it does not.
     */
    @Nullable
    public ModCallback currentModCallback(String attribute) {
        ModCallback now = modCallback;
        return now != null && now.attribute().equals(attribute) ? now : null;
    }

    /** See {@link #currentModCallback}. */
    public record ModCallback(EffectSpec spec, String attribute) {}

    @Nullable
    private ModCallback modCallback;

    /**
     * The executions, after the modifiers — Unreal's order in {@code ExecuteActiveEffectsFrom}: an execution reads the
     * attributes the modifiers have already moved, which is what makes "set armour to 0, then compute damage" one
     * effect.
     */
    private void runExecutions(EffectSpec spec, int stacks, Executed done) {
        AttributeContainer attributes = target.attributes();
        GameplayTagContainer sourceTags = sourceTags(spec);
        for (ExecutionDef def : spec.def().executions()) {
            if (def.isEmpty()) {
                continue;
            }
            // true when there is no calculation at all — Unreal's default: a calculation-less row is an unconditional
            // "and also apply these"
            boolean triggerConditional = true;
            if (def.hasCalculation()) {
                ExecutionContext context = ExecutionContext.build(
                        def, spec, spec.source(), attributes, sourceTags, target.ownedTags(), stacks);
                ExecutionOutput output = new ExecutionOutput();
                if (!Executions.run(def.calculation(), context, output, spec.calculationLibrary())) {
                    // nothing registered under that name: it has already said so, and a row whose
                    // calculation is missing must not fire the effects it would have gated
                    continue;
                }
                triggerConditional = output.shouldTriggerConditionalEffects();
                done.cuesHandledManually |= output.areGameplayCuesHandledManually();
                // on before its numbers are written, so whoever hears them hears what the formula said they were, a
                // later row's formula among them; the execution's alone, gone when the window apply or executePeriod
                // opened around it closes
                boolean marked = false;
                for (GameplayTag tag : output.assetTags()) {
                    marked |= spec.markExecution(tag);
                }
                if (marked) {
                    sourceTags = sourceTags(spec);
                }
                boolean scale = !output.isStackCountHandledManually();
                for (ExecutionOutput.Modifier emitted : output.modifiers()) {
                    String id = emitted.attribute().id();
                    if (id.isEmpty() || !attributes.has(id)) {
                        continue;
                    }
                    float magnitude = scale ? stacked(emitted.magnitude(), emitted.op(), stacks) : emitted.magnitude();
                    writeBase(
                            spec,
                            id,
                            EffectApplication.applyToBase(attributes.base(id), emitted.op(), magnitude),
                            false);
                    done.wrote(id, magnitude);
                }
            }
            if (triggerConditional) {
                GameplayTagContainer applier = applierTags(spec);
                for (ConditionalEffect conditional : def.conditionalEffects()) {
                    if (conditional.canApply(applier)) {
                        applyByRef(conditional.effect(), spec, false);
                    }
                }
            }
        }
    }

    /**
     * The applier's own tags — what a conditional effect's Required Source Tags are asked of: Unreal's
     * {@code CanApply(SpecToUse.CapturedSourceTags.GetActorTags(), ...)} in {@code ExecuteActiveEffectsFrom}, not what
     * the spec says about itself. "Ignite if the caster is enraged" is about the caster.
     */
    @Nullable
    private GameplayTagContainer applierTags(EffectSpec spec) {
        if (spec.hasCapturedSourceTags()) {
            return spec.capturedSourceTags();
        }
        // nobody captured for it — a test's, a spec made by hand: the receiver's own, when there is an applier at all,
        // which is the case a self-applied buff is (see sourceTags)
        return spec.source() == null ? null : target.ownedTags();
    }

    /**
     * A modifier's magnitude, scaled by the stack count only when the effect asks for it — Unreal's
     * {@code bFactorInStackCount}, read in {@code GetModifierMagnitude}.
     *
     * <p>Modifiers only: an execution's emitted rows go through {@link #stacked} directly, gated by the execution's own
     * {@code isStackCountHandledManually}, so a formula that did its own arithmetic with the count is not scaled twice.
     */
    private static float scaledByStacks(EffectDef def, float magnitude, ModOp op, int stacks) {
        return def != null && !def.factorInStackCount() ? magnitude : stacked(magnitude, op, stacks);
    }

    /**
     * A magnitude scaled by stack count — Unreal's {@code ComputeStackedModifierMagnitude}:
     * {@code bias + (magnitude − bias) × stacks}, except
     * {@link ModOp#MULTIPLY_COMPOUND}, which is raised to the count, and {@link ModOp#OVERRIDE}, which ignores it.
     */
    static float stacked(float magnitude, ModOp op, int stacks) {
        if (op == ModOp.OVERRIDE || stacks == 1) {
            return magnitude;
        }
        int count = Math.max(0, stacks);
        float bias = op.bias();
        float single = magnitude - bias;
        return bias + (op == ModOp.MULTIPLY_COMPOUND ? (float) Math.pow(single, count) : single * count);
    }
}
