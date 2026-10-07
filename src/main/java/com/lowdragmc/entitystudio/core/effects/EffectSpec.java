package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * <b>An application being prepared</b> — Unreal's {@code FGameplayEffectSpec}
 * ({@code GameplayEffect.h:1035}), and the thing that answers "the same effect, but how much".
 *
 * <p>⚠️⚠️ <b>The distinction this exists to make.</b> {@link EffectDef} is the asset — immutable,
 * shared by every body it is ever applied to. A spec is one <i>use</i> of it: at a level, from a
 * context, with the caller's numbers filled in, and with the snapshotted attributes already read.
 * Unreal separates them for the same reason, and the separation is what makes one {@code Damage}
 * asset serve every attack in the game.
 *
 * <p><b>Snapshotting happens here</b>, at creation, and that is the whole point of the word: an
 * arrow's damage is decided at the bow, so buffing the archer while it is in the air changes
 * nothing. A capture that is <i>not</i> snapshotted is left to be read at evaluation.
 *
 * <p>⚠️ The level is not decoration and is not the ability's: {@code MakeOutgoingSpec(class, level,
 * context)} is one call in Unreal, and every scalable magnitude in the effect reads that number.
 */
public final class EffectSpec {

    private final EffectDef def;
    private final int level;
    private final EffectContext context;
    private final SetByCallerMagnitudes setByCaller = new SetByCallerMagnitudes();
    /**
     * What the source's attributes <b>were</b> when this was made — a frozen copy.
     *
     * <p>⚠️⚠️⚠️ <b>A copy, since M3a; before that it was the live container.</b> The class note
     * above has said "an arrow's damage is decided at the bow, so buffing the archer while it is in
     * the air changes nothing" since M2, and it was <b>not true</b> — the field held a reference, so
     * every snapshotting capture read whatever the archer's attributes were at the moment the effect
     * landed. Nothing noticed because {@link EffectMagnitude#readsLive()} — the one method that
     * knows the difference — had no callers at all.
     */
    @Nullable
    private final AttributeContainer sourceSnapshot;
    /** The same container, still live, for a capture that asked <b>not</b> to be snapshotted. */
    @Nullable
    private final AttributeContainer liveSource;
    /**
     * <b>The library this effect came out of</b> — the <i>applier</i>'s, and the one every effect
     * this one names must be looked up in too.
     *
     * <p>⚠️⚠️⚠️ Without it, a conditional, additional or overflow effect is resolved through the
     * <b>receiver</b>'s library. That is the M2 bug all over again one level down: "who did I hit"
     * decides whether the follow-up exists, so a fire strike sets another player alight and does
     * nothing at all to a vanilla zombie, silently. The {@code Apply Effect} node was taught to
     * resolve through the source; the effects that effect brings with it were not, and nothing
     * tested it until an execution's conditional effect went missing in a game test.
     */
    @Nullable
    private Function<String, EffectDef> library;
    /**
     * <b>The same library, for the formulas this effect's rows name.</b>
     *
     * <p>⚠️ A second function rather than a wider one so that the two are set together at the same
     * call and cannot drift apart — and for exactly the reason above it: an {@code es_calculation}
     * resolved through the <b>receiver</b>'s library means a mod's own damage formula exists when it
     * hits one of its own bodies and vanishes when it hits a vanilla zombie. It is the same bug in
     * the same place, one asset kind further down, and it was already shipped twice.
     */
    @Nullable
    private Function<String, Executions.Execution> calculations;

    /**
     * <b>How many stacks this application is worth</b> — Unreal's {@code FGameplayEffectSpec::StackCount},
     * set by {@code SetStackCount} and exposed on the author's side as the {@code Stacks} parameter of
     * {@code ApplyGameplayEffectToOwner} / {@code ToTarget}.
     *
     * <p>⚠️⚠️ <b>Not the same as applying the effect that many times.</b> One application of three
     * stacks asks the stacking rules <i>once</i>: one duration refresh, one period reset, one
     * overflow decision. Three applications ask them three times, which is a different answer
     * wherever any of those policies is not idempotent — and there is no way to write the first with
     * the second.
     */
    private int stacks = 1;

