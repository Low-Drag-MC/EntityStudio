package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;

/**
 * A compiled value input pin: either a constant (unconnected pin, editor default) or an
 * expression program over the parameter block. Evaluated during the update phase
 * (design doc 06 §3.3).
 */
public final class ValuePin {
    private final ExprProgram expr; // nullable
    private final float constant;

    public ValuePin(ExprProgram expr, float constant) {
        this.expr = expr;
        this.constant = constant;
    }

    public static ValuePin constant(float value) {
        return new ValuePin(null, value);
    }

    public float eval(AnimGraphInstance instance) {
        return expr == null ? constant : instance.runExpr(expr);
    }
}
