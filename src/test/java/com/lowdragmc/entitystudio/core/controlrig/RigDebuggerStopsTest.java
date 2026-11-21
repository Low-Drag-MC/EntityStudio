package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Where a watched rig stops ({@link RigDebugger#runTo}, {@link RigDebugger#stepForwards}) for the nodes that are
 * not one run of consecutive instructions in one place: a node of the rig's construction, a node that reads
 * something before it writes to it, an event, a function's entry, a node that runs another event, a node compiled
 * into more than one place.
 *
 * <p>As in {@link RigDebuggerTest}, the rigs do sums on variables, so that how far a run got can be read off a
 * variable as well as off the debugger.
 */
class RigDebuggerStopsTest {

    private static RigDebugger.Node node(RigGraphBuilder.Node node) {
        return new RigDebugger.Node("", node.id());
    }

    private static ControlRig rig(RigGraphBuilder g, Consumer<RigVariables.Builder> variables) {
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(variables)
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        return new ControlRig(definition);
    }

    private static float get(ControlRig rig, String name) {
        return rig.variables().getFloat(rig.variables().index(name));
    }

    private static void set(ControlRig rig, String name, float value) {
        rig.variables().setFloat(rig.variables().index(name), value);
    }

    private static void frame(ControlRig rig, RigDebugger debugger) {
        rig.evaluate();
        debugger.sample();
    }

    /** One step, run to where it comes to rest. */
    private static void step(ControlRig rig, RigDebugger debugger) {
        debugger.stepForwards();
        for (int frame = 0; frame < 16 && debugger.isStepping(); frame++) {
            frame(rig, debugger);
        }
        assertFalse(debugger.isStepping(), "the step came to rest");
    }

    /**
     * Steps until the rig is stopped after a node: by way of the nodes that node reads, each of which is a node
     * that runs and a place a step comes to rest. Every step on the way has to leave the rig stopped.
     */
    private static void stepTo(ControlRig rig, RigDebugger debugger, RigDebugger.Node node) {
        for (int steps = 0; steps < 8 && !node.equals(debugger.haltedNode()); steps++) {
            step(rig, debugger);
            assertTrue(debugger.isHalted(), "step " + steps + " came to rest on a node, and did not run off the end");
        }
        assertEquals(node, debugger.haltedNode());
    }

    /** How many times each instruction of a node ran on the frame last sampled: all of them, for a node run whole. */
    private static List<Long> runsOfEach(RigDebugger debugger, RigDebugger.Node node) {
        return debugger.instructions().stream()
                .filter(each -> node.equals(each.node()))
                .map(RigDebugger.Instruction::runs)
                .toList();
    }

    /**
     * A rig puts itself together once and from then on only solves. A stop inside the putting together is come to
     * all the same; and for as long as the rig is stopped there it is put together again every frame, and is not
     * solved as it stands, half built.
     */
    @Test
    void aStopInsideTheConstructionIsComeToAndHeldAndTheRigIsNotSolvedHalfBuilt() {
        RigGraphBuilder g = new RigGraphBuilder();
        var setBuilt = g.setVariable("Built").in("value", g.getVariable("In").out("value"));
        var setDone = g.setVariable("Done").in("value", g.getVariable("In").out("value"));
        g.event(RigEvents.CONSTRUCTION).then(setBuilt).then(setDone);
        var setOut = g.setVariable("Out").in("value", g.getVariable("In").out("value"));
        g.event(RigEvents.FORWARDS_SOLVE).then(setOut);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f)
                .output("Built", RigType.FLOAT)
                .output("Done", RigType.FLOAT)
                .output("Out", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        frame(rig, debugger);
        assertEquals(1f, get(rig, "Done"));
        assertEquals(1f, get(rig, "Out"));
        assertFalse(rig.isConstructionRequired(), "built, and from here on it would only solve");

        assertTrue(debugger.runTo(node(setBuilt)));
        for (float in : new float[] {2f, 3f, 4f}) {
            set(rig, "In", in);
            frame(rig, debugger);
            assertTrue(debugger.isHalted(), "stopped with In at " + in);
            assertEquals(node(setBuilt), debugger.haltedNode());
            assertEquals(in, get(rig, "Built"), "the construction ran again as far as the stop");
            assertEquals(1f, get(rig, "Done"), "and no further");
            assertEquals(1f, get(rig, "Out"), "and the rig was not solved, being half built");
            assertTrue(rig.isConstructionRequired(), "the rest of the construction is still owed");
        }

        // stepping goes on inside the construction
        stepTo(rig, debugger, node(setDone));
        assertEquals(4f, get(rig, "Done"));
        assertEquals(1f, get(rig, "Out"));

        // let go, the construction is finished and the rig solved
        debugger.resume();
        set(rig, "In", 5f);
        frame(rig, debugger);
        assertFalse(debugger.isHalted());
        assertEquals(5f, get(rig, "Done"));
        assertEquals(5f, get(rig, "Out"));
        assertFalse(rig.isConstructionRequired());
    }

    /**
     * A node that writes to what it was given (an array it adds to) takes that in first and then does its work. What
     * it reads besides is worked out before either, so a stop after the node is after its work, and a step onto it
     * runs all of it.
     */
    @Test
    void aStopAfterANodeThatWritesToWhatItWasGivenIsAfterItsWork() {
        RigGraphBuilder g = new RigGraphBuilder();
        var plus = g.unit("math.float.add")
                .in("a", g.getVariable("In").out("value"))
                .set("b", 1f);
        var add = g.unit(RigArrayUnits.ADD, RigType.FLOAT)
                .in("array", g.makeArray(RigType.FLOAT, 0).out("array"))
                .in("element", plus.out("result"));
        var first = g.unit(RigArrayUnits.GET, RigType.FLOAT)
                .in("array", add.out("array"))
                .set("index", 0);
        var setOut = g.setVariable("Out").in("value", first.out("element"));
        var event = g.event(RigEvents.FORWARDS_SOLVE);
        event.then(add).then(setOut);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f).output("Out", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        frame(rig, debugger);
        assertEquals(2f, get(rig, "Out"));
        List<Long> whole = runsOfEach(debugger, node(add));
        assertTrue(whole.size() >= 2, "the node is more than one instruction: " + whole);
        assertTrue(whole.stream().allMatch(runs -> runs == 1), whole.toString());

        set(rig, "In", 6f);
        assertTrue(debugger.runTo(node(add)));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(node(add), debugger.haltedNode());
        assertEquals(whole, runsOfEach(debugger, node(add)), "all of the node has run, its work with it");
        assertEquals("0", debugger.value(node(add), "index"), "and gave what it gives");
        assertEquals(2f, get(rig, "Out"), "what comes after it has not run");

        // and a step onto it from before it runs it whole: from the event, by way of what it reads
        assertTrue(debugger.runTo(node(event)));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertTrue(runsOfEach(debugger, node(add)).stream().allMatch(runs -> runs == 0), "nothing of it yet");
        for (int steps = 0; steps < 8 && !node(add).equals(debugger.haltedNode()); steps++) {
            step(rig, debugger);
            assertTrue(debugger.isHalted(), "a step that comes to rest on a node, not one that runs off the end");
            List<Long> runs = runsOfEach(debugger, node(add));
            assertTrue(
                    runs.stream().allMatch(each -> each == 0) || runs.equals(whole),
                    "no step leaves the rig partway through the node: " + runs);
        }
        assertEquals(node(add), debugger.haltedNode());
        assertEquals(2f, get(rig, "Out"));
    }

    /**
     * An event's node has nothing of its own to have run but the event's end. Stopped at it, the rig is where the
     * event begins; and stopped anywhere inside the event, the event has run as far as anyone looking at the graph
     * is concerned.
     */
    @Test
    void anEventHasRunOnceItHasBegunAndAStopAtItIsBeforeItsFirstNode() {
        RigGraphBuilder g = new RigGraphBuilder();
        var early = g.unit("debug.report").set("text", "early");
        var before = g.event(RigEvents.PRE_FORWARDS_SOLVE);
        before.then(early);
        var setOut = g.setVariable("Out").in("value", g.getVariable("In").out("value"));
        var setLate = g.setVariable("Late").in("value", g.getVariable("In").out("value"));
        var event = g.event(RigEvents.FORWARDS_SOLVE);
        event.then(setOut).then(setLate);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f)
                .output("Out", RigType.FLOAT)
                .output("Late", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        frame(rig, debugger);
        assertTrue(debugger.ran(node(event)));
        assertEquals(1, debugger.stats(node(event)).runs());
        assertTrue(debugger.canRunTo(node(event)));
        assertFalse(debugger.canRunTo(new RigDebugger.Node("", 9999)));

        // stopped partway through the event: the event has run, though its end has not been come to
        set(rig, "In", 2f);
        assertTrue(debugger.runTo(node(setOut)));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertTrue(debugger.ran(node(event)), "begun is run, for an event");
        assertTrue(debugger.ran(node(before)));

        // stopped at the event: the one before it has run whole, and nothing of this one
        set(rig, "In", 3f);
        rig.context().clearMessages();
        assertTrue(debugger.runTo(node(event)));
        assertTrue(debugger.isStopping());
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(1, rig.context().messages().size(), "the event before it ran");
        assertEquals(2f, get(rig, "Out"), "and nothing of this one has");
        assertTrue(debugger.ran(node(event)), "the rig is at it");
        assertFalse(debugger.ran(node(setOut)));
        assertEquals(
                0,
                debugger.instructions().get(debugger.nextInstruction()).runs(),
                "what would run next, the event's first instruction, has not");
        // and held there
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(2f, get(rig, "Out"));

        // stepping from there runs the event's first node
        stepTo(rig, debugger, node(setOut));
        assertEquals(3f, get(rig, "Out"));
        assertEquals(1f, get(rig, "Late"));

        // the very first event of a frame: stopped at it, nothing at all has run
        assertTrue(debugger.runTo(node(before)));
        rig.context().clearMessages();
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(-1, debugger.haltedInstruction());
        assertNull(debugger.haltedNode());
        assertEquals(List.of(), rig.context().messages());
        debugger.resume();
        frame(rig, debugger);
        assertFalse(debugger.isHalted());
        assertFalse(debugger.isStopping());
    }

    /**
     * A function's entry is where the function begins, in every place it is called from: a stop at it is before the
     * function's first node, whatever came before the call (here nothing does: what the call is given is typed in,
     * and the event before it is another's).
     */
    @Test
    void aStopAtAFunctionsEntryIsBeforeItsFirstNodeWhateverRanBeforeTheCall() {
        RigGraphBuilder g = new RigGraphBuilder();
        var say = g.function("say", false).input("flag", RigType.BOOL);
        var yes = say.body.unit("debug.report").set("text", "yes");
        var which = say.body.branch().in("condition", say.entry.out("flag"));
        say.entry.then(which);
        which.on("true", yes);
        which.on("completed", say.result);
        say.end();
        g.event(RigEvents.PRE_FORWARDS_SOLVE).then(g.unit("debug.report").set("text", "early"));
        var call = g.call("say").set("flag", true);
        var setOut = g.setVariable("Out").in("value", g.getVariable("In").out("value"));
        g.event(RigEvents.FORWARDS_SOLVE).then(call).then(setOut);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f).output("Out", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        frame(rig, debugger);
        assertEquals(1f, get(rig, "Out"));
        RigDebugger.Node entry = new RigDebugger.Node("say", say.entry.id());
        RigDebugger.Node saidYes = new RigDebugger.Node("say", yes.id());
        assertTrue(debugger.canRunTo(entry));

        rig.context().clearMessages();
        set(rig, "In", 2f);
        assertTrue(debugger.runTo(entry));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(1, rig.context().messages().size(), "the event before ran, and said its piece");
        assertFalse(debugger.ran(saidYes), "nothing inside the function has");
        assertTrue(debugger.ran(entry), "the rig is at it");
        assertEquals(
                List.of(node(call)),
                debugger.callStack(debugger.nextInstruction()),
                "what runs next is inside the call");
        assertEquals(1f, get(rig, "Out"));

        // a step from there is into the function
        for (int steps = 0; steps < 8 && !saidYes.equals(debugger.haltedNode()); steps++) {
            step(rig, debugger);
            assertTrue(debugger.isHalted());
        }
        assertEquals(saidYes, debugger.haltedNode());
        assertEquals(2, rig.context().messages().size());
        assertEquals(1f, get(rig, "Out"), "and the call has not come back");
    }

    /**
     * A step onto a node that runs another event goes into that event, and comes to rest after its first node: it
     * does not run on to the end of everything.
     */
    @Test
    void aStepOntoANodeThatRunsAnotherEventComesToRestInsideThatEvent() {
        RigGraphBuilder g = new RigGraphBuilder();
        var inside = g.unit("debug.report").set("text", "inside");
        var setMid = g.setVariable("Mid").in("value", g.getVariable("In").out("value"));
        g.event("Extra").then(inside).then(setMid);
        var setOut = g.setVariable("Out").in("value", g.getVariable("In").out("value"));
        var invoke = g.invoke("Extra");
        var setLate = g.setVariable("Late").in("value", g.getVariable("In").out("value"));
        g.event(RigEvents.FORWARDS_SOLVE).then(setOut).then(invoke).then(setLate);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f)
                .output("Out", RigType.FLOAT)
                .output("Mid", RigType.FLOAT)
                .output("Late", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        frame(rig, debugger);
        assertEquals(1f, get(rig, "Late"));

        rig.context().clearMessages();
        set(rig, "In", 2f);
        assertTrue(debugger.runTo(node(setOut)));
        frame(rig, debugger);
        assertEquals(node(setOut), debugger.haltedNode());
        assertEquals(List.of(), rig.context().messages());

        step(rig, debugger);
        assertTrue(debugger.isHalted(), "the step came to rest, and did not run the rig through");
        assertEquals(node(inside), debugger.haltedNode(), "after the first node of the event that was run");
        assertEquals(1, rig.context().messages().size());
        assertEquals(1f, get(rig, "Mid"), "the node after it has not run");
        assertEquals(1f, get(rig, "Late"));
        // held there
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(node(inside), debugger.haltedNode());
        assertEquals(1f, get(rig, "Mid"));

        // and stepping on comes back out to what follows the node
        for (int steps = 0; steps < 8 && !node(setLate).equals(debugger.haltedNode()); steps++) {
            step(rig, debugger);
            assertTrue(debugger.isHalted(), "step " + steps);
        }
        assertEquals(node(setLate), debugger.haltedNode());
        assertEquals(2f, get(rig, "Mid"));
        assertEquals(2f, get(rig, "Late"));

        // a stop after the node itself is when the event it ran has run whole
        set(rig, "In", 3f);
        assertTrue(debugger.runTo(node(invoke)));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(3f, get(rig, "Mid"));
        assertEquals(2f, get(rig, "Late"));
    }

    /**
     * An If works out one side only, and its answer is copied out of whichever that was. The answer is one it has
     * given whichever side it took; so with a Select.
     */
    @Test
    void whatAnIfOrASelectGaveIsShownWhicheverSideItTook() {
        RigGraphBuilder g = new RigGraphBuilder();
        var in = g.getVariable("In");
        var positive = g.unit("math.float.greater").in("a", in.out("value")).set("b", 0f);
        var more = g.unit("math.float.add").in("a", in.out("value")).set("b", 1f);
        var less = g.unit("math.float.subtract").in("a", in.out("value")).set("b", 1f);
        var either = g.ifElse(RigType.FLOAT)
                .in("condition", positive.out("result"))
                .in("true", more.out("result"))
                .in("false", less.out("result"));
        var index = g.unit("math.float.to_int").in("value", in.out("value"));
        var one = g.select(RigType.FLOAT, 3)
                .in("index", index.out("result"))
                .in("0", more.out("result"))
                .in("1", less.out("result"))
                .in("2", in.out("value"));
        var setOut = g.setVariable("Out").in("value", either.out("result"));
        var setLate = g.setVariable("Late").in("value", one.out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(setOut).then(setLate);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f)
                .output("Out", RigType.FLOAT)
                .output("Late", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);

        frame(rig, debugger);
        assertEquals(2f, get(rig, "Out"));
        assertEquals("2", debugger.value(node(either), "result"), "the true side");
        assertEquals("0", debugger.value(node(one), "result"), "the second of three");
        assertEquals(1, debugger.stats(node(either)).runs());

        set(rig, "In", -1f);
        frame(rig, debugger);
        assertEquals(-2f, get(rig, "Out"));
        assertEquals("-2", debugger.value(node(either), "result"), "the false side");

        set(rig, "In", 2f);
        frame(rig, debugger);
        assertEquals("2", debugger.value(node(one), "result"), "the last of three");
        set(rig, "In", 0f);
        frame(rig, debugger);
        assertEquals("1", debugger.value(node(one), "result"), "the first of three");

        // a stop after the If is after its answer, whichever side gave it
        for (float value : new float[] {4f, -4f}) {
            set(rig, "In", value);
            assertTrue(debugger.runTo(node(either)));
            frame(rig, debugger);
            assertTrue(debugger.isHalted(), "stopped with In at " + value);
            assertEquals(
                    value > 0 ? "5" : "-5", debugger.value(node(either), "result"), "the answer is there to be read");
            assertFalse(debugger.ran(node(setOut)), "and what reads it has not run");
        }
    }

    /**
     * A node that only gives a value is compiled into each block that reads it, and a node of a function into each
     * place the function is called from. Whichever of those runs in a frame is the node running: its value is shown
     * and a stop after it is come to, though the place it was compiled into first is one this frame never went.
     */
    @Test
    void aNodeCompiledIntoSeveralPlacesIsWatchedInWhicheverOfThemRuns() {
        RigGraphBuilder g = new RigGraphBuilder();
        var mark = g.function("mark", false).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var say = mark.body.unit("debug.report").set("text", "marked");
        var doubled = mark.body
                .unit("math.float.multiply")
                .in("a", mark.entry.out("value"))
                .set("b", 2f);
        mark.entry.then(say).then(mark.result);
        mark.result.in("result", doubled.out("result"));
        mark.end();
        var in = g.getVariable("In");
        var positive = g.unit("math.float.greater").in("a", in.out("value")).set("b", 0f);
        // read down both sides of the branch: compiled into each
        var plus = g.unit("math.float.add").in("a", in.out("value")).set("b", 10f);
        var up = g.call("mark").in("value", plus.out("result"));
        var setOut = g.setVariable("Out").in("value", up.out("result"));
        var down = g.call("mark").in("value", plus.out("result"));
        var setLate = g.setVariable("Late").in("value", down.out("result"));
        var branch = g.branch().in("condition", positive.out("result"));
        branch.on("true", up);
        up.then(setOut);
        branch.on("false", down);
        down.then(setLate);
        g.event(RigEvents.FORWARDS_SOLVE).then(branch);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, -3f)
                .output("Out", RigType.FLOAT)
                .output("Late", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        RigDebugger.Node said = new RigDebugger.Node("mark", say.id());
        RigDebugger.Node inside = new RigDebugger.Node("mark", doubled.id());
        RigDebugger.Node entry = new RigDebugger.Node("mark", mark.entry.id());

        // down the false side, which is the second place each of them was compiled into
        frame(rig, debugger);
        assertEquals(14f, get(rig, "Late"));
        assertEquals(0f, get(rig, "Out"));
        assertEquals(1, debugger.stats(said).runs());
        assertEquals(1, debugger.stats(node(plus)).runs());
        assertEquals("7", debugger.value(node(plus), "result"));
        assertEquals("7", debugger.value(entry, "value"), "what this call was given");
        assertEquals("14", debugger.value(inside, "result"));
        assertEquals("14", debugger.value(node(down), "result"));
        assertNull(debugger.value(node(up), "result"), "the call that did not run gave nothing");
        assertTrue(debugger.ran(node(down)));
        assertFalse(debugger.ran(node(up)));

        // a stop after the node inside the function is come to in the call that runs
        for (float value : new float[] {-3f, 5f, -1f}) {
            set(rig, "In", value);
            rig.context().clearMessages();
            assertTrue(debugger.runTo(said));
            frame(rig, debugger);
            assertTrue(debugger.isHalted(), "stopped with In at " + value);
            assertEquals(said, debugger.haltedNode());
            assertEquals(
                    List.of(node(value > 0 ? up : down)),
                    debugger.callStack(debugger.haltedInstruction()),
                    "inside the call that was made");
            assertEquals(1, rig.context().messages().size());
        }

        // so with the function's entry, and with the node read down both sides
        set(rig, "In", -2f);
        rig.context().clearMessages();
        assertTrue(debugger.runTo(entry));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(List.of(), rig.context().messages(), "before the function's first node");
        assertEquals(List.of(node(down)), debugger.callStack(debugger.nextInstruction()));
        assertTrue(debugger.runTo(node(plus)));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(node(plus), debugger.haltedNode());
        assertEquals("8", debugger.value(node(plus), "result"));
        // what a function is given is worked out where the function reads it, which here is for its answer
        assertFalse(debugger.ran(node(setLate)), "and what reads the answer has not run");
        assertEquals(14f, get(rig, "Late"), "Late is as the first frame left it");
    }

    /**
     * What a function gives back is worked out where it is read, which may be after other nodes of the graph that
     * calls have run. The call has come back when the function's own steps are done: a stop after the calling node
     * is there, and not after whatever runs between that and the reading.
     */
    @Test
    void aCallHasComeBackWhenItsStepsAreDoneThoughItsAnswerIsReadLater() {
        RigGraphBuilder g = new RigGraphBuilder();
        var mark = g.function("mark", false).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        var say = mark.body.unit("debug.report").set("text", "marked");
        var doubled = mark.body
                .unit("math.float.multiply")
                .in("a", mark.entry.out("value"))
                .set("b", 2f);
        mark.entry.then(say).then(mark.result);
        mark.result.in("result", doubled.out("result"));
        mark.end();
        var call = g.call("mark").in("value", g.getVariable("In").out("value"));
        var after = g.unit("debug.report").set("text", "after");
        var setOut = g.setVariable("Out").in("value", call.out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(call).then(after).then(setOut);
        ControlRig rig = rig(g, v -> v.input("In", RigType.FLOAT, 1f).output("Out", RigType.FLOAT));
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        frame(rig, debugger);
        assertEquals(2f, get(rig, "Out"));
        assertEquals("2", debugger.value(node(call), "result"));

        rig.context().clearMessages();
        set(rig, "In", 4f);
        assertTrue(debugger.runTo(node(call)));
        frame(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(
                List.of("marked"),
                rig.context().messages().stream().map(RigContext.Message::text).toList(),
                "the function's steps ran, and the node after the call did not");
        assertFalse(debugger.ran(node(after)));
        assertEquals(2f, get(rig, "Out"));

        // the node after the call is the next to run
        step(rig, debugger);
        assertTrue(debugger.isHalted());
        assertEquals(node(after), debugger.haltedNode());
        assertEquals(2, rig.context().messages().size());
        assertEquals(2f, get(rig, "Out"));
    }
}