    /**
     * <b>Tags this one application carries on top of its effect's own</b> — Unreal's
     * {@code DynamicAssetTags} ({@code GameplayEffect.h:1248}): what an attack said the blow was
     * ({@code attack.heavy}), so one {@code Damage} asset can be told a heavy swing from a light one.
     * Part of the source's tags as every tag requirement and every formula reads them.
     */
    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicAssetTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    /**
     * <b>Tags this one application grants on top of its effect's own</b> — Unreal's {@code DynamicGrantedTags}
     * ({@code GameplayEffect.h:1238-1240}): held on the target for as long as the effect is on and awake, exactly as
     * the effect's {@code Grant Tags To Target} are ({@code GameplayEffect.cpp:4658-4680}, {@code :4971-4986}) — real
     * owned tags, which every tag requirement sees. What lets one {@code Buff} asset be a buff "from the fire totem".
     */
    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicGrantedTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    /**
     * What the applier held when this was made — Unreal's {@code CapturedSourceTags}' actor tags, captured with the
     * source's attributes ({@code FGameplayEffectSpec::CaptureDataFromSource}). Empty for a spec with no applier.
     */
    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer capturedSourceTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    /**
     * <b>What this application says about itself beyond its own asset tags</b> — the rest of Unreal's
     * {@code CapturedSourceTags.GetSpecTags()}: the spec tags an effect that applied this one carried, which a
     * linked spec keeps ({@link #linkFrom}).
     *
     * <p>⚠️ Source tags, not asset tags: what a source tag requirement on this effect's modifiers sees, and what no
     * immunity or removal query does — Unreal copies the originating spec's {@code CapturedSourceTags} and leaves its
     * {@code DynamicAssetTags} field behind ({@code GameplayEffect.cpp:1738-1759}).
     */
    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer sourceSpecTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    /**
     * What the receiver held when this was applied, before the effect's own tags went on — Unreal's
     * {@code CapturedTargetTags} ({@code GameplayEffect.cpp:4382}, before the add at {@code :4557}). Written by each
     * application: a spec applied to several bodies holds the last one's.
     */
    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer capturedTargetTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    public EffectSpec(EffectDef def, int level, EffectContext context,
                      @Nullable AttributeContainer source) {
        this.def = def;
        this.level = Math.max(1, level);
        this.context = context == null ? EffectContext.NONE : context;
        this.liveSource = source;
        this.sourceSnapshot = source == null ? null : source.snapshot();
    }

    private EffectSpec(EffectDef def, int level, EffectContext context, @Nullable AttributeContainer sourceSnapshot,
                       @Nullable AttributeContainer liveSource) {
        this.def = def;
        this.level = level;
        this.context = context;
        this.sourceSnapshot = sourceSnapshot;
        this.liveSource = liveSource;
    }

    /** The commonest form: level 1, no context, no source. */
    public static EffectSpec of(EffectDef def) {
        return new EffectSpec(def, 1, EffectContext.NONE, null);
    }

    /**
     * A spec of its own, with everything this one says — Unreal copies one into every effect it puts on a body
     * ({@code FActiveGameplayEffect::Spec}) and again before a task hands one to a script
     * ({@code AbilityTask_WaitGameplayEffectApplied.cpp:102}): a spec somebody goes on changing is not what an effect
     * already on a body is made of. The source's attributes are shared, as the snapshot never changes.
     */
    public EffectSpec copy() {
        return copyWithContext(context);
    }

    /**
     * The same, saying it came from {@code newContext} — Unreal's {@code FGameplayEffectSpec(Other, InEffectContext)}
     * ({@code GameplayEffect.cpp:1565-1569}), which target data makes one of for each body it puts a spec on
     * ({@code GameplayAbilityTargetTypes.cpp:51-52}). Nothing is captured again: the source's tags and attributes are
     * still the ones this spec took, as Unreal's are unless {@code AbilitySystem.Fix.RecalcuateTargetDataSourceOnApply}
     * is set (off by default, {@code :15}).
     */
    public EffectSpec copyWithContext(@Nullable EffectContext newContext) {
        return copyOf(level, newContext == null ? EffectContext.NONE : newContext);
    }

