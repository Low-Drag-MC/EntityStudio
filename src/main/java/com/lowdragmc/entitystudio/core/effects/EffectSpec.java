package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * An application being prepared — Unreal's {@code FGameplayEffectSpec}: one use of the immutable, shared
 * {@link EffectDef}, at a level, from a context, with the caller's numbers filled in and the snapshotted attributes
 * already read. The separation is what makes one {@code Damage} asset serve every attack.
 *
 * <p>Snapshotting happens here, at creation: an arrow's damage is decided at the bow, so buffing the archer while it is
 * in the air changes nothing. A capture that is not snapshotted is read at evaluation.
 *
 * <p>The level is the spec's, not the ability's: {@code MakeOutgoingSpec(class, level, context)} is one call in Unreal,
 * and every scalable magnitude in the effect reads that number.
 */
public final class EffectSpec {

    private final EffectDef def;
    private final int level;
    private final EffectContext context;
    private final SetByCallerMagnitudes setByCaller = new SetByCallerMagnitudes();
    /**
     * What the source's attributes were when this was made — a frozen copy, not the live container, so a snapshotting
     * capture does not read the applier as it is when the effect lands.
     */
    @Nullable
    private final AttributeContainer sourceSnapshot;
    /** The same container, still live, for a capture that asked not to be snapshotted. */
    @Nullable
    private final AttributeContainer liveSource;
    /**
     * The library this effect came out of — the applier's, and the one every effect this one names is looked up in
     * too. Resolved through the receiver's library instead, "who did I hit" would decide whether a conditional,
     * additional or overflow effect exists — see {@code ActiveEffects.resolve}.
     */
    @Nullable
    private Function<String, EffectDef> library;
    /**
     * The same library, for the formulas this effect's rows name — set together with {@link #library} so the two
     * cannot drift apart, and for the same reason.
     */
    @Nullable
    private Function<String, Executions.Execution> calculations;

    /**
     * How many stacks this application is worth — Unreal's {@code FGameplayEffectSpec::StackCount}, set by
     * {@code SetStackCount} and exposed as the {@code Stacks} parameter of {@code ApplyGameplayEffectToOwner} /
     * {@code ToTarget}.
     *
     * <p>Not the same as applying the effect that many times: one application of three stacks asks the stacking
     * rules once — one duration refresh, one period reset, one overflow decision.
     */
    private int stacks = 1;

    /**
     * Tags this one application carries on top of its effect's own — Unreal's {@code DynamicAssetTags}: what an attack
     * said the blow was ({@code attack.heavy}), so one {@code Damage} asset can be told a heavy swing from a light one.
     * Part of the source's tags as every tag requirement and every formula reads them.
     */
    private final GameplayTagContainer dynamicAssetTags = new GameplayTagContainer();

    /**
     * Tags this one application grants on top of its effect's own — Unreal's {@code DynamicGrantedTags}: held on the
     * target for as long as the effect is on and awake, exactly as the effect's {@code Grant Tags To Target} are —
     * real owned tags, which every tag requirement sees. What lets one {@code Buff} asset be a buff "from the fire
     * totem".
     */
    private final GameplayTagContainer dynamicGrantedTags = new GameplayTagContainer();

    /**
     * What the applier held when this was made — Unreal's {@code CapturedSourceTags}' actor tags, captured with the
     * source's attributes ({@code FGameplayEffectSpec::CaptureDataFromSource}). Empty for a spec with no applier.
     */
    private final GameplayTagContainer capturedSourceTags = new GameplayTagContainer();

    /**
     * What this application says about itself beyond its own asset tags — the rest of Unreal's
     * {@code CapturedSourceTags.GetSpecTags()}: the spec tags an effect that applied this one carried, which a
     * linked spec keeps ({@link #linkFrom}).
     *
     * <p>Source tags, not asset tags: what a source tag requirement on this effect's modifiers and a query by source
     * tags see, and what a query by asset tags does not — Unreal's {@code InitializeFromLinkedSpec} copies the
     * originating spec's {@code CapturedSourceTags} and leaves its {@code DynamicAssetTags} field behind.
     */
    private final GameplayTagContainer sourceSpecTags = new GameplayTagContainer();

    /**
     * What the receiver held when this was applied, before the effect's own tags went on — Unreal's
     * {@code CapturedTargetTags}, captured in {@code ApplyGameplayEffectSpec} before the effect is added. Written by
     * each application: a spec applied to several bodies one after another holds the last one's. One applied from
     * inside its own application puts back the outer one's as it ends, so the outer body's cues hear their own
     * ({@code ActiveEffects.apply}).
     */
    private final GameplayTagContainer capturedTargetTags = new GameplayTagContainer();

