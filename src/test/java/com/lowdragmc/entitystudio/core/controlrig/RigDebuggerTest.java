package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Watching a rig run ({@link RigDebugger}): what it says is in the graph's terms, the node and not the instruction,
 * and it is true of the run that was watched.
 *
 * <p>The rigs here do sums on variables, so that what a run did can be read off a variable as well as off the
 * debugger: stopped partway, the variable a later node would have set is as it was.
 */
class RigDebuggerTest {

    /**
     * Forwards Solve: Out = (In + 1) * 2, then says something, then Late = Out - 1.
     *
     * <pre>
     * event -> set Out -> report -> set Late
     * </pre>
     */
    private static final class Sums {
        final RigGraphBuilder g = new RigGraphBuilder();
        final RigGraphBuilder.Node in = g.getVariable("In");
        final RigGraphBuilder.Node add =
                g.unit("math.float.add").in("a", in.out("value")).set("b", 1f);
        final RigGraphBuilder.Node twice =
                g.unit("math.float.multiply").in("a", add.out("result")).set("b", 2f);
        final RigGraphBuilder.Node setOut = g.setVariable("Out").in("value", twice.out("result"));
        final RigGraphBuilder.Node report = g.unit("debug.report").set("text", "half way");
        final RigGraphBuilder.Node less = g.unit("math.float.subtract")
                .in("a", g.getVariable("Out").out("value"))
                .set("b", 1f);
        final RigGraphBuilder.Node setLate = g.setVariable("Late").in("value", less.out("result"));
        final ControlRig rig;

        Sums() {
            g.event(RigEvents.FORWARDS_SOLVE).then(setOut).then(report).then(setLate);
            ControlRigDefinition definition = ControlRigDefinition.builder()
                    .variables(v -> v.input("In", RigType.FLOAT, 4f)
                            .output("Out", RigType.FLOAT)
                            .output("Late", RigType.FLOAT))
                    .graph(g.build())
                    .build();
            assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
            rig = new ControlRig(definition);
        }

        float variable(String name) {
            return rig.variables().getFloat(rig.variables().index(name));
        }

        void set(String name, float value) {
            rig.variables().setFloat(rig.variables().index(name), value);
        }
    }

    private static RigDebugger.Node node(RigGraphBuilder.Node node) {
        return new RigDebugger.Node("", node.id());
    }

    @Test
    void aWatchedRigDoesWhatItDidAndSaysHowOftenEachNodeRan() {
        Sums sums = new Sums();
        sums.rig.evaluate();
        assertEquals(10f, sums.variable("Out"));
        assertEquals(9f, sums.variable("Late"));

        RigDebugger debugger = new RigDebugger();
        assertTrue(debugger.attach(sums.rig), "a rig whose logic is a graph is one to watch");
        assertTrue(debugger.isWatching());
        sums.set("In", 1f);
        sums.rig.evaluate();
        debugger.sample();
        assertEquals(4f, sums.variable("Out"), "watched, it works out what it would unwatched");
        assertEquals(3f, sums.variable("Late"));
        assertFalse(debugger.isHalted());
        for (RigGraphBuilder.Node each : List.of(sums.add, sums.twice, sums.setOut, sums.report, sums.setLate)) {
            assertTrue(debugger.ran(node(each)), "ran: node " + each.id());
            assertEquals(1, debugger.stats(node(each)).runs());
        }
        // a frame with nothing run in it says so
        debugger.sample();
        assertFalse(debugger.ran(node(sums.add)));
        assertEquals(0, debugger.stats(node(sums.add)).runs());

        // and with nobody watching it is as it was
        debugger.detach();
        assertFalse(debugger.isWatching());
        sums.set("In", 2f);
        sums.rig.evaluate();
        assertEquals(6f, sums.variable("Out"));
    }

