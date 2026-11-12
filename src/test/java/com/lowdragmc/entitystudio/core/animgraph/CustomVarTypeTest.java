package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A variable type the compiler has never heard of.
 *
 * <p>This is the test that decides whether "a type is whatever width it says" means anything. It is
 * easy for every consumer to quietly assume the four built-ins — a width-4 value read as a scalar
 * loses three components with no error anywhere. So everything here uses a type {@code core} does
 * not define, and checks it survives the whole path: declaration → parameter layout →
 * per-component defaults → expression.
 *
 * <p>⚠️ The type is <b>made, not registered</b>. There was a registry and three tests here about
 * it; it is gone (design doc 39 §4.1) — a type is a {@code TypeHandle} and its lane is derived from
 * the Java class, so nothing has to be told about one. {@code EsVarTypesTest} asserts the
 * derivation that replaced it.
 *
 * <h2>Why the host changed</h2>
 *
 * <p>The expression half of these tests used to hang off an Event Graph, which wrote the result
 * back into a variable the test read out of the parameter block. The Event Graph is a KilaGraph
 * blueprint now and has no such node; the host here is a <b>pose graph value pin</b> (Blend's
 * alpha), which is still one of the two islands {@code ExprCompiler} serves. A value pin narrows
 * its result to a single float, so the wide cases read their answer out of a {@link Probe}
 * argument block instead of degrading to "check component 0" — see {@link Probe}.
 *
 * <p>The last leg of the old path, <b>write a width-4 value back into a width-4 variable</b>, has
 * no equivalent left in {@code core}: nothing in the pose graph writes a variable. It moved to
 * {@code runtime/eventgraph/EsEventNodes}' Set Variable node (which spreads the incoming components
 * across {@code ParameterTable.widthOf}) and is not covered by this class any more. What is still
 * covered here is everything up to that point — the layout, the defaults, and the value arriving
 * at a consumer with all four components intact.
 */
class CustomVarTypeTest {

    private static final float EPS = 1e-4f;

    /**
     * Four components with defaults that are all different, so any code that spreads one value
     * across the lot, or reads only the first, produces a visibly wrong number rather than a
     * plausible one.
     */
    private static final VarType VECTOR4 = new VarType(
            "test:vector4",
            "Vector4",
            VarType.Widget.CONTINUOUS,
            new String[] {"X", "Y", "Z", "W"},
            new float[] {1f, 2f, 3f, 4f},
            0xFF00FFFF);

    @BeforeEach
    void registerFunctions() {
        NativeFunctions.clear();
        NativeMath.registerAll();
    }

