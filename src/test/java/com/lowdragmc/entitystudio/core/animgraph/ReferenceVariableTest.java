package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A variable that holds an object instead of numbers — design doc 14 §7.4.
 *
 * <p><b>What this class is really guarding.</b> The parameter block is a {@code float[]} and every
 * variable in it is found by an offset computed from the widths of the ones before it. A value that
 * is not a number therefore has two ways to go wrong, and both are silent:
 *
 * <ul>
 *   <li>if it took a slot it does not use, every variable after it reads somebody else's number;</li>
 *   <li>if it takes no slot but something still asks for its offset, that offset belongs to the
 *       <i>next</i> variable — so reading the reference from an expression compiles, runs, and
 *       yields a plausible float.</li>
 * </ul>
 *
 * <p>Neither produces an exception, a warning, or a visibly broken frame. The tests below are
 * therefore mostly about <b>things that must be refused</b> rather than things that must work, and
 * the assertions are on compile errors and on the offsets of the variables standing <i>next to</i>
 * the reference — which is where the damage would show.
 *
 * <p>The type used here is registered by the test, not by {@code runtime}: {@code core} must be able
 * to lay out, compile against and refuse a reference type it has never heard of, exactly as
 * {@code CustomVarTypeTest} does for a numeric width nobody anticipated.
 */
class ReferenceVariableTest {

    private static final float EPS = 1e-4f;

    /** Something core certainly does not know about. Its identity is all this test needs. */
    interface Mover {
    }

    private static final VarType MOVER = register("test:mover", Mover.class);
    /** A second reference type, for the "two references do not become interchangeable" checks. */
    private static final VarType OTHER = register("test:other", Runnable.class);

    /** Made, not registered: a reference type is its value class and needs no table (doc 39 §4.1). */
    private static VarType register(String id, Class<?> valueClass) {
        return VarType.reference(id, id, valueClass, 0xFF123456);
    }

