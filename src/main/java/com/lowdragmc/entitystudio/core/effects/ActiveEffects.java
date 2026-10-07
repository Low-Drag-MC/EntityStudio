package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * <b>Every effect on one body, and everything that happens to them</b> — Unreal's
 * {@code FActiveGameplayEffectsContainer}.
 *
 * <p>The whole of the effect layer's behaviour lives here: applying, refusing, stacking, ticking,
 * inhibiting, expiring and removing. It is deliberately one class, because those are not separable —
 * every one of them has to agree about what "the same effect" means, and splitting them would mean
 * that definition existing in six places.
 *
 * <h2>The order of an application, which is the specification</h2>
 * <ol>
 *   <li><b>Immunity</b> — anything already on the body may turn this away.</li>
 *   <li><b>canApply</b> — every component may refuse. Chance-to-apply is rolled here.</li>
 *   <li><b>Instant?</b> Execute against the <b>base</b> values, then step 6. There is no active entry:
 *       an instant effect has no existence after the moment it lands.</li>
 *   <li><b>Stacking</b> — is this "the same effect" as one already here? If so, ask the overflow when it would take
 *       the stack past its limit, add a stack, take the application that landed and apply the three stack
 *       policies, rather than making a second entry.</li>
 *   <li><b>Add</b> — components' {@code onAdded}; any of them returning false makes it
 *       <b>inhibited</b> rather than removed. Modifiers go into the aggregators unless it is.</li>
 *   <li><b>OnApplied</b> — every component, in the order the effect lists them, Additional Effects among them: for
 *       an instant effect, a lasting one and a stack alike, and never for one that was refused.</li>
 * </ol>
 *
 * <p>⚠️⚠️ <b>Modifiers are keyed by handle.</b> Every modifier this effect puts into the target's
 * aggregators is owned by its handle, so removing the effect removes exactly its own — not another
 * effect's identical-looking one. It is the same rule the aggregator itself follows and the reason
 * both are keyed rather than matched.
 */
public final class ActiveEffects {

    /** One game tick — what {@link #setClock the clock} counts. */
    private static final float TICK_SECONDS = 1f / 20f;

