package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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
        return machine(attrs, constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true));
    }

    /** The same machine over clips of the caller's choosing — one that moves, for a timing test. */
    private static AnimGraphInstance machine(Map<String, Object> attrs, Clip... clips) {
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

        AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(clips))
                .newInstance();
        instance.update(0f);
        return instance;
    }

    private static void fire(AnimGraphInstance instance) {
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f); // takes the transition without advancing it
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
        assertTrue(
                Math.abs(expected - 2.5f) > 0.5f,
                "and it is visibly not the linear 2.5 — otherwise this test proves nothing");
    }

    @Test
    void theBlendModeOnTheWireIsWhatShapesTheCrossfade() {
        for (AlphaBlendOption option : new AlphaBlendOption[] {
            AlphaBlendOption.LINEAR,
            AlphaBlendOption.CUBIC_IN_OUT,
            AlphaBlendOption.EXP_IN,
            AlphaBlendOption.CIRCULAR_OUT
        }) {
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

    /**
     * However it is shaped, it arrives on the target — an easing is not an offset.
     *
     * <p>⚠️ Sampled <b>just before</b> the end as well as after it, and against the mode's own
     * number. Reading only after {@code update(1.1f)} proves nothing about the easing at all: the
     * transition has finished by then and the pose comes from the target's subtree alone, so
     * deleting the blend mode entirely would still pass. The 0.999 sample is every one of the
     * fifteen shapes read back off the posed skeleton — CircularIn is the furthest from the target
     * there, at 0.955, because it arrives on a vertical tangent.
     */
    @Test
    void everyBlendModeShapesTheCrossfadeAndStillFinishesOnTheTarget() {
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            AnimGraphInstance instance = machine(Map.of("blendMode", option.name()));
            fire(instance);
            instance.update(0.999f);
            assertEquals(10f * option.apply(0.999f), spineX(instance), EPS, option.name());
            instance.update(0.2f);
            assertEquals(10f, spineX(instance), EPS, option.name());
        }
    }

    // ============================================================ the custom curve

    /** The mode and the curve a Custom transition carries, as its text — Unreal's {@code CustomBlendCurve}. */
    private static Map<String, Object> custom(RichCurve curve) {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("blendMode", AlphaBlendOption.CUSTOM.name());
        attrs.put("curve", RichCurveCodec.toText(curve));
        return attrs;
    }

    /** Linear keys at (time, value) pairs. */
    private static RichCurve curve(float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]);
        }
        return curve;
    }

    /** What a Custom transition plays {@code alpha} of the way along {@code curve}. */
    private static float played(float alpha, RichCurve curve) {
        return AlphaBlendOption.CUSTOM.apply(alpha, curve);
    }

    /**
     * A long slow start, then a rush — a shape no built-in option produces, and one that needs a
     * third key, which is the whole reason the curve is keyed rather than a pair of handles.
     */
    private static final RichCurve DRAWN = curve(0f, 0f, 0.5f, 0.1f, 1f, 1f);

    @Test
    void aCustomBlendModeTakesItsShapeFromTheDrawnCurve() {
        AnimGraphInstance instance = machine(custom(DRAWN));
        fire(instance);
        instance.update(0.3f);
        assertEquals(10f * played(0.3f, DRAWN), spineX(instance), EPS);
        assertTrue(
                spineX(instance) < 1.5f,
                () -> "the drawn curve has to be visibly behind the linear 3.0, was " + spineX(instance));
    }

    /**
     * ⚠️ Custom with no curve — shown as the Linear it plays — or with the Linear preset loaded into
     * it is <b>exactly linear</b> — Unreal's Custom with no curve falls through to linear — so
     * switching the mode alone cannot change a blend.
     */
    @Test
    void customWithNoCurveOrTheLinearPresetIsExactlyLinear() {
        AnimGraphInstance instance = machine(Map.of("blendMode", AlphaBlendOption.CUSTOM.name()));
        fire(instance);
        instance.update(0.4f);
        assertEquals(4f, spineX(instance), EPS);

        AnimGraphInstance started = machine(custom(CurvePresets.linear()));
        fire(started);
        started.update(0.4f);
        assertEquals(4f, spineX(started), EPS);
    }

    /** The curve stays on the wire but is unread — the mode is what decides it matters. */
    @Test
    void theCurveDoesNothingUnderAnyOtherBlendMode() {
        Map<String, Object> attrs = new LinkedHashMap<>(custom(DRAWN));
        attrs.put("blendMode", AlphaBlendOption.LINEAR.name());
        AnimGraphInstance instance = machine(attrs);
        fire(instance);
        instance.update(0.3f);
        assertEquals(3f, spineX(instance), EPS);
    }

    /**
     * ⚠️⚠️⚠️ <b>A side of the crossfade whose weight is 0 still gets its time.</b> Unreal updates
     * both states for the whole transition ({@code AnimNode_StateMachine.cpp:898-914}, "update both
     * states"), and a drawn curve is what makes the difference visible: this one holds at 0 for the
     * first half, so a relevancy gate on the blend weight would freeze the target's playhead for
     * half a second and then blend in a pose half a second stale.
     *
     * <p>The target's clip ramps, so its own playhead is readable straight off the pose — with a
     * constant clip (every other fixture in this file) the freeze is invisible.
     *
     * <p>⚠️⚠️ <b>Two steps, and the first one lands inside the flat stretch.</b> One big
     * {@code update(0.75f)} cannot see this at all: by the time it is read the alpha has left 0, so
     * both sides were relevant for that step and got their time. The freeze only happens on a step
     * taken <i>while</i> the weight is 0 — the mutation sweep is what pointed that out, by surviving
     * the single-step version of this test.
     */
    @Test
    void theSideOfACrossfadeAtZeroWeightStillAdvancesItsOwnClip() {
        // held at 0 until half way, then a straight run to 1
        RichCurve held = curve(0f, 0f, 0.5f, 0f, 1f, 1f);
        AnimGraphInstance instance =
                machine(custom(held), constX("a", "spine", 0f, 1f, true), linearX("b", "spine", 100f, 200f, 1f, true));
        fire(instance);

        instance.update(0.3f);
        assertEquals(0f, played(0.3f, held), EPS, "the fixture's curve has to be flat at 0 here");
        assertEquals(0f, spineX(instance), EPS, "nothing of the target is showing yet");

        instance.update(0.45f);
        // alpha = curve(0.75) = 0.5, and the target's clip has had the whole 0.75s: 100 + 75 = 175
        assertEquals(0.5f, played(0.75f, held), EPS, "and half way up by now");
        assertEquals(
                0.5f * 175f,
                spineX(instance),
                0.5f,
                "the target blended in at its 0.75s pose, not at the 0.45s one it would have"
                        + " if the flat stretch had given it no time");
    }

    /** A drawn curve still arrives: its last key is the end of the blend, whatever the shape did. */
    @Test
    void aDrawnCurveStillFinishesOnTheTarget() {
        AnimGraphInstance instance = machine(custom(DRAWN));
        fire(instance);
        instance.update(0.999f);
        assertEquals(10f * played(0.999f, DRAWN), spineX(instance), EPS, "still on its own curve");
        instance.update(0.2f);
        assertEquals(10f, spineX(instance), EPS);
    }

    /**
     * Custom with no curve is legal and plays linearly, but it is almost certainly an author who
     * picked the mode and never drew anything, so the compile says so — and says nothing of a curve
     * someone put there, even the Linear preset: picking Custom keeps the curve as no keys.
     */
    @Test
    void customWithAnUndrawnCurveIsWarnedAbout() {
        assertTrue(warned(Map.of(), "never drawn"), "no curve");
        assertFalse(
                warned(Map.of("curve", RichCurveCodec.toText(CurvePresets.linear())), "never drawn"),
                "the Linear preset, loaded");
        assertFalse(warned(Map.of("curve", RichCurveCodec.toText(DRAWN)), "never drawn"), "a drawn one");
    }

    /**
     * A curve of one key — or of keys all at one time — has no time range to read the blend across: it holds that key's value
     * the whole way (0 here: the target never shows) and the pose jumps when the blend ends. Legal, as in Unreal, and said.
     */
    @Test
    void customWithKeysAllAtOneTimeIsWarnedAbout() {
        RichCurve one = new RichCurve();
        one.addKey(0.5f, 0f);
        assertTrue(warned(Map.of("curve", RichCurveCodec.toText(one)), "holds at 0.00"), "one key");
        RichCurve stacked = new RichCurve();
        stacked.addKey(0.5f, 0.25f);
        stacked.addKey(0.5f, 0.75f);
        assertTrue(warned(Map.of("curve", RichCurveCodec.toText(stacked)), "all at one time"), "two keys at one time");
        assertFalse(warned(Map.of("curve", RichCurveCodec.toText(DRAWN)), "all at one time"), "a drawn one");
        assertFalse(warned(Map.of(), "all at one time"), "no curve: the never-drawn warning alone");
    }

    /** Whether a Custom transition carrying {@code curve} compiles with a warning saying {@code said}. */
    private static boolean warned(Map<String, Object> curve, String said) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        Map<String, Object> attrs = new LinkedHashMap<>(curve);
        attrs.put("duration", 1f);
        attrs.put("hasExitTime", true);
        attrs.put("blendMode", AlphaBlendOption.CUSTOM.name());
        sm.wire(a, "out", b, "in", attrs, null);

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        var result = AnimGraphCompiler.compile(g.build());
        assertTrue(result.success(), () -> "report: " + result.report().messages());
        return result.report().messages().stream().anyMatch(m -> m.text().contains(said));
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

    /**
     * ⚠️ Disabled is skipped <b>before</b> its rule graph is compiled, which is what the setting is
     * for: "parking a transition you are not finished with" (its tooltip). Here the wire names a
     * rule graph that is not there at all — an error the compiler reports for any live transition —
     * and the compile comes out clean because the wire is switched off.
     */
    @Test
    void aDisabledTransitionIsNotCompiledAtAllSoItsRuleGraphIsNeverLookedAt() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        // the nested key points at nothing: for a live transition this is "references a missing
        // rule graph", an error
        sm.wire(a, "out", b, "in", Map.of("duration", 1f, "disabled", true), "rule-that-is-not-there");

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        var result = AnimGraphCompiler.compile(g.build());
        assertTrue(result.success(), () -> "report: " + result.report().messages());
        assertFalse(
                result.report().messages().stream().anyMatch(m -> m.text().contains("missing rule graph")),
                () -> "and it did not even look: " + result.report().messages());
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
        AnimGraphInstance instance = machine(Map.of("duration", 0f, "startNotify", "Go", "endNotify", "Arrived"));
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
     * ⚠️ A transition's End notify is held on the machine's state while the blend runs, so what
     * the <b>next</b> transition fires when it finishes has to be its own — a transition that names
     * none must be silent, however loud the one before it was.
     */
    @Test
    void aFiredEndNotifyDoesNotFollowTheNextTransition() {
        AnimGraphInstance instance =
                pingPong(Map.of("duration", 0.5f, "endNotify", "Arrived"), Map.of("duration", 0.5f));
        instance.update(0.1f); // A → B taken
        // its crossfade completes — and B → A, whose rule reads the same variable, is taken on the
        // same update; this one names no notify
        instance.update(0.6f);
        assertEquals(List.of("Arrived"), notified(instance));
        instance.setBool(instance.paramIndex("go"), false); // so A → B is not taken straight back
        instance.update(0.6f); // B → A completes
        assertEquals(List.of(), notified(instance), "nothing is left over from the first");
    }

    // ============================================================ interrupt

    /**
     * ⚠️⚠️ A transition taken while another is still blending interrupts it: the one cut short fires
     * its Interrupt notify ({@code AnimNode_StateMachine.cpp:1296-1299}) and never its End — End is
     * only ever the newest crossfade's ({@code :553-555}), and finishing the newer one retires the
     * older unfinished.
     */
    @Test
    void aTransitionCutShortFiresItsInterruptNotifyAndNeverItsEnd() {
        AnimGraphInstance instance = pingPong(
                Map.of("duration", 1f, "blendMode", "LINEAR", "endNotify", "Arrived", "interruptNotify", "Cut"),
                Map.of("duration", 1f, "blendMode", "LINEAR", "startNotify", "Back"));
        instance.update(0.1f); // A → B taken
        assertEquals(List.of(), notified(instance));
        instance.update(0.5f); // half way, and B → A taken — the same variable
        assertEquals(List.of("Cut", "Back"), notified(instance), "the interrupt first, as Unreal orders it");
        instance.setBool(instance.paramIndex("go"), false);
        instance.update(0.6f); // both crossfades are over by now
        assertEquals(List.of(), notified(instance), "A → B never arrived");
        assertEquals(0f, spineX(instance), EPS, "back in A");
    }

    /** Only the newest crossfade hears it: one that was interrupted already is not interrupted again. */
    @Test
    void onlyTheNewestCrossfadeIsInterrupted() {
        AnimGraphInstance instance = pingPong(
                Map.of("duration", 1f, "blendMode", "LINEAR", "interruptNotify", "CutAB"),
                Map.of("duration", 1f, "blendMode", "LINEAR", "interruptNotify", "CutBA"));
        instance.update(0.1f); // A → B taken
        instance.update(0.5f); // B → A taken, interrupting A → B
        assertEquals(List.of("CutAB"), notified(instance));
        instance.update(0f); // A → B taken again: B → A is the newest, and A → B is still running
        assertEquals(List.of("CutBA"), notified(instance));
    }

    /**
     * A transition that finished was not interrupted, whatever is taken after it.
     *
     * <p>⚠️ <b>Including on the very update it finishes</b>, which is where this differs from Unreal
     * by one frame: Unreal asks the rules before it advances the crossfades
     * ({@code AnimNode_StateMachine.cpp:457-501}, then {@code :519-525}), so there the crossfade is
     * still running when B → A is taken, and fires Interrupt rather than End. This machine advances
     * first and asks after (§6.3), so it has already arrived.
     */
    @Test
    void aFinishedTransitionIsNotInterruptedByTheNextOne() {
        AnimGraphInstance instance =
                pingPong(Map.of("duration", 0.5f, "interruptNotify", "Cut"), Map.of("duration", 0.5f));
        instance.update(0.1f); // A → B taken
        instance.update(0.6f); // its crossfade completes, then B → A is taken
        assertEquals(List.of(), notified(instance));
    }

    /**
     * A hard cut interrupts too — Unreal's zero-length entry goes through the same
     * {@code TransitionToState} — and the crossfade it cuts short never arrives.
     */
    @Test
    void aHardCutMidBlendInterruptsTheCrossfadeItCutsShort() {
        AnimGraphInstance instance = pingPong(
                Map.of("duration", 1f, "interruptNotify", "Cut", "endNotify", "Arrived"),
                Map.of("duration", 0f, "endNotify", "Back"));
        instance.update(0.1f); // A → B taken
        instance.update(0.2f); // B → A, a cut
        assertEquals(List.of("Cut", "Back"), notified(instance));
    }

    /**
     * ⚠️ End is only ever the <b>newest</b> crossfade's ({@code AnimNode_StateMachine.cpp:553-555}):
     * one a newer transition went on from finishes beneath it in silence — the machine is not
     * arriving there any more.
     */
    @Test
    void anOlderCrossfadeFinishingBeneathANewerOneFiresNoEnd() {
        AnimGraphInstance instance = chain(
                Map.of("duration", 1f, "blendMode", "LINEAR", "endNotify", "Arrived"),
                Map.of("duration", 1f, "blendMode", "LINEAR"));
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f); // A → B taken
        instance.setBool(instance.paramIndex("on"), true);
        instance.update(0.1f); // B → C taken on top
        instance.update(0.9f); // A → B finishes, alone
        assertEquals(List.of(), notified(instance));
        instance.update(0.2f); // B → C finishes; it names no notify
        assertEquals(List.of(), notified(instance));
        assertEquals(20f, spineX(instance), EPS);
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

    /**
     * ⚠️⚠️ <b>The de-bounce is a fact about the TARGET STATE, not about this transition.</b> The
     * two-state fixture above cannot tell the difference — the only way into B is A → B, so "B was
     * entered 0.2s ago" and "this transition fired 0.2s ago" are the same instant, and a
     * per-transition timestamp would pass every assertion in this file.
     *
     * <p>So: three states, and the transition under test has <b>never fired</b>. Coming into B
     * through A and leaving for C still puts C → B on cooldown, because the cooldown belongs to B.
     */
    @Test
    void theDelayIsAboutTheTargetState_soATransitionThatNeverFiredIsStillBlocked() {
        AnimGraphInstance instance = threeStateLoop(0.5f);

        instance.update(0.1f);
        assertEquals(10f, spineX(instance), EPS, "A → B, entering B for the first time");
        instance.update(0.1f);
        assertEquals(20f, spineX(instance), EPS, "B → C, which has no delay of its own");
        instance.update(0.1f);
        assertEquals(
                20f,
                spineX(instance),
                EPS,
                "C → B is blocked: B was entered 0.2s ago, even though THIS transition never fired");
        instance.update(0.1f);
        assertEquals(20f, spineX(instance), EPS, "and it stays blocked while B's cooldown runs");
        instance.update(0.3f);
        assertEquals(10f, spineX(instance), EPS, "past B's cooldown it goes back");
    }

    /**
     * A → B → C → B, every rule the same {@code go} variable, all of them instant; {@code delay} is
     * the re-entry rule on the two transitions that target B, and B → C has none.
     */
    private static AnimGraphInstance threeStateLoop(float delay) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        IRNode c = sm.add(NodeTypeIds.STATE, opts("name", "C"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        sm.nest(c.id().toString(), clipBody("c"));
        for (String key : new String[] {"rule-ab", "rule-bc", "rule-cb"}) {
            GB rule = new GB(IRGraph.TRANSITION_RULE);
            IRNode result = rule.add(NodeTypeIds.RESULT);
            IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", "go"));
            rule.wire(get, "out", result, "in");
            sm.nest(key, rule.build());
        }
        sm.wire(a, "out", b, "in", Map.of("duration", 0f, "minTimeBeforeReentry", delay), "rule-ab");
        sm.wire(b, "out", c, "in", Map.of("duration", 0f), "rule-bc");
        sm.wire(c, "out", b, "in", Map.of("duration", 0f, "minTimeBeforeReentry", delay), "rule-cb");

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("go", VarType.BOOL, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(
                                constX("a", "spine", 0f, 1f, true),
                                constX("b", "spine", 10f, 1f, true),
                                constX("c", "spine", 20f, 1f, true)))
                .newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        return instance;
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

    /**
     * {@code A(0) ─(go)→ B(10) ─(on)→ C(20)}, each transition with its own settings — for what only
     * a crossfade a newer one went on from can show.
     */
    private static AnimGraphInstance chain(Map<String, Object> aToB, Map<String, Object> bToC) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        IRNode c = sm.add(NodeTypeIds.STATE, opts("name", "C"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        sm.nest(c.id().toString(), clipBody("c"));
        String[][] rules = {{"rule-ab", "go"}, {"rule-bc", "on"}};
        for (String[] r : rules) {
            GB rule = new GB(IRGraph.TRANSITION_RULE);
            IRNode result = rule.add(NodeTypeIds.RESULT);
            IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", r[1]));
            rule.wire(get, "out", result, "in");
            sm.nest(r[0], rule.build());
        }
        sm.wire(a, "out", b, "in", aToB, "rule-ab");
        sm.wire(b, "out", c, "in", bToC, "rule-bc");

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("go", VarType.BOOL, 0f);
        g.var("on", VarType.BOOL, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());

        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(
                                constX("a", "spine", 0f, 1f, true),
                                constX("b", "spine", 10f, 1f, true),
                                constX("c", "spine", 20f, 1f, true)))
                .newInstance();
        instance.update(0f);
        return instance;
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
        for (String key : new String[] {"rule-ab", "rule-ba"}) {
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

        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(constX("a", "spine", 0f, 1f, true), constX("b", "spine", 10f, 1f, true)))
                .newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        return instance;
    }
}
