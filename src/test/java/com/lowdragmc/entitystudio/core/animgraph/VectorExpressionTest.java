package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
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
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.Arrays;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Vector maths, end to end through the compiler.
 *
 * <p>A vector is three consecutive slots and three consecutive registers, and the instruction set
 * has no vector instructions — the compiler lowers everything into scalar ones. So what is worth
 * asserting is that the <b>lowering</b> is right (components land where they should, and stay
 * independent), and that the width rules are enforced rather than silently truncating.
 *
 * <p>The closing test is the one that motivated the whole value model: computing {@code Direction}
 * from a velocity vector, which until now could only be done in Java.
 *
 * <h2>Why the host changed</h2>
 *
 * <p>These tests used to hang the expression off an Event Graph, which wrote the result into a
 * variable the test then read out of the parameter block. The Event Graph is a KilaGraph blueprint
 * now and has no such node, so the host here is a <b>pose graph value pin</b> (Blend's alpha) —
 * still one of the two islands {@code ExprCompiler} serves, and still compiled by the same code.
 * See {@link Probe} for how a value wider than that scalar pin is still observed whole.
 *
 * <h2>What was deleted</h2>
 *
 * <p>{@code settingAVectorVariableFromANumberIsACompileError} is gone. It asserted the compiler
 * rejected a Set Variable whose value pin was narrower than the variable ("wants a vector"); that
 * check lived in the Event Graph half of {@code ExprCompiler} and went with it — no code in
 * {@code core} produces that message any more, so the test could only ever have been kept alive by
 * weakening it into something that passes. The equivalent rule now lives one layer up, in the
 * KilaGraph node ({@code runtime/eventgraph/EsEventNodes} Set Variable, which spreads the incoming
 * components across the variable's width) and in the blueprint's own connection rule
 * ({@code EsEventGraphModel#canConnect}, widths must be compatible). Neither is core's, and neither
 * is covered here.
 *
 * <h2>What was added</h2>
 *
 * <p>{@link #dotIsTheSumOfProductsOverEveryComponent}. A review of the migration found a test called
 * {@code lengthAndDot} that only ever built a Length node — {@code EXPR_DOT} had no coverage in the
 * suite at all. It is split in two now, and the half that was only a name is a real graph.
 */
class VectorExpressionTest {

    private static final float EPS = 1e-4f;

    @BeforeEach
    void registerFunctions() {
        NativeFunctions.clear();
        NativeMath.registerAll();
    }

    /**
     * The observation point: a native function that records every component it is handed.
     *
     * <p><b>Why this and not "read the pin".</b> Both hosts {@code ExprCompiler} still has narrow a
     * value to ONE float — a value pin reads {@code regs[resultRegister()]}, a transition rule reads
     * {@code > 0.5}. Half of what these tests exist to check is that components 1..n survive the
     * lowering, and asserting only the first one leaves exactly the hole a Break Vector Y/Z bug
     * lives in. An argument block is where a wide value is still wide, so that is where it is read.
     *
     * <p>This is not the softer check. {@code ExprCompiler.compileCall} refuses an argument whose
     * width does not match the declaration, so a value that lost components fails the <i>compile</i>
     * rather than an assertion, and every component that does arrive is compared against a distinct
     * number.
     */
    private static final class Probe implements NativeFunction {
        static final String NAME = "test.probe";

        private final int width;
        /** NaN until the probe actually runs, so a host that never evaluates the pin goes red. */
        final float[] captured;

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
     *
     * <p>Blend's two pose inputs are deliberately left unconnected (bind pose, one compile warning
     * each): nothing here is about the pose, only about the expression feeding the pin.
     */
    private static IRGraph pinHost(GB g, BiConsumer<GB, IRNode> wireAlpha) {
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        g.wire(blend, "pose", out, "result");
        wireAlpha.accept(g, blend);
        return g.build();
    }

    /** The same host with a {@link Probe} call between the expression and the pin. */
    private static IRGraph probeHost(GB g, BiConsumer<GB, IRNode> wireArgument) {
        return pinHost(g, (gb, blend) -> {
            IRNode call = gb.add(NodeTypeIds.EXPR_CALL, opts("fn", Probe.NAME));
            gb.wire(call, "out", blend, "alpha");
            wireArgument.accept(gb, call);
        });
    }

    private static AnimGraphInstance instance(IRGraph ir) {
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(), resolver()).newInstance();
    }

    private static void setVector(AnimGraphInstance inst, String name, float x, float y, float z) {
        int slot = inst.paramIndex(name);
        inst.setFloat(slot, x);
        inst.setFloat(slot + 1, y);
        inst.setFloat(slot + 2, z);
    }

    // ---- the lowering ----

    @Test
    void makeVectorWritesThreeIndependentComponents() {
        Probe probe = probe(3);
        IRGraph ir = probeHost(
                new GB(IRGraph.ANIMGRAPH),
                (g, call) -> g.wire(
                        g.add(NodeTypeIds.EXPR_MAKE_VECTOR, opts("pin.x", 1f, "pin.y", 2f, "pin.z", 3f)),
                        "out",
                        call,
                        "arg0"));

        instance(ir).update(0.05f);

        assertEquals(1f, probe.captured[0], EPS);
        assertEquals(2f, probe.captured[1], EPS);
        assertEquals(3f, probe.captured[2], EPS);
    }

    @Test
    void breakVectorTakesTheComponentTheWireLeavesFrom() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("v", VarType.VECTOR, 0f);
        Probe probe = probe(1); // a width-3 value reaching this argument would not compile
        IRGraph ir = probeHost(g, (gb, call) -> {
            IRNode get = gb.add(NodeTypeIds.VAR_GET, opts("var", "v"));
            IRNode split = gb.add(NodeTypeIds.EXPR_BREAK_VECTOR);
            gb.wire(get, "out", split, "in");
            gb.wire(split, "y", call, "arg0"); // the middle component, by port name
        });

        AnimGraphInstance inst = instance(ir);
        setVector(inst, "v", 10f, 20f, 30f);
        inst.update(0.05f);

        assertEquals(20f, probe.captured[0], EPS);
    }

    @Test
    void addAndScaleWorkComponentWise() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("a", VarType.VECTOR, 0f);
        Probe probe = probe(3);
        IRGraph ir = probeHost(g, (gb, call) -> {
            IRNode get = gb.add(NodeTypeIds.VAR_GET, opts("var", "a"));
            IRNode one = gb.add(NodeTypeIds.EXPR_MAKE_VECTOR, opts("pin.x", 1f, "pin.y", 1f, "pin.z", 1f));
            IRNode sum = gb.add(NodeTypeIds.EXPR_VEC_ADD);
            gb.wire(get, "out", sum, "a");
            gb.wire(one, "out", sum, "b");
            IRNode scaled = gb.add(NodeTypeIds.EXPR_VEC_SCALE, opts("pin.scale", 2f));
            gb.wire(sum, "out", scaled, "vector");
            gb.wire(scaled, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        setVector(inst, "a", 1f, 2f, 3f);
        inst.update(0.05f);

        assertEquals(4f, probe.captured[0], EPS); // (1+1)*2
        assertEquals(6f, probe.captured[1], EPS); // (2+1)*2
        assertEquals(8f, probe.captured[2], EPS); // (3+1)*2
    }

    @Test
    void lengthOfAVector() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("v", VarType.VECTOR, 0f);
        Probe probe = probe(1);
        IRGraph ir = probeHost(g, (gb, call) -> {
            IRNode get = gb.add(NodeTypeIds.VAR_GET, opts("var", "v"));
            IRNode length = gb.add(NodeTypeIds.EXPR_LENGTH);
            gb.wire(get, "out", length, "in");
            gb.wire(length, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        setVector(inst, "v", 3f, 0f, 4f);
        inst.update(0.05f);
        assertEquals(5f, probe.captured[0], EPS);

        setVector(inst, "v", 0f, 0f, 0f);
        inst.update(0.05f);
        assertEquals(0f, probe.captured[0], EPS); // and no NaN
    }

    /**
     * Dot lowers to one multiply per component and a chain of adds — no vector opcode.
     *
     * <p>This node had <b>no test at all</b> before: the case above was called {@code lengthAndDot}
     * and never built a Dot node, so {@code ExprCompiler.compileDot} was reachable only through
     * {@code Length}, which passes the same vector as both operands and therefore cannot tell the
     * two argument registers apart. A dot that read {@code a} twice was green.
     */
    @Test
    void dotIsTheSumOfProductsOverEveryComponent() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("a", VarType.VECTOR, 0f);
        g.var("b", VarType.VECTOR, 0f);
        Probe probe = probe(1);
        IRGraph ir = probeHost(g, (gb, call) -> {
            IRNode dot = gb.add(NodeTypeIds.EXPR_DOT);
            gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "a")), "out", dot, "a");
            gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "b")), "out", dot, "b");
            gb.wire(dot, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        // the three products are 10, 18 and 28: no component may be dropped, doubled or swapped
        // for another without changing the total, and a·a (49) or b·b (110) are nowhere near it
        setVector(inst, "a", 2f, 3f, 4f);
        setVector(inst, "b", 5f, 6f, 7f);
        inst.update(0.05f);
        assertEquals(56f, probe.captured[0], EPS);
    }

    /** Normalizing a zero vector must give zero, not NaN — a NaN here poisons every later blend. */
    @Test
    void normalizeOfZeroIsZeroNotNaN() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("v", VarType.VECTOR, 0f);
        Probe probe = probe(3);
        IRGraph ir = probeHost(g, (gb, call) -> {
            IRNode get = gb.add(NodeTypeIds.VAR_GET, opts("var", "v"));
            IRNode normalize = gb.add(NodeTypeIds.EXPR_NORMALIZE);
            gb.wire(get, "out", normalize, "in");
            gb.wire(normalize, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        setVector(inst, "v", 0f, 0f, 0f);
        inst.update(0.05f);

        for (int c = 0; c < 3; c++) {
            assertFalse(Float.isNaN(probe.captured[c]), "component " + c);
            assertEquals(0f, probe.captured[c], EPS);
        }

        setVector(inst, "v", 0f, 5f, 0f);
        inst.update(0.05f);
        assertEquals(0f, probe.captured[0], EPS);
        assertEquals(1f, probe.captured[1], EPS);
        assertEquals(0f, probe.captured[2], EPS);
    }

    // ---- width rules ----

    @Test
    void aVectorWiredIntoANumberPinIsACompileError() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("v", VarType.VECTOR, 0f);
        IRGraph ir = pinHost(g, (gb, blend) -> {
            IRNode add = gb.add(NodeTypeIds.EXPR_ADD);
            gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "v")), "out", add, "a"); // vector into a number pin
            gb.wire(add, "out", blend, "alpha");
        });

        CompileResult result = AnimGraphCompiler.compile(ir);
        assertFalse(result.success());
        assertTrue(
                result.report().messages().toString().contains("takes a number"),
                result.report().messages().toString());
    }

    @Test
    void aNumberWiredIntoAVectorPinIsACompileError() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("s", VarType.FLOAT, 0f);
        IRGraph ir = pinHost(g, (gb, blend) -> {
            IRNode length = gb.add(NodeTypeIds.EXPR_LENGTH);
            gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "s")), "out", length, "in"); // number into a vector pin
            gb.wire(length, "out", blend, "alpha");
        });

        CompileResult result = AnimGraphCompiler.compile(ir);
        assertFalse(result.success());
        assertTrue(
                result.report().messages().toString().contains("takes a vector"),
                result.report().messages().toString());
    }

    // ---- the case the whole value model exists for ----

    /**
     * {@code Direction} computed from a velocity vector, in the graph.
     *
     * <p>This is the calculation {@code StudioPrefabInstances.derive()} does in Java today —
     * {@code atan2(-x, z)} against the entity's yaw, wrapped. Being able to express it here is the
     * difference between a platform and a fixed set of eight numbers we chose for everyone.
     */
    @Test
    void directionCanBeComputedFromVelocityInsteadOfInJava() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("velocity", VarType.VECTOR, 0f);
        g.var("yaw", VarType.FLOAT, 0f);
        Probe probe = probe(1);
        IRGraph ir = probeHost(g, (gb, call) -> {
            IRNode velocity = gb.add(NodeTypeIds.VAR_GET, opts("var", "velocity"));
            IRNode split = gb.add(NodeTypeIds.EXPR_BREAK_VECTOR);
            gb.wire(velocity, "out", split, "in");

            // -x
            IRNode negX = gb.add(NodeTypeIds.EXPR_MUL, opts("pin.b", -1f));
            gb.wire(split, "x", negX, "a");
            // atan2(-x, z) → the heading the entity is actually travelling
            IRNode heading = gb.add(NodeTypeIds.EXPR_ATAN2);
            gb.wire(negX, "out", heading, "a");
            gb.wire(split, "z", heading, "b");
            // heading - yaw, wrapped into (-180, 180]
            IRNode relative = gb.add(NodeTypeIds.EXPR_SUB);
            gb.wire(heading, "out", relative, "a");
            gb.wire(gb.add(NodeTypeIds.VAR_GET, opts("var", "yaw")), "out", relative, "b");
            IRNode wrapped = gb.add(NodeTypeIds.EXPR_WRAP_DEGREES);
            gb.wire(relative, "out", wrapped, "in");
            gb.wire(wrapped, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);

        // travelling +Z (south) while facing +Z → straight ahead
        setVector(inst, "velocity", 0f, 0f, 4f);
        inst.setFloat(inst.paramIndex("yaw"), 0f);
        inst.update(0.05f);
        assertEquals(0f, probe.captured[0], 1e-3f);

        // travelling +X while still facing +Z → 90° to one side
        setVector(inst, "velocity", 4f, 0f, 0f);
        inst.update(0.05f);
        assertEquals(-90f, probe.captured[0], 1e-3f);

        // and turning the body to match brings it back to straight ahead
        inst.setFloat(inst.paramIndex("yaw"), -90f);
        inst.update(0.05f);
        assertEquals(0f, probe.captured[0], 1e-3f);
    }

    // ---- the pin itself, with no probe in the way ----

    /**
     * Reading a component through a <b>pose graph value pin</b>.
     *
     * <p>Every other test here reads its answer out of a {@link Probe} argument block, and that is
     * exactly why this one must not: it is the only assertion that runs the whole path a shipped
     * graph runs — pin → {@code ValuePin.eval} → blend weight → pose. Which component you get is
     * decided by the output pin the wire leaves from, so a compiler that forgets to pass it does not
     * fail; it silently answers a different question.
     */
    @Test
    void aPoseGraphValuePinReadsTheComponentTheWireLeftFrom() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("v", VarType.VECTOR, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode low = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "low", "loop", "Loop"));
        IRNode high = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "high", "loop", "Loop"));
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "v"));
        IRNode split = g.add(NodeTypeIds.EXPR_BREAK_VECTOR);
        g.wire(low, "pose", blend, "a");
        g.wire(high, "pose", blend, "b");
        g.wire(blend, "pose", out, "result");
        g.wire(get, "out", split, "in");
        g.wire(split, "z", blend, "alpha"); // Z, deliberately not X

        AnimGraphInstance inst = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(constX("low", "spine", 0f, 1f, true), constX("high", "spine", 10f, 1f, true)))
                .newInstance();
        int slot = inst.paramIndex("v");
        inst.setFloat(slot, 1f); // X — what a dropped port would read
        inst.setFloat(slot + 1, 0f);
        inst.setFloat(slot + 2, 0.25f); // Z — what the wire actually asks for
        inst.update(0.05f);

        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        assertEquals(2.5f, pose.tx(1), 1e-4f, "alpha should be Z (0.25), not X (1.0)");
    }
}
