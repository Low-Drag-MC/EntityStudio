package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * What a calculation is handed — Unreal's {@code FGameplayEffectCustomExecutionParameters}.
 *
 * <p>Everything an execution is allowed to know: the spec (its level, its context, what the caller
 * set under its tags), both sides' attributes and tags, the tags this row passed in, and the stack count.
 * Reading is done through {@link #capture} rather than off the containers directly, because that is
 * the only path the {@linkplain ScopedModifier scoped modifiers} are folded into.
 *
 * <p>An execution must not write anything: its whole output is the {@link ExecutionOutput} it is
 * handed beside this. The containers are exposed so a calculation can ask "does this body even have
 * armour"; a Java execution writing to one moves a number outside the one path that clamps, notifies
 * and replicates, and a calculation graph is offered no setters.
 */
@ScriptClass(category = "es_calculation_graph")
public final class ExecutionContext {

    private final EffectSpec spec;

    @Nullable
    private final AttributeContainer source;

    private final AttributeContainer target;
    private final GameplayTagContainer sourceTags;
    private final GameplayTagContainer targetTags;
    private final GameplayTagContainer passedInTags;
    private final int stacks;
    /** Capture id → the adjustment the scoped modifiers make to it, already evaluated. */
    private final Map<String, Float> scopedCaptures;
    /** Transient name → its value, the "temporary variables" of this execution. */
    private final Map<String, Float> transients;
    /** What the formula currently running declared about itself. */
    private final CalculationSettings declared;
    /**
     * Whether there was a Details pane to declare in at all — false for an execution registered from Java. Unreal's
     * {@code RelevantAttributesToCapture} and {@code bRequiresPassedInTags} are {@code EditDefaultsOnly} properties of
     * a Blueprint; the C++ equivalent of "declare what you read" is the code that reads it, so a Java formula is never
     * gated on a list it has no way to fill in.
     */
    private final boolean declaredByGraph;

    ExecutionContext(
            EffectSpec spec,
            @Nullable AttributeContainer source,
            AttributeContainer target,
            GameplayTagContainer sourceTags,
            GameplayTagContainer targetTags,
            GameplayTagContainer passedInTags,
            int stacks,
            Map<String, Float> scopedCaptures,
            Map<String, Float> transients) {
        this(
                spec,
                source,
                target,
                sourceTags,
                targetTags,
                passedInTags,
                stacks,
                scopedCaptures,
                transients,
                CalculationSettings.NONE,
                false);
    }

    ExecutionContext(
            EffectSpec spec,
            @Nullable AttributeContainer source,
            AttributeContainer target,
            GameplayTagContainer sourceTags,
            GameplayTagContainer targetTags,
            GameplayTagContainer passedInTags,
            int stacks,
            Map<String, Float> scopedCaptures,
            Map<String, Float> transients,
            CalculationSettings declared,
            boolean declaredByGraph) {
        this.declared = declared == null ? CalculationSettings.NONE : declared;
        this.declaredByGraph = declaredByGraph;
        this.spec = spec;
        this.source = source;
        this.target = target;
        this.sourceTags = sourceTags == null ? GameplayTagContainer.EMPTY : sourceTags;
        this.targetTags = targetTags == null ? GameplayTagContainer.EMPTY : targetTags;
        this.passedInTags = passedInTags == null ? GameplayTagContainer.EMPTY : passedInTags;
        this.stacks = Math.max(1, stacks);
        this.scopedCaptures = scopedCaptures == null ? Map.of() : scopedCaptures;
        this.transients = transients == null ? Map.of() : transients;
    }

    public EffectSpec spec() {
        return spec;
    }

    public int level() {
        return spec.level();
    }

    /** How many stacks are executing. Already applied to the output unless you say otherwise. */
    public int stacks() {
        return stacks;
    }

    /** The applier's attributes as they were snapshotted, or null when nothing applied it. */
    @Nullable
    public AttributeContainer source() {
        return source;
    }

    public AttributeContainer target() {
        return target;
    }

    public GameplayTagContainer sourceTags() {
        return sourceTags;
    }

    public GameplayTagContainer targetTags() {
        return targetTags;
    }

    /**
     * The tags this execution row carries — Unreal's {@code FGameplayEffectExecutionDefinition::PassedInTags}.
     *
     * <p>For a graph, empty unless the formula declared that it reads them ({@code bRequiresPassedInTags},
     * {@link CalculationSettings#requiresPassedInTags}), as Unreal's default is off. Strict, unlike
     * {@link CalculationSettings#allows}: an empty capture list is ambiguous and means unrestricted, but {@code false}
     * is as much a declaration as {@code true}.
     */
    public GameplayTagContainer passedInTags() {
        return !declaredByGraph || declared.requiresPassedInTags() ? passedInTags : GameplayTagContainer.EMPTY;
    }

    /**
     * The same context, told what the graph formula about to run declares about itself — a new instance, so that a
     * declaration cannot leak from one formula in a chain to the next. Called only by {@code CalculationExecution}: a
     * Java execution keeps the undeclared context it was handed (see {@link #declaredByGraph}).
     */
    public ExecutionContext declaring(CalculationSettings settings) {
        return new ExecutionContext(
                spec,
                source,
                target,
                sourceTags,
                targetTags,
                passedInTags,
                stacks,
                scopedCaptures,
                transients,
                settings == null ? CalculationSettings.NONE : settings,
                true);
    }

    /**
     * Reads a captured attribute with this execution's scoped modifiers folded in — not
     * {@code capture.read(container)}, the raw number, which ignores every {@link ScopedModifier}.
     */
    public float capture(AttributeCapture capture) {
        if (capture == null || capture.isEmpty()) {
            return 0f;
        }
        // Unreal's RelevantAttributesToCapture: an attribute the formula did not declare reads as nothing — said
        // out loud, as "the formula decided zero" is the same number
        if (declaredByGraph && !declared.allows(capture)) {
            WarnOnce.warn(
                    "capture-undeclared-" + capture.attribute().id() + "-" + capture.side(),
                    "[es] a formula read %s on the %s without declaring it, so it read 0 — "
                            + "add it to Relevant Attributes To Capture in the formula's Details",
                    capture.attribute().id(),
                    capture.side().name().toLowerCase(Locale.ROOT));
            return 0f;
        }
        Float adjusted = scopedCaptures.get(keyOf(capture));
        if (adjusted != null) {
            return adjusted;
        }
        AttributeContainer from = containerFor(capture);
        return from == null ? 0f : capture.read(from);
    }

    /**
     * Source captures go through {@link EffectSpec#sourceFor} so that a snapshotting one reads
     * the frozen copy — reading {@link #source()} directly would quietly make every capture live.
     */
    @Nullable
    private AttributeContainer containerFor(AttributeCapture capture) {
        return capture.side() == AttributeCapture.Side.SOURCE ? spec.sourceFor(capture) : target;
    }

    /** Shorthand for the common "the target's X, as it stands". */
    public float captureTarget(String attributeId) {
        return capture(AttributeCapture.of(attributeId, AttributeCapture.Side.TARGET, false));
    }

    /** Shorthand for the common "the source's X, as it was when the spec was made". */
    public float captureSource(String attributeId) {
        return capture(AttributeCapture.of(attributeId, AttributeCapture.Side.SOURCE, true));
    }

    /**
     * A number the effect's row set for this run only, or {@code fallback} when it set none: how a head shot, a crit or
     * a combo finisher gets its multiplier without every one of them needing its own effect asset.
     *
     * @param name     the value's name
     * @param fallback what an unset one reads
     * @implNote Unreal's transient scoped modifier ({@code AttemptCalculateTransientAggregatorMagnitude}).
     */
    @ScriptCallable(name = "getScopedValue", pure = true)
    public float transientValue(String name, float fallback) {
        Float value = name == null ? null : transients.get(name.toLowerCase(Locale.ROOT));
        return value == null ? fallback : value;
    }

    /**
     * Whether the effect's row set a scoped value of this name at all, so "unset" and "set to zero" are two answers.
     *
     * @param name the value's name
     */
    @ScriptCallable(name = "hasScopedValue", pure = true)
    public boolean hasTransient(String name) {
        return name != null && transients.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /**
     * A parameter: a number whoever applied this effect passed under the tag, or Default If Not Found. An unset one is
     * not an error: the built-in damage formula falls back to the attacker's attack power when nothing is set under the tag
     * {@code data.damage}, and an incoming vanilla hit arrives under that same tag.
     *
     * @param dataTag           what the caller set it under
     * @param defaultIfNotFound what an unset one reads
     * @implNote Unreal's {@code GetSetByCallerMagnitude}. No warning when the tag is unset, unlike Unreal's
     *           {@code WarnIfNotFound} default: a formula that falls back is the ordinary case here.
     */
    @ScriptCallable(
            name = "getSetByCallerMagnitude",
            displayName = "Get Parameter",
            pure = true,
            keywords = "set by caller")
    public float setByCaller(GameplayTag dataTag, float defaultIfNotFound) {
        Float value = spec.callerMagnitudes().get(dataTag);
        return value == null ? defaultIfNotFound : value;
    }

    /** The same under a plain name — Unreal's {@code GetSetByCallerMagnitude(FName)}, for a caller that set one by name. */
    public float setByCallerName(String dataName, float defaultIfNotFound) {
        Float value = spec.callerMagnitudes().getByName(dataName);
        return value == null ? defaultIfNotFound : value;
    }

    // ---- what a calculation graph reads (doc 47) ----

    /** Which of a calculation's three tag sets {@link #hasCapturedTag} asks. */
    public enum TagSet {
        /** The attacker's — what the engine captured off the source. */
        SOURCE,
        /** Whoever is being hit. */
        TARGET,
        /** The tags the effect's row carries. */
        PASSED_IN
    }

    /**
     * Where the effect being calculated came from. Effect Context Get Hit Result reads the hit off it — which part,
     * which point, which way — so a headshot is a branch in the formula.
     *
     * @implNote Unreal's {@code ExecutionParams.GetOwningSpec().GetContext()}.
     */
    @ScriptCallable(pure = true)
    public EffectContext getEffectContext() {
        return spec.context();
    }

    /**
     * One number off one of the two bodies, with this execution's scoped modifiers folded in.
     *
     * <p>Pick the side with care: armour read off the attacker instead of the target looks right while both bodies
     * have the same armour, and is wrong in a real fight.
     *
     * <p>Once the calculation lists any Relevant Attributes To Capture in its Details, an attribute and side not on
     * that list reads 0 and logs a warning. With an empty list every attribute can be read.
     *
     * @param attribute   the attribute, {@code es:armor} style
     * @param side        the attacker (SOURCE) or whoever is being hit (TARGET)
     * @param calculation the current value (MAGNITUDE), the base (BASE_VALUE), or the buffs alone (BONUS_MAGNITUDE)
     * @param snapshot    as it was when the effect was made rather than now — a hit is as strong as the swing that
     *                    threw it. Only means anything on the source side: a target is read live
     * @implNote Unreal's {@code AttemptCalculateCapturedAttributeMagnitude}. An empty list reading everything is ours:
     *           in Unreal an empty list reads nothing.
     */
    @ScriptCallable(pure = true)
    public float captureAttribute(
            AttributeRef attribute,
            @ScriptPin(defaultValue = "TARGET") AttributeCapture.Side side,
            @ScriptPin(defaultValue = "MAGNITUDE") AttributeCapture.Calculation calculation,
            @ScriptPin(defaultValue = "true") boolean snapshot) {
        if (attribute == null || attribute.isEmpty()) {
            return 0f;
        }
        return capture(new AttributeCapture(
                attribute,
                side == null ? AttributeCapture.Side.TARGET : side,
                calculation == null ? AttributeCapture.Calculation.MAGNITUDE : calculation,
                snapshot));
    }

    /**
     * Whether one of the two bodies in this hit holds a tag — for a formula that cares. Asked of the tag sets the engine
     * captured for it: a calculation has no body, and the ability system's Has Matching Gameplay Tag would ask none.
     *
     * @param side which set: the attacker's (SOURCE), whoever is being hit (TARGET), or the tags the effect's row
     *             carries (PASSED_IN) — empty unless the calculation turns on Requires Passed In Tags in its Details
     * @param tag  the tag
     */
    @ScriptCallable(pure = true)
    public boolean hasCapturedTag(@ScriptPin(defaultValue = "TARGET") TagSet side, GameplayTag tag) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        GameplayTagContainer tags =
                switch (side == null ? TagSet.TARGET : side) {
                    case SOURCE -> sourceTags();
                    case PASSED_IN -> passedInTags();
                    case TARGET -> targetTags();
                };
        return tags.hasTag(tag);
    }

    /**
     * The key a capture is remembered under — side and calculation as well as the attribute, so that a scoped modifier
     * over the source's armour does not move the target's.
     */
    static String keyOf(AttributeCapture capture) {
        return capture.side().name()
                + '|'
                + capture.calculation().name()
                + '|'
                + capture.attribute().id();
    }

    /** Builds the context for one run — the scoped modifiers are evaluated here, once. */
    static ExecutionContext build(
            ExecutionDef def,
            EffectSpec spec,
            @Nullable AttributeContainer source,
            AttributeContainer target,
            GameplayTagContainer sourceTags,
            GameplayTagContainer targetTags,
            int stacks) {
        Map<String, Float> captures = new HashMap<>();
        Map<String, Float> transients = new HashMap<>();
        for (ScopedModifier scoped : def.scopedModifiers()) {
            if (scoped.isEmpty()) {
                continue;
            }
            float magnitude = scoped.magnitude().compute(spec.level(), source, target, spec.callerMagnitudes());
            if (scoped.isTransient()) {
                String key = scoped.transientName().toLowerCase(Locale.ROOT);
                // A transient starts at the operator's own identity, not at zero: "×2" on a
                // variable nothing has set means 2, and starting from 0 would make it 0 for ever.
                float base = transients.getOrDefault(key, scoped.op().bias());
                transients.put(key, EffectApplication.applyToBase(base, scoped.op(), magnitude));
            } else {
                String key = keyOf(scoped.capture());
                AttributeContainer from = scoped.capture().side() == AttributeCapture.Side.SOURCE
                        ? spec.sourceFor(scoped.capture())
                        : target;
                float base = captures.containsKey(key)
                        ? captures.get(key)
                        : (from == null ? 0f : scoped.capture().read(from));
                captures.put(key, EffectApplication.applyToBase(base, scoped.op(), magnitude));
            }
        }
        return new ExecutionContext(
                spec, source, target, sourceTags, targetTags, def.passedInTags(), stacks, captures, transients);
    }
}
