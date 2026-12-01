package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * State machine semantics, the doc 06 §4 scenarios: rule-triggered crossfade with linear weights, duration-0 hard
 * cut, exit-time crossing windows (with loop equivalents), priority order, transitions taken mid-blend (Unreal's
 * stack of active transitions), re-entry reset, state change events.
 */
public class StateMachineTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-3f;

    /** Idle plays constX 1, Walk plays constX 2, Run plays constX 3 (looping 1s clips). */
    private static Clip[] stateClips() {
        return new Clip[] {
            constX("idle", "spine", 1f, 1f, true),
            constX("walk", "spine", 2f, 1f, true),
            constX("run", "spine", 3f, 1f, true),
        };
    }

    /** Rule graph: variable {@code var} (as bool) — true fires. */
    private static IRGraph varRule(String var) {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", var));
        rule.wire(get, "out", result, "in");
        return rule.build();
    }

    /** Rule graph: {@code var > threshold}. */
    private static IRGraph gtRule(String var, float threshold) {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", var));
        IRNode gt = rule.add(NodeTypeIds.EXPR_GT, opts("pin.b", threshold));
        rule.wire(get, "out", gt, "a");
        rule.wire(gt, "out", result, "in");
        return rule.build();
    }

    /** Rule graph: constant true. */
    private static IRGraph alwaysRule() {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode gt = rule.add(NodeTypeIds.EXPR_GT, opts("pin.a", 1f, "pin.b", 0f));
        rule.wire(gt, "out", result, "in");
        return rule.build();
    }

    /** Rule graph: {@code state_time > threshold}. */
    private static IRGraph stateTimeRule(float threshold) {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode time = rule.add(NodeTypeIds.STATE_TIME);
        IRNode gt = rule.add(NodeTypeIds.EXPR_GT, opts("pin.b", threshold));
        rule.wire(time, "out", gt, "a");
        rule.wire(gt, "out", result, "in");
        return rule.build();
    }

    /** One transition spec for the fixture builder. */
    private record T(String from, String to, IRGraph rule, Map<String, Object> attrs) {}

    /**
     * Builds root graph → state machine with the given states (name → body clip) and
     * transitions, plus variables (name → type).
     */
    private static IRGraph machine(String[][] states, T[] transitions, Object[][] variables) {
        return machine(states, transitions, variables, Map.of());
    }

    /** The same, with some states' bodies given whole (by state name) instead of a plain player of their clip. */
    private static IRGraph machine(
            String[][] states, T[] transitions, Object[][] variables, Map<String, IRGraph> bodies) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        Map<String, IRNode> stateNodes = new LinkedHashMap<>();
        for (String[] state : states) {
            IRNode node = sm.add(NodeTypeIds.STATE, opts("name", state[0]));
            stateNodes.put(state[0], node);
            sm.nest(node.id().toString(), bodies.getOrDefault(state[0], clipBody(state[1])));
        }
        sm.wire(entry, "out", stateNodes.get(states[0][0]), "in");
        int ruleKey = 0;
        for (T t : transitions) {
            String key = t.rule == null ? null : "rule" + (ruleKey++);
            sm.wire(stateNodes.get(t.from), "out", stateNodes.get(t.to), "in", t.attrs, key);
            if (key != null) {
                sm.nest(key, t.rule);
            }
        }
        GB root = new GB(IRGraph.ANIMGRAPH);
        IRNode out = root.add(NodeTypeIds.OUTPUT_POSE);
        IRNode smNode = root.add(NodeTypeIds.STATE_MACHINE);
        root.wire(smNode, "pose", out, "result");
        root.nest(smNode.id().toString(), sm.build());
        for (Object[] variable : variables) {
            root.var((String) variable[0], (VarType) variable[1], 0f);
        }
        return root.build();
    }

    private static AnimGraphInstance instance(IRGraph ir, Clip... clips) {
        CompiledAnimGraph graph = compileOk(ir);
        return AnimGraphBinding.bind(graph, skeleton3(), resolver(clips)).newInstance();
    }

    private static float spineX(AnimGraphInstance inst) {
        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        return pose.tx(SPINE);
    }

    /** The machine's share of the pose in {@code state} — Unreal's {@code GetStateWeight}. */
    private static float stateWeight(AnimGraphInstance inst, String state) {
        return inst.nodesOf(StateMachineNode.class).getFirst().stateWeight(inst, state);
    }

    private static List<GraphEvent> drain(AnimGraphInstance inst) {
        List<GraphEvent> out = new ArrayList<>();
        inst.drainEvents(out::add);
        return out;
    }

    @Test
    void crossfadeWithLinearWeights() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 0.2f))},
                new Object[][] {{"speed", VarType.FLOAT}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.update(0.1f);
        assertEquals(1f, spineX(inst), EPS); // idle
        assertTrue(drain(inst).isEmpty());

        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.1f); // transition starts this frame, alpha still 0
        assertEquals(1f, spineX(inst), EPS);
        List<GraphEvent> events = drain(inst);
        assertEquals(1, events.size());
        assertEquals(GraphEvent.Kind.STATE_ENTER, events.get(0).kind());
        assertEquals("Walk", events.get(0).name());

        inst.update(0.1f); // elapsed 0.1 / 0.2 → alpha 0.5
        assertEquals(1.5f, spineX(inst), EPS);

        inst.update(0.1f); // elapsed 0.2 → completed
        assertEquals(2f, spineX(inst), EPS);
        events = drain(inst);
        assertEquals(1, events.size());
        assertEquals(GraphEvent.Kind.STATE_EXIT, events.get(0).kind());
        assertEquals("Idle", events.get(0).name());
    }

    @Test
    void durationZeroHardCuts() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 0f))},
                new Object[][] {{"speed", VarType.FLOAT}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.05f);
        assertEquals(2f, spineX(inst), EPS); // walk immediately
        List<GraphEvent> events = drain(inst);
        assertEquals(2, events.size());
        assertEquals(GraphEvent.Kind.STATE_ENTER, events.get(0).kind());
        assertEquals(GraphEvent.Kind.STATE_EXIT, events.get(1).kind());
    }

    @Test
    void exitTimeCrossingWindow() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {new T("Idle", "Walk", null, opts("duration", 0f, "hasExitTime", true, "exitTime", 0.9f))},
                new Object[][] {});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.update(0.4f); // raw 0 → 0.4
        assertEquals(1f, spineX(inst), EPS);
        inst.update(0.4f); // 0.4 → 0.8: not yet
        assertEquals(1f, spineX(inst), EPS);
        inst.update(0.4f); // 0.8 → 1.2: crosses 0.9
        assertEquals(2f, spineX(inst), EPS);
    }

    @Test
    void exitTimeFiresOnLaterLapsToo() {
        // the second lap's window (1.9) is checked on SequencePlayerNode.crossedExit below; both instances here
        // cross on the first lap
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {new T("Idle", "Walk", null, opts("duration", 0f, "hasExitTime", true, "exitTime", 0.9f))},
                new Object[][] {});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.update(0.95f); // 0 → 0.95: crosses 0.9 → fires
        assertEquals(2f, spineX(inst), EPS);

        AnimGraphInstance inst2 = instance(ir, stateClips());
        inst2.update(0.92f); // crosses 0.9 (fires)
        assertEquals(2f, spineX(inst2), EPS);
        assertTrue(SequencePlayerNode.crossedExit(0.95f, 1.95f, 0.9f, 1f, true));
        assertFalse(SequencePlayerNode.crossedExit(0.95f, 1.85f, 0.9f, 1f, true));
    }

    /** "At 90% and the button is pressed": pressed after the playhead went by 90% still takes the next attack. */
    @Test
    void aPlayOnceStateKeepsItsExitTimeOpenForARuleThatTurnsTrueLater() {
        IRGraph ir = machine(
                new String[][] {{"Attack", "attack"}, {"Next", "next"}},
                new T[] {
                    new T(
                            "Attack",
                            "Next",
                            varRule("pressed"),
                            opts("duration", 0f, "hasExitTime", true, "exitTime", 0.9f))
                },
                new Object[][] {{"pressed", VarType.BOOL}});
        AnimGraphInstance inst =
                instance(ir, constX("attack", "spine", 1f, 1f, false), constX("next", "spine", 2f, 1f, true));

        inst.update(0.5f);
        inst.update(0.45f); // 0.5 → 0.95: crosses 0.9 with the button up
        assertEquals("Attack", inst.activeStateName());
        inst.update(0.5f); // the clip has ended and holds its last frame
        assertEquals("Attack", inst.activeStateName());

        inst.setBool(inst.paramIndex("pressed"), true);
        inst.update(0.05f);
        assertEquals("Next", inst.activeStateName());
        assertEquals(2f, spineX(inst), EPS);
    }

    /**
     * A clip played backwards from its end reaches its exit time near its start, as Unreal measures the time played in
     * the direction of the play rate ({@code GetCurrentAssetTimePlayRateAdjusted}). It used to stand past 0.9 on its
     * first frame and leave at once, unplayed.
     */
    @Test
    void aPlayOnceStatePlayedBackwardsReachesItsExitTimeNearTheClipsStart() {
        GB body = new GB(IRGraph.ANIMGRAPH);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = body.add(
                NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "sheathe", "pin.playRate", -1f, "startPosition", 1f));
        body.wire(player, "pose", out, "result");
        IRGraph ir = machine(
                new String[][] {{"Sheathe", "sheathe"}, {"Idle", "idle"}},
                new T[] {new T("Sheathe", "Idle", null, opts("duration", 0f, "hasExitTime", true, "exitTime", 0.9f))},
                new Object[][] {},
                Map.of("Sheathe", body.build()));
        AnimGraphInstance inst =
                instance(ir, linearX("sheathe", "spine", 0f, 10f, 1f, false), constX("idle", "spine", 1f, 1f, true));

        inst.update(0.05f); // 1.0 → 0.95: a twentieth played
        assertEquals("Sheathe", inst.activeStateName());
        assertEquals(9.5f, spineX(inst), EPS, "and playing backwards");
        inst.update(0.8f); // → 0.15: 0.85 played
        assertEquals("Sheathe", inst.activeStateName());
        inst.update(0.1f); // → 0.05: 0.95 played, past 0.9
        assertEquals("Idle", inst.activeStateName());
    }

    /** A looping state keeps the crossing rule: a rule true between two laps' crossings waits for the next one. */
    @Test
    void aLoopingStateOpensItsExitTimeOnlyOnTheFrameEachLapCrossesIt() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {
                    new T(
                            "Idle",
                            "Walk",
                            varRule("pressed"),
                            opts("duration", 0f, "hasExitTime", true, "exitTime", 0.9f))
                },
                new Object[][] {{"pressed", VarType.BOOL}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.update(0.5f);
        inst.update(0.45f); // crosses 0.9 with the button up
        inst.setBool(inst.paramIndex("pressed"), true);
        inst.update(0.5f); // 0.95 → 1.45: no crossing
        assertEquals("Idle", inst.activeStateName());
        inst.update(0.5f); // 1.45 → 1.95: the second lap's 1.9
        assertEquals("Walk", inst.activeStateName());
    }

    @Test
    void priorityOrderPicksLowestNumberFirst() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}, {"Run", "run"}},
                new T[] {
                    new T("Idle", "Walk", alwaysRule(), opts("duration", 0f, "priority", 1)),
                    new T("Idle", "Run", alwaysRule(), opts("duration", 0f, "priority", 0)),
                },
                new Object[][] {});
        AnimGraphInstance inst = instance(ir, stateClips());
        inst.update(0.1f);
        assertEquals(3f, spineX(inst), EPS); // Run wins: priority 0 checked before 1
    }

    /**
     * Unreal checks the current state's transitions on every update, a crossfade into it running
     * or not ({@code FAnimNode_StateMachine::Update_AnyThread}) — the machine is in its target the moment
     * the transition is taken. This used to be the opposite test: a transition in flight refused any
     * other until it had finished, so a character turned back halfway first finished arriving.
     */
    @Test
    void aNewTransitionIsTakenWhileTheLastOneIsStillBlending() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {
                    new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 0.3f)),
                    new T("Walk", "Idle", gtRule("back", 0.5f), opts("duration", 0f)),
                },
                new Object[][] {{"speed", VarType.FLOAT}, {"back", VarType.FLOAT}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.1f); // idle→walk starts (duration 0.3)
        drain(inst);
        inst.setFloat(inst.paramIndex("back"), 1f);
        inst.update(0.1f); // mid-transition: walk→idle is taken now, a hard cut
        assertEquals(1f, spineX(inst), EPS);
        assertEquals("Idle", inst.activeStateName());
        List<GraphEvent> events = drain(inst);
        assertEquals(2, events.size(), () -> "events " + events);
        assertEquals(new GraphEvent(GraphEvent.Kind.STATE_ENTER, "Idle"), events.get(0));
        assertEquals(
                new GraphEvent(GraphEvent.Kind.STATE_EXIT, "Walk"),
                events.get(1),
                "the cut drops the state it was blending into");
    }

    /**
     * Turning back halfway blends from where the blend is, not from where it was going, and takes
     * only as long as the way back is — Unreal's {@code CalculateInverseAlpha}: the crossfade into a
     * state that still has weight is shortened by that weight ({@code FAnimationActiveTransitionEntry}'s
     * constructor).
     */
    @Test
    void turningBackHalfwayBlendsFromThePoseOnScreenAndOnlyForTheWayBack() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {
                    new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 0.4f, "blendMode", "LINEAR")),
                    new T("Walk", "Idle", gtRule("back", 0.5f), opts("duration", 0.4f, "blendMode", "LINEAR")),
                },
                new Object[][] {{"speed", VarType.FLOAT}, {"back", VarType.FLOAT}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.1f); // idle→walk taken
        inst.update(0.2f); // half way
        assertEquals(1.5f, spineX(inst), EPS);

        // speed off too: Idle's own transition is asked mid-blend as well, and would take the
        // machine straight back towards Walk
        inst.setFloat(inst.paramIndex("speed"), 0f);
        inst.setFloat(inst.paramIndex("back"), 1f);
        inst.update(0f); // walk→idle taken, without time passing
        assertEquals("Idle", inst.activeStateName());
        assertEquals(1.5f, spineX(inst), EPS, "no jump: the new crossfade starts from the old one's pose");
        assertEquals(0.5f, stateWeight(inst, "Idle"), EPS);

        // both crossfades run: the first at 0.75 makes 1.75, the second blends Idle in by half
        inst.update(0.1f);
        assertEquals(1.75f + (1f - 1.75f) * 0.5f, spineX(inst), EPS);
        assertEquals(0.625f, stateWeight(inst, "Idle"), EPS);
        assertEquals(0.375f, stateWeight(inst, "Walk"), EPS);

        // 0.2 s back, half the authored 0.4 — Idle had half the pose already
        inst.update(0.1f);
        assertEquals(1f, spineX(inst), EPS);
        assertEquals(1f, stateWeight(inst, "Idle"), EPS);
        assertEquals(0f, stateWeight(inst, "Walk"), EPS);
    }

    /**
     * A state turned back to while it still has weight keeps playing where it is — Unreal's
     * {@code bAlreadyActive} ({@code FAnimNode_StateMachine::SetState}); only a state that has
     * faded out entirely starts again ({@link #reentryResetsStatePlayback}).
     */
    @Test
    void aStateTurnedBackToBeforeItFadedOutIsNotRestarted() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "ramp"}, {"Walk", "walk"}},
                new T[] {
                    new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 1f, "blendMode", "LINEAR")),
                    new T("Walk", "Idle", gtRule("back", 0.5f), opts("duration", 0f)),
                },
                new Object[][] {{"speed", VarType.FLOAT}, {"back", VarType.FLOAT}});
        AnimGraphInstance inst =
                instance(ir, linearX("ramp", "spine", 0, 10, 10f, true), constX("walk", "spine", 100f, 1f, true));

        inst.update(1f); // the ramp at 1 s
        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.1f); // idle→walk taken at 1.1 s
        inst.setFloat(inst.paramIndex("back"), 1f);
        inst.update(0.2f); // Idle still at 0.8 and played on to 1.3 s; walk→idle cuts back to it
        assertEquals(1.3f, spineX(inst), 0.01f, "where it was, not the ramp's start");
    }

    /**
     * A state two crossfades hold — the one turned back to is the first one's source and the second
     * one's target — still advances once a frame: Unreal's {@code StatesUpdated}
     * ({@code FAnimNode_StateMachine::UpdateState}). Its playhead is the measure.
     */
    @Test
    void aStateTwoCrossfadesHoldIsStillUpdatedOnceAFrame() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "ramp"}, {"Walk", "walk"}},
                new T[] {
                    new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 1f, "blendMode", "LINEAR")),
                    new T("Walk", "Idle", gtRule("back", 0.5f), opts("duration", 1f, "blendMode", "LINEAR")),
                },
                new Object[][] {{"speed", VarType.FLOAT}, {"back", VarType.FLOAT}});
        AnimGraphInstance inst =
                instance(ir, linearX("ramp", "spine", 0, 10, 10f, true), constX("walk", "spine", 100f, 1f, true));

        inst.update(1f); // the ramp's playhead at 1 s, read back as spine x
        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.1f); // idle→walk taken at 1.1 s
        inst.update(0.2f); // 1.3 s
        inst.setFloat(inst.paramIndex("speed"), 0f);
        inst.setFloat(inst.paramIndex("back"), 1f);
        inst.update(0f); // walk→idle on top: 0.2 s back, Idle having 0.8
        inst.setFloat(inst.paramIndex("back"), 0f);
        inst.update(0.1f); // Idle held by both crossfades: 1.4 s, not 1.5
        inst.update(0.1f); // the way back finishes; Idle alone at 1.5 s
        assertEquals(1f, stateWeight(inst, "Idle"), EPS);
        assertEquals(1.5f, spineX(inst), 0.01f, "updated once a frame, not once per crossfade");
    }

    /**
     * Unreal's Hermite inverse ({@code FAnimationActiveTransitionEntry::CalculateInverseAlpha}) is a cubic fit,
     * not the fraction itself: turning back a quarter of the way into a Hermite crossfade takes about 0.217 s of
     * an authored second, where the plain fraction would say 0.156.
     */
    @Test
    void turningBackOnAHermiteCrossfadeTakesTheHermiteInverseOfTheWayBack() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {
                    new T("Idle", "Walk", gtRule("speed", 0.5f), opts("duration", 1f, "blendMode", "HERMITE_CUBIC")),
                    new T("Walk", "Idle", gtRule("back", 0.5f), opts("duration", 1f, "blendMode", "HERMITE_CUBIC")),
                },
                new Object[][] {{"speed", VarType.FLOAT}, {"back", VarType.FLOAT}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.setFloat(inst.paramIndex("speed"), 1f);
        inst.update(0.1f); // idle→walk taken
        inst.update(0.25f); // a quarter: Walk at hermite(0.25) = 0.15625
        assertEquals(0.15625f, stateWeight(inst, "Walk"), EPS);
        inst.setFloat(inst.paramIndex("speed"), 0f);
        inst.setFloat(inst.paramIndex("back"), 1f);
        inst.update(0f); // walk→idle: 1 s × inverse(0.15625) ≈ 0.2167 s
        inst.setFloat(inst.paramIndex("back"), 0f);

        inst.update(0.2f);
        assertTrue(stateWeight(inst, "Walk") > 0f, "not back yet after 0.2 s — the fraction alone would be");
        inst.update(0.02f);
        assertEquals(0f, stateWeight(inst, "Walk"), EPS, "back by 0.22 s");
    }

    /**
     * A state re-entered while it still has weight is not restarted, so a non-looping clip in it
     * may already stand past its exit time — and an exit time is a crossing here (§6.2), which a
     * clamped playhead never makes again. Unreal's exit rule reads time remaining, a level, and
     * leaves at once. A Land turned back to before it faded out used to hold its last frame for ever.
     */
    @Test
    void aStateResumedPastItsExitTimeStillLeavesByIt() {
        IRGraph ir = machine(
                new String[][] {{"Air", "idle"}, {"Land", "land"}, {"Ground", "run"}},
                new T[] {
                    new T("Air", "Land", varRule("grounded"), opts("duration", 0f)),
                    new T(
                            "Land",
                            "Ground",
                            null,
                            opts("hasExitTime", true, "exitTime", 0.7f, "duration", 0.5f, "blendMode", "LINEAR")),
                    new T("Ground", "Air", varRule("air"), opts("duration", 0.2f, "blendMode", "LINEAR")),
                },
                new Object[][] {{"grounded", VarType.BOOL}, {"air", VarType.BOOL}});
        AnimGraphInstance inst = instance(
                ir,
                constX("idle", "spine", 1f, 1f, true),
                linearX("land", "spine", 0, 10, 1f, false),
                constX("run", "spine", 3f, 1f, true));

        inst.setBool(inst.paramIndex("grounded"), true);
        inst.update(0.1f); // air→land
        inst.update(0.75f); // land crosses 0.7: land→ground starts
        assertEquals("Ground", inst.activeStateName());
        inst.setBool(inst.paramIndex("grounded"), false);
        inst.setBool(inst.paramIndex("air"), true);
        inst.update(0.1f); // a step off something: ground→air, Land still fading out beneath
        inst.setBool(inst.paramIndex("air"), false);
        inst.setBool(inst.paramIndex("grounded"), true);
        inst.update(0.05f); // and down again: air→land while Land still has weight
        assertEquals("Land", inst.activeStateName());
        assertTrue(
                drain(inst).stream().noneMatch(e -> e.equals(new GraphEvent(GraphEvent.Kind.STATE_EXIT, "Land"))),
                "Land never faded out");

        inst.update(0.1f); // Land's clip is clamped at its end, past 0.7 — it leaves now
        assertEquals("Ground", inst.activeStateName());
    }

    /**
     * A transition into the state the machine is in is never taken — Unreal's {@code CanTransition}
     * check in {@code FAnimNode_StateMachine::Update_AnyThread}. The canvas will not draw one; a graph built in code
     * can.
     */
    @Test
    void aTransitionBackIntoTheSameStateIsNeverTaken() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {new T("Idle", "Idle", alwaysRule(), opts("duration", 0f))},
                new Object[][] {});
        AnimGraphInstance inst = instance(ir, stateClips());
        for (int i = 0; i < 3; i++) {
            inst.update(0.1f);
        }
        assertEquals(List.of(), drain(inst), "no entering it again every frame");
        assertEquals(1f, spineX(inst), EPS);
    }

    /**
     * Three states, two crossfades: each blends its target into what the ones before it made
     * ({@code FAnimNode_StateMachine::Evaluate_AnyThread}), the older one retires when it finishes, and the
     * states each one leaves behind exit as they go.
     */
    @Test
    void aSecondTransitionTakenMidBlendChainsOnTheFirst() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}, {"Run", "run"}},
                new T[] {
                    new T("Idle", "Walk", varRule("walk"), opts("duration", 0.4f, "blendMode", "LINEAR")),
                    new T("Walk", "Run", varRule("run"), opts("duration", 0.4f, "blendMode", "LINEAR")),
                },
                new Object[][] {{"walk", VarType.BOOL}, {"run", VarType.BOOL}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.setBool(inst.paramIndex("walk"), true);
        inst.update(0.1f); // idle→walk taken
        inst.setBool(inst.paramIndex("run"), true);
        inst.update(0.2f); // idle→walk half way; walk→run taken
        assertEquals("Run", inst.activeStateName());
        assertEquals(1.5f, spineX(inst), EPS);
        drain(inst);

        inst.update(0.1f); // first at 0.75 makes 1.75, second blends Run in by a quarter
        assertEquals(1.75f * 0.75f + 3f * 0.25f, spineX(inst), EPS);
        assertTrue(drain(inst).isEmpty(), "nothing has faded out yet");

        inst.update(0.1f); // the first finishes and retires; the second at half
        assertEquals(2.5f, spineX(inst), EPS);
        assertEquals(List.of(new GraphEvent(GraphEvent.Kind.STATE_EXIT, "Idle")), drain(inst));
        assertEquals(0f, stateWeight(inst, "Idle"), EPS);

        inst.update(0.2f); // the second finishes
        assertEquals(3f, spineX(inst), EPS);
        assertEquals(List.of(new GraphEvent(GraphEvent.Kind.STATE_EXIT, "Walk")), drain(inst));
    }

    /**
     * A hard cut taken while crossfades run drops all of them at once — each state they held exits
     * once, whichever crossfades held it.
     */
    @Test
    void aHardCutMidBlendExitsEveryStateItDropsOnce() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}, {"Run", "run"}},
                new T[] {
                    new T("Idle", "Walk", varRule("walk"), opts("duration", 0.4f)),
                    new T("Walk", "Run", varRule("run"), opts("duration", 0f, "priority", 1)),
                    new T("Walk", "Idle", varRule("back"), opts("duration", 0.4f, "priority", 0)),
                    new T("Idle", "Run", varRule("run"), opts("duration", 0f)),
                },
                new Object[][] {{"walk", VarType.BOOL}, {"run", VarType.BOOL}, {"back", VarType.BOOL}});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.setBool(inst.paramIndex("walk"), true);
        inst.update(0.1f); // idle→walk
        inst.setBool(inst.paramIndex("walk"), false);
        inst.setBool(inst.paramIndex("back"), true);
        inst.update(0.1f); // walk→idle, on top of it: Idle and Walk are both held twice
        inst.setBool(inst.paramIndex("back"), false);
        drain(inst);

        inst.setBool(inst.paramIndex("run"), true);
        inst.update(0.05f); // idle→run, a cut
        assertEquals(3f, spineX(inst), EPS);
        List<GraphEvent> events = drain(inst);
        assertEquals(
                List.of(
                        new GraphEvent(GraphEvent.Kind.STATE_ENTER, "Run"),
                        new GraphEvent(GraphEvent.Kind.STATE_EXIT, "Idle"),
                        new GraphEvent(GraphEvent.Kind.STATE_EXIT, "Walk")),
                events);
    }

    @Test
    void reentryResetsStatePlayback() {
        // walk state plays a 0→10 ramp; re-entering must restart it from 0
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "ramp"}},
                new T[] {
                    new T("Idle", "Walk", varRule("go"), opts("duration", 0f)),
                    new T("Walk", "Idle", varRule("stop"), opts("duration", 0f)),
                },
                new Object[][] {{"go", VarType.BOOL}, {"stop", VarType.BOOL}});
        AnimGraphInstance inst =
                instance(ir, constX("idle", "spine", 1f, 1f, true), linearX("ramp", "spine", 0, 10, 2f, true));
        int go = inst.paramIndex("go");
        int stop = inst.paramIndex("stop");

        // Bools, cleared by hand: there is no auto-consuming variable type any more, so a one-shot
        // is the author's job — which is the point of removing it, not a gap left behind.
        inst.setBool(go, true);
        inst.update(0.01f);
        inst.setBool(go, false);
        inst.update(1f); // walk at ~1s → ramp ≈ 5
        assertEquals(5.05f, spineX(inst), 0.1f);

        inst.setBool(stop, true);
        inst.update(0.01f); // back to idle
        inst.setBool(stop, false);
        assertEquals(1f, spineX(inst), EPS);

        inst.setBool(go, true);
        inst.update(0.01f); // re-enter walk: playback restarted
        assertEquals(0.05f, spineX(inst), 0.1f);
    }

    @Test
    void stateTimeRuleFiresAfterThreshold() {
        IRGraph ir = machine(
                new String[][] {{"Idle", "idle"}, {"Walk", "walk"}},
                new T[] {new T("Idle", "Walk", stateTimeRule(0.3f), opts("duration", 0f))},
                new Object[][] {});
        AnimGraphInstance inst = instance(ir, stateClips());

        inst.update(0.2f); // state time 0.2: no
        assertEquals(1f, spineX(inst), EPS);
        inst.update(0.2f); // state time 0.4: fires
        assertEquals(2f, spineX(inst), EPS);
    }
}
