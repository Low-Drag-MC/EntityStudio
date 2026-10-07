package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * <b>A change to somebody's attributes, as an authored thing</b> — Unreal's {@code UGameplayEffect}.
 *
 * <p>This is the noun the whole gameplay layer is built out of. Damage is an effect. A poison is an
 * effect. A cooldown is an effect (one that grants a tag and nothing else). The cost of an ability
 * is an effect. Unreal's best decision here is that last one: rather than three mechanisms for
 * "spend mana", "go on cooldown" and "take damage", there is one, and an ability's cost and cooldown
 * are two more effects it applies to itself.
 *
 * <h2>The shape</h2>
 *
 * <pre>
 *   duration   — instant (moves the base and is over) / has duration / infinite
 *   period     — 0 for none; otherwise it executes every N seconds while it lasts
 *   modifiers  — what it does to attributes, each with its own magnitude and tag filters
 *   components — every rule that is not a modifier: granted tags, requirements, immunity, …
 *   stacking   — what a second application does to the first
 * </pre>
 *
 * <p>⚠️⚠️ <b>Immutable and shared.</b> One {@code EffectDef} is the asset, used by every body it is
 * ever applied to. One <i>use</i> of it is an {@link EffectSpec} (a level, a context, the caller's
 * numbers); one use <i>living on a body</i> is an {@link ActiveEffect}. Unreal separates the three
 * for the same reasons, and collapsing any two of them is what makes a stats system unable to say
 * "the same poison, but from a stronger archer".
 *
 * <p>⚠️ Component-based since Unreal 5.3 — its own header calls the monolithic version deprecated
 * ({@code GameplayEffect.h:40-44}) — and ours is that shape from the first day rather than a pile of
 * fields that would have to be deprecated later.
 *
 * @param id                the asset's name — the reference that named it
 * @param duration          instant, for a while, or until something removes it
 * @param durationMagnitude how long, when it is {@link EffectDuration#HAS_DURATION}. ⚠️ A magnitude
 *                          rather than a number, so a buff can last longer at a higher level or by
 *                          the caller's say-so
 * @param maxDurationMagnitude the longest it may last, when it is {@link EffectDuration#HAS_DURATION} — Unreal's
 *                          {@code MaxDurationMagnitude} ({@code GameplayEffect.h:2262-2264}): an application whose duration
 *                          comes out longer, a stack extending it included, lasts this long. Nothing — zero or less —
 *                          for no limit
 * @param period            seconds between executions; {@code 0} for an effect that does not tick
 * @param executeOnApplication ⚠️ whether a periodic effect fires once <b>immediately</b> — and, when a new stack
 *                          starts its period over, once on the next tick. Unreal's
 *                          {@code bExecutePeriodicEffectOnApplication}: a damage-over-time that does
 *                          nothing for its first second feels broken, and one that does feels right
 * @param periodInhibitionPolicy what a periodic effect's clock does when it stops being inhibited — Unreal's
 *                          {@code PeriodicInhibitionPolicy}
 * @param modifiers         what it does to attributes
 * @param executions        ⚠️ the calculations it runs <b>after</b> the modifiers — the shape for
 *                          anything that reads several attributes and writes one answer. See
 *                          {@link ExecutionDef}
 * @param components        every rule that is not a modifier
 * @param stacking          what a second application does
 * @param stackLimit        how many stacks; {@code 0} for no limit
 * @param stackDuration     what a new stack does to the clock
 * @param stackPeriod       what a new stack does to the tick — ⚠️ reset by default, as Unreal's
 *                          {@code StackPeriodResetPolicy} is ({@code GameplayEffect.cpp:193})
 * @param stackExpiration   what happens when the clock runs out
 * @param overflowEffects   ⚠️ applied when an application would take the stack past its limit — the "and the
 *                          hit after five stacks detonates" shape — linked to that application
 * @param denyOverflowApplication whether such an application is turned away: at the limit it lands nothing, and
 *                          short of it only the stacks that fit — Unreal 5.8's {@code ApplyRemainingStacksWhenOverflow}
 * @param clearStackOnOverflow whether an overflowing application also takes the whole stack off — Unreal's
 *                          {@code bClearStackOnOverflow}, read only with {@code denyOverflowApplication}
 *                          ({@code GameplayEffect.cpp:3721-3727}): "five stacks and it bursts", the burst being an
 *                          overflow effect
 * @param factorInStackCount ⚠️ whether the stack count scales this effect's modifiers — Unreal's
 *                          {@code bFactorInStackCount}, <b>on by default there and here</b>. Off is
 *                          for an effect whose stacks mean something other than "more of it": five
 *                          stacks of a mark that a finisher consumes is one debuff counted five
 *                          times, not a debuff five times as strong. Executions are unaffected
 *                          either way — a formula that wants the count reads it itself.
 * @param cues              what it looks like — Unreal's {@code GameplayCues}: tags a notify answers, played as it goes
 *                          on, while it is on, each time it executes and as it comes off ({@link GameplayCueEvent})
 * @param requireModifierSuccessToTriggerCues ⚠️ whether an execution plays its cues only when something it does
 *                          landed — Unreal's {@code bRequireModifierSuccessToTriggerCues}, <b>on by default there and
 *                          here</b>: a hit on a body with no health to take plays no blood
 * @param suppressStackingCues whether a second application onto this one plays its cues again — Unreal's
 *                          {@code bSuppressStackingCues}; off, so a stack lands with a flash
 */
public record EffectDef(String id, EffectDuration duration, EffectMagnitude durationMagnitude,
                        EffectMagnitude maxDurationMagnitude, EffectMagnitude period, boolean executeOnApplication,
                        PeriodInhibitionPolicy periodInhibitionPolicy,
                        List<EffectModifier> modifiers, List<ExecutionDef> executions,
                        List<EffectComponent> components,
                        Stacking.Type stacking, int stackLimit,
                        Stacking.DurationPolicy stackDuration, Stacking.PeriodPolicy stackPeriod,
                        Stacking.ExpirationPolicy stackExpiration,
                        List<String> overflowEffects, boolean denyOverflowApplication,
                        boolean clearStackOnOverflow,
                        boolean factorInStackCount, List<EffectCue> cues,
                        boolean requireModifierSuccessToTriggerCues, boolean suppressStackingCues) {

    /**
     * <b>A reference, as an id</b> — case-folded, and the only correct way to compare a reference an
     * author typed against {@link #id()}.
     *
     * <p>⚠️⚠️ The id <i>is</i> the reference that named it, <b>except for case</b>: a library that
     * treats {@code Poison} and {@code poison} as one file must not hand out two different effects
     * for them, so the id is folded here. That makes {@code def.id().equals(ref)} a comparison that
     * is <b>true for a lowercase reference and false for the same reference typed in the editor</b>
     * — which is a bug that only shows up on an asset somebody named with a capital letter, and it
     * shipped twice before this method existed. Every comparison goes through here.
     */
    public static String idOf(@Nullable String ref) {
        return ref == null ? "" : ref.toLowerCase(Locale.ROOT);
    }

    public EffectDef {
        id = idOf(id);
        duration = duration == null ? EffectDuration.INSTANT : duration;
        durationMagnitude = durationMagnitude == null ? EffectMagnitude.ZERO : durationMagnitude;
        maxDurationMagnitude = maxDurationMagnitude == null ? EffectMagnitude.ZERO : maxDurationMagnitude;
        period = period == null ? EffectMagnitude.ZERO : period;
        periodInhibitionPolicy = periodInhibitionPolicy == null
                ? PeriodInhibitionPolicy.NEVER_RESET : periodInhibitionPolicy;
        stacking = stacking == null ? Stacking.Type.NONE : stacking;
        stackDuration = stackDuration == null
                ? Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION : stackDuration;
        stackPeriod = stackPeriod == null ? Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION : stackPeriod;
        stackExpiration = stackExpiration == null
                ? Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK : stackExpiration;
        stackLimit = Math.max(0, stackLimit);
        // ⚠️ Empty lines are dropped rather than kept: an editor leaves a blank row behind whenever
        // an author adds one and changes their mind, and a blank row that survived into the runtime
        // would be a modifier on the attribute called "".
        List<EffectModifier> kept = new ArrayList<>();
        if (modifiers != null) {
            for (EffectModifier modifier : modifiers) {
                if (modifier != null && !modifier.isEmpty()) {
                    kept.add(modifier);
                }
            }
        }
        modifiers = List.copyOf(kept);
        // the same rule for execution rows: an author who added one and changed their mind leaves a
        // row that names no calculation and brings no effects, and that row must not reach the engine
        List<ExecutionDef> runs = new ArrayList<>();
        if (executions != null) {
            for (ExecutionDef execution : executions) {
                if (execution != null && !execution.isEmpty()) {
                    runs.add(execution);
                }
            }
        }
        executions = List.copyOf(runs);
        components = components == null ? List.of() : List.copyOf(components);
        overflowEffects = overflowEffects == null ? List.of() : List.copyOf(overflowEffects);
        List<EffectCue> played = new ArrayList<>();
        if (cues != null) {
            for (EffectCue cue : cues) {
                if (cue != null && !cue.isEmpty()) {
                    played.add(cue);
                }
            }
        }
        cues = List.copyOf(played);
    }

    /** The commonest thing there is: a one-off change to some attributes. */
    public static EffectDef instant(String id, EffectModifier... modifiers) {
        List<EffectModifier> list = new ArrayList<>(modifiers.length);
        Collections.addAll(list, modifiers);
        return builder(id).duration(EffectDuration.INSTANT).modifiers(list).build();
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    /** This effect's own tags — what a query matches when it asks "is there a poison on me". */
    public GameplayTagContainer assetTags() {
        var tags = EffectComponents.first(this, EffectComponents.AssetTags.class);
        return tags == null ? GameplayTagContainer.EMPTY : tags.tags();
    }

    /**
     * Whether it ticks while it lasts.
     *
     * <p>⚠️ By value — see {@link EffectMagnitude#isNothing()} for what the identity comparison
     * this used to be cost.
     */
    public boolean isPeriodic() {
        return duration.lasts() && !period.isNothing();
    }

    /**
     * ⚠️ Whether any part of this effect has to be re-evaluated while it is on a body — a modifier
     * reading a live (non-snapshotted) attribute. An effect where nothing does is computed once,
     * which is almost all of them.
     */
    public boolean readsLiveAttributes() {
        for (EffectModifier modifier : modifiers) {
            if (modifier.magnitude().readsLive()) {
                return true;
            }
        }
        return false;
    }

    /** Assembling an effect in code, so that a test or an example reads like the asset would. */
    public static final class Builder {
        private final String id;
        private EffectDuration duration = EffectDuration.INSTANT;
        private EffectMagnitude durationMagnitude = EffectMagnitude.ZERO;
        private EffectMagnitude maxDurationMagnitude = EffectMagnitude.ZERO;
        private EffectMagnitude period = EffectMagnitude.ZERO;
        /** ⚠️ True, as Unreal's {@code bExecutePeriodicEffectOnApplication} is ({@code GameplayEffect.cpp:187}). */
        private boolean executeOnApplication = true;
        private PeriodInhibitionPolicy periodInhibitionPolicy = PeriodInhibitionPolicy.NEVER_RESET;
        private List<EffectModifier> modifiers = new ArrayList<>();
        private final List<ExecutionDef> executions = new ArrayList<>();
        private final List<EffectComponent> components = new ArrayList<>();
        private Stacking.Type stacking = Stacking.Type.NONE;
        private int stackLimit;
        private Stacking.DurationPolicy stackDuration = Stacking.DurationPolicy.REFRESH_ON_SUCCESSFUL_APPLICATION;
        /** ⚠️ Reset, as Unreal's is — see the record component. */
        private Stacking.PeriodPolicy stackPeriod = Stacking.PeriodPolicy.RESET_ON_SUCCESSFUL_APPLICATION;
        private Stacking.ExpirationPolicy stackExpiration = Stacking.ExpirationPolicy.CLEAR_ENTIRE_STACK;
        private final List<String> overflowEffects = new ArrayList<>();
        private boolean denyOverflowApplication;
        private boolean clearStackOnOverflow;
        /** ⚠️ True, as Unreal's is — see the record component. */
        private boolean factorInStackCount = true;
        private final List<EffectCue> cues = new ArrayList<>();
        /** ⚠️ True, as Unreal's is ({@code GameplayEffect.cpp:194}). */
        private boolean requireModifierSuccessToTriggerCues = true;
        private boolean suppressStackingCues;

        private Builder(String id) {
            this.id = id;
        }

        public Builder duration(EffectDuration value) {
            this.duration = value;
            return this;
        }

        /** Lasting, for this long. */
        public Builder lasting(float seconds) {
            this.duration = EffectDuration.HAS_DURATION;
            this.durationMagnitude = EffectMagnitude.constant(seconds);
            return this;
        }

        public Builder lasting(EffectMagnitude magnitude) {
            this.duration = EffectDuration.HAS_DURATION;
            this.durationMagnitude = magnitude;
            return this;
        }

        public Builder infinite() {
            this.duration = EffectDuration.INFINITE;
            return this;
        }

        /** Never longer than {@code seconds} — Unreal's {@code MaxDurationMagnitude}; see the record component. */
        public Builder maxDuration(float seconds) {
            return maxDuration(EffectMagnitude.constant(seconds));
        }

        public Builder maxDuration(EffectMagnitude magnitude) {
            this.maxDurationMagnitude = magnitude == null ? EffectMagnitude.ZERO : magnitude;
            return this;
        }

        /** Ticks every {@code seconds}; {@code now} fires one immediately on application. */
        public Builder every(float seconds, boolean now) {
            return every(EffectMagnitude.constant(seconds), now);
        }

        /**
         * The same, for a period the author did not write as a number — one an ability sets under a tag,
         * or one read off an attribute.
         *
         * <p>⚠️ The codec has always round-tripped these; only the builder could not make one, so
         * nothing in Java could produce the case where the period is known at runtime and comes out
         * as nothing. That case then behaved as a thousand executions a second — see
         * {@code ActiveEffects.tick}.
         */
        public Builder every(EffectMagnitude magnitude, boolean now) {
            this.period = magnitude == null ? EffectMagnitude.ZERO : magnitude;
            this.executeOnApplication = now;
            return this;
        }

        /** Unreal's {@code PeriodicInhibitionPolicy} — see {@link PeriodInhibitionPolicy}. */
        public Builder periodInhibitionPolicy(PeriodInhibitionPolicy value) {
            this.periodInhibitionPolicy = value;
            return this;
        }

        public Builder modifiers(List<EffectModifier> value) {
            this.modifiers = new ArrayList<>(value);
            return this;
        }

        public Builder modifier(EffectModifier value) {
            this.modifiers.add(value);
            return this;
        }

        public Builder component(EffectComponent value) {
            this.components.add(value);
            return this;
        }

        public Builder stacking(Stacking.Type type, int limit) {
            this.stacking = type;
            this.stackLimit = limit;
            return this;
        }

        public Builder stackPolicies(Stacking.DurationPolicy onDuration, Stacking.PeriodPolicy onPeriod,
                                     Stacking.ExpirationPolicy onExpiry) {
            this.stackDuration = onDuration;
            this.stackPeriod = onPeriod;
            this.stackExpiration = onExpiry;
            return this;
        }

        public Builder overflow(List<String> effects, boolean deny) {
            this.overflowEffects.clear();
            if (effects != null) {
                this.overflowEffects.addAll(effects);
            }
            this.denyOverflowApplication = deny;
            return this;
        }

        /** Unreal's {@code bClearStackOnOverflow} — see the record component. */
        public Builder clearStackOnOverflow(boolean value) {
            this.clearStackOnOverflow = value;
            return this;
        }

        /** Unreal's {@code bFactorInStackCount}. See the record component for when to turn it off. */
        public Builder factorInStackCount(boolean value) {
            this.factorInStackCount = value;
            return this;
        }

        /** Adds one calculation this effect runs — see {@link ExecutionDef}. */
        public Builder execution(ExecutionDef execution) {
            if (execution != null) {
                this.executions.add(execution);
            }
            return this;
        }

        /** The commonest: run a registered calculation, nothing else. */
        public Builder execution(String calculation) {
            return execution(ExecutionDef.of(calculation));
        }

        public Builder executions(List<ExecutionDef> value) {
            this.executions.clear();
            if (value != null) {
                this.executions.addAll(value);
            }
            return this;
        }

        /** Adds one cue it plays — see {@link EffectCue}. */
        public Builder cue(EffectCue cue) {
            if (cue != null) {
                this.cues.add(cue);
            }
            return this;
        }

        public Builder cues(List<EffectCue> value) {
            this.cues.clear();
            if (value != null) {
                this.cues.addAll(value);
            }
            return this;
        }

        /** Unreal's {@code bRequireModifierSuccessToTriggerCues}. */
        public Builder requireModifierSuccessToTriggerCues(boolean value) {
            this.requireModifierSuccessToTriggerCues = value;
            return this;
        }

        /** Unreal's {@code bSuppressStackingCues}. */
        public Builder suppressStackingCues(boolean value) {
            this.suppressStackingCues = value;
            return this;
        }

        public EffectDef build() {
            return new EffectDef(id, duration, durationMagnitude, maxDurationMagnitude, period, executeOnApplication,
                    periodInhibitionPolicy, modifiers, executions, components, stacking, stackLimit,
                    stackDuration, stackPeriod,
                    stackExpiration, overflowEffects, denyOverflowApplication, clearStackOnOverflow,
                    factorInStackCount, cues,
                    requireModifierSuccessToTriggerCues, suppressStackingCues);
        }
    }
}
