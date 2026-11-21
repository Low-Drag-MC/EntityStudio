package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.count;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What the debugger's Control Rig section says of a rig, from a rig made and run by hand: what it is made of, its
 * variables and controls as they are now, what it said, and, watched, what a frame of it costs.
 */
class ControlRigDebuggerTest {

    /**
     * Two bones and a dial. Forwards Solve: the dial is set to Lift doubled, something is said, Out is the dial.
     */
    private static ControlRig rig() {
        RigGraphBuilder g = new RigGraphBuilder();
        var doubled = g.unit("math.float.multiply")
                .in("a", g.getVariable("Lift").out("value"))
                .set("b", 2f);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("control.set_float").set("control", "dial").in("value", doubled.out("result")))
                .then(g.unit("debug.report").set("text", "the dial is set"))
                .then(g.setVariable("Out").in("value", doubled.out("result")));
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .hierarchy(h -> {
                    var root = h.addBone("root", null, new Trs());
                    h.addBone("tip", root, new Trs());
                    h.addControl("dial", null, new RigControlSettings(RigControlType.FLOAT), null, null, null);
                })
                .variables(v -> v.input("Lift", RigType.FLOAT, 1.5f).output("Out", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        return new ControlRig(definition);
    }

    @Test
    void aRigIsSaidAsWhatItIsMadeOfAndWhatItHoldsNow() {
        ControlRig rig = rig();
        rig.evaluate();
        List<DebugLine> lines = new ArrayList<>();
        ControlRigDebugger.describe(rig, "Arm", 1f, null, false, lines);
        String said = text(lines);

        assertEquals("Arm", lines.get(0).text());
        assertEquals(DebugLine.HEADING, lines.get(0).colour());
        line(lines, "3 elements: 2 bones, 1 controls, 0 nulls, 0 sockets, 0 curves");
        line(lines, "weight 1.00 · has: " + RigEvents.FORWARDS_SOLVE);
        // its variables, each with what it is to the host
        line(lines, "Lift = 1.5  (in)");
        line(lines, "Out = 3  (out)");
        // its controls, each with the value the solve left it
        line(lines, "dial = 3  (float)");
        // and what it said, with the event it was said in
        assertEquals(DebugLine.MODIFIED, line(lines, "the dial is set").colour(), said);
        line(lines, "warning · " + RigEvents.FORWARDS_SOLVE + " · the dial is set");
        assertEquals(0, count(lines, "instructions"), "nobody is timing it:\n" + said);
        assertEquals(0, count(lines, "stopped"), said);
    }

    @Test
    void brieflyItIsWhatItIsAndHowMuchItHasSaid() {
        ControlRig rig = rig();
        rig.evaluate();
        List<DebugLine> lines = new ArrayList<>();
        ControlRigDebugger.describe(rig, "Arm", 0.5f, null, true, lines);
        String said = text(lines);
        line(lines, "3 elements");
        assertEquals(DebugLine.MODIFIED, line(lines, "weight 0.50").colour(), "a rig half blended in stands out");
        line(lines, "it has said 1 things");
        assertEquals(0, count(lines, "Lift"), "no variables on the overlay:\n" + said);
        assertEquals(0, count(lines, "dial ="), said);
    }

    @Test
    void watchedItSaysWhatAFrameCostsAndWhere() {
        ControlRig rig = rig();
        RigDebugger debugger = new RigDebugger();
        assertTrue(debugger.attach(rig));
        for (int frame = 0; frame < 4; frame++) {
            rig.evaluate();
            debugger.sample();
        }
        List<DebugLine> lines = new ArrayList<>();
        ControlRigDebugger.describe(rig, "Arm", 1f, debugger, false, lines);
        String said = text(lines);
        assertTrue(line(lines, "instructions").text().contains("µs a frame"), said);
        // where the time goes: the nodes that are work, named as the node library names them
        List<RigDebugger.Hot> hot = debugger.hottest(3);
        assertFalse(hot.isEmpty(), "something takes time");
        for (RigDebugger.Hot each : hot) {
            line(lines, each.label());
        }
        for (int k = 1; k < hot.size(); k++) {
            assertTrue(hot.get(k - 1).averageNanos() >= hot.get(k).averageNanos(), "slowest first: " + hot);
        }
        // a debugger watching another rig says nothing of this one's time
        RigDebugger other = new RigDebugger();
        other.attach(rig());
        lines.clear();
        ControlRigDebugger.describe(rig, "Arm", 1f, other, false, lines);
        assertEquals(0, count(lines, "instructions"), text(lines));
    }

    @Test
    void aRigThatBrokeSaysSoAndARefIsShortened() {
        RigGraphBuilder g = new RigGraphBuilder();
        // a loop with no end in sight: the executor stops it, and the rig stops with it
        var loop = g.forLoop().set("count", 10_000_000);
        g.event(RigEvents.FORWARDS_SOLVE).then(loop);
        loop.on("body", g.setVariable("Turns").in("value", loop.out("index")));
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(v -> v.output("Turns", RigType.INT))
                .graph(g.build())
                .build();
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        assertTrue(rig.hasFailed(), "the rig broke");
        List<DebugLine> lines = new ArrayList<>();
        ControlRigDebugger.describe(rig, "Broken", 1f, null, false, lines);
        assertEquals(
                DebugLine.BAD, line(lines, "stopped: it broke while running").colour());
        assertEquals(DebugLine.BAD, line(lines, "error · ").colour(), "and why is among what it said");
        lines.clear();
        ControlRigDebugger.describe(rig, "Broken", 1f, null, true, lines);
        assertEquals(
                DebugLine.BAD, line(lines, "it has said 1 things").colour(), "which the overlay shows the worst of");
        assertEquals("SpiderWalk", ControlRigDebugger.shortName("file(./ldlib2/assets/es/rigs/SpiderWalk.es_rig.nbt)"));
        assertEquals("(no rig chosen)", ControlRigDebugger.shortName(""));
        assertEquals("walk", ControlRigDebugger.shortName("walk"));
    }
}