    private final EffectComponent.EffectTarget target;
    private final List<ActiveEffect> active = new ArrayList<>(0);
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
     * Seconds until {@code effect} runs out — Unreal's {@code GetTimeRemaining} ({@code GameplayEffect.h:1372-1376});
     * -1 for one that never does. A client's copy counts from the stamp the authority started the clock at
     * ({@code RecomputeStartWorldTime}, {@code GameplayEffect.cpp:2952-2955}).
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
     * <b>Where a meta attribute goes instead of into the body</b> — see {@link #applyInto}.
     *
     * <p>The reason this exists at all is the reason meta attributes exist at all: "how much damage"
     * and "what damage does to this body" are two decisions, and once they are, the second one can
     * have a second answer.
     */
    public interface MetaSink {
        void damage(float amount, EffectSpec spec);

        void heal(float amount, EffectSpec spec);
    }

    /**
     * Applies an effect whose damage and healing go to {@code sink} rather than to the body.
     *
     * <p>⚠️⚠️⚠️ <b>This is what lets Minecraft's own damage sequence be taken over.</b> Vanilla is
     * already <i>inside</i> a {@code hurt()} when it asks us what the hit is worth; applying an
     * effect normally would run our answer back through {@code hurt()} and recurse forever. With a
     * sink the effect does everything else it would have done — its conditional effects, the tags it
     * grants, the cues it will fire — and only the last step, the one that moves health, is handed
     * to the caller instead.
     *
     * <p>⚠️ The sink is in force for the <b>whole</b> application, including any effect this one
     * brings with it. That is deliberate: a conditional "and also burn them" that deals damage is
     * part of the same hit, and belongs in the same number.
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
     * <b>What happens to any effect on this body</b> — the container's half of the ability system's effect delegates
     * ({@code AbilitySystemComponent.h:517-530}), told by whoever owns it. What happens to one effect is on that
     * effect ({@link ActiveEffect#events()}).
     *
     * <p>⚠️ Each is told where Unreal tells it, on the copies Unreal tells it on: an application only where it is
     * made — the authority, or a client predicting it — never for a client's copy of the authority's; the rest on every
     * copy that holds the effect.
     */
    public interface Listener {

        /**
         * An application went through — Unreal's {@code OnGameplayEffectAppliedDelegateToSelf}
         * ({@code AbilitySystemComponent.cpp:1170}): an instant one, a new effect, or a stack onto one already here;
         * after what it brought with it. Not a periodic execution, and never a client's copy.
         *
         * @param handle the active effect's handle, or {@code 0} for an instant one — which Unreal's invalid
         *               {@code InstantExecutedHandle} is
         */
        default void applied(EffectSpec spec, int handle) {
        }

        /**
         * An effect's tags and modifiers went on — Unreal's {@code OnActiveGameplayEffectAddedDelegateToSelf}
         * ({@code GameplayEffect.cpp:4740}): a new effect that is awake, and <b>every time one wakes</b>; not a stack,
         * and not an effect that arrives dormant. On a client's copy too.
         */
        default void added(ActiveEffect effect) {
        }

        /** One periodic execution — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnSelf} ({@code :4788}). */
        default void periodicExecuted(ActiveEffect effect) {
        }

        /** An effect came off — Unreal's {@code OnAnyGameplayEffectRemovedDelegate} ({@code :4946}). */
        default void removed(ActiveEffect effect, EffectRemovalInfo info) {
        }

        /**
         * An immunity on this body turned an application away — Unreal's {@code OnImmunityBlockGameplayEffectDelegate}
         * ({@code ImmunityGameplayEffectComponent.cpp:61-69}).
         */
        default void immunityBlocked(EffectSpec blocked, ActiveEffect immunity) {
        }

        /**
         * One event for the effect's cues — Unreal's {@code InvokeGameplayCueEvent(Spec, Event)}
         * ({@code AbilitySystemComponent.cpp:1442-1491}), told once per event: the listener plays each of
         * {@link EffectDef#cues()} once. Only for an effect that has cues.
         *
         * <p>Where Unreal invokes it: going on and waking ({@link GameplayCueEvent#ON_ACTIVE} then
         * {@link GameplayCueEvent#WHILE_ACTIVE}), coming off and going to sleep ({@link GameplayCueEvent#REMOVED}),
         * an instant effect and each periodic tick ({@link GameplayCueEvent#EXECUTED}, when
         * {@link EffectDef#requireModifierSuccessToTriggerCues()} lets it through), a stack landing on one already
         * here (the first two again, unless {@link EffectDef#suppressStackingCues()}). A client's copy hears its own
         * going on and coming off — when it arrived new, and after the rest of its list ({@link #flushMirrorCues}).
         *
         * @param modified what this application or execution did to each attribute, by id — a cue's raw magnitude
         * @param sent     ⚠️ whether this is one the copies cannot see for themselves — an execution, a stack landing
         *                 again — which Unreal's authority multicasts ({@code AbilitySystemComponent.cpp:1127-1143},
         *                 {@code GameplayEffect.cpp:3349-3354}); the rest every copy derives from the effect list
         */
        default void gameplayCue(EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
        }
    }

    private static final Listener NO_LISTENER = new Listener() {
    };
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
     * key ({@code AbilitySystemComponent.cpp:1016-1116}): a periodic effect is not predicted at all; an instant one is
     * held as if it lasted for ever — its modifiers in the aggregators, nothing executed — so the number moves now
     * and the server's answer replaces it; and {@code sink} hears of every entry made and every stack added. What
     * the application brings along, its additional effects, is predicted with it, as Unreal's is.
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
     * Takes back the stacks a prediction put on {@code effect} — Unreal's {@code OnPredictiveGameplayEffectStackCaughtUp}
     * ({@code GameplayEffect.cpp:3593-3614}): a copy goes back to the count the authority last sent, which already
     * holds the stack if the server agreed; anything else loses what was added.
     *
     * <p>⚠️ A copy's <b>clock</b> goes back too: the prediction restarted or lengthened it, and a server that did not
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
        EffectDef def = spec.def();
        if (predicting != null && def.isPeriodic()) {
            return -1;   // "Don't allow prediction of periodic effects" (AbilitySystemComponent.cpp:1021-1033)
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
        // what the receiver held before any of this effect's own tags went on (GameplayEffect.cpp:4382)
        spec.captureTargetTags(target.ownedTags());

        // ⚠️ A predicted instant effect is not executed: it is held as an entry that lasts until the key resolves
        // (Unreal's bTreatAsInfiniteDuration), so the number moves now and the server's answer replaces it
        if (def.duration() == EffectDuration.INSTANT && predicting == null) {
            // ⚠️ The spec's count, not one: an instant effect applied at three stacks is three times
            // the modifier, which is what Unreal's execution does too — both of its execute paths
            // read GetModifierMagnitude(idx), and that factors the stack count in.
            executeAndCue(spec, spec.stacks());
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
        // ⚠️ A first application worth more stacks than the effect may hold overflows too — Unreal 5.8's
        // HandleOverflowingStacksAlways (GameplayEffect.cpp:79-90, :4356-4364). Not Unreal's call on EVERY first
        // application, which fires the overflow effects on the first hit and refuses a first Deny + Clear outright.
        if (def.stacking() != Stacking.Type.NONE && def.stackLimit() > 0 && spec.stacks() > def.stackLimit()) {
            applyOverflow(spec);
            if (def.denyOverflowApplication() && def.clearStackOnOverflow()) {
                return -1;   // short of the limit Unreal applies what fits — unless the stack is to burst (:3704-3730)
            }
            // ⚠️ What the overflow set off may have put this same effect on. Unreal's entry exists before its overflow
            // is asked (:4310-4364), so an application nested in the overflow stacks onto it; this one lands on what
            // the nested one made the same way, its overflow asked already — not as a second entry beside it
            existing = findStack(def, sourceId);
            if (existing != null) {
                return landOnStack(existing, spec, false);
            }
        }

        float duration = lastingOf(spec);
        float period = spec.periodSeconds(target.attributes());
        // ⚠️ A spec of its own, as Unreal's FActiveGameplayEffect holds: what the caller does with theirs afterwards
        // — Add Granted Tag, a second application — is not what this effect is made of
        ActiveEffect effect = new ActiveEffect(nextHandle++, spec.copy(), sourceId, duration, period);
        effect.restartDuration(duration, clock.getAsLong());
        // ⚠️ Clamped on the FIRST application too, not only when stacking onto an existing one
        // (Unreal: GameplayEffect.cpp:4369). Four stacks of a three-stack effect has to be three
        // however it arrived, or a single application could put a body past a limit that every
        // later application respects.
        effect.setStacks(capStacks(def, spec.stacks()));
        effect.setPredicted(predicting != null);
        // ⚠️⚠️ A predicted instant effect plays its execution and nothing else: Unreal holds it with OnActive and
        // WhileActive off (GameplayEffect.cpp:4555-4557) — and then plays Removed when the key takes it back, for a
        // cue that never went on (:4852-4866). That last is not copied.
        effect.setCueless(predicting != null && def.duration() == EffectDuration.INSTANT);
        active.add(effect);
        if (predicting != null) {
            predicting.added(effect);
        }

        // ⚠️ Every component is asked, not just until one says no — each has its say, and none of them holds anything
        // yet: what a component holds for the effect's awake life goes on when it is told the effect is awake
        boolean allowed = true;
        for (EffectComponent component : def.components()) {
            allowed &= component.onAdded(target, effect);
        }
        if (allowed) {
            wake(effect, true);
            // the execution a predicted instant effect stands in for — Unreal's bTreatAsInfiniteDuration branch
            // (AbilitySystemComponent.cpp:1148-1156), ungated: nothing executed to gate it on
            if (effect.isCueless() && !effect.isRemoved()) {
                cue(effect.spec(), GameplayCueEvent.EXECUTED, modifiedBy(effect), true);
            }
            // ⚠️ Not for one that came off while it went on: Unreal's runs next tick, against a handle that by then
            // names nothing (GameplayEffect.cpp:4500-4503, :3376-3381) — a poison cured as it lands does not bite.
            // And a period's own execution, told as every later one is: Unreal's is ExecutePeriodicEffect
            if (!effect.isRemoved() && def.isPeriodic() && def.executeOnApplication()) {
                executePeriod(effect);
            }
        } else {
            // ⚠️⚠️ Arrived dormant, and nothing is told: Unreal's goes from inhibited to inhibited
            // (AbilitySystemComponent.cpp:362-405). It used to tell the components it had gone to sleep — after their
            // onAdded had already granted a tag, which they then had to take back.
            effect.setInhibited(true);
            // nothing is installed, but a client's copy may decide otherwise and needs the numbers
            evaluate(effect);
        }
        // the effect's own spec — Unreal's OurCopyOfSpec (AbilitySystemComponent.cpp:1087)
        onApplied(effect.spec());
        listener.applied(effect.spec(), effect.handle());
        return effect.handle();
    }

    /**
     * A stack landing, and what follows it — the rest of Unreal's {@code ApplyGameplayEffectSpecToSelf} once its
     * container answered with an effect it found ({@code AbilitySystemComponent.cpp:1080-1170}): the cues again, the
     * components' {@code OnApplied}, and the body told.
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
        // played or told — Unreal returns before its re-trigger and OnApplied (AbilitySystemComponent.cpp:1080-1084)
        if (handle < 0) {
            return -1;
        }
        // what the stack is made of now — Unreal's OurCopyOfSpec, the effect's own spec with the count it has now
        // (:1087). A client's prediction does not swap its own (see land), so it is told the application that landed,
        // at the count it made — what Unreal's swapped spec would say
        EffectSpec landed = predicting != null ? spec.copy().withStacks(existing.stacks()) : existing.spec();
        // the cues again, as the stack lands — Unreal's re-trigger (:1123-1143): the copies have no way to see it, so
        // it is sent. Not for one that came off as it landed: its Removed has played, and a While Active after it would
        // have nothing to end it
        if (!existing.isRemoved() && !def.suppressStackingCues() && !existing.isInhibited() && !existing.isCueless()
                && existing.stacks() >= spec.stacks()) {
            Map<String, Float> modified = modifiedBy(existing);
            cue(landed, GameplayCueEvent.ON_ACTIVE, modified, true);
            cue(landed, GameplayCueEvent.WHILE_ACTIVE, modified, true);
        }
        // ⚠️ A stack that landed is an application that landed, even one that came off as it did: Unreal runs OnApplied
        // and tells the body for it as for a first one (:1165-1176)
        onApplied(landed);
        listener.applied(landed, handle);
        return handle;
    }

    /**
     * Every component told the application landed, in the order the effect lists them — Unreal's
     * {@code UGameplayEffect::OnApplied} ({@code AbilitySystemComponent.cpp:1165}): for an instant one, a lasting one
     * and a stack alike, and <b>never for one that was refused</b> — a denied sixth hit cancels nobody's ability and
     * cures nothing. Additional Effects' on-application list is this moment's too
     * ({@code AdditionalEffectsGameplayEffectComponent.cpp:24-79}): each whose required source tags the applier holds,
     * made afresh from the application's context and level, or from the application itself when the component says so
     * (see {@link #applyByRef}).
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
                continue;   // a dormant immunity does not protect, nor one that is on its way off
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
     * ({@code GameplayEffect.cpp:4663-4664}, {@code :4971-4972}) — to what it should hold: every one its application
     * grants while it is on and awake ({@code hold}), none otherwise.
     *
     * <p>⚠️⚠️ Held: one tag at a time, written down before the body hears it, and both sides asked again after — the body
     * hearing a tag can stack this same effect with an application that grants others ({@link #adopt}), and that swap
     * has to see what is held now, not what was when this began. Done by the list, a swap nested in it took off a tag
     * this had not put on yet — and then this put it on, held by nobody, for good.
     *
     * <p>All of them let go of — the effect coming off or going to sleep — they come off together, as Unreal's
     * {@code UpdateTagMap(DynamicGrantedTags, -1)} ({@code GameplayEffect.cpp:4972}): written down as gone first, and the
     * body hears once all are off ({@link EffectComponent.EffectTarget#removeTags}).
     */
    private void holdDynamicTags(ActiveEffect effect, boolean hold) {
        var held = effect.heldDynamicTags();
        if (!hold) {
            if (!held.isEmpty()) {
                var letGo = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
                for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : held) {
                    letGo.add(tag);
                }
                for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : letGo) {
                    held.remove(tag);
                }
                target.removeTags(letGo);
            }
            return;
        }
        while (true) {
            com.lowdragmc.entitystudio.core.tags.GameplayTag change = null;
            boolean add = false;
            for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : effect.spec().dynamicGrantedTags()) {
                if (!held.hasTagExact(tag)) {
                    change = tag;
                    add = true;
                    break;
                }
            }
            if (change == null) {
                for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : held) {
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
     * ({@code UpdateTagMap(Cue.GameplayCueTags, ±1)}, {@code GameplayEffect.cpp:4724}, {@code :5038}): the body holds
     * {@code GameplayCue.Poison} while the poison is on it, which is what lets a looping notify keep going when one of
     * two effects that play it comes off.
     */
    private void grantCueTags(ActiveEffect effect, boolean grant) {
        if (effect.isCueless()) {
            return;
        }
        for (EffectCue cue : effect.def().cues()) {
            if (!grant) {
                target.removeCueTags(cue.tags());   // a cue's tags together, as they come off (GameplayEffect.cpp:5040)
                continue;
            }
            for (com.lowdragmc.entitystudio.core.tags.GameplayTag tag : cue.tags()) {
                target.addCueTag(tag);
            }
        }
    }

    private void cue(EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
        if (!spec.def().cues().isEmpty()) {
            listener.gameplayCue(spec, event, modified, sent);
        }
    }

    /**
     * One of an active effect's own: what every copy sees for itself. Nothing for a predicted instant effect, or for a
     * prediction the authority's copy has taken over — the cue goes on under that copy, and comes off with it (Unreal's
     * {@code HasReceivedEffectWithPredictedKey}, {@code GameplayEffect.cpp:4852-4866}).
     */
    private void cue(ActiveEffect effect, GameplayCueEvent event, Map<String, Float> modified) {
        if (!effect.isCueless() && !effect.cuesHandedOver()) {
            cue(effect.spec(), event, modified, false);
        }
    }

    private void cueCameOff(ActiveEffect effect) {
        cue(effect, GameplayCueEvent.REMOVED, modifiedBy(effect));
    }

    /**
     * What a lasting effect does to each attribute, for one stack — what Unreal builds its {@code ModifiedAttributes}
     * from for a cue ({@code GameplayEffect.cpp:4390-4421}).
     */
    private static Map<String, Float> modifiedBy(ActiveEffect effect) {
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
     * One execution, and its cues — Unreal's gate ({@code GameplayEffect.cpp:3331-3357}): played when the effect has
     * nothing to execute, or does not ask for success, or something it did landed; never when a calculation played them
     * itself.
     *
     * <p>⚠️ After the effects its executions brought along, where Unreal plays them just before: those go on inside the
     * execution here, ahead of the damage they belong with ({@link #runExecutions}).
     */
    private void executeAndCue(EffectSpec spec, int stacks) {
        Executed done = execute(spec, stacks);
        EffectDef def = spec.def();
        if (def.cues().isEmpty() || done.cuesHandledManually) {
            return;
        }
        boolean hasWork = !def.modifiers().isEmpty() || !def.executions().isEmpty();
        if (!hasWork || !def.requireModifierSuccessToTriggerCues() || done.landed) {
            cue(spec, GameplayCueEvent.EXECUTED, done.modified, true);
        }
    }

    /**
     * What one execution did, for its cues — Unreal's {@code ModifierSuccessfullyExecuted},
     * {@code GameplayCuesWereManuallyHandled} and the spec's {@code ModifiedAttributes} for that execution.
     */
    private static final class Executed {
        boolean landed;
        boolean cuesHandledManually;
        final Map<String, Float> modified = new HashMap<>(2);

        void wrote(String attribute, float magnitude) {
            landed = true;
            modified.merge(attribute, magnitude, Float::sum);
        }
    }

    // ---- telling what happened to one effect ----

    private void tellStacks(ActiveEffect effect, int before) {
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null && effect.stacks() != before) {
            events.onStackChanged.broadcast(new ActiveEffectEvents.StackChange(effect.handle(), effect.stacks(), before));
        }
    }

    private void tellTime(ActiveEffect effect) {
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null) {
            events.onTimeChanged.broadcast(new ActiveEffectEvents.TimeChange(effect.handle(), effect.startTick(),
                    effect.durationSeconds()));
        }
    }

    /**
     * The active effect a second application would stack onto, or null.
     *
     * <p>⚠️ The same <b>definition</b>, not just the same name, as Unreal's search compares the effect class itself
     * ({@code GameplayEffect.cpp:3690}): an asset edited while its effect is on a body makes the next application an
     * effect of its own, rather than a stack that swaps the definition under what the old one granted. By value — a
     * definition read again from an unchanged file, or built again by the same Java, is the same definition.
     *
     * <p>⚠️ Not one on its way off ({@link ActiveEffect#comingOff}): an application in that moment — a "consume it and
     * start again" — is an effect of its own, as Unreal's is, not a stack that goes off with the one it landed on.
     */
    @Nullable
    private ActiveEffect findStack(EffectDef def, int sourceId) {
        for (ActiveEffect effect : active) {
            if (effect.comingOff() || !effect.def().id().equals(def.id())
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
     * {@code ApplyGameplayEffectSpec} ({@code GameplayEffect.cpp:4225-4290}).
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
        // ⚠️⚠️ Asked whenever this application would take the stack past its limit, not only when it already stands
        // there — Unreal 5.8's overflow behaviour (EActiveGameplayEffectOverflowBehavior::Current,
        // GameplayEffect.cpp:79-90 and :4236-4251): a hit worth two stacks onto a body one short of five overflows. An
        // application is worth one stack at least, so one onto a full stack always is.
        if (limit > 0 && before + spec.stacks() > limit) {
            if (askOverflow) {
                applyOverflow(spec);
                if (effect.comingOff()) {
                    return -1;   // what the overflow set off takes the stack off: there is nothing left to land on
                }
                // the stack bursts with it — never on a client's prediction, as Unreal does not let a client predict
                // this removal (:3721-3727)
                if (def.denyOverflowApplication() && def.clearStackOnOverflow()) {
                    if (target.hasAuthority()) {
                        remove(effect, true, false);
                    }
                    return -1;
                }
            }
            // short of the limit, what fits lands — Unreal's ApplyRemainingStacksWhenOverflow (:3708-3709)
            if (def.denyOverflowApplication() && before >= limit) {
                return -1;
            }
        }
        // ⚠️⚠️ From here the stack has landed, and nothing takes the effect off part-way — see whileGoingOn
        whileGoingOn(effect, () -> land(effect, spec, predicted, before));
        return effect.handle();
    }

    /**
     * Applies {@code spec}'s overflow effects — fired whether or not the application is then denied: "at five stacks it
     * detonates" has to happen on the sixth hit even if the sixth stack is refused. Each one linked to the application
     * that overflowed, as Unreal's is ({@code GameplayEffect.cpp:3711-3719}): its Set By Caller numbers are what the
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
     * <p>⚠️ Done at once, the rest went on regardless: modifiers installed under a handle nobody holds any more, there
     * for good, or tags released that were never taken. ⚠️ A deviation, for the reason {@link #wake} gives: Unreal undoes
     * an effect at once even inside its container's lock ({@code InternalOnActiveGameplayEffectRemoved},
     * {@code GameplayEffect.cpp:4868}) and only frees its slot later ({@code :4886-4890}) — its tag changes go on in one
     * batch, ours one at a time. Meanwhile the effect is {@linkplain ActiveEffect#comingOff on its way off}: nothing
     * stacks onto it and it shields nothing.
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
    }

    /**
     * Takes the effect's modifiers out and puts them back, worth what they are worth now — a count, a level, a live
     * capture that moved — unless it is asleep, when it holds none. ⚠️ With nothing able to take it off part-way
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
        // Unreal's GameplayEffect.cpp:4236 — existing + incoming, then clamped to the limit. An application worth three
        // stacks onto a body one short of the cap adds one, not three.
        effect.setStacks(capStacks(def, before + spec.stacks()));
        // ⚠️⚠️ The stack that landed is what the effect is made of from now on — its level, its Set By Caller numbers,
        // its context — as Unreal replaces the spec on every stack (:4280). A copy, as on first application: what the
        // caller does with theirs afterwards is not this effect.
        //
        // ⚠️ Not on a client's prediction: its copy is the authority's, which compares what crosses the wire to what it
        // was last sent — a spec swapped here would stick past a rejection. The authority's list brings the new one.
        if (!predicted) {
            adopt(effect, spec.copy());
        }

        // ⚠️ Told whenever the clock is started over or lengthened, as Unreal's OnDurationChange is — not "when its
        // numbers differ": started over within the same game tick, a refresh leaves the stamp as it was and still
        // gives the effect back its whole time
        boolean clockMoved = def.duration() == EffectDuration.HAS_DURATION;
        switch (def.stackDuration()) {
            case REFRESH_ON_SUCCESSFUL_APPLICATION -> effect.restartDuration(lastingOf(spec), clock.getAsLong());
            // what is left and what the stack brings, on a clock started over — Unreal's CarryOverDuration and its
            // rebased start (GameplayEffect.cpp:4268-4274, 4298-4301, 4444-4448) — held to the new application's Max
            // Duration, which may take time off as well
            case EXTEND_DURATION -> effect.restartDuration(
                    heldToMax(spec, timeRemaining(effect) + spec.durationSeconds(target.attributes())),
                    clock.getAsLong());
            case NEVER_REFRESH -> clockMoved = false;
        }
        if (def.stackPeriod() == Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION) {
            float period = spec.periodSeconds(target.attributes());
            effect.setUntilNextTick(period);
            effect.setPeriodSeconds(period);
            // ⚠️ A period started over starts as one does on application: Unreal sets the period's timer again and, for
            // an effect that executes on application, its first tick for the NEXT frame (:4494-4507) — owed, not run
            // here, so the stack's cues and the body's "applied" come first, and an execution that applies this same
            // effect again is one a tick rather than a recursion
            if (def.isPeriodic() && def.executeOnApplication()) {
                effect.setPeriodicExecutionOwed(true);
            }
        }
        // the stack count and the spec changed, so every modifier this effect owns is worth a different amount
        reinstallModifiers(effect);
        // the clock first, then the count — Unreal's OnDurationChange (GameplayEffect.cpp:4478) before its
        // OnStackCountChange (:4549-4552)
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
     * <p>⚠️⚠️ Diffed, not taken off and put back: every change to a body's tags is heard at once, so a tag that left
     * and came back would cancel an ability that runs while it is held, and start it again, on every stack. Unreal's
     * intent, which it leaves as a {@code @todo} ({@code GameplayEffect.cpp:4262-4266}: "we'll actually have to diff
     * them and cause a removal and add of only the ones that have changed") — see {@link #holdDynamicTags}, which is
     * also what keeps a swap that a tag here starts from tangling with this one.
     *
     * <p>⚠️ Nothing takes the effect off part-way ({@link #whileGoingOn}) — a half-swapped effect taken off would release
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
     * application lands ({@code GameplayEffect.cpp:4450-4472}).
     */
    private float lastingOf(EffectSpec spec) {
        return heldToMax(spec, spec.durationSeconds(target.attributes()));
    }

    /**
     * {@code seconds}, no longer than {@code spec}'s Max Duration when that says one. ⚠️ Never below a duration
     * {@link EffectSpec#setDuration} locked: Unreal's clamp writes the spec's duration, which a lock keeps
     * ({@code GameplayEffect.cpp:1928-1931}), and its expiry asks that duration again and waits the rest out
     * ({@code :5391, 5429-5432, 5476-5480}) — a locked duration outlasts a shorter Max Duration.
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
     * What a removal brings along — Unreal's {@code OnActiveGameplayEffectRemoved}
     * ({@code AdditionalEffectsGameplayEffectComponent.cpp:81-128}): first what comes on, by how it ended
     * ({@link EffectComponents.AdditionalEffects#onComplete}), each linked to the effect that came off (Unreal's
     * {@code InitializeFromLinkedSpec}, {@code :110-111}) so what a poison leaves behind reads its Set By Caller numbers;
     * then what its applications brought that goes with it.
     *
     * <p>⚠️ As Unreal's, "what goes with it" is every effect of that definition on this body, whoever applied it — a
     * query by definition ({@code :117-127}), not a list of what this one put on. What an application brings is
     * {@link #onApplied}'s.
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
     * {@code RemoveActiveEffects} with a query by definition ({@code GameplayEffect.cpp:5695-5712}), newest first.
     *
     * <p>⚠️ Off the list as it was, not the live one by index: a removal can set off another that takes an effect lower
     * down, and every index above it moves — one already taken a stack off would be come to again. Unreal holds the
     * list still with a scope lock for the same reason ({@code :5697-5698}).
     */
    private void removeDefinition(String ref, EffectSpec from, int stacks) {
        EffectDef def = definitionOf(ref, from);
        if (def != null) {
            removeMatching(EffectQuery.ofDefinition(def.id()), stacks);
        }
    }

    /**
     * ⚠️ An additional or overflow effect is applied <b>through the target</b>, which is what resolves
     * a reference — this class never looks an asset up, so that all of it stays testable without a
     * library.
     *
     * @param linked whether the new spec inherits from {@code from} as Unreal's linked spec does — see
     *               {@link EffectSpec#linkFrom}; otherwise it is made afresh from the context and the level, as
     *               Unreal's {@code FConditionalGameplayEffect::CreateSpec} is
     *               ({@code AdditionalEffectsGameplayEffectComponent.cpp:54}, {@code GameplayEffect.cpp:3317})
     */
    private void applyByRef(String ref, EffectSpec from, boolean linked) {
        EffectSpec derived = resolve(ref, from);
        if (derived != null) {
            if (linked) {
                derived.linkFrom(from);
            }
            apply(derived, from.context().instigatorId());
        }
    }

    /**
     * A reference one effect made, as a spec.
     *
     * <p>⚠️⚠️⚠️ <b>The applier's library first, this body's only as a fallback.</b> The reference was
     * typed into an asset that belongs to whoever is applying it, so that is where it lives; looking
     * it up here would make "who did I hit" decide whether the follow-up exists — a fire strike that
     * ignites another player and does nothing to a vanilla zombie, with no message either way. That
     * is the same mistake {@code Apply Effect} was already fixed for in M2; this path kept it until
     * an execution's conditional effect went missing in a game test.
     *
     * <p>The fallback is not dead weight: an effect the <b>receiver</b> applied to itself has no
     * other library, and a spec made by a test has none at all.
     */
    @Nullable
    private EffectSpec resolve(String ref, EffectSpec from) {
        EffectDef def = definitionOf(ref, from);
        if (def == null) {
            return null;
        }
        // ⚠️ The LIVE source, not the origin's snapshot: Unreal makes a conditional effect's spec
        // fresh from the context and the level ({@code FConditionalGameplayEffect::CreateSpec}), so
        // a live capture inside the follow-up is live. Handing it the frozen copy would freeze it
        // twice and make every follow-up read the world as it was at the original application.
        EffectSpec derived = new EffectSpec(def, from.level(), from.context(), from.liveSource())
                .fromLibrary(from.library(), from.calculationLibrary());
        // ⚠️ The applier's tags as it holds them now: Unreal captures them again, from the context's instigator, for every
        // spec it makes (Initialize → CaptureDataFromSource → RecaptureSourceActorTags, GameplayEffect.cpp:1686-1707,
        // 1838-1863) — the same thing in the frame the original lands in; not for an effect a removal brings long after,
        // whose applier may have come to hold what it did not. What the original captured only when this body cannot
        // look the applier up
        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer now = target.instigatorTags(from.context());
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
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("effect-ref-" + ref,
                    "[es] the effect '%s' names '%s', which is not an effect in the library",
                    from.def().id(), ref);
        }
        return def;
    }

    @Nullable
    private java.util.function.Function<String, EffectDef> resolver;

    /** How this container turns a reference into an effect — set by whoever owns it. */
    public void setResolver(@Nullable java.util.function.Function<String, EffectDef> resolver) {
        this.resolver = resolver;
    }

    // ---- the clock --------------------------------------------------------------------------

    /**
     * A tick.
     *
     * <p>Order matters and is Unreal's: inhibition is re-decided <b>before</b> anything is executed,
     * so an effect that has just become suspended does not get one last tick out of it; and removal
     * is decided before expiry, so "cured" beats "ran out" when both happen on the same tick.
     *
     * <p>⚠️ <b>The return value is not a nicety.</b> Our replication is announced rather than
     * diffed, and a periodic effect is the one thing in this class that moves a replicated number
     * without anybody calling a method on the component — so a tick that says nothing happened when
     * it executed something leaves every client's health frozen at the moment the poison landed,
     * with the server's copy falling away underneath it and no error anywhere.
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
                continue;   // something earlier in this tick removed it
            }
            EffectDef def = effect.def();
            var requirements = EffectComponents.first(def, EffectComponents.TargetTagRequirements.class);

            if (effect.isMirror()) {
                // ⚠️ A client's copy of the authority's effect: whether it is inhibited is the one thing
                // decided here (TargetTagRequirementsGameplayEffectComponent.cpp:74-95, 146-149). Removing
                // it by tags, its clocks and its ticks are the authority's — a client that ran them would
                // end a buff a moment before or after the server did.
                if (requirements != null && requirements.ongoingMet(target) == effect.isInhibited()) {
                    setInhibited(effect, !effect.isInhibited());
                    changed = true;
                }
                continue;
            }
            // removing by tags is the authority's, a client's predictions included
            // (TargetTagRequirementsGameplayEffectComponent.cpp:31, 137)
            if (requirements != null && target.hasAuthority() && requirements.shouldRemove(target)) {
                changed |= remove(effect, true, false);
                continue;
            }
            boolean woke = false;
            if (requirements != null) {
                boolean shouldBeInhibited = !requirements.ongoingMet(target);
                if (shouldBeInhibited != effect.isInhibited()) {
                    setInhibited(effect, shouldBeInhibited);
                    woke = !shouldBeInhibited;
                    changed = true;
                    if (effect.isRemoved()) {
                        continue;   // what its waking started took it off
                    }
                }
            }
            // ⚠️ An inhibited effect's clocks run on, as Unreal's timers do — inhibition touches neither
            // (GameplayEffect.cpp:4584-4590, 4765). It keeps its place, not its time: a ten-second buff
            // stunned for four has six left.

            // ⚠️ Before the periodic clock, because a live capture feeds a lasting modifier and a
            // periodic effect has none — see refreshLiveModifiers for why this is here at all.
            if (!effect.isInhibited() && def.readsLiveAttributes()) {
                changed |= refreshLiveModifiers(effect);
            }

            if (def.isPeriodic() && tickPeriod(effect, seconds, woke)) {
                changed = true;
            }
            if (effect.isRemoved()) {
                continue;   // a bite that killed, a cure it started
            }

            if (def.duration() == EffectDuration.HAS_DURATION) {
                effect.tickDown(seconds);
                if (effect.remainingSeconds() <= 0f) {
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
     * period timer does ({@code InternalExecutePeriodicGameplayEffect}, {@code GameplayEffect.cpp:4765}); on waking,
     * the effect's {@link PeriodInhibitionPolicy} says whether it starts over ({@code :4641-4656}).
     *
     * @return whether it executed, or the period it is replicated with moved
     */
    private boolean tickPeriod(ActiveEffect effect, float seconds, boolean woke) {
        EffectDef def = effect.def();
        float period = effect.spec().periodSeconds(target.attributes());
        boolean moved = Float.compare(period, effect.periodSeconds()) != 0;
        effect.setPeriodSeconds(period);
        // ⚠️⚠️⚠️ Said, and skipped — it used to be clamped to a millisecond, which turns
        // "the period evaluated to nothing" into about a thousand executions a second on a
        // body that was meant to be bitten once. A period only known at runtime (set by the
        // caller, read off an attribute) is exactly where that happens: an ability that
        // forgets one set-by-caller is an ordinary mistake, and the layer has to name it
        // rather than melt.
        if (period <= 0f) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("period-zero-" + def.id(),
                    "[es] '%s' declares a period that evaluated to %s, so it cannot tick — "
                            + "set it, or make the effect a plain lasting one", def.id(), period);
            effect.setPeriodicExecutionOwed(false);
            return moved;
        }
        // the first tick a stack's restarted period owes — see land. Skipped for an inhibited effect, as every
        // periodic execution is (Unreal's :4765)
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
        if (woke && def.periodInhibitionPolicy() != PeriodInhibitionPolicy.NEVER_RESET) {
            boolean now = def.periodInhibitionPolicy() == PeriodInhibitionPolicy.EXECUTE_AND_RESET_PERIOD;
            if (now) {
                executePeriod(effect);
            }
            effect.setUntilNextTick(period);
            return now || moved || owed;
        }
        boolean executed = moved || owed;
        effect.setUntilNextTick(effect.untilNextTick() - seconds);
        // ⚠️ A while rather than an if: a long frame must not silently swallow ticks, which
        // is what turns a damage-over-time into "less damage when the server is busy"
        while (effect.untilNextTick() <= 0f && !effect.isRemoved()) {
            if (!effect.isInhibited()) {
                executePeriod(effect);
                executed = true;
            }
            effect.setUntilNextTick(effect.untilNextTick() + period);
        }
        return executed;
    }

    private void executePeriod(ActiveEffect effect) {
        // what the receiver holds now, for this execution's requirements — Unreal captures them for each
        // (GameplayEffect.cpp:3226-3227)
        effect.spec().captureTargetTags(target.ownedTags());
        executeAndCue(effect.spec(), effect.stacks());
        for (EffectComponent component : effect.def().components()) {
            component.onExecuted(target, effect.spec());
        }
        listener.periodicExecuted(effect);
    }

    /**
     * Moves the stamp a client counts from to where this clock actually is. The clock runs by this body's ticks, and
     * a body that did not tick for a while (out of simulation distance) kept its time — a stamp left behind would
     * have every client count past it to zero, and stay there.
     *
     * <p>⚠️ Unreal's clock is a world timer and does not stop with the actor; ours does, and this keeps the copies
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
        // ⚠️ Not premature: it ran its course (GameplayEffect.cpp:5462, 5487)
        if (def.stacking() == Stacking.Type.NONE || effect.stacks() <= 1) {
            remove(effect, false, false);
            return;
        }
        // ⚠️ Started over on the duration it was given when its clock last started, as Unreal restarts on the duration
        // it stored then (:5417-5432, 5476-5480) — an extended one's extended length, held to its Max Duration
        switch (def.stackExpiration()) {
            case CLEAR_ENTIRE_STACK -> remove(effect, false, false);
            case REMOVE_SINGLE_STACK_AND_REFRESH_DURATION -> {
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
     * Takes an effect off before it ran out — Unreal's {@code RemoveActiveGameplayEffect}, a premature removal
     * ({@code GameplayEffect.cpp:4753}).
     *
     * @return true if there was one to take off
     */
    public boolean remove(int handle) {
        ActiveEffect effect = byHandle(handle);
        return effect != null && remove(effect, true, false);
    }

    /**
     * Takes {@code stacks} stacks off the effect with this handle — the whole effect when that is all it has or more, or
     * when {@code stacks} is 0 or less: Unreal's {@code RemoveActiveGameplayEffect(Handle, StacksToRemove)}
     * ({@code GameplayEffect.cpp:4834-4840}).
     *
     * @return true when the whole effect came off; a count only taken down is no removal, as Unreal's
     *         {@code InternalRemoveActiveGameplayEffect} says. ⚠️ Not what the ability system's says, which is whether
     *         there was one to take anything off ({@code :4751-4754})
     */
    public boolean remove(int handle, int stacks) {
        ActiveEffect effect = byHandle(handle);
        return effect != null && removeStacks(effect, stacks);
    }

    // ---- by query (Unreal's FGameplayEffectQuery) ----

    /**
     * Every effect on the body that answers {@code query} — awake or asleep, not one on its way off — in the order they
     * went on: Unreal's {@code GetActiveEffects} ({@code AbilitySystemComponent.cpp}). The empty query answers them all.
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
     * {@code RemoveActiveEffects(Query, StacksToRemove)} ({@code GameplayEffect.cpp:5695-5712}), newest first.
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
     * Sets an effect's level — Unreal's {@code SetActiveGameplayEffectLevel} ({@code GameplayEffect.cpp:3859-3876}):
     * what it is made of from now on is at that level, and its modifiers are worth what they are worth there.
     *
     * <p>⚠️ Its clock is left as it was. Unreal's {@code SetLevel} works the duration and period out again into the spec
     * ({@code :1902-1916}) while the timers set at application keep running on the old ones, so what it reports and when
     * it ends disagree; ours keeps both as they were (doc 33 §38.2).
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
     * out whatever the inhibition ({@code GameplayEffect.cpp:3870, 3883, 3898}) and a client's copy, deciding its own
     * sleep, installs what it is sent.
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
     * {@code GetGameplayEffectMagnitude} ({@code GameplayEffect.cpp:3833-3857}), which works out every row whatever its
     * tag requirements ({@code :2033-2046}). A copy of the server's has only the numbers it was sent, and a row that did
     * not qualify there was sent none. -1 when there is no such effect or modifier, or no number to give.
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
     * and its plural ({@code GameplayEffect.cpp:3878-3903}): its modifiers are worked out again with them.
     *
     * @return whether there was such an effect to change — never a copy of the server's, as {@link #setLevel}
     */
    public boolean setSetByCaller(int handle, Map<com.lowdragmc.entitystudio.core.tags.GameplayTag, Float> values) {
        ActiveEffect effect = byHandle(handle);
        if (effect == null || effect.isMirror() || effect.isRemoved()) {
            return false;
        }
        EffectSpec updated = effect.spec().copy();
        for (Map.Entry<com.lowdragmc.entitystudio.core.tags.GameplayTag, Float> value : values.entrySet()) {
            if (value.getKey() != null && value.getValue() != null) {
                updated.setByCaller(value.getKey(), value.getValue());
            }
        }
        adopt(effect, updated);
        reworkModifiers(effect);
        return true;
    }

    /**
     * ⚠️ A count taken down is not a removal: nothing a removal sets off — what comes on as it comes off, "removed" — is
     * set off, only what a changed count does (Unreal's {@code OnStackCountChange}, {@code GameplayEffect.cpp:3572-3591}):
     * its modifiers worth the new count, and the count's listeners told.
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
     * {@code InternalOnActiveGameplayEffectRemoved} ({@code GameplayEffect.cpp:4920-4947}): the tags and the
     * modifiers are gone by the time {@code OnEffectRemoved} and then {@code OnAnyGameplayEffectRemovedDelegate} are
     * told.
     */
    private boolean remove(ActiveEffect effect, boolean premature, boolean predictionRejected) {
        if (effect.isRemoved()) {
            return false;
        }
        if (effect.isGoingOn()) {
            return effect.askRemoval(premature, predictionRejected);   // once it is whole — see wake
        }
        if (effect.isMirror()) {
            return removeMirror(effect);   // a copy comes off as a copy: what removal brings is the authority's
        }
        if (!active.remove(effect)) {
            return false;
        }
        effect.markRemoved();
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
        // what a removal brings is the authority's to apply (AdditionalEffectsGameplayEffectComponent.cpp:15)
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

    /** Takes off every effect whose <b>asset tags</b> match — a cure, a dispel. */
    public int removeMatching(GameplayTagQuery query) {
        return removeMatching(query, null);
    }

    /**
     * Takes off every effect whose <b>asset tags</b> match — the effect's own and the ones its application added,
     * Unreal's {@code GetAllAssetTags}, what an effect query's {@code EffectTagQuery} is asked of
     * ({@code GameplayEffect.cpp:6133-6146}) — but none of {@code sparedId}'s.
     */
    public int removeMatching(GameplayTagQuery query, @Nullable String sparedId) {
        return query == null || query.isEmpty() ? 0 : removeMatching(EffectQuery.ofEffectTags(query), sparedId);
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
     * Holds a copy of an effect the authority holds — Unreal's {@code FActiveGameplayEffect::PostReplicatedAdd}
     * ({@code GameplayEffect.cpp:2804-2889}): a handle of this copy's own, inhibition decided here by the same
     * components, and the authority's numbers. Nothing is rolled, executed, stacked or brought along with it —
     * the authority did all of that, and its results arrive on their own.
     *
     * @param evaluated each modifier row for one stack; NaN for a row that does not qualify
     */
    public ActiveEffect addMirror(int replicationId, EffectSpec spec, int sourceId, int stacks, float durationSeconds,
                                  long startTick, float periodSeconds, float[] evaluated) {
        ActiveEffect effect = new ActiveEffect(nextHandle++, spec, sourceId, durationSeconds, periodSeconds);
        effect.setReplicationId(replicationId);
        effect.setStacks(stacks);
        effect.rememberReplicated(stacks, durationSeconds, startTick);
        effect.restartDuration(durationSeconds, startTick);
        effect.setEvaluatedMagnitudes(evaluated);
        // its cues wait for the rest of the list (flushMirrorCues): OnActive only for one that is new, and neither for
        // one this copy already plays as a prediction — Unreal's PostReplicatedAdd (GameplayEffect.cpp:2825-2862)
        boolean predictedHere = handOverPrediction(spec.def());
        boolean fresh = Math.abs(clock.getAsLong() - startTick) < FRESH_CUE_TICKS;
        effect.setPendingCues(!predictedHere && fresh, !predictedHere);
        active.add(effect);
        boolean allowed = true;
        for (EffectComponent component : spec.def().components()) {
            allowed &= component.onAdded(target, effect);
        }
        // Unreal's PostReplicatedAdd goes through the same add (GameplayEffect.cpp:2885)
        if (allowed) {
            wake(effect, false);
        } else {
            effect.setInhibited(true);
        }
        return effect;
    }

    /**
     * How new a copy has to be for this copy to have seen it go on — Unreal's {@code MAX_DELTA_TIME} of three seconds
     * ({@code GameplayEffect.cpp:2842}); older is a body that came into view with it on, and only hears it is on.
     */
    private static final long FRESH_CUE_TICKS = 60L;

    /**
     * Whether this copy holds a prediction of {@code def} whose cues the authority's copy now takes over — and if so,
     * marks it, so that its going takes nothing off.
     *
     * <p>⚠️ Matched by the effect, where Unreal matches the prediction key ({@code HasPredictedEffectWithPredictedKey},
     * {@code GameplayEffect.cpp:2826-2835}): a copy here does not carry the key it was predicted under.
     */
    private boolean handOverPrediction(EffectDef def) {
        for (ActiveEffect held : active) {
            if (held.isPredicted() && !held.isMirror() && !held.isRemoved() && !held.isCueless()
                    && !held.cuesHandedOver() && held.def().id().equals(def.id())) {
                held.handOverCues();
                return true;
            }
        }
        return false;
    }

    /**
     * Plays the cues of the copies the last list brought, now that all of it is in and each knows whether it is
     * inhibited — Unreal's {@code HandleDeferredGameplayCues} after {@code PostReplicatedReceive}
     * ({@code GameplayEffect.cpp:5271-5309}). Whoever reads the list calls it after.
     */
    public void flushMirrorCues() {
        for (ActiveEffect effect : List.copyOf(active)) {
            if (!effect.isMirror() || effect.isRemoved()
                    || !(effect.pendingOnActiveCue() || effect.pendingWhileActiveCue())) {
                continue;
            }
            boolean onActive = effect.pendingOnActiveCue();
            boolean whileActive = effect.pendingWhileActiveCue();
            effect.setPendingCues(false, false);
            if (effect.isInhibited()) {
                continue;   // its waking plays them, when it wakes
            }
            Map<String, Float> modified = modifiedBy(effect);
            if (onActive) {
                cue(effect.spec(), GameplayCueEvent.ON_ACTIVE, modified, false);
            }
            if (whileActive) {
                cue(effect.spec(), GameplayCueEvent.WHILE_ACTIVE, modified, false);
            }
        }
    }

    /**
     * Takes in what changed on the authority's copy — Unreal's {@code PostReplicatedChange}
     * ({@code GameplayEffect.cpp:2891-2940}): the clock, the stack count, the numbers. Whether it is inhibited
     * is not re-decided here.
     *
     * @return whether anything moved
     */
    public boolean updateMirror(ActiveEffect effect, int stacks, float durationSeconds, long startTick,
                                float periodSeconds, float[] evaluated) {
        boolean started = effect.startTick() != startTick
                || Float.compare(effect.durationSeconds(), durationSeconds) != 0;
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
        // what the copy saw move, as Unreal's PostReplicatedChange tells it (GameplayEffect.cpp:2891-2940)
        if (started) {
            tellTime(effect);
        }
        tellStacks(effect, before);
        return clock || numbers;
    }

    /**
     * Takes the authority's latest application for a copy — a stack that landed at another level, with other tags, from
     * another context. Unreal replicates the spec with the effect and a copy simply holds the new one
     * ({@code PostReplicatedChange}); <b>in place</b>, not removed and added again, which would play its cues as if it
     * had just gone on. The numbers that come with it are {@link #updateMirror}'s.
     */
    public void respecMirror(ActiveEffect effect, EffectSpec latest) {
        if (!effect.isMirror() || effect.isRemoved()) {
            return;
        }
        adopt(effect, latest);
    }

    /**
     * Lets go of a copy the authority no longer holds — Unreal's {@code PreReplicatedRemove}
     * ({@code GameplayEffect.cpp:2767-2802}): its modifiers and what its components hold come off, and nothing
     * it would do on the authority happens — no effects on removal.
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
        boolean awake = !effect.isInhibited();
        if (awake) {
            removeModifiers(effect);
            holdDynamicTags(effect, false);
            grantCueTags(effect, false);
        }
        for (EffectComponent component : effect.def().components()) {
            component.onRemoved(target, effect);
        }
        // Unreal's PreReplicatedRemove plays it for a copy that is awake (GameplayEffect.cpp:2799) — but not for one
        // whose cues were still waiting: it never played them
        boolean played = !(effect.pendingOnActiveCue() || effect.pendingWhileActiveCue());
        effect.setPendingCues(false, false);
        if (awake && played) {
            cueCameOff(effect);
        }
        // ⚠️ Never premature: the copy comes off when the authority's does and never learns why — Unreal's client
        // copy only calls it premature with a duration timer, which a client never sets (GameplayEffect.cpp:2767-2802)
        tellRemoved(effect, EffectRemovalInfo.of(effect, false, false));
        return true;
    }

    // ---- the two ways a modifier reaches an attribute ----------------------------------------

    /**
     * Puts it to sleep or wakes it — Unreal's {@code SetActiveGameplayEffectInhibit}
     * ({@code AbilitySystemComponent.cpp:362-405}), for an effect that is changing: its tags and modifiers come off or
     * go back, its components are told, and whoever listens to the effect hears the change.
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
            // asleep, its cues come off as if it had (AbilitySystemComponent.cpp:381-384) — unless a copy's had not
            // been played yet
            boolean played = !(effect.pendingOnActiveCue() || effect.pendingWhileActiveCue());
            effect.setPendingCues(false, false);
            if (played) {
                cueCameOff(effect);
            }
        } else {
            wake(effect, true);
        }
        // not for one its waking took off — Unreal tells only an effect that is not pending removal
        // (AbilitySystemComponent.cpp:392)
        ActiveEffectEvents events = effect.eventsIfAny();
        if (events != null && !effect.isRemoved()) {
            events.onInhibitionChanged.broadcast(new ActiveEffectEvents.InhibitionChange(effect.handle(), inhibited));
        }
    }

    /**
     * Its tags and modifiers go on — a new effect that arrives awake, a copy of one, one that wakes: Unreal's
     * {@code AddActiveGameplayEffectGrantedTagsAndModifiers} and then its {@code OnInhibitionChanged(false)}
     * ({@code GameplayEffect.cpp:4593-4741}, {@code AbilitySystemComponent.cpp:388-394}). The components are told it is
     * awake before the body's listener hears it was added, so what they grant — the effect's own tags among it — is on
     * by then; Unreal's ability grant comes a moment after that listener, ours a moment before.
     *
     * <p>⚠️⚠️ <b>Taken off while it goes on, it comes off once it is on</b> — a tag it grants starts a cure, the cure
     * takes it off. Unreal grants an effect's tags in one batch whose delegates run after every count moved
     * ({@code FGameplayTagCountContainer::UpdateTagCount}, {@code GameplayEffectTypes.h:1177-1198}), so its removal
     * undoes a whole effect; ours go on one component at a time, and undone part-way the effect released what it had
     * not taken yet — the count stays at none — and then took it for good. So the removal is held
     * ({@link ActiveEffect#askRemoval}) and done here, still inside the application: from outside it the effect went
     * on and came off. Inside, the cure's own graph reads it as still on until the application gets back here, where
     * Unreal's reads it gone at once.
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
        } finally {
            effect.setGoingOn(false);
        }
        // its cues, before the body hears it was added — Unreal's order (GameplayEffect.cpp:4709-4740)
        if (cues) {
            Map<String, Float> modified = modifiedBy(effect);
            cue(effect, GameplayCueEvent.ON_ACTIVE, modified);
            cue(effect, GameplayCueEvent.WHILE_ACTIVE, modified);
        }
        listener.added(effect);
        if (effect.removalAsked()) {
            remove(effect, effect.removalPremature(), effect.removalRejected());
        }
    }

    /**
     * ⚠️⚠️⚠️ <b>A periodic effect's modifiers never enter the aggregators.</b> They are what each
     * tick <i>executes</i> — Unreal says so in the component header ({@code GameplayEffectComponent.h:58},
     * {@code GameplayEffect.cpp:3625}) and doc 33 §4.3 copies it down.
     *
     * <p>Doing both is the natural mistake and it double-counts: a poison whose tick takes two health
     * would also hold a standing −2 on it, so the first tick appears to take four. That is exactly
     * what this did before the test caught it.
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
                installed[i] = Float.NaN;   // ⚠️ NaN = "not installed", and NaN != NaN, so a row
                continue;                   // that starts qualifying is always seen as a change
            }
            float magnitude = scaledByStacks(effect.def(), single[i], modifier.op(), effect.stacks());
            installed[i] = magnitude;
            attributes.addModifier(effect.handle(), modifier.attribute().id(), modifier.op(), magnitude);
        }
        effect.setInstalledMagnitudes(installed);
    }

    /**
     * Works out what each row comes to for one stack, and whether it qualifies at all — Unreal's
     * {@code CalculateModifierMagnitudes}. Afresh at every install, as the rows have always been; a client's copy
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
                    ? spec.magnitudeOf(modifier, target.attributes()) : Float.NaN;
        }
        effect.setEvaluatedMagnitudes(single);
    }

    private void removeModifiers(ActiveEffect effect) {
        target.attributes().removeSource(effect.handle());
        effect.setInstalledMagnitudes(null);
    }

    /**
     * <b>Re-reads a live capture and reinstalls the modifiers if the answer moved</b> — the thing
     * {@link EffectDef#readsLiveAttributes()} has always been for and has never been asked.
     *
     * <h2>⚠️⚠️⚠️ The third time this project has paid for the same shape</h2>
     *
     * <p>A capture with {@code snapshot = false} means "read it again while the effect is on the
     * body". Nothing read it again: {@code addModifiers} ran at apply, at a stack change and at
     * un-inhibit, and {@code tick} never called it — so a live capture and a snapshotted one behaved
     * identically, and the editor's snapshot checkbox did nothing for a lasting modifier.
     * {@code EffectSpec}'s own javadoc holds up the two previous occurrences as a warning, and the
     * fix for those added {@code EffectDef.readsLiveAttributes()} — which then had no callers either.
     *
     * <p>⚠️ Only effects that <b>say</b> they re-read pay for this, which is the entire reason that
     * method exists; and reinstalling only on a change keeps a live effect from marking its
     * attributes dirty every tick, which this layer would turn into a packet.
     *
     * @return whether anything was reinstalled — the caller announces it
     */
    private boolean refreshLiveModifiers(ActiveEffect effect) {
        float[] installed = effect.installedMagnitudes();
        if (installed == null) {
            return false;   // inhibited, periodic, or never installed: nothing to keep in step
        }
        AttributeContainer attributes = target.attributes();
        EffectSpec spec = effect.spec();
        List<EffectModifier> modifiers = effect.def().modifiers();
        for (int i = 0; i < modifiers.size() && i < installed.length; i++) {
            EffectModifier modifier = modifiers.get(i);
            float now = modifier.qualifies(sourceTags(spec), target.ownedTags())
                    ? scaledByStacks(effect.def(),
                            spec.magnitudeOf(modifier, attributes), modifier.op(), effect.stacks())
                    : Float.NaN;
            if (Float.compare(now, installed[i]) != 0) {
                // ⚠️ Remove ALL of this effect's modifiers and put them back, rather than editing
                // the one that moved: a source's modifiers are held by source id, not per row, so
                // there is no "replace row i". Reinstalling the set is the operation the container
                // has, and it is the one apply already uses.
                reinstallModifiers(effect);
                return true;
            }
        }
        return false;
    }

    @Nullable
    private com.lowdragmc.entitystudio.core.tags.GameplayTagContainer sourceTags(EffectSpec spec) {
        // The applier's tags as they were when the spec was made — Unreal's CapturedSourceTags, a copy rather than a
        // reference, because an active effect outlives the frame it was applied in and another body's live tags may
        // be gone by then. A spec an ability system made has them (EffectSpec.captureSourceTags).
        //
        // ⚠️ One that nobody captured for — a test's, a spec made by hand — still counts the receiver's tags when it
        // has an applier at all, which is the case a self-applied buff is: what this layer did before it captured.
        //
        // What the spec says about ITSELF does count, always: Unreal aggregates the spec's tags into
        // the source's (CapturedSourceTags.GetSpecTags), which is how an attack's own tags —
        // attack.heavy — reach a formula (FGameplayEffectCustomExecutionParameters, GameplayEffect.cpp:1665).
        // ⚠️ And a modifier's tag requirement here, which is not Unreal's for an instant or periodic one: it asks the
        // applier's actor tags alone (GameplayEffect.cpp:3116, :3247). Doc 33 §32.2 — the user's to rule on, with the
        // lasting modifier's, before it is changed either way.
        if (spec.hasCapturedSourceTags()) {
            return spec.aggregatedSourceTags();
        }
        var own = spec.source() == null ? null : target.ownedTags();
        var specTags = spec.specTags();
        if (specTags.isEmpty()) {
            return own;
        }
        var all = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
        all.addAll(own);
        all.addAll(specTags);
        return all;
    }

    /**
     * One execution — an instant effect, or one tick of a periodic one.
     *
     * <p>⚠️⚠️ Against the <b>base</b> values and with the instant arithmetic, which is not the
     * aggregation formula: see {@link EffectApplication#applyToBase}. A periodic effect's tick is an
     * instant application that happens to repeat, which is why a damage-over-time takes health
     * permanently rather than holding a modifier that would vanish when it expired.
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
            float magnitude = scaledByStacks(spec.def(),
                    spec.magnitudeOf(modifier, attributes), modifier.op(), stacks);
            // ⚠️⚠️ Through the TARGET, not straight into the container — see
            // EffectComponent.EffectTarget#writeBase. For most attributes the two are the same
            // thing; for es:health on a LivingEntity the container is a view of Minecraft's health
            // bar, and writing a view is a change that lasts until the next tick.
            //
            // ⚠️ Still not target.damage(): a plain "−1 health" modifier is not a damage event. It
            // has no attacker, should not flash red, should not interrupt a meal and should not put
            // anyone in the aggro table. Damage is the meta-attribute path, and the whole reason
            // that path exists is that these are two different things (doc 33 §17.4).
            writeBase(spec, id, EffectApplication.applyToBase(attributes.base(id), modifier.op(), magnitude), true);
            done.wrote(id, magnitude);
        }
        boolean saidShove = mentionsKnockback(spec.def()) | runExecutions(spec, stacks, done);
        // ⚠️ After both, and once: the modifiers and the executions may each have written a meta
        // attribute, and what they add up to is the number that becomes a change to health.
        //
        // ⚠️⚠️ Handed to the TARGET rather than subtracted here — see EffectComponent.EffectTarget#damage.
        // For a LivingEntity, Minecraft owns the health, and a number written straight into
        // es:health is not the one on the player's health bar.
        // ⚠️⚠️⚠️ Before the damage, and that order is the whole feature: the damage goes out through
        // hurt(), which applies Minecraft's own knockback on the way, so the body has to already
        // know the author has an opinion or the only thing it can do is add a second shove on top.
        if (saidShove) {
            target.knockback(AttributeSets.takeKnockback(attributes), spec);
        }
        MetaSink sink = metaSink;
        try {
        AttributeSets.consumeMeta(attributes,
                amount -> {
                    if (sink == null) {
                        target.damage(amount, spec);
                    } else {
                        sink.damage(amount, spec);
                    }
                },
                amount -> {
                    if (sink == null) {
                        target.heal(amount, spec);
                    } else {
                        sink.heal(amount, spec);
                    }
                });
        } finally {
            target.finishMetaPass();
        }
        return done;
    }

    /**
     * One execution's write to a base value, with the spec it came from the current mod callback while it happens —
     * Unreal's {@code ApplyModToAttribute} setting {@code CurrentModcallbackData} ({@code GameplayEffect.cpp:4155-4168}).
     * A modifier's goes through the target ({@code throughTarget}), an execution's straight into the container, as
     * they did before.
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
     * <b>The execution writing an attribute right now</b> — Unreal's {@code FGameplayEffectModCallbackData}, handed to an
     * attribute's change delegate as {@code GEModData} ({@code GameplayEffect.cpp:3962}, {@code :3979}): the spec, and
     * the attribute it is writing. Null while no execution writes — a duration effect's modifier coming or going, a
     * clamp, a write from code — as Unreal's is.
     *
     * <p>⚠️ Only for the attribute it names. Unreal's is consumed by the attribute update that follows the write —
     * the written attribute's — but cleared only after that update's broadcast ({@code :3983}), so a listener's own
     * write to another attribute inside the broadcast still sees it there; here it does not.
     */
    @Nullable
    public ModCallback currentModCallback(String attribute) {
        ModCallback now = modCallback;
        return now != null && now.attribute().equals(attribute) ? now : null;
    }

    /** See {@link #currentModCallback}. */
    public record ModCallback(EffectSpec spec, String attribute) {
    }

    @Nullable
    private ModCallback modCallback;

    /**
     * Whether this effect says anything at all about knockback.
     *
     * <p>⚠️ Asked of the <b>definition</b> rather than of the number it left behind, because zero is
     * a legitimate answer — "this stab plants them" — and a scratchpad holding zero is exactly what
     * an effect that never mentioned knockback also leaves.
     */
    private static boolean mentionsKnockback(EffectDef def) {
        for (EffectModifier modifier : def.modifiers()) {
            if (AttributeSets.KNOCKBACK.equals(modifier.attribute().id())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The executions, after the modifiers.
     *
     * <p>⚠️ <b>The order is Unreal's and it is load-bearing</b> ({@code GameplayEffect.cpp:3233-3260}
     * modifiers, {@code :3266} executions): an execution reads the attributes the modifiers have
     * already moved. "Set armour to 0, then compute damage" is one effect because of it, and
     * running executions first would make that pair silently mean nothing.
     */
    private boolean runExecutions(EffectSpec spec, int stacks, Executed done) {
        AttributeContainer attributes = target.attributes();
        GameplayTagContainer sourceTags = sourceTags(spec);
        // ⚠️ Whether any formula had an opinion about the shove — see mentionsKnockback for why a
        // number cannot answer that question on its own.
        boolean saidShove = false;
        for (ExecutionDef def : spec.def().executions()) {
            if (def.isEmpty()) {
                continue;
            }
            // ⚠️ True when there is no calculation at all — Unreal's default ({@code :3272}), which
            // is what makes a calculation-less row an unconditional "and also apply these".
            boolean triggerConditional = true;
            if (def.hasCalculation()) {
                ExecutionContext context = ExecutionContext.build(def, spec, spec.source(), attributes,
                        sourceTags, target.ownedTags(), stacks);
                ExecutionOutput output = new ExecutionOutput();
                if (!Executions.run(def.calculation(), context, output, spec.calculationLibrary())) {
                    // nothing registered under that name: it has already said so, and a row whose
                    // calculation is missing must not fire the effects it would have gated
                    continue;
                }
                triggerConditional = output.shouldTriggerConditionalEffects();
                done.cuesHandledManually |= output.areGameplayCuesHandledManually();
                boolean scale = !output.isStackCountHandledManually();
                for (ExecutionOutput.Modifier emitted : output.modifiers()) {
                    String id = emitted.attribute().id();
                    if (id.isEmpty() || !attributes.has(id)) {
                        continue;
                    }
                    saidShove |= AttributeSets.KNOCKBACK.equals(id);
                    float magnitude = scale ? stacked(emitted.magnitude(), emitted.op(), stacks)
                            : emitted.magnitude();
                    writeBase(spec, id, EffectApplication.applyToBase(attributes.base(id), emitted.op(), magnitude),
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
        return saidShove;
    }

    /**
     * The applier's own tags — what a conditional effect's Required Source Tags are asked of: Unreal's
     * {@code CanApply(SpecToUse.CapturedSourceTags.GetActorTags(), ...)} ({@code GameplayEffect.cpp:3315}), not what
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
     * A <b>modifier's</b> magnitude, scaled by the stack count only when the effect asks for it —
     * Unreal's {@code bFactorInStackCount}, read in {@code GetModifierMagnitude}.
     *
     * <p>⚠️ Modifiers only. An execution's emitted rows go through {@link #stacked} directly, gated
     * by the execution's own {@code isStackCountHandledManually} — a formula that was handed the
     * count and did its own arithmetic must not have it applied twice, and that is a decision the
     * formula makes rather than the asset.
     */
    private static float scaledByStacks(EffectDef def, float magnitude, ModOp op, int stacks) {
        return def != null && !def.factorInStackCount() ? magnitude : stacked(magnitude, op, stacks);
    }

    /**
     * A magnitude scaled by stack count — Unreal's {@code ComputeStackedModifierMagnitude}
     * ({@code GameplayEffectTypes.cpp:129-154}): {@code bias + (magnitude − bias) × stacks}, except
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