    /**
     * The same at another level — what an active effect is made of once its level is set, Unreal's
     * {@code Spec.SetLevel} on the effect's own copy ({@code GameplayEffect.cpp:3859-3876}). Never below one.
     */
    public EffectSpec copyWithLevel(int newLevel) {
        return copyOf(Math.max(1, newLevel), context);
    }

    private EffectSpec copyOf(int atLevel, EffectContext withContext) {
        EffectSpec copy = new EffectSpec(def, atLevel, withContext, sourceSnapshot, liveSource);
        copy.setByCaller.putAll(setByCaller);
        copy.library = library;
        copy.calculations = calculations;
        copy.stacks = stacks;
        copy.dynamicAssetTags.addAll(dynamicAssetTags);
        copy.dynamicGrantedTags.addAll(dynamicGrantedTags);
        copy.capturedSourceTags.set(capturedSourceTags);
        copy.sourceTagsCaptured = sourceTagsCaptured;
        copy.sourceSpecTags.set(sourceSpecTags);
        copy.capturedTargetTags.set(capturedTargetTags);
        copy.duration = duration;
        return copy;
    }

    public EffectDef def() {
        return def;
    }

    public int level() {
        return level;
    }

    /** How many stacks this application is worth; never below one. */
    public int stacks() {
        return stacks;
    }

    /** Unreal's {@code SetStackCount}. Values below one mean one — an application is at least itself. */
    public EffectSpec withStacks(int count) {
        this.stacks = Math.max(1, count);
        return this;
    }

    public EffectContext context() {
        return context;
    }

    /** Unreal's {@code AppendDynamicAssetTags} — see {@link #dynamicAssetTags()}. */
    public EffectSpec addDynamicAssetTags(@Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags) {
        dynamicAssetTags.addAll(tags);
        return this;
    }

    /** The tags this application carries on top of its effect's — see the field. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicAssetTags() {
        return dynamicAssetTags;
    }

    /** The effect's own asset tags and this application's — Unreal's {@code GetAllAssetTags}. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer allAssetTags() {
        var all = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
        all.addAll(def.assetTags());
        all.addAll(dynamicAssetTags);
        return all;
    }

    /** Unreal's {@code DynamicGrantedTags.AppendTags} — see {@link #dynamicGrantedTags()}. */
    public EffectSpec addDynamicGrantedTags(@Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags) {
        dynamicGrantedTags.addAll(tags);
        return this;
    }

    /** The tags this application grants on top of its effect's — see the field. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicGrantedTags() {
        return dynamicGrantedTags;
    }

    /** The tags the effect grants and this application's — Unreal's {@code GetAllGrantedTags}. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer allGrantedTags() {
        var all = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
        for (EffectComponents.GrantTagsToTarget granted : EffectComponents.of(def, EffectComponents.GrantTagsToTarget.class)) {
            all.addAll(granted.tags());
        }
        all.addAll(dynamicGrantedTags);
        return all;
    }

    /** Captures what the applier holds now — see {@link #capturedSourceTags()}. Replaces what was captured before. */
    public EffectSpec captureSourceTags(@Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer held) {
        capturedSourceTags.set(held);
        sourceTagsCaptured = true;
        return this;
    }

    /** What the applier held when this was made. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer capturedSourceTags() {
        return capturedSourceTags;
    }

    /** Whether an applier's tags were captured at all — a spec made by a test or by nobody has none to have. */
    public boolean hasCapturedSourceTags() {
        return sourceTagsCaptured;
    }

    private boolean sourceTagsCaptured;

    /** Captures what the receiver holds now, before the effect goes on — see {@link #capturedTargetTags()}. */
    public void captureTargetTags(@Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer held) {
        capturedTargetTags.set(held);
    }

