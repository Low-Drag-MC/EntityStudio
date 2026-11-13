package com.lowdragmc.entitystudio.core.animgraph.expr;

import org.jetbrains.annotations.Nullable;

/**
 * A function the expression machine can call — how the node library grows without the instruction set growing with
 * it. The same division Unreal makes: its bytecode has a handful of instructions (goto, assignment, call, cast) and
 * everything else ({@code Vector Length}, {@code Lerp}, {@code Get Velocity}) is a native function the VM invokes.
 *
 * <p>Floats only, in and out. Arguments arrive as {@link #argWidth()} consecutive registers and results are written to
 * {@link #resultWidth()} consecutive ones, so a vector is three and nothing is boxed. Taking or returning objects would
 * need an object register bank, which this machine deliberately does not have.
 *
 * <p>Implementations must not allocate, must not throw, and must be thread safe: this runs per entity per frame. A
 * function that throws takes the whole graph's update with it, which is why {@link NativeFunctions} logs and disables
 * a misbehaving one rather than letting it fail every frame forever.
 */
public interface NativeFunction {

    /** Stable id, what the IR stores. Namespaced by convention: {@code es.length}, {@code mymod.x}. */
    String name();

    /**
     * The width of each argument in order: {@code {3, 3}} is two vectors, {@code {1, 1, 1}} three numbers. Per
     * argument rather than a total, because the editor builds one pin per entry and types it from the width, and the
     * compiler can say which argument is wrong instead of only that the count is.
     */
    int[] argWidths();

    /** Total registers read starting at {@code argsBase}. */
    default int argWidth() {
        int total = 0;
        for (int width : argWidths()) {
            total += width;
        }
        return total;
    }

    /** Consecutive registers written starting at {@code dstBase}. */
    int resultWidth();

    /**
     * Whether this only reads. The expression compiler rejects an impure call in any graph ({@code ExprCompiler}):
     * these programs derive values with no side effects (design doc 16 D1), which is also the precondition for running
     * them off the render thread. Unreal draws the same line for its thread-safe animation update.
     */
    default boolean pure() {
        return true;
    }

    /**
     * @param host what the graph is running for — whatever the caller set. Typed as {@code Object} because
     *             {@code core} may not name it (design doc 01 §3); a host-side function casts it, and must tolerate
     *             {@code null}: an editor preview with no owner, or a movement graph, which passes none.
     */
    void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase);
}
