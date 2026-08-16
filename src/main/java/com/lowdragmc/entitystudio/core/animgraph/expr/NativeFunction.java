package com.lowdragmc.entitystudio.core.animgraph.expr;

import org.jetbrains.annotations.Nullable;

/**
 * A function the expression machine can call — how the node library grows without the instruction
 * set growing with it.
 *
 * <p>This is the same division Unreal makes: its bytecode has a handful of instructions (goto,
 * assignment, <b>call</b>, cast) and everything else — {@code Vector Length}, {@code Lerp},
 * {@code Get Velocity} — is a native function the VM merely invokes. Adding a hundred nodes here
 * costs zero VM changes.
 *
 * <p><b>Floats only, in and out.</b> Arguments arrive as {@link #argWidth()} consecutive registers
 * and results are written to {@link #resultWidth()} consecutive ones, so a vector is three of them
 * and nothing is boxed. Functions taking or returning objects need an object register bank, which
 * this machine deliberately does not have.
 *
 * <p><b>Implementations must not allocate, must not throw, and must be thread safe.</b> This runs
 * per entity per frame; one allocation here is a thousand per frame. A function that throws takes
 * the whole graph's update with it, which is why {@link NativeFunctions} logs and disables a
 * misbehaving one rather than letting it fire every frame forever.
 */
public interface NativeFunction {

    /** Stable id, what the IR stores. Namespaced by convention: {@code es.length}, {@code mymod.x}. */
    String name();

    /**
     * The width of each argument in order: {@code {3, 3}} is two vectors, {@code {1, 1, 1}} three
     * numbers.
     *
     * <p>Per argument rather than a total, because a total cannot be drawn: the editor builds one
     * pin per entry and types it from the width, and the compiler can say which argument is wrong
     * instead of only that the count is.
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
     * Whether this only reads.
     *
     * <p>An Event Graph accepts pure functions only — it is defined as parameter derivation with no
     * side effects (design doc 16 D1), and that is also the precondition for ever moving it off the
     * render thread. Unreal draws the same line for its thread-safe animation update.
     */
    default boolean pure() {
        return true;
    }

    /**
     * @param host what the graph is running for — the entity, the prefab instance, whatever the
     *             caller set. Typed as {@code Object} because {@code core} may not name it (design
     *             doc 01 §3); a host-side function casts it, and must tolerate {@code null}, which
     *             is what an editor preview with no owner looks like.
     */
    void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase);
}
