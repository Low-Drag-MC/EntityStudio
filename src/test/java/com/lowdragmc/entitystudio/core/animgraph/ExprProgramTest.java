package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import org.junit.jupiter.api.Test;

/** Golden-data tests for the {@link ExprProgram} register machine (hand-assembled programs). */
public class ExprProgramTest {

    private static final float[] NO_CTX = new float[2];

    private static float run(ExprProgram program, float[] params) {
        return program.run(params, NO_CTX, new float[program.regCount()]);
    }

    @Test
    void loadAddAndConstants() {
        // r0 = param[0]; r1 = 2.5; r2 = r0 + r1
        ExprProgram p = new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_CONST, 0, 0, 1,
                    OP_ADD, 0, 1, 2,
                },
                new float[] {2.5f},
                3,
                2);
        assertEquals(6.5f, run(p, new float[] {4f}), 1e-6f);
        assertEquals(2.5f, run(p, new float[] {0f}), 1e-6f);
    }

    @Test
    void comparisonsProduceBoolFloats() {
        // r2 = param0 > param1
        ExprProgram gt = new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_PARAM, 1, 0, 1,
                    OP_GT, 0, 1, 2,
                },
                new float[0],
                3,
                2);
        assertEquals(1f, run(gt, new float[] {2f, 1f}));
        assertEquals(0f, run(gt, new float[] {1f, 2f}));
        assertEquals(0f, run(gt, new float[] {1f, 1f}));
    }

    @Test
    void logicOps() {
        // r2 = param0 AND param1; r3 = NOT r2
        ExprProgram p = new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_PARAM, 1, 0, 1,
                    OP_AND, 0, 1, 2,
                    OP_NOT, 2, 0, 3,
                },
                new float[0],
                4,
                3);
        assertEquals(0f, run(p, new float[] {1f, 1f}));
        assertEquals(1f, run(p, new float[] {1f, 0f}));
    }

    @Test
    void minMaxClampShape() {
        // clamp(param0, 0, 1) lowered as max→min
        ExprProgram p = new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_CONST, 0, 0, 1,
                    OP_LOAD_CONST, 1, 0, 2,
                    OP_MAX, 0, 1, 3,
                    OP_MIN, 3, 2, 4,
                },
                new float[] {0f, 1f},
                5,
                4);
        assertEquals(0f, run(p, new float[] {-5f}));
        assertEquals(1f, run(p, new float[] {5f}));
        assertEquals(0.25f, run(p, new float[] {0.25f}), 1e-6f);
    }

    @Test
    void contextLoadAndRunBool() {
        ExprProgram p = new ExprProgram(
                new short[] {
                    OP_LOAD_CTX, 1, 0, 0,
                    OP_LOAD_CONST, 0, 0, 1,
                    OP_GE, 0, 1, 2,
                },
                new float[] {0.9f},
                3,
                2);
        float[] regs = new float[3];
        assertTrue(p.runBool(new float[0], new float[] {0f, 0.95f}, regs));
        assertFalse(p.runBool(new float[0], new float[] {0f, 0.5f}, regs));
    }

    @Test
    void invalidConstructionRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ExprProgram(new short[] {1, 2, 3}, new float[0], 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new ExprProgram(new short[0], new float[0], 1, 5));
    }

    // ---- the scalar primitives vector maths is built out of ----

    /** One source, one result — the shape every unary primitive shares. */
    private static ExprProgram unary(int op) {
        return new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0, (short) op, 0, 0, 1,
                },
                new float[0],
                2,
                1);
    }

    private static ExprProgram binary(int op) {
        return new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0, OP_LOAD_PARAM, 1, 0, 1, (short) op, 0, 1, 2,
                },
                new float[0],
                3,
                2);
    }

    @Test
    void movCopiesARegister() {
        assertEquals(7f, run(unary(OP_MOV), new float[] {7f}), 1e-6f);
    }

    /**
     * Division by zero yields zero, not NaN.
     *
     * <p>Deliberate: a NaN entering a pose parameter propagates through every blend that touches
     * it and the character disappears — one bad frame of data poisoning the entity for the rest of
     * its life. Zero is wrong too, but it is visibly and recoverably wrong.
     */
    @Test
    void divideByZeroIsZeroNotNaN() {
        assertEquals(2.5f, run(binary(OP_DIV), new float[] {5f, 2f}), 1e-6f);
        assertEquals(0f, run(binary(OP_DIV), new float[] {5f, 0f}));
        assertFalse(Float.isNaN(run(binary(OP_DIV), new float[] {0f, 0f})));
    }

    /** Same reasoning: a normalize of a zero-length vector must not produce NaN. */
    @Test
    void sqrtOfNegativeOrZeroIsZero() {
        assertEquals(3f, run(unary(OP_SQRT), new float[] {9f}), 1e-6f);
        assertEquals(0f, run(unary(OP_SQRT), new float[] {0f}));
        assertEquals(0f, run(unary(OP_SQRT), new float[] {-4f}));
    }

    /**
     * Trigonometry is in DEGREES.
     *
     * <p>Everything angular on the animation side already is — {@code Direction} is -180..180, yaw
     * is degrees, blend space axes are authored in degrees — so a graph that had to convert at
     * every boundary would be converting almost everywhere.
     */
    @Test
    void trigonometryIsInDegrees() {
        assertEquals(1f, run(unary(OP_SIN), new float[] {90f}), 1e-6f);
        assertEquals(0f, run(unary(OP_SIN), new float[] {180f}), 1e-6f);
        assertEquals(-1f, run(unary(OP_COS), new float[] {180f}), 1e-6f);
        assertEquals(1f, run(unary(OP_COS), new float[] {0f}), 1e-6f);
    }

    @Test
    void atan2IsInDegreesAndTakesYThenX() {
        assertEquals(0f, run(binary(OP_ATAN2), new float[] {0f, 1f}), 1e-4f);
        assertEquals(90f, run(binary(OP_ATAN2), new float[] {1f, 0f}), 1e-4f);
        assertEquals(180f, run(binary(OP_ATAN2), new float[] {0f, -1f}), 1e-4f);
        assertEquals(-90f, run(binary(OP_ATAN2), new float[] {-1f, 0f}), 1e-4f);
    }

    /**
     * The wrapped range is [-180, 180) — half open at the top, matching {@code Mth.wrapDegrees}
     * exactly so a graph-computed heading and an entity's own yaw can be compared without a
     * one-ulp disagreement at the seam.
     */
    @Test
    void absAndWrapDegrees() {
        assertEquals(3f, run(unary(OP_ABS), new float[] {-3f}), 1e-6f);
        assertEquals(0f, run(unary(OP_WRAP_DEGREES), new float[] {360f}), 1e-4f);
        assertEquals(-90f, run(unary(OP_WRAP_DEGREES), new float[] {270f}), 1e-4f);
        assertEquals(179f, run(unary(OP_WRAP_DEGREES), new float[] {-181f}), 1e-4f);
        assertEquals(-180f, run(unary(OP_WRAP_DEGREES), new float[] {180f}), 1e-4f);
        assertEquals(-180f, run(unary(OP_WRAP_DEGREES), new float[] {-180f}), 1e-4f);
    }

    /**
     * A Vector3 is three consecutive registers, so vector maths needs no vector instructions —
     * this is the whole reason the instruction set stays short. Length of (3, 0, 4) is 5.
     */
    @Test
    void vectorLengthIsBuiltFromScalarOps() {
        // r0..r2 = the vector; r3 = x*x; r4 = y*y; r5 = z*z; r6 = sum; r7 = sqrt
        ExprProgram length = new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_PARAM, 1, 0, 1,
                    OP_LOAD_PARAM, 2, 0, 2,
                    OP_MUL, 0, 0, 3,
                    OP_MUL, 1, 1, 4,
                    OP_MUL, 2, 2, 5,
                    OP_ADD, 3, 4, 6,
                    OP_ADD, 6, 5, 6,
                    OP_SQRT, 6, 0, 7,
                },
                new float[0],
                8,
                7);
        assertEquals(5f, run(length, new float[] {3f, 0f, 4f}), 1e-5f);
        assertEquals(0f, run(length, new float[] {0f, 0f, 0f}), 1e-6f);
    }

    /**
     * A branch, in a program that has none — {@link ExprProgram#OP_SELECT} is a conditional
     * move, so the else value is written first and the condition overwrites it.
     *
     * <p>Both sides are always computed, which is the property that keeps the program straight-line
     * and is safe because every instruction here is total: the discarded side cannot fault.
     */
    @Test
    void selectIsABranchWithoutABranch() {
        // r3 = param0 > param1 ? param0 : param1   — a max, spelled the long way round
        ExprProgram pick = new ExprProgram(
                new short[] {
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_PARAM, 1, 0, 1,
                    OP_GT, 0, 1, 2,
                    OP_MOV, 1, 0, 3, // the else value, into the destination
                    OP_SELECT, 2, 0, 3, // and the then value over it when the condition holds
                },
                new float[0],
                4,
                3);
        assertEquals(7f, run(pick, new float[] {7f, 2f}), 1e-6f);
        assertEquals(2f, run(pick, new float[] {-1f, 2f}), 1e-6f);
        assertEquals(5f, run(pick, new float[] {5f, 5f}), 1e-6f, "a false condition keeps the else");
    }

    /**
     * The whole answer, copied out — for a program whose result is a block rather than a number.
     *
     * <p>A movement graph's answer is a proposed move (a velocity, three angular rates, a contribution flag,
     * possibly a mode) plus its new state. The
     * copy is what makes it safe to share one register scratch between the several programs a mover
     * runs in a tick: a result left in the registers would be the next program's by the time anyone
     * looked.
     */
    @Test
    void aWideResultIsCopiedOutWhole() {
        // r0..r2 = the three params, doubled; the result is all three
        ExprProgram triple = new ExprProgram(
                new short[] {
                    OP_LOAD_CONST, 0, 0, 3,
                    OP_LOAD_PARAM, 0, 0, 0,
                    OP_LOAD_PARAM, 1, 0, 1,
                    OP_LOAD_PARAM, 2, 0, 2,
                    OP_MUL, 0, 3, 0,
                    OP_MUL, 1, 3, 1,
                    OP_MUL, 2, 3, 2,
                },
                new float[] {2f},
                4,
                0,
                3);

        float[] out = new float[5];
        triple.runInto(new float[] {1f, 2f, 3f}, NO_CTX, new float[triple.regCount()], null, out, 1);
        assertArrayEquals(new float[] {0f, 2f, 4f, 6f, 0f}, out, 1e-6f);
    }
}