    /**
     * The observation point: a native function that records every component it is handed.
     *
     * <p>Both hosts {@code ExprCompiler} still has narrow a value to ONE float — a value pin reads
     * {@code regs[resultRegister()]}, a transition rule reads {@code > 0.5}. The entire point of
     * this class is that components 1..3 of a registered width-4 type are not quietly lost, so
     * asserting only the first one would turn every test below into a test of nothing. An argument
     * block is where a wide value is still wide.
     *
     * <p>It is also not the weaker check: {@code ExprCompiler.compileCall} refuses an argument whose
     * width does not match the declaration, so a value that lost components fails the <i>compile</i>
     * rather than an assertion.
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

    /** A bare host: just an Output Pose, for the tests that only look at the parameter layout. */
    private static GB hostGraph() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        return g;
    }

    /**
     * Output Pose ← Blend, with {@code wireAlpha} free to build whatever feeds Blend's alpha pin.
     * Blend's pose inputs are left unconnected (bind pose, one warning each) — the pose is not what
     * is under test.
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

    // ⚠️ The two tests that were here asserted the registry: that a registered type was found by
    // id and listed, and that registering an id twice was refused. There is no registry (doc 39
    // §4.1) — a type is a TypeHandle and its lane is derived from the Java class, so nothing has to
    // be told about one and there is no id to collide. EsVarTypesTest asserts the derivation that
    // replaced them.

    @Test
    void aTypeMustHaveOneDefaultPerComponent() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new VarType(
                        "test:mismatched",
                        "Bad",
                        VarType.Widget.CONTINUOUS,
                        new String[] {"X", "Y"},
                        new float[] {0f},
                        0));
    }

    // ---- through the compiler ----

    @Test
    void aCustomWidthOccupiesThatManySlotsAndKeepsItsOwnDefaults() {
        GB host = hostGraph();
        host.varTyped("quat", VECTOR4);
        host.var("after", VarType.FLOAT, 9f);

        AnimGraphInstance inst = instance(host.build());
        ParameterTable params = inst.binding().graph().params();

        assertEquals(5, params.slotCount(), "4 + 1");
        int slot = inst.paramIndex("quat");
        assertEquals(1f, inst.getParam(slot), EPS);
        assertEquals(2f, inst.getParam(slot + 1), EPS);
        assertEquals(3f, inst.getParam(slot + 2), EPS);
        assertEquals(4f, inst.getParam(slot + 3), EPS);
        // and the scalar after it is pushed along by four, not by one
        assertEquals(9f, inst.getParam(inst.paramIndex("after")), EPS);
    }

    /**
     * The whole value has to reach the expression.
     *
     * <p>Length over four components is the sharpest check available: if the getter read only the
     * first slot — which is what a hardcoded "width 3 means vector, else scalar" does — the answer
     * would be 1 rather than 5.744, and nothing would report an error. A getter that stopped at
     * three would answer sqrt(24), not sqrt(33).
     */
    @Test
    void vectorMathsWorksOnAWidthItWasNeverWrittenFor() {
        GB host = new GB(IRGraph.ANIMGRAPH);
        host.varTyped("v", VECTOR4);
        Probe probe = probe(1);
        IRGraph ir = probeHost(host, (g, call) -> {
            IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "v"));
            IRNode length = g.add(NodeTypeIds.EXPR_LENGTH);
            g.wire(get, "out", length, "in");
            g.wire(length, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        int slot = inst.paramIndex("v");
        inst.setFloat(slot, 2f);
        inst.setFloat(slot + 1, 2f);
        inst.setFloat(slot + 2, 4f);
        inst.setFloat(slot + 3, 3f); // sqrt(4+4+16+9) = 5.744...

        inst.update(0.05f);
        assertEquals((float) Math.sqrt(33f), probe.captured[0], EPS);
    }

    /**
     * A width-4 value stays four components wide all the way to its consumer.
     *
     * <p>The old shape of this test wrote the result back into a width-4 variable and read the four
     * slots out of the parameter block; the write-back node is gone with the Event Graph (see the
     * class javadoc). What it was really guarding — that {@code Scale} on a width the compiler was
     * never written for produces four scaled components rather than one scaled and three stale —
     * is guarded here instead, one distinct expected number per component.
     */
    @Test
    void aCustomWidthTravelsThroughAnExpressionWhole() {
        GB host = new GB(IRGraph.ANIMGRAPH);
        host.varTyped("a", VECTOR4);
        Probe probe = probe(4);
        IRGraph ir = probeHost(host, (g, call) -> {
            IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "a"));
            IRNode scale = g.add(NodeTypeIds.EXPR_VEC_SCALE, opts("pin.scale", 2f));
            g.wire(get, "out", scale, "vector");
            g.wire(scale, "out", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        int in = inst.paramIndex("a");
        for (int c = 0; c < 4; c++) {
            inst.setFloat(in + c, c + 1);
        }
        inst.update(0.05f);

        for (int c = 0; c < 4; c++) {
            assertEquals((c + 1) * 2f, probe.captured[c], EPS, "component " + c);
        }
    }

    /** Adding a Vector3 to a Vector4 is nothing at all, and has to be said at compile time. */
    @Test
    void mismatchedWidthsAreACompileError() {
        GB host = new GB(IRGraph.ANIMGRAPH);
        host.varTyped("wide", VECTOR4);
        host.var("narrow", VarType.VECTOR, 0f);

        IRGraph ir = pinHost(host, (g, blend) -> {
            IRNode add = g.add(NodeTypeIds.EXPR_VEC_ADD);
            g.wire(g.add(NodeTypeIds.VAR_GET, opts("var", "wide")), "out", add, "a");
            g.wire(g.add(NodeTypeIds.VAR_GET, opts("var", "narrow")), "out", add, "b");
            IRNode length = g.add(NodeTypeIds.EXPR_LENGTH);
            g.wire(add, "out", length, "in");
            g.wire(length, "out", blend, "alpha");
        });

        CompileResult result = AnimGraphCompiler.compile(ir);
        assertFalse(result.success());
        String messages = result.report().messages().toString();
        assertTrue(messages.contains("same width"), messages);
        assertTrue(messages.contains("4") && messages.contains("3"), messages);
    }

    /** The fourth component is reachable by name, at no instruction cost. */
    @Test
    void theExtraComponentCanBeSelectedByPortName() {
        GB host = new GB(IRGraph.ANIMGRAPH);
        host.varTyped("v", VECTOR4);
        // width 1: if the wire's 'w' port were ignored the whole width-4 value would arrive here
        // and the compile would fail, and if it selected the wrong component the number is wrong
        Probe probe = probe(1);
        IRGraph ir = probeHost(host, (g, call) -> {
            IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "v"));
            g.wire(get, "w", call, "arg0");
        });

        AnimGraphInstance inst = instance(ir);
        int slot = inst.paramIndex("v");
        inst.setFloat(slot, 10f);
        inst.setFloat(slot + 1, 20f);
        inst.setFloat(slot + 2, 30f);
        inst.setFloat(slot + 3, 42f);
        inst.update(0.05f);
        assertEquals(42f, probe.captured[0], EPS);
    }

    @Test
    void theTypeCarriesEnoughForAnEditorToDrawIt() {
        assertEquals(4, VECTOR4.width());
        assertEquals("Vector4", VECTOR4.displayName());
        assertEquals("W", VECTOR4.componentName(3));
        assertEquals(VarType.Widget.CONTINUOUS, VECTOR4.widget());
    }

    /**
     * A document naming a type this build cannot resolve — the mod that defined it was removed.
     *
     * <p>Degrading it to Float is worse than it sounds: the next save writes {@code "float"} and the
     * id, the width and every extra default are gone for good, so merely <i>opening</i> the file
     * without the mod corrupts it. Worse still at runtime, a narrower stand-in shifts every variable
     * after it onto the wrong slot.
     *
     * <p>⚠️ <b>Where that decision is made moved.</b> It used to be {@code VarType.placeholder},
     * which registered a stand-in — and then <i>refused</i> the real type when the mod came back.
     * It is {@code EsVarTypes.recorded} now, keyed on the width the document wrote down, with no
     * registry to poison; {@code EsVarTypesTest} asserts that half. This is still {@code core}'s
     * half: what the parameter layout does with such a type once it has one.
     */
    @Test
    void aTypeThisBuildCannotResolveKeepsItsIdentityAndItsWidth() {
        VarType absent = new VarType(
                "somemod:gone",
                "somemod:gone",
                VarType.Widget.CONTINUOUS,
                new String[] {"X", "Y", "Z", "W"},
                new float[4],
                0xFF9E9E9E);
        assertEquals("somemod:gone", absent.id());
        assertEquals(4, absent.width());

        GB host = hostGraph();
        host.varTyped("missing", absent);
        host.var("after", VarType.FLOAT, 7f);
        AnimGraphInstance inst = instance(host.build());
        assertEquals(4, inst.binding().graph().params().width(0));
        assertEquals(
                7f,
                inst.getParam(inst.paramIndex("after")),
                EPS,
                "the variable after it must still be at the slot the graph was compiled against");
    }
}
