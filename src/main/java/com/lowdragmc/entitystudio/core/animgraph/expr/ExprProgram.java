package com.lowdragmc.entitystudio.core.animgraph.expr;

/**
 * A straight-line (branchless) register program over floats — the compiled form of an
 * expression-node island (value pins) or a transition-rule graph. Bool is 0/1; ints are
 * carried as floats (exact up to 2^24, design doc 07 §3.3). Zero allocation at run time:
 * the caller owns the register scratch array (shared across programs, sized to the max
 * register count of the compiled graph).
 *
 * <p>Instructions are packed as {op, a, b, dst} quads of shorts. {@code a}/{@code b} are
 * register indices except for the LOAD ops, where {@code a} indexes the parameter block,
 * constant pool or context array respectively.
 */
public final class ExprProgram {
    public static final int OP_LOAD_PARAM = 0;
    public static final int OP_LOAD_CONST = 1;
    /** ctx[0] = state time (seconds), ctx[1] = most-relevant player playback ratio — rule graphs only. */
    public static final int OP_LOAD_CTX = 2;

    public static final int OP_ADD = 3;
    public static final int OP_SUB = 4;
    public static final int OP_MUL = 5;
    public static final int OP_MIN = 6;
    public static final int OP_MAX = 7;
    public static final int OP_GT = 8;
    public static final int OP_LT = 9;
    public static final int OP_GE = 10;
    public static final int OP_LE = 11;
    public static final int OP_EQ = 12;
    public static final int OP_NE = 13;
    public static final int OP_AND = 14;
    public static final int OP_OR = 15;
    public static final int OP_NOT = 16;

    // Scalar primitives. A Vector3 is three CONSECUTIVE registers, so vector add, subtract, scale
    // and dot all lower to the ops above — the compiler emits three of them. Only the operations
    // that genuinely cannot be expressed that way need an instruction of their own, which is why
    // this list is short and why adding Rotator or Transform later will not lengthen it much.
    public static final int OP_MOV = 19;
    public static final int OP_DIV = 20;
    public static final int OP_SQRT = 21;
    public static final int OP_SIN = 22;
    public static final int OP_COS = 23;
    /** {@code atan2(regs[a], regs[b])} in DEGREES — every angle the animation side deals in is. */
    public static final int OP_ATAN2 = 24;

    public static final int OP_ABS = 25;
    /** Degrees, wrapped to (-180, 180] — the difference between two headings. */
    public static final int OP_WRAP_DEGREES = 26;
    /**
     * {@code CALL a=function index, b=first argument register, dst=first result register}.
     *
     * <p>The one instruction that lets the node library grow without this list growing — see
     * {@link NativeFunction}. Argument and result widths come from the function itself, so the
     * instruction carries only where they start.
     */
    public static final int OP_CALL = 27;

    /**
     * {@code regs[dst] = regs[a] > 0.5 ? regs[b] : regs[dst]} — a conditional move, which is how a
     * branch is expressed in a straight-line program.
     *
     * <p>Two operands rather than three, so it still fits the quad: the compiler emits the
     * <i>else</i> value into {@code dst} first and this overwrites it when the condition holds. Both
     * sides are therefore always evaluated, which is exactly the property that keeps the program
     * branchless — and it is safe here because every instruction in this set is total (a zero
     * divisor yields 0, a negative square root yields 0), so evaluating the side that will be
     * discarded cannot fault.
     *
     * <p>⚠️ <b>This is what lets a movement graph express a real move.</b> Unreal's
     * {@code FLayeredMove_RadialImpulse} is "if the body is inside the radius, push it; otherwise
     * contribute nothing", and half of {@code MoveTo} is a speed clamp. Without a select those are
     * not expressible at all, and with a jump they would stop being a straight-line program — which
     * is the property that makes this safe to run inside a replayed solver.
     */
    public static final int OP_SELECT = 28;