    @Test
    void aNodesTimeIsAveragedOverTheLastFrames() {
        Sums sums = new Sums();
        RigDebugger debugger = new RigDebugger();
        debugger.attach(sums.rig);
        assertEquals(0d, debugger.stats(node(sums.report)).averageNanos());
        for (int frame = 0; frame < 5; frame++) {
            sums.rig.evaluate();
            debugger.sample();
        }
        RigDebugger.Stats called = debugger.stats(node(sums.report));
        assertTrue(called.averageNanos() > 0, "a node that calls something takes time: " + called);
        assertTrue(debugger.slowestAverageNanos() >= called.averageNanos());
        assertTrue(debugger.totalAverageNanos() >= debugger.slowestAverageNanos());
        // frames in which it does not run bring the average down, and enough of them bring it to nothing
        for (int frame = 0; frame < RigDebugger.AVERAGE_FRAMES; frame++) {
            debugger.sample();
        }
        assertEquals(0d, debugger.stats(node(sums.report)).averageNanos());
        assertEquals(RigDebugger.Stats.NONE, debugger.stats(new RigDebugger.Node("", 9999)));
    }

    @Test
    void theRigStopsAtANodeEveryFrameAndAStepMovesTheStopOn() {
        Sums sums = new Sums();
        RigDebugger debugger = new RigDebugger();
        debugger.attach(sums.rig);
        sums.rig.evaluate();
        debugger.sample();
        assertEquals(9f, sums.variable("Late"));
        // what that whole run said is kept until it is cleared: from here on, only what is said from now
        sums.rig.context().clearMessages();

        // stop at the report: Out is set, Late is not set again
        assertTrue(debugger.runTo(node(sums.report)));
        assertTrue(debugger.isStopping());
        sums.set("In", 0f);
        sums.rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertEquals(node(sums.report), debugger.haltedNode());
        assertEquals(2f, sums.variable("Out"), "what comes before the stop has run");
        assertEquals(9f, sums.variable("Late"), "what comes after it has not");
        assertTrue(debugger.ran(node(sums.setOut)));
        assertFalse(debugger.ran(node(sums.report)), "the node it stopped at has not run yet");
        assertFalse(debugger.ran(node(sums.setLate)));
        assertEquals(List.of(), sums.rig.context().messages());

        // the next frame stops at the same place
        sums.rig.evaluate();
        debugger.sample();
        assertEquals(node(sums.report), debugger.haltedNode());

        // a step: the report runs, and the stop is at whatever runs next, which is another node
        debugger.stepForwards();
        RigDebugger.Node next = null;
        for (int frame = 0; frame < 8 && (next == null || next.equals(node(sums.report))); frame++) {
            sums.rig.evaluate();
            debugger.sample();
            next = debugger.haltedNode();
        }
        assertNotNull(next, "stopped again after the step");
        assertNotEquals(node(sums.report), next, "at another node than the one it was on");
        assertTrue(debugger.ran(node(sums.report)), "the node stepped over has run");
        assertEquals(1, sums.rig.context().messages().size());
        assertEquals(9f, sums.variable("Late"), "and the last one still has not");

        // step on until there is nothing further: the rig then runs through, and is not being stopped any more
        for (int step = 0; step < 32 && debugger.isStopping(); step++) {
            debugger.stepForwards();
            for (int frame = 0; frame < 8; frame++) {
                sums.rig.evaluate();
                debugger.sample();
            }
        }
        assertFalse(debugger.isStopping(), "stepped off the end");
        sums.rig.evaluate();
        debugger.sample();
        assertFalse(debugger.isHalted());
        assertEquals(1f, sums.variable("Late"), "the whole of it ran");

        // resume from a stop does the same at once
        debugger.runTo(node(sums.setLate));
        sums.rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        debugger.resume();
        sums.rig.evaluate();
        debugger.sample();
        assertFalse(debugger.isHalted());
        assertFalse(debugger.runTo(new RigDebugger.Node("", 9999)), "a node the program has nothing for");
    }

    @Test
    void theValueANodeGaveIsReadOffTheRun() {
        Sums sums = new Sums();
        RigDebugger debugger = new RigDebugger();
        debugger.attach(sums.rig);
        assertNull(debugger.value(node(sums.add), "result"), "nothing has run yet");
        sums.set("In", 1.5f);
        sums.rig.evaluate();
        debugger.sample();
        assertEquals("2.5", debugger.value(node(sums.add), "result"));
        assertEquals("5", debugger.value(node(sums.twice), "result"));
        assertEquals("1.5", debugger.value(node(sums.in), "value"));
        assertEquals("4", debugger.value(node(sums.less), "result"));
        assertNull(debugger.value(node(sums.add), "no such pin"));
        assertEquals("2.5", debugger.values(node(sums.add)).get("result"));

        // stopped before a node, its value is not one it has given this frame
        debugger.runTo(node(sums.report));
        sums.set("In", 3f);
        sums.rig.evaluate();
        debugger.sample();
        assertEquals("8", debugger.value(node(sums.twice), "result"));
        assertNull(debugger.value(node(sums.less), "result"), "a node past the stop has given nothing this frame");
    }