    /**
     * What a formula marked the execution under way with ({@link ExecutionOutput#addAssetTag}) — read with this
     * application's asset tags while that execution and what it sets off are heard ({@link ActiveEffects}), and no
     * longer. Apart from {@link #dynamicAssetTags} so nothing keeps it: not a copy, a linked spec, the effect list sent
     * to the clients, or the next tick of a periodic effect. What is sent of the execution itself — its cues, multicast
     * — carries it. Null for none.
     */
    @Nullable
    private GameplayTagContainer executionTags;

    public EffectSpec(EffectDef def, int level, EffectContext context, @Nullable AttributeContainer source) {
        this.def = def;
        this.level = Math.max(1, level);
        this.context = context == null ? EffectContext.NONE : context;
        this.liveSource = source;
        this.sourceSnapshot = source == null ? null : source.snapshot();
    }

    private EffectSpec(
            EffectDef def,
            int level,
            EffectContext context,
            @Nullable AttributeContainer sourceSnapshot,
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
     * ({@code UAbilityTask_WaitGameplayEffectApplied}): a spec somebody goes on changing is not what an effect already
     * on a body is made of. The source's attributes are shared, as the snapshot never changes.
     */
    public EffectSpec copy() {
        return copyWithContext(context);
    }

    /**
     * The same, saying it came from {@code newContext} — Unreal's {@code FGameplayEffectSpec(Other, InEffectContext)},
     * which target data makes one of for each body it puts a spec on
     * ({@code FGameplayAbilityTargetData::ApplyGameplayEffectSpec}). Nothing is captured again: the source's tags and
     * attributes are still the ones this spec took, as Unreal's are unless
     * {@code AbilitySystem.Fix.RecalcuateTargetDataSourceOnApply} is set (off by default).
     */
    public EffectSpec copyWithContext(@Nullable EffectContext newContext) {
        return copyOf(level, newContext == null ? EffectContext.NONE : newContext);
    }

    /**
     * The same at another level — what an active effect is made of once its level is set, Unreal's
     * {@code Spec.SetLevel} on the effect's own copy ({@code SetActiveGameplayEffectLevel}). Never below one.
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
    public EffectSpec addDynamicAssetTags(@Nullable GameplayTagContainer tags) {
        dynamicAssetTags.addAll(tags);
        return this;
    }

    /** The tags this application carries on top of its effect's — see the field. */
    public GameplayTagContainer dynamicAssetTags() {
        return dynamicAssetTags;
    }

    /**
     * The effect's own asset tags and this application's — Unreal's {@code GetAllAssetTags} — with what a formula
     * marked the execution under way with ({@link #executionTags()}).
     */
    public GameplayTagContainer allAssetTags() {
        var all = new GameplayTagContainer();
        all.addAll(def.assetTags());
        all.addAll(dynamicAssetTags);
        all.addAll(executionTags);
        return all;
    }

    /** What a formula marked the execution under way with — see the field; empty outside one. Read only. */
    public GameplayTagContainer executionTags() {
        return executionTags == null ? GameplayTagContainer.EMPTY : executionTags.immutable();
    }

    /** How many applications or periodic executions of this spec are under way, one inside another. */
    private int openExecutions;

    /**
     * Opens an application or a periodic execution of this spec: what it is marked with from here is its own. Hands
     * back what the one around it had been marked with — the same spec reached again from inside its own damage — for
     * {@link #closeExecution}.
     */
    @Nullable
    GameplayTagContainer openExecution() {
        GameplayTagContainer outer = executionTags;
        executionTags = null;
        openExecutions++;
        return outer;
    }

    /** Whether this spec is being applied or executed now — a new application of it is then one inside another. */
    boolean isExecuting() {
        return openExecutions > 0;
    }

    /** Marks the execution under way with {@code tag}; whether it was not already. */
    boolean markExecution(GameplayTag tag) {
        if (executionTags == null) {
            executionTags = new GameplayTagContainer();
        }
        return executionTags.add(tag);
    }

    /** Closes the execution {@link #openExecution} opened, putting back what the one around it was marked with. */
    void closeExecution(@Nullable GameplayTagContainer outer) {
        executionTags = outer;
        openExecutions--;
    }

    /**
     * A copy for whoever is told of this application as it lands — a script's Wait Gameplay Effect Applied: what the
     * execution under way was marked with comes along, as that is what was applied. A copy kept for anything longer
     * ({@link #copy}) never has it.
     */
    public EffectSpec copyAsTold() {
        EffectSpec told = copy();
        if (executionTags != null) {
            told.executionTags = executionTags.copy();
        }
        return told;
    }

    /** Unreal's {@code DynamicGrantedTags.AppendTags} — see {@link #dynamicGrantedTags()}. */
    public EffectSpec addDynamicGrantedTags(@Nullable GameplayTagContainer tags) {
        dynamicGrantedTags.addAll(tags);
        return this;
    }

    /** The tags this application grants on top of its effect's — see the field. */
    public GameplayTagContainer dynamicGrantedTags() {
        return dynamicGrantedTags;
    }

    /** The tags the effect grants and this application's — Unreal's {@code GetAllGrantedTags}. */
    public GameplayTagContainer allGrantedTags() {
        var all = new GameplayTagContainer();
        for (EffectComponents.GrantTagsToTarget granted :
                EffectComponents.of(def, EffectComponents.GrantTagsToTarget.class)) {
            all.addAll(granted.tags());
        }
        all.addAll(dynamicGrantedTags);
        return all;
    }

    /** Captures what the applier holds now — see {@link #capturedSourceTags()}. Replaces what was captured before. */
    public EffectSpec captureSourceTags(@Nullable GameplayTagContainer held) {
        capturedSourceTags.set(held);
        sourceTagsCaptured = true;
        return this;
    }

    /** What the applier held when this was made. */
    public GameplayTagContainer capturedSourceTags() {
        return capturedSourceTags;
    }

    /** Whether an applier's tags were captured at all — a spec made by a test or by nobody has none to have. */
    public boolean hasCapturedSourceTags() {
        return sourceTagsCaptured;
    }

    private boolean sourceTagsCaptured;

    /** Captures what the receiver holds now, before the effect goes on — see {@link #capturedTargetTags()}. */
    public void captureTargetTags(@Nullable GameplayTagContainer held) {
        capturedTargetTags.set(held);
    }

    /** What the receiver held when this was last applied, before the effect went on. */
    public GameplayTagContainer capturedTargetTags() {
        return capturedTargetTags;
    }

    /**
     * The applier's tags and what this application says about itself — Unreal's
     * {@code CapturedSourceTags.GetAggregatedTags()}: the actor's, and the spec's own ({@link #specTags}: the effect's
     * asset tags, this application's, and what it carries from an effect that applied it). What a formula is handed as
     * the source's tags, and here a modifier's source tag requirement too (see {@code ActiveEffects.sourceTags}).
     */
    public GameplayTagContainer aggregatedSourceTags() {
        var all = new GameplayTagContainer();
        all.addAll(capturedSourceTags);
        all.addAll(specTags());
        return all;
    }

    /**
     * What this application says about itself — Unreal's {@code CapturedSourceTags.GetSpecTags()}: its effect's asset
     * tags, the ones it was given ({@link #dynamicAssetTags}), and the ones it carries from an effect that applied it
     * ({@link #sourceSpecTags}). The source half of every tag requirement, with or without an applier's own tags.
     */
    public GameplayTagContainer specTags() {
        var all = new GameplayTagContainer();
        all.addAll(def.assetTags());
        all.addAll(dynamicAssetTags);
        all.addAll(executionTags);
        all.addAll(sourceSpecTags);
        return all;
    }

    /** The spec tags this application carries beyond its own asset tags — see the field. */
    public GameplayTagContainer sourceSpecTags() {
        return sourceSpecTags;
    }

    /**
     * Carries over what an effect applied on behalf of {@code original} inherits from it — Unreal's
     * {@code InitializeFromLinkedSpec}, the way it builds an overflow effect and an effect a removal brings:
     * <ul>
     *   <li>the original's spec tags, less its own asset tags — what was said about the blow carries on to what the
     *       blow sets off, and what the original effect was does not;</li>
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
     * The applier's attributes now, for a capture that asked not to be snapshotted; the snapshot when there is no live
     * container.
     */
    @Nullable
    public AttributeContainer liveSource() {
        return liveSource == null ? sourceSnapshot : liveSource;
    }

    /** Which of the two a capture is read from — the snapshot, or the applier as it is now ({@link AttributeCapture#snapshot()}). */
    @Nullable
    public AttributeContainer sourceFor(AttributeCapture capture) {
        return capture != null && !capture.snapshot() ? liveSource() : sourceSnapshot;
    }

    /**
     * Fills in a magnitude the effect asks for under {@code tag} — Unreal's {@code SetSetByCallerMagnitude(FGameplayTag)}:
     * the ability says how much, the effect carries the rules.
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
    public EffectSpec fromLibrary(
            @Nullable Function<String, EffectDef> resolver, @Nullable Function<String, Executions.Execution> formulas) {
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
        return Float.isNaN(duration)
                ? def.durationMagnitude().compute(level, sourceSnapshot, target, setByCaller)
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
     * is; zero or less for no limit. Never cuts a duration {@link #setDuration} locked below itself, as Unreal's clamp
     * cannot ({@code ActiveEffects.heldToMax}). A Set By Caller one nobody set is 0 here — no limit — where Unreal
     * works it out as 1, a one-second cap ({@code AttemptCalculateDurationRelatedMagnitude}); a duration nobody set is
     * 0 here too.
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