    private final short[] ops;
    private final float[] constants;
    private final int regCount;
    private final int resultReg;
    /** 1 for a scalar, 3 for a vector — the result then occupies {@code resultReg .. +2}. */
    private final int resultWidth;
    /**
     * Functions this program calls, indexed by {@link #OP_CALL}'s first operand.
     *
     * <p>Resolved implementations rather than names: the compiled graph is an in-memory artifact
     * (only the IR is persisted), so there is nothing to gain from a second lookup at run time.
     */
    private final NativeFunction[] functions;

    public ExprProgram(short[] ops, float[] constants, int regCount, int resultReg) {
        this(ops, constants, regCount, resultReg, 1);
    }

    public ExprProgram(short[] ops, float[] constants, int regCount, int resultReg, int resultWidth) {
        this(ops, constants, regCount, resultReg, resultWidth, EMPTY_FUNCTIONS);
    }

    public ExprProgram(
            short[] ops, float[] constants, int regCount, int resultReg, int resultWidth, NativeFunction[] functions) {
        if (ops.length % 4 != 0)
            throw new IllegalArgumentException("ops length must be a multiple of 4: " + ops.length);
        if (resultReg < 0 || resultReg >= regCount) {
            throw new IllegalArgumentException("result register " + resultReg + " outside reg count " + regCount);
        }
        this.ops = ops.clone();
        this.constants = constants.clone();
        this.regCount = regCount;
        this.resultReg = resultReg;
        this.resultWidth = resultWidth;
        this.functions = functions.clone();
    }

    private static final NativeFunction[] EMPTY_FUNCTIONS = new NativeFunction[0];

    /**
     * Where the result starts. A caller wanting a vector runs the program and then reads
     * {@code regs[resultRegister() + 0..2]} — no allocation, and {@link #run} still hands back the
     * first component so every scalar caller is unchanged.
     */
    public int resultRegister() {
        return resultReg;
    }

    public int resultWidth() {
        return resultWidth;
    }

    public int regCount() {
        return regCount;
    }

    /**
     * The parameter slot this program reads, when reading one slot is <b>all</b> it does, else
     * {@code -1}.
     *
     * <p>Unreal's Fast Path in miniature: a pin wired straight to a variable compiles to a single
     * {@code LOAD_PARAM}, and running it through {@link #run} costs a call, a loop, a switch and a
     * register round-trip to fetch one float out of an array. A caller that recognises this shape
     * can read the array itself — see {@code ValuePin.param}.
     *
     * <p>Width matters: a vector-valued getter also emits one instruction per component, and its
     * result is a <i>span</i> of registers rather than the single value a scalar caller expects.
     */
    public int singleParamSlot() {
        if (ops.length == 4 && ops[0] == OP_LOAD_PARAM && ops[3] == resultReg && resultWidth == 1) {
            return ops[1];
        }
        return -1;
    }

    /** No host — an expression that calls nothing, or a test. */
    public float run(float[] params, float[] ctx, float[] regs) {
        return run(params, ctx, regs, null);
    }