    @Test
    void whatTheRigSaysIsSaidWithTheNodeItCameFrom() {
        Sums sums = new Sums();
        // unwatched, the rig says it and nobody knows from where
        sums.rig.evaluate();
        assertEquals(-1, sums.rig.context().messages().get(0).instruction());
        sums.rig.context().clearMessages();

        RigDebugger debugger = new RigDebugger();
        debugger.attach(sums.rig);
        sums.rig.evaluate();
        debugger.sample();
        List<RigDebugger.Said> said = debugger.said();
        assertEquals(1, said.size());
        assertEquals("half way", said.get(0).text());
        assertEquals(RigContext.Severity.WARNING, said.get(0).severity());
        assertEquals(node(sums.report), said.get(0).node());
    }

    @Test
    void aNodeInsideAFunctionIsNamedByItsFunction() {
        RigGraphBuilder g = new RigGraphBuilder();
        var twice = g.function("twice", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var multiply = twice.body
                .unit("math.float.multiply")
                .in("a", twice.entry.out("value"))
                .set("b", 2f);
        twice.result.in("result", multiply.out("result"));
        twice.end();
        var call = g.call("twice").in("value", g.getVariable("In").out("value"));
        var setOut = g.setVariable("Out").in("value", call.out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(setOut);
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(v -> v.input("In", RigType.FLOAT, 4f).output("Out", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        rig.evaluate();
        debugger.sample();

        RigDebugger.Node inside = new RigDebugger.Node("twice", multiply.id());
        assertTrue(debugger.knows(inside));
        assertTrue(debugger.ran(inside));
        assertEquals("8", debugger.value(inside, "result"));
        assertEquals(call.id(), debugger.callerOf(inside), "and the node of the graph that calls the function");
        // the node that sets the variable is the graph's own
        assertTrue(debugger.ran(new RigDebugger.Node("", setOut.id())));
        assertEquals(setOut.id(), debugger.callerOf(new RigDebugger.Node("", setOut.id())));
    }

    @Test
    void aRigWrittenInJavaHasNothingToWatch() {
        ControlRig rig = new ControlRig(ControlRigDefinition.builder().build());
        RigDebugger debugger = new RigDebugger();
        assertFalse(debugger.attach(rig));
        assertFalse(debugger.isWatching());
        rig.evaluate();
        debugger.sample();
        assertEquals(List.of(), debugger.instructions());
        assertEquals(List.of(), debugger.said());
        assertFalse(debugger.runTo(new RigDebugger.Node("", 0)));
    }

    @Test
    void theInstructionsAreListedWithTheNodeEachIsFor() {
        Sums sums = new Sums();
        RigDebugger debugger = new RigDebugger();
        debugger.attach(sums.rig);
        sums.rig.evaluate();
        debugger.sample();
        List<RigDebugger.Instruction> list = debugger.instructions();
        assertEquals(debugger.instructionCount(), list.size());
        assertTrue(list.size() >= 5, "a handful of instructions: " + list.size());
        boolean reportListed = false;
        for (RigDebugger.Instruction each : list) {
            assertFalse(each.label().isBlank());
            if (node(sums.report).equals(each.node())) {
                reportListed = true;
                assertEquals(1, each.runs());
            }
        }
        assertTrue(reportListed, "the report's own instruction is in the list");
        // stopping at an instruction of the list is stopping at its node
        int at = -1;
        for (RigDebugger.Instruction each : list) {
            if (node(sums.report).equals(each.node())) {
                at = each.index();
                break;
            }
        }
        assertTrue(debugger.runToInstruction(at));
        sums.rig.evaluate();
        debugger.sample();
        assertEquals(at, debugger.haltedInstruction());
        assertEquals(node(sums.report), debugger.haltedNode());
        assertFalse(debugger.runToInstruction(list.size()));
    }
}