    /** What the receiver held when this was last applied, before the effect went on. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer capturedTargetTags() {
        return capturedTargetTags;
    }

    /**
     * The applier's tags and what this application says about itself — Unreal's
     * {@code CapturedSourceTags.GetAggregatedTags()}: the actor's, and the spec's own ({@link #specTags}: the effect's
     * asset tags, this application's, and what it carries from an effect that applied it — {@code GameplayEffect.cpp:1705},
     * {@code :1966-1976}, {@code :1748}). What a formula is handed as the source's tags, and here a modifier's source tag
     * requirement too (see {@code ActiveEffects.sourceTags}).
     */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer aggregatedSourceTags() {
        var all = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
        all.addAll(capturedSourceTags);
        all.addAll(specTags());
        return all;
    }

    /**
     * What this application says about itself — Unreal's {@code CapturedSourceTags.GetSpecTags()}: its effect's asset
     * tags, the ones it was given ({@link #dynamicAssetTags}), and the ones it carries from an effect that applied it
     * ({@link #sourceSpecTags}). The source half of every tag requirement, with or without an applier's own tags.
     */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer specTags() {
        var all = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();
        all.addAll(def.assetTags());
        all.addAll(dynamicAssetTags);
        all.addAll(sourceSpecTags);
        return all;
    }

    /** The spec tags this application carries beyond its own asset tags — see the field. */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer sourceSpecTags() {
        return sourceSpecTags;
    }

    /**
     * Carries over what an effect applied <b>on behalf of</b> {@code original} inherits from it — Unreal's
     * {@code InitializeFromLinkedSpec} ({@code GameplayEffect.cpp:1738-1759}), the way it builds an overflow effect
     * ({@code :3716}) and an effect a removal brings ({@code AdditionalEffectsGameplayEffectComponent.cpp:111}):
     * <ul>
     *   <li>the original's spec tags, less its own asset tags — what was said about the blow carries on to what the
     *       blow sets off, and what the original effect <i>was</i> does not;</li>
     *   <li>every Set By Caller number ({@code CopySetByCallerMagnitudes}), so a "detonates for the stacks' damage"
     *       overflow reads the damage the stack was applied with.</li>
     * </ul>
     *
     * <p>The level and the context are the caller's to pass, as Unreal's {@code Initialize} takes them. The applier's
     * own tags are whatever whoever built this spec captured — where the container builds it, read again off the applier
     * as Unreal's {@code CaptureDataFromSource} does (see {@code ActiveEffects.resolve}).
     */
    public EffectSpec linkFrom(EffectSpec original) {
        sourceSpecTags.addAll(original.dynamicAssetTags);
        sourceSpecTags.addAll(original.sourceSpecTags);
        sourceSpecTags.removeAll(original.def.assetTags());
        setByCaller.putAll(original.setByCaller);
        return this;
    }

    /** The applier's attributes as they were when this spec was made. */
    @Nullable
    public AttributeContainer source() {
        return sourceSnapshot;
    }

    /**
     * The applier's attributes <b>now</b>, for a capture that asked not to be snapshotted.
     *
     * <p>⚠️ Null once the applier is gone is not a case this distinguishes — a live capture off a
     * source that no longer exists reads the snapshot, which is the last thing that was true about
     * them, rather than zero.
     */
    @Nullable
    public AttributeContainer liveSource() {
        return liveSource == null ? sourceSnapshot : liveSource;
    }

    /**
     * Which of the two a capture should be read from.
     *
     * <p>⚠️ This is the only consumer of {@link AttributeCapture#snapshot()}, and the flag was
     * <b>stored and honoured nowhere</b> until M3a — a snapshotting capture and a live one behaved
     * identically, which made the editor's checkbox decoration.
     */
    @Nullable
    public AttributeContainer sourceFor(AttributeCapture capture) {
        return capture != null && !capture.snapshot() ? liveSource() : sourceSnapshot;
    }

    /**
     * Fills in a magnitude the effect asks for under {@code tag} — Unreal's {@code SetSetByCallerMagnitude(FGameplayTag)}.
     *
     * <p>This is what lets one {@code Damage} asset be every attack: the ability works out how much
     * and says so, and the effect carries the rules about armour, tags and stacking that are the
     * same whichever attack it was.
     */
    public EffectSpec setByCaller(GameplayTag tag, float magnitude) {
        setByCaller.set(tag, magnitude);
        return this;
    }

