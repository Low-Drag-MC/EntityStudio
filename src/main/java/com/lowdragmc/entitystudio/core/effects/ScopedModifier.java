package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.ModOp;

/**
 * <b>A number folded in for the length of one calculation and then thrown away</b> — Unreal's
 * {@code FGameplayEffectExecutionScopedModifierInfo} ({@code GameplayEffect.h:420}), whose own
 * comment is the definition: modifiers "folded into a calculation only for the extent of the
 * calculation and <b>never permanently added to an aggregator</b>" ({@code :416-417}).
 *
 * <p>Two shapes, as in Unreal:
 *
 * <ul>
 *   <li><b>Over a capture</b> — "for this execution, treat the target's armour as 5 lower". The
 *       execution reads the captured attribute and gets the adjusted number; the target's actual
 *       armour is not touched, before, during or after.</li>
 *   <li><b>A transient</b> — a temporary variable the effect names and the execution reads back by
 *       that name ({@code AttemptCalculateTransientAggregatorMagnitude}). This is how one shared
 *       execution takes per-effect parameters without every parameter having to be an attribute
 *       somebody has.</li>
 * </ul>
 *
 * <p>⚠️⚠️ <b>The "never reaches the aggregator" half is the whole point and the easy half to get
 * wrong</b>, because an implementation that just applied the modifier and undid it afterwards
 * <i>looks</i> identical in every test that reads the attribute before and after. What separates
 * them is a listener, a clamp, or a second effect reading the attribute mid-execution. The test for
 * this asserts that nothing on the target ever saw the adjusted value.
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