    /**
     * Runs the program. {@code regs} is caller-owned scratch with length ≥ {@link #regCount()};
     * its prior content is irrelevant. {@code host} is handed to any {@link NativeFunction} the
     * program calls.
     */
    public float run(float[] params, float[] ctx, float[] regs, @org.jetbrains.annotations.Nullable Object host) {
        for (int i = 0; i < ops.length; i += 4) {
            int op = ops[i];
            int a = ops[i + 1];
            int b = ops[i + 2];
            int dst = ops[i + 3];
            regs[dst] = switch (op) {
                case OP_LOAD_PARAM -> params[a];
                case OP_LOAD_CONST -> constants[a];
                case OP_LOAD_CTX -> ctx[a];
                case OP_ADD -> regs[a] + regs[b];
                case OP_SUB -> regs[a] - regs[b];
                case OP_MUL -> regs[a] * regs[b];
                case OP_MIN -> Math.min(regs[a], regs[b]);
                case OP_MAX -> Math.max(regs[a], regs[b]);
                case OP_GT -> regs[a] > regs[b] ? 1f : 0f;
                case OP_LT -> regs[a] < regs[b] ? 1f : 0f;
                case OP_GE -> regs[a] >= regs[b] ? 1f : 0f;
                case OP_LE -> regs[a] <= regs[b] ? 1f : 0f;
                case OP_EQ -> regs[a] == regs[b] ? 1f : 0f;
                case OP_NE -> regs[a] != regs[b] ? 1f : 0f;
                case OP_AND -> regs[a] > 0.5f && regs[b] > 0.5f ? 1f : 0f;
                case OP_OR -> regs[a] > 0.5f || regs[b] > 0.5f ? 1f : 0f;
                case OP_NOT -> regs[a] > 0.5f ? 0f : 1f;
                case OP_MOV -> regs[a];
                // a zero divisor yields 0 rather than NaN: one bad frame of data must not poison
                // every downstream value for the rest of the entity's life
                case OP_DIV -> regs[b] == 0f ? 0f : regs[a] / regs[b];
                case OP_SQRT -> regs[a] <= 0f ? 0f : (float) Math.sqrt(regs[a]);
                case OP_SIN -> (float) Math.sin(Math.toRadians(regs[a]));
                case OP_COS -> (float) Math.cos(Math.toRadians(regs[a]));
                case OP_ATAN2 -> (float) Math.toDegrees(Math.atan2(regs[a], regs[b]));
                case OP_ABS -> Math.abs(regs[a]);
                case OP_WRAP_DEGREES -> wrapDegrees(regs[a]);
                case OP_SELECT -> regs[a] > 0.5f ? regs[b] : regs[dst];
                case OP_CALL -> {
                    functions[a].invoke(host, regs, b, dst);
                    // the call wrote its own results; keep dst as the switch's value so the
                    // assignment below is a no-op rather than a special case in the loop
                    yield regs[dst];
                }
                default -> throw new IllegalStateException("unknown opcode " + op);
            };
        }
        return regs[resultReg];
    }

    /**
     * {@code Mth.wrapDegrees}, reimplemented.
     *
     * <p>Not borrowed: {@code core/**} may only reach java.* and JOML (design doc 01 §3, and the
     * architecture guard enforces it), because this layer is what a headless tool or a test runs
     * without Minecraft on the classpath.
     */
    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        }
        if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }

    /** Rule-graph convention: the boolean result is {@code R > 0.5}. */
    public boolean runBool(float[] params, float[] ctx, float[] regs) {
        return run(params, ctx, regs) > 0.5f;
    }

    /**
     * Runs the program and copies its whole result — <b>for a program whose answer is a block of
     * floats rather than one number</b>.
     *
     * <p>{@link #run} hands back {@code regs[resultReg]}, which is the transition rule's and the
     * value pin's shape: one scalar, or a vector the caller reads three registers of. A movement
     * graph's answer is neither — it is a proposed move, which is a velocity, three angular rates,
     * whether this source contributed at all, and possibly a mode to switch to. Those travel as one
     * {@link #resultWidth}-wide block so that the whole answer is one contiguous copy.
     *
     * <p>⚠️ Copied out rather than left in {@code regs} for the caller to read: the register scratch
     * is shared between programs (a mover runs one of these per active layered move per tick), so a
     * result read after the next program has run would be that program's.
     *
     * @param out where to copy {@link #resultWidth} floats; must have room from {@code outOffset}
     */
    public void runInto(
            float[] params,
            float[] ctx,
            float[] regs,
            @org.jetbrains.annotations.Nullable Object host,
            float[] out,
            int outOffset) {
        run(params, ctx, regs, host);
        System.arraycopy(regs, resultReg, out, outOffset, resultWidth);
    }
}
