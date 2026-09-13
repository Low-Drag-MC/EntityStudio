package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The transition settings a state machine's wire carries beyond duration and priority — the blend
 * mode and its drawn curve, {@code Disabled}, and {@code Min Time Before Re-entry}. Unreal's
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

    // ============================================================ the custom curve

    /** The mode and the packed curve a Custom transition carries — Unreal's {@code CustomBlendCurve}. */
    private static Map<String, Object> custom(BlendCurve curve) {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("blendMode", AlphaBlendOption.CUSTOM.name());
        attrs.put("curve", curve.encode());
        return attrs;
    }

    /**
     * A long slow start, then a rush — a shape no built-in option produces, and one that needs a
     * third key, which is the whole reason the curve is keyed rather than a pair of handles.
     */
    private static final BlendCurve DRAWN = new BlendCurve(Interpolation.LINEAR,
            new float[]{0f, 0.5f, 1f}, new float[]{0f, 0.1f, 1f});

    @Test
    void aCustomBlendModeTakesItsShapeFromTheDrawnHandles() {
        AnimGraphInstance instance = machine(custom(DRAWN));
        fire(instance);
        instance.update(0.3f);
        assertEquals(10f * DRAWN.apply(0.3f), spineX(instance), EPS);
        assertTrue(spineX(instance) < 1.5f,
                () -> "the drawn curve has to be visibly behind the linear 3.0, was " + spineX(instance));
    }

    /**
     * ⚠️ Custom with handles nobody moved is <b>exactly linear</b>, which is Unreal's behaviour for
     * a Custom blend with an empty curve slot — switching the mode alone cannot change a blend.
     */
    @Test
    void customWithUntouchedHandlesIsExactlyLinear() {
        AnimGraphInstance instance = machine(Map.of("blendMode", AlphaBlendOption.CUSTOM.name()));
        fire(instance);
        instance.update(0.4f);
        assertEquals(4f, spineX(instance), EPS);
    }

    /** The handles stay on the wire but are unread — the mode is what decides they matter. */
    @Test
    void theHandlesDoNothingUnderAnyOtherBlendMode() {
        Map<String, Object> attrs = new LinkedHashMap<>(custom(DRAWN));
        attrs.put("blendMode", AlphaBlendOption.LINEAR.name());
        AnimGraphInstance instance = machine(attrs);
        fire(instance);
        instance.update(0.3f);
        assertEquals(3f, spineX(instance), EPS);
    }

    /** A drawn curve still ends on the target: the ends of the bezier are pinned, not authored. */
    @Test
    void aDrawnCurveStillFinishesOnTheTarget() {
        AnimGraphInstance instance = machine(custom(DRAWN));
        fire(instance);
        instance.update(1.1f);
        assertEquals(10f, spineX(instance), EPS);
    }

    /**
     * Custom with the straight line is legal and plays linearly, but it is almost certainly an
     * author who picked the mode and never dragged anything, so the compile says so.
     */
    @Test
    void customWithAnUndrawnCurveIsWarnedAbout() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        sm.wire(a, "out", b, "in",
                Map.of("duration", 1f, "hasExitTime", true,
                        "blendMode", AlphaBlendOption.CUSTOM.name()), null);

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        var result = AnimGraphCompiler.compile(g.build());
        assertTrue(result.success(), () -> "report: " + result.report().messages());
        assertTrue(result.report().messages().stream()
                        .anyMatch(m -> m.text().contains("never drawn")),
                () -> "messages = " + result.report().messages());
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

    // ============================================================ the two notifies

    /**
     * The named notify types are registered by the runtime bootstrap, which no unit test runs for
     * itself — and a transition whose notify type is missing simply carries no notify, so without
     * this every assertion below would pass by finding nothing.
     */
    @BeforeAll
    static void registerNotifyTypes() {
        RuntimeNotifyTypes.bootstrap();
    }

    /** What this update queued, by notify name, in queue order. */
    private static List<String> notified(AnimGraphInstance instance) {
        List<String> names = new ArrayList<>();
        for (NotifyRef ref : instance.notifyQueue().refs()) {
            names.add(ref.event().label());
        }
        return names;
    }

    /**
     * ⚠️ Unreal fires Start from {@code TransitionToState} ({@code AnimNode_StateMachine.cpp:1406}),
     * i.e. when the transition is <b>taken</b> — not when the blend reaches anywhere.
     */
    @Test
    void theStartNotifyFiresTheUpdateTheTransitionIsTaken() {
        AnimGraphInstance instance = machine(Map.of("startNotify", "Go"));
        assertEquals(List.of(), notified(instance), "nothing yet — the rule is still false");
        fire(instance);
        assertEquals(List.of("Go"), notified(instance));
    }

    /** And once: the queue is one update's crossings, not a log. */
    @Test
    void theStartNotifyDoesNotFireAgainWhileTheBlendRuns() {
        AnimGraphInstance instance = machine(Map.of("startNotify", "Go"));
        fire(instance);
        instance.update(0.25f);
        assertEquals(List.of(), notified(instance));
        instance.update(0.25f);
        assertEquals(List.of(), notified(instance));
    }

    /**
     * ⚠️ End is the <b>crossfade</b> finishing ({@code AnimNode_StateMachine.cpp:555}), which is
     * strictly later than the state change: the machine decides where it is going the moment the
     * transition is taken, and the blend then runs for its duration.
     */
    @Test
    void theEndNotifyWaitsForTheBlendToFinish() {
        AnimGraphInstance instance = machine(Map.of("endNotify", "Arrived"));
        fire(instance);
        assertEquals(List.of(), notified(instance), "the transition has only just been taken");
        instance.update(0.5f);
        assertEquals(List.of(), notified(instance), "half way is not arrived");
        instance.update(0.6f);
        assertEquals(List.of("Arrived"), notified(instance));
        instance.update(0.1f);
        assertEquals(List.of(), notified(instance), "and not again afterwards");
    }

    /** A hard cut has no frame in between, so both fire in one update — Start first. */
    @Test
    void aTransitionWithNoDurationFiresBothAtOnce() {
        AnimGraphInstance instance = machine(Map.of(
                "duration", 0f, "startNotify", "Go", "endNotify", "Arrived"));
        fire(instance);
        assertEquals(List.of("Go", "Arrived"), notified(instance));
    }

    @Test
    void aBlankNotifyNameFiresNothingAtEitherEnd() {
        AnimGraphInstance instance = machine(Map.of("startNotify", "", "endNotify", "   "));
        fire(instance);
        assertEquals(List.of(), notified(instance));
        instance.update(1.1f);
        assertEquals(List.of(), notified(instance), "and nothing when it completes either");
    }

    /**
     * What it queues has to be the <b>same kind of thing</b> a clip's "New Notify..." makes, or it
     * would not reach the Event Graph's {@code On Anim Notify} — which is the whole point of the
     * setting. Unreal's transition notifies likewise arrive as {@code AnimNotify_<Name>}.
     */
    @Test
    void whatItFiresIsAnOrdinaryNamedInstantNotify() {
        AnimGraphInstance instance = machine(Map.of("startNotify", "Go"));
        fire(instance);
        assertEquals(1, instance.notifyQueue().size());
        NotifyRef ref = instance.notifyQueue().refs().getFirst();
        assertEquals(NamedNotify.ID, ref.event().instance().type().id());
        assertFalse(ref.event().isState(), "an instant, not a window");
        assertEquals("B", ref.sourceName(), "named after the state being entered");
        assertEquals(0, ref.montageInstanceId(), "it comes from the graph, not from a montage play");
    }

    /**
     * ⚠️ A transition's End notify is held on the machine's state while the blend runs, so the one
     * that fired has to be forgotten: the next transition may name none, and a leftover would fire
     * the previous one's when <i>it</i> finishes.
     */
    @Test
    void aFiredEndNotifyDoesNotFollowTheNextTransition() {
        AnimGraphInstance instance = pingPong(
                Map.of("duration", 0.5f, "endNotify", "Arrived"),
                Map.of("duration", 0.5f));
        instance.update(0.1f);   // A → B taken
        instance.update(0.6f);   // and its crossfade completes
        assertEquals(List.of("Arrived"), notified(instance));
        instance.update(0.1f);   // B → A taken; this one names no notify
        instance.update(0.6f);   // its crossfade completes
        assertEquals(List.of(), notified(instance), "nothing is left over from the first");
    }

    // ⚠️ Not asserted: that the notify is queued with the MACHINE's weight rather than 1, which it
    // is. It cannot be observed through a graph — the queue's threshold is the same number the pose
    // graph prunes a branch below (NotifyEvent.DEFAULT_WEIGHT_THRESHOLD), so a machine light enough
    // for the difference to matter was never updated at all.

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
        Map<String, Object> attrs = Map.of("duration", 0f, "minTimeBeforeReentry", delay);
        return pingPong(attrs, attrs);
    }

    /** The same pair, with the two directions carrying their own settings. */
    private static AnimGraphInstance pingPong(Map<String, Object> aToB, Map<String, Object> bToA) {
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
        sm.wire(a, "out", b, "in", aToB, "rule-ab");
        sm.wire(b, "out", a, "in", bToA, "rule-ba");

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
