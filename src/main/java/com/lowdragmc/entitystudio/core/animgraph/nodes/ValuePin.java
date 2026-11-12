package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import org.jetbrains.annotations.Nullable;

/**
 * A compiled value input pin, in one of four shapes. Evaluated during the update phase
 * (design doc 06 §3.3).
 *
 * <table>
 *   <caption>The four</caption>
 *   <tr><th>Shape</th><th>Comes from</th><th>Costs</th></tr>
 *   <tr><td>{@link #constant}</td><td>an unconnected pin, editor default</td><td>a field read</td></tr>
 *   <tr><td>{@link #param}</td><td>a pin wired straight to a variable</td><td>an array read</td></tr>
 *   <tr><td>{@link #expression}</td><td>a pin wired to an expression island</td><td>the register VM</td></tr>
 *   <tr><td>{@link #dynamic}</td><td>a Java-assembled graph</td><td>one virtual call</td></tr>
 * </table>
 *
 * <p><b>{@link #param} is why this class has four shapes and not two.</b> "Read a variable" is the
 * single most common thing a pin does, and it used to compile to a one-instruction
 * {@link ExprProgram} — which meant entering {@code run}, setting up a loop, switching on an
 * opcode, writing a register and reading it back, to fetch one float out of an array. Unreal
 * special-cases exactly this and calls it the Fast Path (its compiler turns simple member reads
 * into direct memory copies that bypass the Blueprint VM, and it will <i>warn</i> an author whose
 * node missed it — {@code UAnimInstance::PCV_ShouldWarnAboutNodesNotUsingFastPath}).
 *
 * <p>⚠️ <b>The branch order in {@link #eval} is the point</b>, not an accident: the two cheap
 * shapes are tested first, so adding them did not make the expression path any more expensive than
 * the single branch it used to pay.
 */
public final class ValuePin {

    /** A value a Java-assembled graph computes for itself. See {@link #dynamic}. */
    @FunctionalInterface
    public interface Dynamic {
        /**
         * ⚠️ <b>May be called on a worker thread.</b> The pose graph's update phase runs off the
         * render thread whenever the host allows it ({@code AnimationBlueprintComponent}'s
         * {@code parallelPoseGraph}), so this may read the instance and values the graph owns, and
         * may not touch the world, the entity or anything else the game thread writes. Everything
         * a pin needs from gameplay should already be in the parameter block, put there by the
         * Event Graph — which is the half that runs where the world is.
         */
        float eval(AnimGraphInstance instance);
    }

    private final float constant;
    private final int paramSlot;

    @Nullable
    private final ExprProgram expr;

    @Nullable
    private final Dynamic dynamic;

    private ValuePin(float constant, int paramSlot, @Nullable ExprProgram expr, @Nullable Dynamic dynamic) {
        this.constant = constant;
        this.paramSlot = paramSlot;
        this.expr = expr;
        this.dynamic = dynamic;
    }

    public static ValuePin constant(float value) {
        return new ValuePin(value, -1, null, null);
    }

    /**
     * Reads one slot of the parameter block directly.
     *
     * @param slot a <b>slot</b>, not a variable ordinal — what
     *             {@code ParameterTable.slotOf} and {@code AnimGraphBuilder.declareVariable}
     *             return. A vector's Y component is the X slot plus one.
     */
    public static ValuePin param(int slot) {
        if (slot < 0) {
            throw new IllegalArgumentException("parameter slot must not be negative: " + slot);
        }
        return new ValuePin(0f, slot, null, null);
    }

    public static ValuePin expression(ExprProgram program, float fallback) {
        return new ValuePin(fallback, -1, program, null);
    }

    /** A pin a Java-assembled graph computes. ⚠️ See {@link Dynamic#eval} about threads. */
    public static ValuePin dynamic(Dynamic fn) {
        return new ValuePin(0f, -1, null, fn);
    }

    public float eval(AnimGraphInstance instance) {
        if (paramSlot >= 0) {
            return instance.getParam(paramSlot);
        }
        if (expr != null) {
            return instance.runExpr(expr);
        }
        return dynamic == null ? constant : dynamic.eval(instance);
    }
}