    /** The same under a plain name — Unreal's {@code SetSetByCallerMagnitude(FName)}; only a magnitude asking by name reads it. */
    public EffectSpec setByCallerName(String name, float magnitude) {
        setByCaller.setByName(name, magnitude);
        return this;
    }

    public SetByCallerMagnitudes callerMagnitudes() {
        return setByCaller;
    }

    /** Says which library this came out of, so the effects it names are looked up in the same one. */
    public EffectSpec fromLibrary(@Nullable Function<String, EffectDef> resolver) {
        return fromLibrary(resolver, null);
    }

    /** The same, and the formulas too — see {@link #calculations}. */
    public EffectSpec fromLibrary(@Nullable Function<String, EffectDef> resolver,
                                  @Nullable Function<String, Executions.Execution> formulas) {
        this.library = resolver;
        this.calculations = formulas;
        return this;
    }

    @Nullable
    public Function<String, EffectDef> library() {
        return library;
    }

    @Nullable
    public Function<String, Executions.Execution> calculationLibrary() {
        return calculations;
    }

    /** The formula {@code ref} names, out of the library this effect came from. */
    @Nullable
    public Executions.Execution calculation(String ref) {
        return calculations == null || ref == null || ref.isEmpty() ? null : calculations.apply(ref);
    }

    /**
     * What one modifier comes to, for a given receiver.
     *
     * @param target whoever is receiving it, for a target-side capture
     */
    public float magnitudeOf(EffectModifier modifier, @Nullable AttributeContainer target) {
        return magnitudeOf(modifier.magnitude(), target);
    }

    /** What any magnitude this effect is made of comes to for this spec — a component's chance, say. */
    public float magnitudeOf(EffectMagnitude magnitude, @Nullable AttributeContainer target) {
        return magnitude.compute(level, sourceFor(magnitude.capture()), target, setByCaller);
    }

    /** The effect's duration in seconds for this spec — see {@link EffectDef#duration}; what {@link #setDuration} set. */
    public float durationSeconds(@Nullable AttributeContainer target) {
        return Float.isNaN(duration) ? def.durationMagnitude().compute(level, sourceSnapshot, target, setByCaller)
                : duration;
    }

    /**
     * Sets how long this application lasts, whatever the effect's own duration says — Unreal's
     * {@code SetDuration(NewDuration, bLockDuration = true)}: set, it is no longer worked out from the magnitude.
     */
    public EffectSpec setDuration(float seconds) {
        this.duration = Math.max(0f, seconds);
        return this;
    }

    /** What {@link #setDuration} locked the duration at; NaN while the effect's own magnitude decides. */
    private float duration = Float.NaN;

    /** Whether {@link #setDuration} locked the duration — Unreal's {@code bDurationLocked}. */
    public boolean hasLockedDuration() {
        return !Float.isNaN(duration);
    }

    /**
     * The longest this application may last, seconds — {@link EffectDef#maxDurationMagnitude} worked out as the duration
     * is; zero or less for no limit. ⚠️ Never cuts a duration {@link #setDuration} locked below itself, as Unreal's clamp
     * cannot ({@code ActiveEffects.heldToMax}). ⚠️ A Set By Caller one nobody set is 0 here — no limit — where Unreal
     * works it out as 1, a one-second cap ({@code GameplayEffect.cpp:1881-1884}); a duration nobody set is 0 here too.
     */
    public float maxDurationSeconds(@Nullable AttributeContainer target) {
        return def.maxDurationMagnitude().compute(level, sourceSnapshot, target, setByCaller);
    }

    /** How long between ticks, seconds; {@code 0} for an effect that does not tick. */
    public float periodSeconds(@Nullable AttributeContainer target) {
        return def.period().compute(level, sourceSnapshot, target, setByCaller);
    }

    @Override
    public String toString() {
        return "EffectSpec{" + def.id() + " level " + level + "}";
    }
}
