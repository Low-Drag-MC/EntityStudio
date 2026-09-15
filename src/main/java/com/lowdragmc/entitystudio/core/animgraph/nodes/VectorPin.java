package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import org.joml.Vector3f;

/**
 * A compiled three-wide value input pin — {@link ValuePin}'s vector: a constant (the pin's own
 * default, unwired) or an expression program whose result is three registers (a Make Vector, a
 * vector variable, a vector node). Evaluated during the update phase like every value pin.
 *
 * <p>The compiler refuses a number wired into one of these ({@code AnimGraphCompiler.vectorPin}),
 * so at run time the width is a fact and the three registers are read without a check.
 */
public final class VectorPin {
    private final ExprProgram expr; // nullable
    private final float x;
    private final float y;
    private final float z;

    public VectorPin(ExprProgram expr, float x, float y, float z) {
        this.expr = expr;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static VectorPin constant(float x, float y, float z) {
        return new VectorPin(null, x, y, z);
    }

    public Vector3f eval(AnimGraphInstance instance, Vector3f dest) {
        if (expr == null) {
            return dest.set(x, y, z);
        }
        return instance.runExprVector(expr, dest);
    }
}
