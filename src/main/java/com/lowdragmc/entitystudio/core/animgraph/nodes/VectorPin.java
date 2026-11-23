package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A compiled three-wide value input pin — {@link ValuePin}'s vector: a constant (the pin's own default, unwired), an
 * expression program whose result is three registers (a Make Vector, a vector node), three slots of a vector variable,
 * or a value a Java-assembled graph computes. Evaluated during the update phase like every value pin.
 *
 * <p>The compiler refuses a number wired into one of these ({@code AnimGraphCompiler.vectorPin}), so at run time the
 * width is a fact and the three registers are read without a check.
 */
public final class VectorPin {

    /** A vector a Java-assembled graph computes into {@code dest}, on the threads {@link ValuePin.Dynamic#eval} names. */
    @FunctionalInterface
    public interface Dynamic {
        void eval(AnimGraphInstance instance, Vector3f dest);
    }

    @Nullable
    private final ExprProgram expr;

    private final float x;
    private final float y;
    private final float z;
    private final int paramSlot;

    @Nullable
    private final Dynamic dynamic;

    public VectorPin(@Nullable ExprProgram expr, float x, float y, float z) {
        this(expr, x, y, z, -1, null);
    }

    private VectorPin(@Nullable ExprProgram expr, float x, float y, float z, int paramSlot, @Nullable Dynamic dynamic) {
        this.expr = expr;
        this.x = x;
        this.y = y;
        this.z = z;
        this.paramSlot = paramSlot;
        this.dynamic = dynamic;
    }

    public static VectorPin constant(float x, float y, float z) {
        return new VectorPin(null, x, y, z);
    }

    /** Reads a vector variable's three slots, {@code slot} being X's. */
    public static VectorPin param(int slot) {
        if (slot < 0) {
            throw new IllegalArgumentException("parameter slot must not be negative: " + slot);
        }
        return new VectorPin(null, 0f, 0f, 0f, slot, null);
    }

    public static VectorPin dynamic(Dynamic fn) {
        return new VectorPin(null, 0f, 0f, 0f, -1, fn);
    }

    public Vector3f eval(AnimGraphInstance instance, Vector3f dest) {
        if (paramSlot >= 0) {
            return dest.set(
                    instance.getParam(paramSlot), instance.getParam(paramSlot + 1), instance.getParam(paramSlot + 2));
        }
        if (expr != null) {
            return instance.runExprVector(expr, dest);
        }
        if (dynamic == null) {
            return dest.set(x, y, z);
        }
        dynamic.eval(instance, dest);
        return dest;
    }
}
