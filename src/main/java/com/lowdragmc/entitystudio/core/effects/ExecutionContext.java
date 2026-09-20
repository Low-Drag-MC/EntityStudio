package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * <b>What a calculation is handed</b> — Unreal's {@code FGameplayEffectCustomExecutionParameters}
 * ({@code GameplayEffectExecutionCalculation.h:21}).
 *
 * <p>Everything an execution is allowed to know: the spec (its level, its context, what the caller
 * set by name), both sides' attributes and tags, the tags this row passed in, and the stack count.
 * Reading is done through {@link #capture} rather than off the containers directly, because that is
 * the only path the {@linkplain ScopedModifier scoped modifiers} are folded into.
 *
 * <p>⚠️⚠️ <b>An execution must not write anything.</b> Its whole output is the
 * {@link ExecutionOutput} it is handed beside this; touching an {@link AttributeContainer} from in
 * here would move a number outside the one path that clamps, notifies and replicates. The
 * containers are exposed because a calculation legitimately needs to ask "does this body even have
 * armour" — and there is nothing but this sentence stopping a Java execution from writing to one,
 * which is why the script-graph flavour (M3c) will not offer setters at all.
 */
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
     * ⚠️⚠️⚠️ <b>Whether there was a Details pane to declare in at all.</b>
     *
     * <p>False for an execution registered from Java, and that is the whole distinction: Unreal's
     * {@code RelevantAttributesToCapture} and {@code bRequiresPassedInTags} are
     * {@code EditDefaultsOnly} properties of a <b>Blueprint</b>, and the C++ equivalent of "declare
     * what you read" is the code that reads it. Gating a Java execution on a list it has no way to
     * fill in would mean {@code Executions.define} could never read a passed-in tag — which a unit
     * test caught the moment it was tried, because a Java formula is a first-class one here.
     */
    private final boolean declaredByGraph;

    ExecutionContext(EffectSpec spec, @Nullable AttributeContainer source, AttributeContainer target,
                     GameplayTagContainer sourceTags, GameplayTagContainer targetTags,
                     GameplayTagContainer passedInTags, int stacks,
                     Map<String, Float> scopedCaptures, Map<String, Float> transients) {
        this(spec, source, target, sourceTags, targetTags, passedInTags, stacks, scopedCaptures,
                transients, CalculationSettings.NONE, false);
    }

    ExecutionContext(EffectSpec spec, @Nullable AttributeContainer source, AttributeContainer target,
                     GameplayTagContainer sourceTags, GameplayTagContainer targetTags,
                     GameplayTagContainer passedInTags, int stacks,
                     Map<String, Float> scopedCaptures, Map<String, Float> transients,
                     CalculationSettings declared, boolean declaredByGraph) {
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

    /** How many stacks are executing. ⚠️ Already applied to the output unless you say otherwise. */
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
     * The tags this execution row carries — {@code GameplayEffect.h:548}.
     *
     * <p>⚠️ Empty unless the formula <b>declared</b> that it reads them
     * ({@code bRequiresPassedInTags}, {@link CalculationSettings#requiresPassedInTags}). Unreal's
     * default is off for the same reason: a formula that never asks should not make every effect
     * naming it gather a container.
     *
     * <p>⚠️⚠️ <b>Strict for a graph, unlike {@link CalculationSettings#allows}</b> — and the
     * difference is worth knowing. An empty capture list is ambiguous ("declares nothing" or "was
     * written before the field existed"), so it means unrestricted; a boolean is not ambiguous, and
     * {@code false} is exactly as much a declaration as {@code true}.
     */
    public GameplayTagContainer passedInTags() {
        return !declaredByGraph || declared.requiresPassedInTags()
                ? passedInTags : GameplayTagContainer.EMPTY;
    }

    /**
     * The same context, told what the graph formula about to run declares about itself.
     *
     * <p>⚠️⚠️ A new instance rather than a field somebody sets: one context is handed to a chain of
     * formulas (a conditional effect brought along by a hit has its own), and a declaration that
     * leaked from one to the next would let a formula read what its neighbour was allowed to.
     *
     * <p>⚠️ Called only by {@code CalculationExecution} — i.e. only for a graph. A Java execution
     * keeps the undeclared context it was handed; see {@link #declaredByGraph}.
     */
    public ExecutionContext declaring(CalculationSettings settings) {
        return new ExecutionContext(spec, source, target, sourceTags, targetTags, passedInTags,
                stacks, scopedCaptures, transients,
                settings == null ? CalculationSettings.NONE : settings, true);
    }

    /**
     * Reads a captured attribute, <b>with this execution's scoped modifiers folded in</b>.
     *
     * <p>⚠️ Not {@code capture.read(container)} — that is the raw number. The difference is the
     * entire purpose of {@link ScopedModifier}, and an execution that read the container directly
     * would silently ignore every adjustment the effect asked for.
     */
    public float capture(AttributeCapture capture) {
        if (capture == null || capture.isEmpty()) {
            return 0f;
        }
        // ⚠️⚠️⚠️ Unreal's RelevantAttributesToCapture, enforced where it is enforced there: an
        // attribute the formula did not declare reads as nothing. Said out loud, because "the
        // formula decided zero" and "the formula was not allowed to look" are the same number.
        if (declaredByGraph && !declared.allows(capture)) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn(
                    "capture-undeclared-" + capture.attribute().id() + "-" + capture.side(),
                    "[es] a formula read %s on the %s without declaring it, so it read 0 — "
                            + "add it to Relevant Attributes To Capture in the formula's Details",
                    capture.attribute().id(), capture.side().name().toLowerCase(java.util.Locale.ROOT));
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
     * ⚠️ Source captures go through {@link EffectSpec#sourceFor} so that a snapshotting one reads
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
     * A temporary variable the effect set for this execution, or {@code fallback} if it set none —
     * {@code AttemptCalculateTransientAggregatorMagnitude}.
     */
    public float transientValue(String name, float fallback) {
        Float value = name == null ? null : transients.get(name.toLowerCase(Locale.ROOT));
        return value == null ? fallback : value;
    }

    public boolean hasTransient(String name) {
        return name != null && transients.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /** What the ability set by name, or {@code fallback} — {@code SetSetByCallerMagnitude}. */
    public float setByCaller(String name, float fallback) {
        Float value = name == null ? null : spec.callerMagnitudes().get(name);
        return value == null ? fallback : value;
    }

    /**
     * The key a capture is remembered under.
     *
     * <p>⚠️ Side and calculation are part of it, not just the attribute: "the source's armour" and
     * "the target's armour" are two different captures, and a scoped modifier over one must not
     * move the other.
     */
    static String keyOf(AttributeCapture capture) {
        return capture.side().name() + '|' + capture.calculation().name() + '|' + capture.attribute().id();
    }

    /** Builds the context for one run — the scoped modifiers are evaluated here, once. */
    static ExecutionContext build(ExecutionDef def, EffectSpec spec, @Nullable AttributeContainer source,
                                  AttributeContainer target, GameplayTagContainer sourceTags,
                                  GameplayTagContainer targetTags, int stacks) {
        Map<String, Float> captures = new HashMap<>();
        Map<String, Float> transients = new HashMap<>();
        for (ScopedModifier scoped : def.scopedModifiers()) {
            if (scoped.isEmpty()) {
                continue;
            }
            float magnitude = scoped.magnitude().compute(spec.level(), source, target, spec.callerMagnitudes());
            if (scoped.isTransient()) {
                String key = scoped.transientName().toLowerCase(Locale.ROOT);
                // ⚠️ A transient starts at the operator's own identity, not at zero: "×2" on a
                // variable nothing has set means 2, and starting from 0 would make it 0 for ever.
                float base = transients.getOrDefault(key, scoped.op().bias());
                transients.put(key, EffectApplication.applyToBase(base, scoped.op(), magnitude));
            } else {
                String key = keyOf(scoped.capture());
                AttributeContainer from = scoped.capture().side() == AttributeCapture.Side.SOURCE
                        ? spec.sourceFor(scoped.capture()) : target;
                float base = captures.containsKey(key) ? captures.get(key)
                        : (from == null ? 0f : scoped.capture().read(from));
                captures.put(key, EffectApplication.applyToBase(base, scoped.op(), magnitude));
            }
        }
        return new ExecutionContext(spec, source, target, sourceTags, targetTags, def.passedInTags(),
                stacks, captures, transients);
    }

    /** ⚠️ Only for a test that wants a context without an effect engine around it. */
    public static ExecutionContext forTests(EffectSpec spec, @Nullable AttributeContainer source,
                                            AttributeContainer target) {
        return new ExecutionContext(spec, source, target, GameplayTagContainer.EMPTY,
                GameplayTagContainer.EMPTY, GameplayTagContainer.EMPTY, 1, Map.of(), Map.of());
    }
}
