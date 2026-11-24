package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
        // asked again with no evaluation in between, it says the same: a viewport draws more often than a rig runs
        assertFalse(debugger.sample());
        assertTrue(debugger.ran(node(sums.add)));
        assertEquals(1, debugger.stats(node(sums.add)).runs());
        // a frame with nothing run in it says so
        // an event this rig has nothing for: the frame is a frame, and nothing runs in it
        sums.rig.setEventQueue(RigEvents.BACKWARDS_SOLVE);
        sums.rig.evaluate();
        assertTrue(debugger.sample());
        assertFalse(debugger.ran(node(sums.add)));
        assertEquals(0, debugger.stats(node(sums.add)).runs());
        sums.rig.setEventQueue(RigEvents.FORWARDS_SOLVE);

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
        // an event this rig has nothing for: the frame is a frame, and nothing runs in it
        sums.rig.setEventQueue(RigEvents.BACKWARDS_SOLVE);
        for (int frame = 0; frame < RigDebugger.AVERAGE_FRAMES; frame++) {
            sums.rig.evaluate();
            debugger.sample();
        }
        assertEquals(0d, debugger.stats(node(sums.report)).averageNanos());
        assertEquals(RigDebugger.Stats.NONE, debugger.stats(new RigDebugger.Node("", 9999)));
    }

    @Test
    void theRigStopsAfterANodeEveryFrameAndAStepRunsTheNext() {
        Sums sums = new Sums();
        RigDebugger debugger = new RigDebugger();
        debugger.attach(sums.rig);
        sums.rig.evaluate();
        debugger.sample();
        assertEquals(9f, sums.variable("Late"));
        // what that whole run said is kept until it is cleared: from here on, only what is said from now
        sums.rig.context().clearMessages();

        // stop after Out is set: it is set, the report is not said, Late is not set again
        assertTrue(debugger.runTo(node(sums.setOut)));
        assertTrue(debugger.isStopping());
        sums.set("In", 0f);
        sums.rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertEquals(node(sums.setOut), debugger.haltedNode());
        assertEquals(2f, sums.variable("Out"), "the node it stopped after has run");
        assertEquals(9f, sums.variable("Late"), "what comes after it has not");
        assertTrue(debugger.ran(node(sums.setOut)));
        assertFalse(debugger.ran(node(sums.report)), "the node after the stop has not run");
        assertFalse(debugger.ran(node(sums.setLate)));
        assertEquals(List.of(), sums.rig.context().messages());

        // the next frame stops at the same place
        sums.rig.evaluate();
        debugger.sample();
        assertEquals(node(sums.setOut), debugger.haltedNode());

        // a step: the next node runs, which is the report, and the rig is stopped after that
        debugger.stepForwards();
        for (int frame = 0; frame < 8 && debugger.isStepping(); frame++) {
            sums.rig.evaluate();
            debugger.sample();
        }
        assertFalse(debugger.isStepping(), "the step came to rest");
        assertTrue(debugger.isHalted());
        assertEquals(node(sums.report), debugger.haltedNode(), "after the node the step ran");
        assertTrue(debugger.ran(node(sums.report)));
        assertEquals(1, sums.rig.context().messages().size());
        assertEquals(9f, sums.variable("Late"), "and the last one still has not run");
        // and stays there, frame after frame
        for (int frame = 0; frame < 3; frame++) {
            sums.rig.evaluate();
            debugger.sample();
            assertEquals(node(sums.report), debugger.haltedNode());
        }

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
        debugger.runTo(node(sums.setOut));
        sums.rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        debugger.resume();
        sums.rig.evaluate();
        debugger.sample();
        assertFalse(debugger.isHalted());
        assertFalse(debugger.runTo(new RigDebugger.Node("", 9999)), "a node the program has nothing for");
    }

    /**
     * Where a step left the rig is where it stays, though the frames after it run other things before that place: a
     * branch that goes the other way runs more instructions or fewer, and a stop held by how many had run would be
     * somewhere else.
     */
    @Test
    void whereAStepLeftTheRigIsHeldThoughABranchBeforeItGoesTheOtherWay() {
        RigGraphBuilder g = new RigGraphBuilder();
        var positive = g.unit("math.float.greater")
                .in("a", g.getVariable("In").out("value"))
                .set("b", 0f);
        var branch = g.branch().in("condition", positive.out("result"));
        // one node down one side, three down the other
        branch.on("true", g.unit("debug.report").set("text", "positive"));
        var not = g.unit("debug.report").set("text", "not");
        not.then(g.unit("debug.report").set("text", "positive,"))
                .then(g.unit("debug.report").set("text", "at all"));
        branch.on("false", not);
        var setOut = g.setVariable("Out").in("value", g.getVariable("In").out("value"));
        var setLate = g.setVariable("Late").in("value", g.getVariable("Out").out("value"));
        g.event(RigEvents.FORWARDS_SOLVE).then(branch);
        branch.on("completed", setOut);
        setOut.then(setLate);
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(v -> v.input("In", RigType.FLOAT, 1f)
                        .output("Out", RigType.FLOAT)
                        .output("Late", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        int in = rig.variables().index("In");
        int late = rig.variables().index("Late");

        // stopped after the branch, then a step at a time until Out has been set
        assertTrue(debugger.runTo(new RigDebugger.Node("", branch.id())));
        rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        RigDebugger.Node out = new RigDebugger.Node("", setOut.id());
        for (int step = 0; step < 16 && !out.equals(debugger.haltedNode()); step++) {
            debugger.stepForwards();
            for (int frame = 0; frame < 8 && debugger.isStepping(); frame++) {
                rig.evaluate();
                debugger.sample();
            }
        }
        assertEquals(out, debugger.haltedNode(), "stepped as far as the node that sets Out");
        long ranBefore = debugger.stats(out).runs();
        assertEquals(1, ranBefore);
        assertEquals(0f, rig.variables().getFloat(late), "the node after it has not run");

        // the branch goes the other way: two more nodes run before the stop, and the stop is where it was
        rig.variables().setFloat(in, -1f);
        for (int frame = 0; frame < 3; frame++) {
            rig.evaluate();
            debugger.sample();
            assertTrue(debugger.isHalted(), "frame " + frame);
            assertEquals(out, debugger.haltedNode(), "frame " + frame);
            assertEquals(-1f, rig.variables().getFloat(rig.variables().index("Out")));
            assertEquals(0f, rig.variables().getFloat(late), "the node after it still has not run");
        }
    }

    /**
     * A stop after a node that calls a function is when the call has come back, by whichever way through the
     * function: the last instruction compiled for it is down one side of its branch, and a stop that waited for
     * that one would never come when execution went down the other.
     */
    @Test
    void aStopAfterACallIsOnLeavingTheFunctionWhicheverWayItWent() {
        RigGraphBuilder g = new RigGraphBuilder();
        var pick = g.function("pick", false).input("flag", RigType.BOOL);
        var yes = pick.body.unit("debug.report").set("text", "yes");
        var no = pick.body.unit("debug.report").set("text", "no");
        var which = pick.body.branch().in("condition", pick.entry.out("flag"));
        pick.entry.then(which);
        which.on("true", yes);
        which.on("false", no);
        which.on("completed", pick.result);
        pick.end();
        var positive = g.unit("math.float.greater")
                .in("a", g.getVariable("In").out("value"))
                .set("b", 0f);
        var call = g.call("pick").in("flag", positive.out("result"));
        var setOut = g.setVariable("Out").in("value", g.getVariable("In").out("value"));
        g.event(RigEvents.FORWARDS_SOLVE).then(call).then(setOut);
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(v -> v.input("In", RigType.FLOAT, 1f).output("Out", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        RigDebugger.Node calling = new RigDebugger.Node("", call.id());
        RigDebugger.Node saidYes = new RigDebugger.Node("pick", yes.id());
        RigDebugger.Node saidNo = new RigDebugger.Node("pick", no.id());
        int in = rig.variables().index("In");
        int out = rig.variables().index("Out");

        assertTrue(debugger.runTo(calling));
        for (float value : new float[] {1f, -1f, 2f}) {
            rig.variables().setFloat(in, value);
            rig.evaluate();
            debugger.sample();
            assertTrue(debugger.isHalted(), "stopped with In at " + value);
            assertEquals(List.of(calling), debugger.callStack(debugger.haltedInstruction()), "inside the call");
            assertEquals(value > 0, debugger.ran(saidYes));
            assertEquals(value <= 0, debugger.ran(saidNo));
            assertEquals(0f, rig.variables().getFloat(out), "and what follows the call has not run");
        }

        // after the function's entry is before anything of the function: what the call was given has been worked
        // out, and neither side of the branch has run
        assertTrue(debugger.runTo(new RigDebugger.Node("pick", pick.entry.id())));
        rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertTrue(debugger.ran(new RigDebugger.Node("", positive.id())));
        assertFalse(debugger.ran(saidYes));
        assertFalse(debugger.ran(saidNo));
        assertEquals(List.of(), debugger.callStack(debugger.haltedInstruction()), "not inside the call yet");
        // and after its return is after the call
        assertTrue(debugger.runTo(new RigDebugger.Node("pick", pick.result.id())));
        rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertTrue(debugger.ran(saidYes));
        assertEquals(0f, rig.variables().getFloat(out));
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

        // stopped, the value of a node past the stop is not one it has given this frame
        debugger.runTo(node(sums.setOut));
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

        // The node that calls has no instructions of its own, the function being compiled into the place it is
        // called from: it is credited with what ran inside the call, and gives what the function gave back.
        RigDebugger.Node calling = new RigDebugger.Node("", call.id());
        assertTrue(debugger.knows(calling));
        assertTrue(debugger.isCall(calling));
        assertFalse(debugger.isCall(inside));
        assertTrue(debugger.ran(calling));
        assertEquals(1, debugger.stats(calling).runs());
        assertEquals(debugger.stats(inside).nanos(), debugger.stats(calling).nanos());
        assertEquals("8", debugger.value(calling, "result"));
        // the function's entry is no work either: it ran when the call did, and gives what the function was given
        RigDebugger.Node entry = new RigDebugger.Node("twice", twice.entry.id());
        assertTrue(debugger.knows(entry));
        assertTrue(debugger.ran(entry));
        assertEquals(1, debugger.stats(entry).runs());
        assertEquals("4", debugger.value(entry, "value"));
        // stopped after the call: the last thing inside it has run, and what uses its answer has not
        rig.variables().setFloat(rig.variables().index("In"), 5f);
        assertTrue(debugger.runTo(calling));
        rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertEquals(List.of(calling), debugger.callStack(debugger.haltedInstruction()));
        assertEquals(inside, debugger.haltedNode());
        assertEquals("10", debugger.value(calling, "result"));
        assertEquals(8f, rig.variables().getFloat(rig.variables().index("Out")), "Out is as the frame before left it");
    }

    @Test
    void aCallInsideAFunctionIsCreditedWithItsOwnInsideAndTheOuterCallWithBoth() {
        RigGraphBuilder g = new RigGraphBuilder();
        var twice = g.function("twice", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var multiply = twice.body
                .unit("math.float.multiply")
                .in("a", twice.entry.out("value"))
                .set("b", 2f);
        twice.result.in("result", multiply.out("result"));
        twice.end();
        var fourTimes =
                g.function("fourTimes", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var first = fourTimes.body.call("twice").in("value", fourTimes.entry.out("value"));
        var second = fourTimes.body.call("twice").in("value", first.out("result"));
        fourTimes.result.in("result", second.out("result"));
        fourTimes.end();
        var call = g.call("fourTimes").in("value", g.getVariable("In").out("value"));
        var setOut = g.setVariable("Out").in("value", call.out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(setOut);
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(v -> v.input("In", RigType.FLOAT, 3f).output("Out", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        rig.evaluate();
        debugger.sample();
        assertEquals(12f, rig.variables().getFloat(rig.variables().index("Out")));

        RigDebugger.Node outer = new RigDebugger.Node("", call.id());
        RigDebugger.Node firstCall = new RigDebugger.Node("fourTimes", first.id());
        RigDebugger.Node secondCall = new RigDebugger.Node("fourTimes", second.id());
        RigDebugger.Node inside = new RigDebugger.Node("twice", multiply.id());
        // the multiplying is compiled twice, once a call, and is one node of one graph: both runs are its runs
        assertEquals(2, debugger.stats(inside).runs());
        assertEquals(1, debugger.stats(firstCall).runs());
        assertEquals(1, debugger.stats(secondCall).runs());
        assertEquals(1, debugger.stats(outer).runs());
        assertEquals(
                debugger.stats(firstCall).nanos() + debugger.stats(secondCall).nanos(),
                debugger.stats(outer).nanos(),
                "the outer call took what the two inside it took");
        assertEquals(debugger.stats(inside).nanos(), debugger.stats(outer).nanos());
        assertEquals("6", debugger.value(firstCall, "result"));
        assertEquals("12", debugger.value(secondCall, "result"));
        assertEquals("12", debugger.value(outer, "result"));
        // the function's entry is the entry of both calls of it
        RigDebugger.Node entry = new RigDebugger.Node("twice", twice.entry.id());
        assertEquals(2, debugger.stats(entry).runs());
        // stopped after the first of the two calls inside: inside the outer one, and then inside that one
        assertTrue(debugger.runTo(firstCall));
        rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertEquals(List.of(outer, firstCall), debugger.callStack(debugger.haltedInstruction()));
        assertEquals(1, debugger.stats(entry).runs(), "the first call ran and the second has not begun");
        assertTrue(debugger.ran(firstCall));
        assertFalse(debugger.ran(secondCall));
        // and after the second: both have run, and the outer call has not come back to what uses its answer
        assertTrue(debugger.runTo(secondCall));
        rig.evaluate();
        debugger.sample();
        assertTrue(debugger.isHalted());
        assertEquals(List.of(outer, secondCall), debugger.callStack(debugger.haltedInstruction()));
        assertEquals(2, debugger.stats(entry).runs());
        assertFalse(debugger.ran(new RigDebugger.Node("", setOut.id())));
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
        // stopping after an instruction of the list is stopping after its node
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

    /**
     * Forwards Solve: a loop of three turns setting a control, then a branch that never takes its true side to set it
     * once more, then setting it once more on the way out.
     */
    @Test
    void aNodesStatesAreHandedOverOnlyWhenItRanOneATurnInALoop() {
        RigGraphBuilder g = new RigGraphBuilder();
        var loop = g.forLoop().set("count", 3);
        var inLoop = g.unit("control.set_vector")
                .set("control", "C")
                .in(
                        "value",
                        g.unit("math.vector.make").in("x", loop.out("ratio")).out("result"));
        var never = g.unit("control.set_vector").set("control", "C");
        var branch = g.branch().set("condition", false);
        var last = g.unit("control.set_vector").set("control", "C");
        g.event(RigEvents.FORWARDS_SOLVE).then(loop);
        loop.on("body", inLoop);
        loop.on("completed", branch);
        branch.on("true", never);
        branch.on("completed", last);
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .hierarchy(
                        h -> h.addControl("C", null, new RigControlSettings(RigControlType.POSITION), null, null, null))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        ControlRig rig = new ControlRig(definition);
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        rig.evaluate();
        debugger.sample();

        List<Object> states = new ArrayList<>();
        debugger.states(node(inLoop), states::add);
        assertEquals(3, states.size(), "one a turn");
        assertEquals(3, Set.copyOf(states).size(), "each turn its own");
        states.clear();
        debugger.states(node(last), states::add);
        assertEquals(1, states.size());
        states.clear();
        debugger.states(node(never), states::add);
        assertEquals(List.of(), states, "nothing of a node that did not run");
        // a node with no state hands over none
        debugger.states(node(branch), states::add);
        assertEquals(List.of(), states);
    }
}
