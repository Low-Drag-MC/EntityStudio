package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.clipBody;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.constX;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunctions;
import com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Calling native functions — how the node library grows without the instruction set growing.
 *
 * <p>The interesting cases are the seams: that arguments of different widths are gathered
 * correctly, that a function can reach the host (which is the only way a graph will ever ask
 * the world anything), and that the two rules the compiler enforces — the function must exist, and
 * it must be pure — fail at compile time rather than at frame 1 of a thousand entities.
 *
 * <p>The calls sit in two of the hosts {@code ExprCompiler} serves (the Event Graph is a KilaGraph blueprint and does
 * not come through it): a pose graph value pin (Blend's alpha) for most of them, and a transition rule for
 * {@link #callsWorkInTransitionRulesToo}, which exists to say a call is not a value-pin privilege.
 */
class NativeCallTest {

    private static final float EPS = 1e-4f;
    /** The clip the state-machine host's states play; nothing asserts on the pose. */
    private static final String CLIP = "still";

    /** The registry is global: what it held before, put back after, so this class's functions reach no other. */
    private List<NativeFunction> before = List.of();

    @BeforeEach
    void registerFunctions() {
        before = List.copyOf(NativeFunctions.all());
        NativeFunctions.clear();
        NativeMath.registerAll();
    }

    @AfterEach
    void restoreFunctions() {
        NativeFunctions.clear();
        before.forEach(NativeFunctions::register);
    }

    /**
     * The observation point: a native function that records every component it is handed.
     *
     * <p>Both of these hosts narrow their result to ONE float — a value pin reads
     * {@code regs[resultRegister()]}, a transition rule reads {@code > 0.5}. Two tests here are
     * about a call whose result is three registers wide, and reading only the first would leave
     * them asserting nothing about the other two. An argument block is where a wide value is still
     * wide, and {@code ExprCompiler.compileCall} refuses an argument of the wrong width, so a
     * result that lost components fails the compile rather than the assertion.
     */
    private static final class Probe implements NativeFunction {
        static final String NAME = "test.probe";

        private final int width;
        /** NaN until the probe actually runs, so a host that never evaluates it goes red. */
        final float[] captured;
        /**
         * How many times it ran. {@link #captured} alone cannot tell "read zero again" apart from
         * "stopped being evaluated", because both leave the previous zero sitting there.
         */
        int calls;

        Probe(int width) {
            this.width = width;
            this.captured = new float[width];
            Arrays.fill(captured, Float.NaN);
        }

        @Override
        public String name() {
            return NAME;
        }

        @Override
        public int[] argWidths() {
            return new int[] {width};
        }

        @Override
        public int resultWidth() {
            return 1;
        }

        @Override
        public void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase) {
            calls++;
            System.arraycopy(regs, argsBase, captured, 0, width);
            regs[dstBase] = 0f;
        }
    }

    private static Probe probe(int width) {
        Probe p = new Probe(width);
        NativeFunctions.register(p);
        return p;
    }

    /**
     * Output Pose ← Blend, with {@code wireAlpha} free to build whatever feeds Blend's alpha pin.
     * Blend's pose inputs are left unconnected (bind pose, one warning each) — nothing here is
     * about the pose.
     */
    private static IRGraph pinHost(GB g, BiConsumer<GB, IRNode> wireAlpha) {
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        g.wire(blend, "pose", out, "result");
        wireAlpha.accept(g, blend);
        return g.build();
    }

    /** {@code alpha ← function(args)} — for the cases that never get as far as running. */
    private static IRGraph callHost(GB g, BiConsumer<GB, IRNode> wireArgs, String function) {
        return pinHost(g, (gb, blend) -> {
            IRNode call = gb.add(NodeTypeIds.EXPR_CALL, opts("fn", function));
            gb.wire(call, "out", blend, "alpha");
            wireArgs.accept(gb, call);
        });
    }

    /** {@code alpha ← probe(function(args))} — the probe records the call's whole result. */
    private static IRGraph probedCallHost(GB g, BiConsumer<GB, IRNode> wireArgs, String function) {
        return callHost(
                g,
                (gb, probeCall) -> {
                    IRNode call = gb.add(NodeTypeIds.EXPR_CALL, opts("fn", function));
                    wireArgs.accept(gb, call);
                    gb.wire(call, "out", probeCall, "arg0");
                },
                Probe.NAME);
    }

    /**
     * The other host: a one-transition state machine whose rule graph is
     * {@code probe(function(args))}.
     *
     * <p>A different compiler path, not a cosmetic difference — {@code compileRule} builds the
     * island with {@code ruleContextAllowed} on and hands the program to {@code CompiledTransition}
     * instead of {@code ValuePin}. The probe returns 0, so the rule never fires and keeps being
     * evaluated every update.
     */
    private static IRGraph ruleHost(GB root, BiConsumer<GB, IRNode> wireArgs, String function) {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode probeCall = rule.add(NodeTypeIds.EXPR_CALL, opts("fn", Probe.NAME));
        rule.wire(probeCall, "out", result, "in");
        IRNode call = rule.add(NodeTypeIds.EXPR_CALL, opts("fn", function));
        wireArgs.accept(rule, call);
        rule.wire(call, "out", probeCall, "arg0");

        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode from = sm.add(NodeTypeIds.STATE, opts("name", "From"));
        IRNode to = sm.add(NodeTypeIds.STATE, opts("name", "To"));
        sm.nest(from.id().toString(), clipBody(CLIP));
        sm.nest(to.id().toString(), clipBody(CLIP));
        sm.wire(entry, "out", from, "in");
        sm.wire(from, "out", to, "in", opts("duration", 0f), "rule");
        sm.nest("rule", rule.build());

        IRNode out = root.add(NodeTypeIds.OUTPUT_POSE);
        IRNode smNode = root.add(NodeTypeIds.STATE_MACHINE);
        root.wire(smNode, "pose", out, "result");
        root.nest(smNode.id().toString(), sm.build());
        return root.build();
    }

    private static AnimGraphInstance instance(IRGraph ir) {
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(), resolver(constX(CLIP, "spine", 1f, 1f, true)))
                .newInstance();
    }

    private static void setVector(AnimGraphInstance inst, String name, float x, float y, float z) {
        int slot = inst.paramIndex(name);
        inst.setFloat(slot, x);
        inst.setFloat(slot + 1, y);
        inst.setFloat(slot + 2, z);
    }

    // ---- argument gathering ----

    @Test
    void scalarArgumentsAreGatheredInOrder() {
        Probe probe = probe(1);
        IRGraph ir = probedCallHost(
                new GB(IRGraph.ANIMGRAPH),
                (g, call) -> {
                    g.wire(g.add(NodeTypeIds.EXPR_ADD, opts("pin.a", 10f, "pin.b", 0f)), "out", call, "arg0");
                    g.wire(g.add(NodeTypeIds.EXPR_ADD, opts("pin.a", 20f, "pin.b", 0f)), "out", call, "arg1");
                    g.wire(g.add(NodeTypeIds.EXPR_ADD, opts("pin.a", 0.5f, "pin.b", 0f)), "out", call, "arg2");
                },
                "es.lerp");

        instance(ir).update(0.05f);
        // 15 only if the three arrive in order: swapping any two gives 12.5, 15 the other way, or 10
        assertEquals(15f, probe.captured[0], EPS);
    }

    /** Two vectors are six registers; the gather has to lay them out consecutively. */
    @Test
    void vectorArgumentsOccupyThreeRegistersEach() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("a", VarType.VECTOR, 0f);
        g.var("b", VarType.VECTOR, 0f);
        Probe probe = probe(1);
        IRGraph ir = probedCallHost(
                g,
                (gb, call) -> {
                    gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "a")), "out", call, "arg0");
                    gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "b")), "out", call, "arg1");
                },
                "es.distance");

        AnimGraphInstance inst = instance(ir);
        // neither operand is the origin, and neither is zero anywhere: a gather that lays the
        // second argument on top of the first answers 0 (or reads uninitialised scratch), not 5
        setVector(inst, "a", 1f, 2f, 3f);
        setVector(inst, "b", 4f, 2f, 7f);
        inst.update(0.05f);
        assertEquals(5f, probe.captured[0], EPS); // (-3, 0, -4)
    }

    /** A function may return a vector; all three components must survive the call. */
    @Test
    void aFunctionCanReturnAVector() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("a", VarType.VECTOR, 0f);
        g.var("b", VarType.VECTOR, 0f);
        Probe probe = probe(3);
        IRGraph ir = probedCallHost(
                g,
                (gb, call) -> {
                    gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "a")), "out", call, "arg0");
                    gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "b")), "out", call, "arg1");
                },
                "es.cross");

        AnimGraphInstance inst = instance(ir);
        // NOT the textbook x cross y = z: that answers (0, 0, 1), and two of the three assertions
        // would then be indistinguishable from reading a register nobody wrote, since fresh scratch
        // is zero too. These operands give three distinct non-zero components instead.
        setVector(inst, "a", 1f, 2f, 3f);
        setVector(inst, "b", 4f, 5f, 7f);
        inst.update(0.05f);

        assertEquals(-1f, probe.captured[0], EPS); // 2*7 - 3*5
        assertEquals(5f, probe.captured[1], EPS); // 3*4 - 1*7
        assertEquals(-3f, probe.captured[2], EPS); // 1*5 - 2*4
    }

    // ---- the host seam ----

    /**
     * A function reaching the host is the entire point: it is how a graph will ask for velocity,
     * yaw or a bone's position instead of us pre-deriving those in Java and hoping we chose right.
     */
    @Test
    void aFunctionCanReadTheHost() {
        NativeFunctions.register(new NativeFunction() {
            @Override
            public String name() {
                return "test.host_value";
            }

            @Override
            public int[] argWidths() {
                return new int[0];
            }

            @Override
            public int resultWidth() {
                return 1;
            }

            @Override
            public void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase) {
                regs[dstBase] = host instanceof Float value ? value : -1f;
            }
        });

        Probe probe = probe(1);
        IRGraph ir = probedCallHost(new GB(IRGraph.ANIMGRAPH), (g, call) -> {}, "test.host_value");

        AnimGraphInstance inst = instance(ir);

        // no host — the editor preview case, which every host function must tolerate
        inst.update(0.05f);
        assertEquals(-1f, probe.captured[0], EPS);

        inst.setHost(42f);
        inst.update(0.05f);
        assertEquals(42f, probe.captured[0], EPS);
    }

    // ---- compile-time rules ----

    @Test
    void anUnknownFunctionIsACompileErrorThatNamesWhatExists() {
        IRGraph ir = callHost(new GB(IRGraph.ANIMGRAPH), (g, call) -> {}, "es.does_not_exist");

        CompileResult result = AnimGraphCompiler.compile(ir);
        assertFalse(result.success());
        String messages = result.report().messages().toString();
        assertTrue(messages.contains("es.does_not_exist"), messages);
        assertTrue(messages.contains("es.lerp"), "the error should list what is registered: " + messages);
    }

    /**
     * Side effects are refused everywhere.
     *
     * <p>Expression programs are pure derivation (doc 16 D1), and purity is also the precondition for
     * ever running them off the render thread — a rule that has to exist before the first impure
     * function does, not after.
     */
    @Test
    void anImpureFunctionIsRefused() {
        NativeFunctions.register(new NativeFunction() {
            @Override
            public String name() {
                return "test.impure";
            }

            @Override
            public int[] argWidths() {
                return new int[0];
            }

            @Override
            public int resultWidth() {
                return 1;
            }

            @Override
            public boolean pure() {
                return false;
            }

            @Override
            public void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase) {
                regs[dstBase] = 1f;
            }
        });

        IRGraph ir = callHost(new GB(IRGraph.ANIMGRAPH), (g, call) -> {}, "test.impure");

        CompileResult result = AnimGraphCompiler.compile(ir);
        assertFalse(result.success());
        assertTrue(
                result.report().messages().toString().contains("side effects"),
                result.report().messages().toString());
    }

    /** Transition rules run on the same machine, so they can call too. */
    @Test
    void callsWorkInTransitionRulesToo() {
        GB root = new GB(IRGraph.ANIMGRAPH);
        root.var("a", VarType.VECTOR, 0f);
        root.var("b", VarType.VECTOR, 0f);
        Probe probe = probe(1);
        IRGraph ir = ruleHost(
                root,
                (g, call) -> {
                    g.wire(g.add(NodeTypeIds.VAR_GET, opts("var", "a")), "out", call, "arg0");
                    g.wire(g.add(NodeTypeIds.VAR_GET, opts("var", "b")), "out", call, "arg1");
                },
                "es.yaw_between");

        AnimGraphInstance inst = instance(ir);
        setVector(inst, "a", 0f, 0f, 1f); // facing +Z
        setVector(inst, "b", 1f, 0f, 0f); // moving +X
        inst.update(0.05f);
        assertEquals(-90f, probe.captured[0], 1e-3f);
    }

    /**
     * A function that throws must not take the graph with it.
     *
     * <p>This is the precondition for the whole "a mod registers a function" pitch. Unguarded, one
     * third-party arithmetic slip escapes the VM loop, escapes the update, and does it again next
     * frame for every entity on screen — a thousand frozen characters from one bad function, and a
     * stack trace that names our VM rather than its author.
     */
    @Test
    void aThrowingFunctionIsDisabledInsteadOfKillingTheGraph() {
        int[] calls = {0};
        NativeFunctions.register(new NativeFunction() {
            @Override
            public String name() {
                return "test.explodes";
            }

            @Override
            public int[] argWidths() {
                return new int[0];
            }

            @Override
            public int resultWidth() {
                return 1;
            }

            @Override
            public void invoke(@Nullable Object host, float[] regs, int argsBase, int dstBase) {
                calls[0]++;
                regs[dstBase] = 7f;
                throw new IllegalStateException("a third party got it wrong");
            }
        });

        Probe probe = probe(1);
        IRGraph ir = probedCallHost(new GB(IRGraph.ANIMGRAPH), (g, call) -> {}, "test.explodes");

        AnimGraphInstance inst = instance(ir);
        inst.update(0.05f); // must not throw
        assertEquals(
                0f,
                probe.captured[0],
                EPS,
                "a failed call reads zero, not the half-written 7 it managed before throwing");
        assertTrue(NativeFunctions.isDisabled("test.explodes"));

        // and it is not called again: retrying per entity per frame is a stack trace storm
        inst.update(0.05f);
        inst.update(0.05f);
        assertEquals(1, calls[0], "the implementation must be called once, then never again");
        // the rest of the graph kept running, which is what "degraded" has to mean — without this
        // the zero below is unfalsifiable: a graph that stopped evaluating leaves the same zero
        assertEquals(3, probe.calls, "the disabled function must not stop the expression around it");
        assertEquals(0f, probe.captured[0], EPS);
    }
}
