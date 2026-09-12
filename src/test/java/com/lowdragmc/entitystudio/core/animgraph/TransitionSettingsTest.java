package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The transition settings a state machine's wire carries beyond duration and priority — the blend
 * mode, {@code Disabled}, and {@code Min Time Before Re-entry}. Unreal's
 * {@code AnimStateTransitionNode.h:45-104}; the plan and the field-by-field comparison are in
 * memory under {@code entitystudio-transition-settings}.
 *
 * <p>Asserted on the <b>posed skeleton</b>, because a setting that is carried into the compiled
 * graph and then never read looks exactly like a setting that works.
 */
class TransitionSettingsTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-4f;

    /**
     * {@code A(spine x=0) → B(spine x=10)} over one second, fired by the {@code go} variable.
     *
     * @param attrs extra transition attributes, merged over the defaults
     */
    private static AnimGraphInstance machine(Map<String, Object> attrs) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));

        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", "go"));
        rule.wire(get, "out", result, "in");
        sm.nest("rule-ab", rule.build());

        Map<String, Object> all = new LinkedHashMap<>(Map.of("duration", 1f, "priority", 0));
        all.putAll(attrs);
        sm.wire(a, "out", b, "in", all, "rule-ab");

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("go", VarType.BOOL, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(g.build()), skeleton3(),
                resolver(constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true)))
                .newInstance();
        instance.update(0f);
        return instance;
    }

    private static void fire(AnimGraphInstance instance) {
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f);   // takes the transition without advancing it
    }

    private static float spineX(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(SPINE);
    }

    // ============================================================ blend mode

    /**
     * ⚠️⚠️ The default is Unreal's, and it is <b>not linear</b>
     * ({@code UE::Anim::DefaultBlendOption} = {@code HermiteCubic}). Every transition in this
     * project was linear before this setting existed, which is the bug this test would have caught.
     */
    @Test
    void aTransitionWithNoBlendModeSetEasesTheWayUnrealsDefaultDoes() {
        AnimGraphInstance instance = machine(Map.of());
        fire(instance);
        instance.update(0.25f);

        float expected = 10f * AlphaBlendOption.DEFAULT.apply(0.25f);
        assertEquals(expected, spineX(instance), EPS);
        assertTrue(Math.abs(expected - 2.5f) > 0.5f,
                "and it is visibly not the linear 2.5 — otherwise this test proves nothing");
    }

    @Test
    void theBlendModeOnTheWireIsWhatShapesTheCrossfade() {
        for (AlphaBlendOption option : new AlphaBlendOption[]{
                AlphaBlendOption.LINEAR, AlphaBlendOption.CUBIC_IN_OUT, AlphaBlendOption.EXP_IN,
                AlphaBlendOption.CIRCULAR_OUT}) {
            AnimGraphInstance instance = machine(Map.of("blendMode", option.name()));
            fire(instance);
            instance.update(0.3f);
            assertEquals(10f * option.apply(0.3f), spineX(instance), EPS, option.name());
        }
    }

    @Test
    void aBlendModeNameThisBuildDoesNotKnowFallsBackToTheDefaultRatherThanFailingTheCompile() {
        AnimGraphInstance instance = machine(Map.of("blendMode", "SOMETHING_FROM_THE_FUTURE"));
        fire(instance);
        instance.update(0.25f);
        assertEquals(10f * AlphaBlendOption.DEFAULT.apply(0.25f), spineX(instance), EPS);
    }

    /** However it is shaped, it ends exactly on the target — an easing is not an offset. */
    @Test
    void everyBlendModeStillFinishesOnTheTarget() {
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            AnimGraphInstance instance = machine(Map.of("blendMode", option.name()));
            fire(instance);
            instance.update(1.1f);
            assertEquals(10f, spineX(instance), EPS, option.name());
        }
    }

    // ============================================================ disabled

    /**
     * ⚠️ A disabled transition is <b>not compiled</b>, as Unreal does not bake it
     * ({@code AnimGraphNode_StateMachineBase.cpp:658}). So the rule going true does nothing at all.
     */
    @Test
    void aDisabledTransitionIsNeverTakenHoweverTrueItsRuleGoes() {
        AnimGraphInstance instance = machine(Map.of("disabled", true));
        fire(instance);
        instance.update(0.5f);
        assertEquals(0f, spineX(instance), EPS, "still in A");
        instance.update(5f);
        assertEquals(0f, spineX(instance), EPS, "and it never leaves");
    }

    @Test
    void theSameWireEnabledDoesTakeIt() {
        AnimGraphInstance instance = machine(Map.of("disabled", false));
        fire(instance);
        instance.update(1.1f);
        assertEquals(10f, spineX(instance), EPS);
    }

    /** A machine whose only way out is disabled compiles — with the warning, not an error. */
    @Test
    void disablingTheOnlyTransitionLeavesAGraphThatStillCompiles() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        sm.wire(a, "out", b, "in", Map.of("duration", 1f, "hasExitTime", true, "disabled", true), null);

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        var result = AnimGraphCompiler.compile(g.build());
        assertTrue(result.success(), () -> "report: " + result.report().messages());
    }

    // ============================================================ min time before re-entry

    /**
     * ⚠️⚠️ The de-bounce is measured against the <b>target</b> state's last entry, which is what
     * stops two states whose rules are both true from trading places every frame — and the reason
     * it is not "how long since this transition fired".
     */
    @Test
    void aReEntryDelayKeepsATransitionFromBeingTakenAgainTooSoon() {
        // A → B and B → A, both instant, both always true: without a de-bounce this flips per frame
        AnimGraphInstance instance = pingPong(0.5f);

        instance.update(0.1f);
        assertEquals(10f, spineX(instance), EPS, "A → B on the first update; B is now on cooldown");
        // ⚠️ B → A is NOT blocked: A is the state the machine started in, and a state nobody has
        // transitioned into has no recorded entry time. Unreal is the same — its
        // LastStateEntryTime is zero-initialised and only written by SetState
        // (AnimNode_StateMachine.cpp:1223), so against a running world's clock the entry state
        // reads as "ages ago". Kept rather than tidied: it is the behaviour authors tune against.
        instance.update(0.1f);
        assertEquals(0f, spineX(instance), EPS, "back to A, which had never been entered");
        // and now the one with teeth: B was entered 0.2s ago and its delay is 0.5s
        instance.update(0.1f);
        assertEquals(0f, spineX(instance), EPS, "still in A — going back to B is blocked");
        instance.update(0.1f);
        assertEquals(0f, spineX(instance), EPS, "and it stays blocked while the delay runs");
        instance.update(0.4f);
        assertEquals(10f, spineX(instance), EPS, "past the delay it goes again");
    }

    @Test
    void withoutTheDelayTheSamePairFlipsStraightBack() {
        AnimGraphInstance instance = pingPong(-1f);
        instance.update(0.1f);
        assertEquals(10f, spineX(instance), EPS);
        instance.update(0.1f);
        assertEquals(0f, spineX(instance), EPS, "nothing stops it going straight back");
    }

    /** ⚠️ "Never been there" must not read as "just been there", or a machine can never start moving. */
    @Test
    void aDelayDoesNotBlockTheFirstEverEntryIntoAState() {
        AnimGraphInstance instance = machine(Map.of("duration", 0f, "minTimeBeforeReentry", 10f));
        fire(instance);
        instance.update(0.1f);
        assertEquals(10f, spineX(instance), EPS, "a state nobody has ever been in is not on cooldown");
    }

    /**
     * Two states, instant transitions both ways with an always-true rule; {@code delay} is the
     * re-entry rule on both.
     */
    private static AnimGraphInstance pingPong(float delay) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        // both rules read the same variable, which the caller turns on — the same shape the other
        // fixtures use, rather than a hand-built "always true" expression
        for (String key : new String[]{"rule-ab", "rule-ba"}) {
            GB rule = new GB(IRGraph.TRANSITION_RULE);
            IRNode result = rule.add(NodeTypeIds.RESULT);
            IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", "go"));
            rule.wire(get, "out", result, "in");
            sm.nest(key, rule.build());
        }
        Map<String, Object> attrs = Map.of("duration", 0f, "minTimeBeforeReentry", delay);
        sm.wire(a, "out", b, "in", attrs, "rule-ab");
        sm.wire(b, "out", a, "in", attrs, "rule-ba");

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("go", VarType.BOOL, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(g.build()), skeleton3(),
                resolver(constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true)))
                .newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        return instance;
    }
}
