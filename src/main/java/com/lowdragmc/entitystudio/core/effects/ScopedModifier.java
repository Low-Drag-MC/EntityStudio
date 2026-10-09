package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.ModOp;

/**
 * A number folded in for the length of one calculation and then thrown away — Unreal's
 * {@code FGameplayEffectExecutionScopedModifierInfo} ({@code GameplayEffect.h:420}): "folded into a calculation only
 * for the extent of the calculation and never permanently added to an aggregator" ({@code :416-417}).
 *
 * <ul>
 *   <li>Over a capture — "for this execution, treat the target's armour as 5 lower"; the target's actual armour is
 *       never touched.</li>
 *   <li>A transient — a temporary variable the effect names and the execution reads back by that name
 *       ({@code AttemptCalculateTransientAggregatorMagnitude}), so one shared execution takes per-effect
 *       parameters.</li>
 * </ul>
 *
 * <p>⚠️ Never reaching the aggregator is the point: applying and then undoing it would be seen by a listener, a clamp,
 * or a second effect reading the attribute mid-execution.
 *
 * @param capture       which attribute it adjusts, for the capture-backed shape
 * @param transientName the temporary variable's name, for the transient shape; empty otherwise
 * @param op            how it combines
 * @param magnitude     by how much
 */
public record ScopedModifier(AttributeCapture capture, String transientName, ModOp op,
                             EffectMagnitude magnitude) {

    public ScopedModifier {
        capture = capture == null ? AttributeCapture.EMPTY : capture;
        transientName = transientName == null ? "" : transientName;
        op = op == null ? ModOp.ADD_BASE : op;
        magnitude = magnitude == null ? EffectMagnitude.ZERO : magnitude;
    }

    /** Adjusts a captured attribute for the calculation. */
    public static ScopedModifier over(AttributeCapture capture, ModOp op, EffectMagnitude magnitude) {
        return new ScopedModifier(capture, "", op, magnitude);
    }

    /** A temporary variable the execution reads by name. */
    public static ScopedModifier transientValue(String name, ModOp op, EffectMagnitude magnitude) {
        return new ScopedModifier(AttributeCapture.EMPTY, name, op, magnitude);
    }

    public boolean isTransient() {
        return !transientName.isEmpty();
    }

    /** A half-filled row in an editor — skipped rather than treated as an error. */
    public boolean isEmpty() {
        return !isTransient() && capture.isEmpty();
    }
}