    private static AnimGraphInstance instance(IRGraph ir) {
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(), resolver()).newInstance();
    }

    private static GB hostGraph() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        return g;
    }

    /**
     * A state body that plays nothing: an Output Pose with nothing wired into it, which the
     * compiler fills with the bind pose and one warning. The pose is not what the rule test is
     * about — the rule is.
     */
    private static IRGraph bindPoseBody() {
        GB body = new GB(IRGraph.ANIMGRAPH);
        body.add(NodeTypeIds.OUTPUT_POSE);
        return body.build();
    }

    // ---- the type itself

    @Test
    void aReferenceTypeIsZeroWideAndCarriesItsClass() {
        assertEquals(0, MOVER.width());
        assertTrue(MOVER.isReference());
        assertSame(Mover.class, MOVER.valueClass());
        // and the ordinary types are unaffected by the concept existing
        assertFalse(VarType.FLOAT.isReference());
        assertNull(VarType.FLOAT.valueClass());
        assertEquals(3, VarType.VECTOR.width());
    }

    /**
     * {@code width() > 0} is the single mechanical rule everything downstream leans on (doc 14
     * §7.4). If a reference could be built with components, that rule would stop being a rule and
     * every consumer would need to learn a second question.
     */
    @Test
    void aNumericTypeStillCannotBeDeclaredWithNoComponents() {
        assertThrows(IllegalArgumentException.class, () -> new VarType(
                "test:empty", "Empty", VarType.Widget.CONTINUOUS, new String[0], new float[0], 0));
    }

    // ---- layout

    /**
     * The variable declared after a reference must sit where it would if the reference were not
     * there at all.
     *
     * <p>This is the assertion that catches a reference having been given a slot: the numbers still
     * look fine on the reference itself (it has none to look at), and {@code after} is the only
     * witness. The default is deliberately not zero, so reading the wrong slot answers 0 rather
     * than accidentally answering right.
     */
    @Test
    void aReferenceOccupiesNoSlotAndDoesNotPushWhatFollowsIt() {
        GB host = hostGraph();
        host.var("before", VarType.FLOAT, 3f);
        host.varRef("mover", MOVER);
        host.var("after", VarType.FLOAT, 7f);

        AnimGraphInstance inst = instance(host.build());
        ParameterTable params = inst.binding().graph().params();

        assertEquals(2, params.slotCount(), "two floats and nothing for the reference");
        assertEquals(0, inst.paramIndex("before"));
        assertEquals(1, inst.paramIndex("after"));
        assertEquals(3f, inst.getParam(inst.paramIndex("before")), EPS);
        assertEquals(7f, inst.getParam(inst.paramIndex("after")), EPS);
    }

    /**
     * Asking a reference for a parameter slot has to answer "there isn't one".
     *
     * <p>Returning the shared offset instead is the whole failure mode: it is a valid index into the
     * float block, so every read succeeds and returns the neighbour's value.
     */
    @Test
    void aReferenceHasNoParameterSlot() {
        GB host = hostGraph();
        host.varRef("mover", MOVER);
        host.var("after", VarType.FLOAT, 7f);

        AnimGraphInstance inst = instance(host.build());
        assertEquals(-1, inst.paramIndex("mover"));
        // and specifically NOT the slot its neighbour lives at
        assertNotEquals(inst.paramIndex("after"), inst.paramIndex("mover"));
    }

    @Test
    void referencesAreNumberedInTheirOwnLane() {
        GB host = hostGraph();
        host.varRef("first", MOVER);
        host.var("middle", VarType.VECTOR, 0f);
        host.varRef("second", OTHER);

        AnimGraphInstance inst = instance(host.build());
        ParameterTable params = inst.binding().graph().params();

        assertEquals(2, params.refCount());
        assertEquals(3, params.slotCount(), "only the vector is in the float block");
        assertEquals(0, inst.refIndex("first"));
        assertEquals(1, inst.refIndex("second"));
        assertEquals(-1, inst.refIndex("middle"), "a number is not in the reference lane");
        assertEquals(-1, inst.refIndex("nosuchvariable"));
    }

    @Test
    void theLaneStartsEmptyAndRemembersWhatIsPutInIt() {
        GB host = hostGraph();
        host.varRef("mover", MOVER);
        AnimGraphInstance inst = instance(host.build());

        int index = inst.refIndex("mover");
        assertNull(inst.getRef(index), "nothing has resolved yet");

        Mover value = new Mover() {
        };
        inst.setRef(index, value);
        assertSame(value, inst.getRef(index));

        // and back to nothing, which is a real state: the mount got off
        inst.setRef(index, null);
        assertNull(inst.getRef(index));
    }

    /** A stale editor row can ask about a lane that no longer has that many entries. */
    @Test
    void anOutOfRangeLaneAccessIsNotAnException() {
        AnimGraphInstance inst = instance(hostGraph().build());
        assertEquals(0, inst.refCount());
        assertNull(inst.getRef(0));
        assertNull(inst.getRef(-1));
        inst.setRef(4, new Object());   // must not throw
    }

    // ---- the refusals

    /**
     * <b>The test this whole design turns on.</b>
     *
     * <p>{@code ExprProgram} is a register machine over floats, so a reference cannot be read from a
     * pose-graph expression — not "is awkward to", cannot. Without the refusal the compile succeeds:
     * the getter asks for a slot, gets the offset the reference shares with the variable after it,
     * and emits a load. The graph then runs forever, blending on a number that belongs to something
     * else. Here the neighbour's value is 7, which is exactly what a blend alpha would silently
     * become.
     */
    @Test
    void readingAReferenceFromAPoseGraphExpressionIsACompileError() {
        GB host = new GB(IRGraph.ANIMGRAPH);
        host.varRef("mover", MOVER);
        host.var("after", VarType.FLOAT, 7f);
        IRNode out = host.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = host.add(NodeTypeIds.BLEND);
        host.wire(blend, "pose", out, "result");
        host.wire(host.add(NodeTypeIds.VAR_GET, opts("var", "mover")), "out", blend, "alpha");

        CompileResult result = AnimGraphCompiler.compile(host.build());

        assertFalse(result.success(), "a reference in an expression must not compile");
        String messages = result.report().messages().toString();
        assertTrue(messages.contains("mover"), messages);
        assertTrue(messages.contains("reference"), messages);
        // and it must not be reported as a missing variable, which is what a bare slot lookup says
        assertFalse(messages.contains("unknown variable"), messages);
    }

    /**
     * The other island {@code ExprCompiler} serves. Same machine, same impossibility — and a
     * transition rule is the worse place to get it wrong, because a wrong number there does not
     * blend visibly, it just takes a different branch.
     */
    @Test
    void readingAReferenceFromATransitionRuleIsACompileError() {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode ruleResult = rule.add(NodeTypeIds.RESULT);
        rule.wire(rule.add(NodeTypeIds.VAR_GET, opts("var", "mover")), "out", ruleResult, "in");

        GB machine = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = machine.add(NodeTypeIds.ENTRY);
        IRNode idle = machine.add(NodeTypeIds.STATE, opts("name", "Idle"));
        IRNode walk = machine.add(NodeTypeIds.STATE, opts("name", "Walk"));
        machine.nest(idle.id().toString(), bindPoseBody());
        machine.nest(walk.id().toString(), bindPoseBody());
        machine.wire(entry, "out", idle, "in");
        machine.wire(idle, "out", walk, "in", Map.of("duration", 0.2f), "rule-a");
        machine.nest("rule-a", rule.build());

        GB host = new GB(IRGraph.ANIMGRAPH);
        host.varRef("mover", MOVER);
        host.var("after", VarType.FLOAT, 7f);
        IRNode out = host.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machineNode = host.add(NodeTypeIds.STATE_MACHINE);
        host.wire(machineNode, "pose", out, "result");
        host.nest(machineNode.id().toString(), machine.build());

        CompileResult result = AnimGraphCompiler.compile(host.build());

        assertFalse(result.success());
        String messages = result.report().messages().toString();
        assertTrue(messages.contains("mover"), messages);
        assertTrue(messages.contains("reference"), messages);
    }

    @Test
    void aReferenceCannotCarryNumbers() {
        assertThrows(IllegalArgumentException.class,
                () -> new IRVariable("mover", MOVER, new float[]{1f}));
    }

    /**
     * A placeholder for an absent mod's reference type must be zero-wide too.
     *
     * <p>A width-1 stand-in is the same slot-shifting bug as above, arriving by a different route:
     * the document loads, and every variable declared after the missing one reads its neighbour's
     * value. Which is worse than the reference being unavailable, and much harder to attribute.
     */
    /**
     * <b>Design doc 39's own V3 gate: one graph, two instances, different clips, different poses.</b>
     *
     * <p>⚠️⚠️ Everything else about the driven pin is asserted on a single instance, which cannot
     * see the thing most likely to be wrong here: a binding is <b>shared by the whole crowd</b>, and
     * the clips a variable names are bound and cached on it. Only the immutable half may live there
     * — the binding, the sampler, the curve map. Put the playhead or the sample cursors there too
     * and two entities pointing one variable at two clips would read each other's state, which no
     * single-instance test can catch and which looks like an intermittent animation glitch.
     */
    @Test
    void twoInstancesOfOneGraphPlayWhicheverClipTheirOwnVariableNames() {
        VarType clipType = VarType.reference("test:clip", "Clip", String.class, 0);
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.varRef("Which", clipType, "a");
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "never_played"));
        IRNode which = g.add(NodeTypeIds.VAR_GET, opts("var", "Which"));
        g.wire(which, "out", player, "clip");
        g.wire(player, "pose", out, "result");

        AnimGraphBinding binding = AnimGraphBinding.bind(compileOk(g.build()), skeleton3(),
                resolver(TestGraphs.constX("a", "spine", 1f, 1f, true),
                        TestGraphs.constX("b", "spine", 7f, 1f, true)));

        AnimGraphInstance first = binding.newInstance();
        AnimGraphInstance second = binding.newInstance();
        // the declared default reaches both, with nobody writing the lane
        assertEquals(1f, spineX(first), EPS, "the first takes the declared default");
        assertEquals(1f, spineX(second), EPS, "and so does the second");

        second.setRef(second.refIndex("Which"), "b");
        assertEquals(7f, spineX(second), EPS, "the second follows its own variable");
        assertEquals(1f, spineX(first), EPS, "and the first is untouched by it");

        // ...and back, so a shared cache cannot pass by having simply stuck on the first answer
        second.setRef(second.refIndex("Which"), "a");
        first.setRef(first.refIndex("Which"), "b");
        assertEquals(1f, spineX(second), EPS, "the second went back");
        assertEquals(7f, spineX(first), EPS, "the first moved on");
    }

    private static float spineX(AnimGraphInstance instance) {
        instance.update(0f);
        com.lowdragmc.entitystudio.core.skeleton.LocalPose pose =
                new com.lowdragmc.entitystudio.core.skeleton.LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    @Test
    void aPlaceholderForAnAbsentReferenceTypeTakesNoSlotEither() {
        // The shape EsVarTypes.recorded() hands back for an id this build cannot resolve at a
        // recorded width of zero — see EsVarTypesTest#anUnresolvableTypeKeepsTheWidthTheDocumentRecorded
        // for where that decision is made. What is under test here is what core does with it.
        VarType placeholder = VarType.reference("somemod:goneref", "somemod:goneref", Object.class, 0);
        assertEquals(0, placeholder.width());
        assertTrue(placeholder.isReference());

        GB host = hostGraph();
        host.varRef("missing", placeholder);
        host.var("after", VarType.FLOAT, 5f);
        AnimGraphInstance inst = instance(host.build());
        assertEquals(0, inst.paramIndex("after"));
        assertEquals(5f, inst.getParam(inst.paramIndex("after")), EPS);
    }
}
