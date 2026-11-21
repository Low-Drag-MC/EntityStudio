package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigDebugSession;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigEditorGraph;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The rig editor's debugging without the editor's windows ({@link RigDebugSession}): what it says of a rig's run is
 * said of the nodes as they are drawn, in the main graph and in a function's own, and a stop outlives the rig being
 * made anew. Here rather than in a unit test because the editor's graph classes need the game's registries; the
 * rig is evaluated by hand, where the editor's viewport would.
 */
@GameTestHolder(EntityStudio.MODID)
public class RigDebugSessionGameTest {

    private static final String SAID = "inside the function";

    /**
     * Forwards Solve: Out = twice(In), then a function that says something, then Late = Out + 1.
     *
     * <pre>
     * event -> set Out -> call say -> set Late
     * </pre>
     */
    private static ControlRigAsset sums() {
        ControlRigAsset asset = new ControlRigAsset();
        asset.variables().add(new RigVariables.Variable("In", RigType.FLOAT, true, false, 3f));
        asset.variables().add(new RigVariables.Variable("Out", RigType.FLOAT, true, true, 0f));
        asset.variables().add(new RigVariables.Variable("Late", RigType.FLOAT, true, true, 0f));

        RigGraphBuilder g = new RigGraphBuilder();
        var twice = g.function("twice", true).input("value", RigType.FLOAT).output("result", RigType.FLOAT);
        twice.result.in(
                "result",
                twice.body
                        .unit("math.float.multiply")
                        .in("a", twice.entry.out("value"))
                        .set("b", 2f)
                        .out("result"));
        twice.end();
        var say = g.function("say", false);
        say.entry.then(say.body.unit("debug.report").set("text", SAID)).then(say.result);
        say.end();

        var setOut = g.setVariable("Out")
                .in(
                        "value",
                        g.call("twice")
                                .in("value", g.getVariable("In").out("value"))
                                .out("result"));
        var setLate = g.setVariable("Late")
                .in(
                        "value",
                        g.unit("math.float.add")
                                .in("a", g.getVariable("Out").out("value"))
                                .set("b", 1f)
                                .out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(setOut).then(g.call("say")).then(setLate);
        asset.setGraph(g.build());
        return asset;
    }

    /** The one node of a graph that is of a kind and names something. */
    private static UUID node(GameTestHelper helper, RigEditorGraph graph, String kind, String ref) {
        UUID found = null;
        int count = 0;
        for (var each : graph.graphModel.getNodeModels()) {
            if (each instanceof NodeModel model
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig
                    && rig.kind().equals(kind)
                    && rig.ref().equals(ref)) {
                found = model.getUid();
                count++;
            }
        }
        assertEq(helper, "one " + kind + " " + ref + " in the graph", 1, count);
        return found;
    }

    private static float variable(ControlRig rig, String name) {
        return rig.variables().getFloat(rig.variables().index(name));
    }

    /** The rig the viewport would be running: made anew whenever the document's rig is another. */
    private static final class Viewport {
        final ControlRigDocument document;
        ControlRig rig;

        Viewport(ControlRigDocument document) {
            this.document = document;
        }

        ControlRig rig() {
            if (rig == null || rig.definition() != document.definition()) {
                rig = new ControlRig(document.definition());
            }
            return rig;
        }

        /** A frame: the rig evaluated, then looked at. */
        void frame(RigDebugSession session) {
            rig().evaluate();
            session.frame();
        }
    }

    /**
     * What a run did is told of the nodes as they are drawn: a node of the main graph, a node inside a function in
     * the function's own graph, and the node that calls the function, which is given what ran inside it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRunIsToldOfTheNodesAsTheyAreDrawn(GameTestHelper helper) {
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(sums()), true);
        assertEq(helper, "the rig compiles clean", List.of(), document.messages());
        Viewport viewport = new Viewport(document);
        RigDebugSession session = new RigDebugSession(document, viewport::rig);
        assertTrue(helper, "nothing is shown before a frame has been looked at", !session.isShown());

        RigEditorGraph main = document.mainGraph();
        RigEditorGraph twice = document.function("twice").graph();
        RigEditorGraph say = document.function("say").graph();
        UUID setOut = node(helper, main, RigNodeKinds.SET_VARIABLE, "Out");
        UUID setLate = node(helper, main, RigNodeKinds.SET_VARIABLE, "Late");
        UUID callTwice = node(helper, main, RigNodeKinds.CALL, "twice");
        UUID callSay = node(helper, main, RigNodeKinds.CALL, "say");
        UUID multiply = node(helper, twice, RigNodeKinds.UNIT, "math.float.multiply");
        UUID report = node(helper, say, RigNodeKinds.UNIT, "debug.report");

        // the first frame is the rig's first, run before anybody was watching; the second is watched from the top
        viewport.frame(session);
        viewport.frame(session);
        assertTrue(helper, "the run is shown", session.isShown());
        assertEq(helper, "the rig did its sum", 6f, variable(viewport.rig(), "Out"));
        assertEq(helper, "all of it", 7f, variable(viewport.rig(), "Late"));
        for (UUID each : List.of(setOut, setLate, callTwice, callSay, multiply, report)) {
            assertTrue(helper, "ran: " + document.runName(each), session.ran(each));
        }
        assertEq(
                helper,
                "a node of the main graph, as the rig names it",
                "",
                document.runName(setOut).function());
        assertEq(
                helper,
                "a node of a function, by its function",
                "twice",
                document.runName(multiply).function());
        assertTrue(
                helper,
                "and found again from that name, in the graph it is drawn in",
                document.drawnAt(document.runName(multiply)).graph() == twice
                        && document.drawnAt(document.runName(multiply)).node().equals(multiply));

        assertTrue(helper, "no time is written until it is asked for", session.timeLabel(callTwice) == null);
        session.setShowsTimes(true);
        assertTrue(
                helper,
                "asked for, the node that calls has the time of what it calls: " + session.timeLabel(callTwice),
                session.timeLabel(callTwice) != null
                        && session.timeLabel(callTwice).contains("µs"));
        assertTrue(helper, "and while times are shown, what did not run is dimmed", session.dimsWhatDidNotRun());

        assertEq(
                helper,
                "every value of a node, as its pins are called",
                List.of("Result = 6"),
                session.valueLines(callTwice, true));
        assertEq(helper, "nothing is watched yet", List.of(), session.valueLines(multiply, false));
        session.setWatched(multiply, "result", true);
        assertTrue(helper, "watched", session.isWatched(multiply, "result"));
        assertEq(
                helper,
                "a watched value, inside the function",
                List.of("Result = 6"),
                session.valueLines(multiply, false));

        // what the rig said, of the node that said it and of the node that leads there
        assertEq(helper, "the rig said one thing", 1, session.said().size());
        RigDebugger.Said said = session.said().get(0);
        assertEq(helper, "which was", SAID, said.text());
        assertEq(helper, "a warning", RigContext.Severity.WARNING, said.severity());
        assertEq(helper, "in the solve", RigEvents.FORWARDS_SOLVE, said.event());
        assertTrue(
                helper,
                "said from the node inside the function",
                document.drawnAt(said.node()).node().equals(report));
        assertTrue(
                helper,
                "which is marked",
                session.saidBy(report) != null && session.saidBy(report).text().equals(SAID));
        assertTrue(helper, "and so is the node that calls the function", session.saidBy(callSay) != null);
        assertTrue(helper, "and no other", session.saidBy(setOut) == null && session.saidBy(callTwice) == null);
        session.dispose();
        helper.succeed();
    }

    /**
     * A stop is at a node as it is drawn: asked for at a node that calls a function, the rig stops at the first
     * node inside it; a step lands on the next node, wherever that is drawn; and the rig being made anew (a value
     * changed while it is stopped) stops at the same node again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStopFollowsTheRigIntoAFunctionAndThroughARecompile(GameTestHelper helper) {
        ControlRigDocument document = ControlRigDocument.fromPayload(ControlRigCodec.write(sums()), true);
        Viewport viewport = new Viewport(document);
        RigDebugSession session = new RigDebugSession(document, viewport::rig);
        RigEditorGraph main = document.mainGraph();
        RigEditorGraph say = document.function("say").graph();
        UUID setLate = node(helper, main, RigNodeKinds.SET_VARIABLE, "Late");
        UUID callSay = node(helper, main, RigNodeKinds.CALL, "say");
        UUID report = node(helper, say, RigNodeKinds.UNIT, "debug.report");
        viewport.frame(session);
        viewport.frame(session);
        assertTrue(helper, "nothing stops it to begin with", !session.isStopping() && !session.isHalted());
        assertTrue(helper, "a node that runs can be stopped at", session.canRunTo(callSay));

        session.runTo(callSay);
        assertTrue(helper, "asked to stop, before the frame that does", session.isStopping() && !session.isHalted());
        viewport.rig().variables().setFloat(viewport.rig().variables().index("Late"), -1f);
        viewport.frame(session);
        assertTrue(helper, "stopped", session.isHalted());
        assertTrue(helper, "after the last node that ran inside the function", session.isHaltedAt(report));
        assertTrue(
                helper,
                "which is drawn in the function's graph",
                session.haltedAt().graph() == say);
        assertTrue(helper, "having come from the node that calls it", session.isCallingWhereHalted(callSay));
        assertTrue(helper, "which is the node the stop was asked for, and shown as it", session.isHaltedAt(callSay));
        assertTrue(helper, "the node it is stopped after has run", session.ran(report));
        assertTrue(helper, "the node after the call has not", !session.ran(setLate));
        assertEq(helper, "nor done anything", -1f, variable(viewport.rig(), "Late"));
        assertTrue(helper, "a step not taken has landed nowhere", session.takeStepLanding() == null);

        // a step: the next node runs, however many frames that takes
        session.stepForwards();
        ControlRigDocument.Drawn landed = null;
        for (int frame = 0; frame < 16 && landed == null; frame++) {
            viewport.frame(session);
            landed = session.takeStepLanding();
        }
        assertTrue(helper, "the step came to rest", landed != null);
        assertTrue(helper, "after another node", !landed.node().equals(report));
        assertTrue(helper, "back in the graph that called the function", landed.graph() == main);
        assertTrue(helper, "which has run", session.ran(landed.node()) && session.isHaltedAt(landed.node()));
        assertTrue(helper, "the node the stop was asked for is behind it", !session.isHaltedAt(callSay));
        assertTrue(helper, "and it is given once", session.takeStepLanding() == null);
        UUID steppedTo = landed.node();

        // the rig made anew while it is stopped by a step: the new one is stopped at the node the old one was at
        document.edit(
                "test",
                null,
                () -> document.setVariable(0, new RigVariables.Variable("In", RigType.FLOAT, true, false, 5f)));
        ControlRig before = viewport.rig;
        viewport.frame(session);
        assertTrue(helper, "the viewport runs another rig", viewport.rig != before);
        viewport.frame(session);
        assertTrue(helper, "which is stopped where the other was", session.isHaltedAt(steppedTo));
        assertEq(
                helper, "having run what is before the stop, with the new value", 10f, variable(viewport.rig(), "Out"));

        // a stop asked for by node is asked again of each new rig
        UUID setOut = node(helper, main, RigNodeKinds.SET_VARIABLE, "Out");
        session.runTo(setOut);
        viewport.frame(session);
        assertTrue(helper, "stopped after the node asked for", session.isHaltedAt(setOut));
        document.edit(
                "test",
                null,
                () -> document.setVariable(0, new RigVariables.Variable("In", RigType.FLOAT, true, false, 7f)));
        viewport.frame(session);
        viewport.frame(session);
        assertTrue(helper, "and after it again once the rig is made anew", session.isHaltedAt(setOut));
        assertEq(helper, "with the newer value", 14f, variable(viewport.rig(), "Out"));
        // Not by what Late holds: a rig made anew runs one frame through, unwatched, before the stop is asked of it
        // again, and that frame set it.
        assertTrue(helper, "and nothing after it run on this frame", !session.ran(setLate));

        session.resume();
        viewport.frame(session);
        assertTrue(helper, "let go, nothing stops it", !session.isStopping() && !session.isHalted());
        assertEq(helper, "and it runs to the end", 15f, variable(viewport.rig(), "Late"));

        // an event's node is somewhere to stop too: where the event begins, with nothing of it run
        UUID event = node(helper, main, RigNodeKinds.EVENT, RigEvents.FORWARDS_SOLVE);
        assertTrue(helper, "an event can be stopped at", session.canRunTo(event));
        session.runTo(event);
        viewport.frame(session);
        assertTrue(helper, "stopped at the event", session.isHalted() && session.isHaltedAt(event));
        assertTrue(helper, "which has begun, and is not drawn as something that did not run", session.ran(event));
        assertTrue(helper, "and none of its nodes has run", !session.ran(setOut) && !session.ran(setLate));
        session.resume();
        viewport.frame(session);
        assertTrue(helper, "let go again", !session.isStopping() && !session.isHalted() && session.ran(setLate));

        session.dispose();

        // A rig of the graphs as they were says nothing of the graphs as they are: the viewport's rig is made anew
        // a frame or two after the rig being edited changes, and in between it is the old one that runs.
        ControlRig old = viewport.rig();
        RigDebugSession behind = new RigDebugSession(document, () -> old);
        old.evaluate();
        behind.frame();
        old.evaluate();
        behind.frame();
        assertTrue(helper, "a rig of the graphs as they stand is shown", behind.isShown() && behind.ran(setLate));
        document.edit(
                "test",
                null,
                () -> document.setVariable(0, new RigVariables.Variable("In", RigType.FLOAT, true, false, 9f)));
        old.evaluate();
        behind.frame();
        assertTrue(helper, "one of the graphs as they were is not", !behind.isShown());
        assertTrue(helper, "and nothing is said to have run", !behind.ran(setLate));
        behind.dispose();
        helper.succeed();
    }

    /**
     * A rig something else runs, shown on graphs opened for it as the debugger opens them: from its file, and for a
     * rig put together in Java, from the graph it was compiled from. Either way the graphs compile to the same steps
     * as the rig that runs, which is what lets what is said of the run be said of the nodes as they are drawn; and
     * looking on does not start the rig over, which in the game would be seen.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigRunElsewhereIsShownOnTheGraphsItWasCompiledFrom(GameTestHelper helper) {
        // a rig made in Java from a graph, and a file saved by the editor: both run as a body's would
        ControlRigDefinition java = sums().define();
        ControlRigDocument saved = ControlRigDocument.fromPayload(ControlRigCodec.write(sums()), true);
        ControlRigDefinition file = ControlRigCodec.read(saved.toPayload());
        for (ControlRigDefinition running : List.of(java, file)) {
            ControlRigDocument opened = running == java
                    ? ControlRigDocument.fromPayload(ControlRigCodec.write(ControlRigAsset.of(running)), false)
                    : ControlRigDocument.fromPayload(saved.toPayload(), false);
            String which = running == java ? "the rig made in Java" : "the rig of a file";
            assertTrue(
                    helper,
                    which + ": the graphs opened for it are its steps",
                    opened.definition().program().sameStepsAs(running.program()));

            ControlRig rig = new ControlRig(running);
            rig.evaluate();
            rig.evaluate();
            float lateBefore = variable(rig, "Late");
            RigDebugSession session = new RigDebugSession(opened, () -> rig, each -> opened.definition()
                    .program()
                    .sameStepsAs(each.definition().program()));
            session.frame();
            assertTrue(helper, which + ": looked on at, and not started over", !rig.isConstructionRequired());
            rig.evaluate();
            session.frame();
            assertTrue(helper, which + ": shown", session.isShown());
            UUID setLate = node(helper, opened.mainGraph(), RigNodeKinds.SET_VARIABLE, "Late");
            UUID multiply = node(helper, opened.function("twice").graph(), RigNodeKinds.UNIT, "math.float.multiply");
            assertTrue(
                    helper,
                    which + ": its nodes ran, as they are drawn",
                    session.ran(setLate) && session.ran(multiply));
            assertEq(helper, which + ": and it worked out what it did unwatched", lateBefore, variable(rig, "Late"));

            // stopped from the graphs, the rig itself is stopped
            session.runTo(setLate);
            variableSet(rig, "Late", -1f);
            rig.evaluate();
            session.frame();
            assertTrue(helper, which + ": stopped where asked", session.isHalted() && session.isHaltedAt(setLate));
            session.resume();
            rig.evaluate();
            session.frame();
            assertTrue(helper, which + ": let go", !session.isHalted());
            session.dispose();
        }
        // and a rig of other graphs is not shown on these
        ControlRigAsset other = sums();
        other.variables().add(new RigVariables.Variable("Spare", RigType.FLOAT, false, false, 0f));
        RigGraphBuilder g = new RigGraphBuilder();
        g.event(RigEvents.FORWARDS_SOLVE).then(g.setVariable("Spare").set("value", 1f));
        other.setGraph(g.build());
        ControlRig stranger = new ControlRig(other.define());
        ControlRigDocument opened = ControlRigDocument.fromPayload(ControlRigCodec.write(sums()), false);
        RigDebugSession session = new RigDebugSession(opened, () -> stranger, each -> opened.definition()
                .program()
                .sameStepsAs(each.definition().program()));
        stranger.evaluate();
        session.frame();
        assertTrue(helper, "a rig of other graphs is not shown on these", !session.isShown());
        session.dispose();
        helper.succeed();
    }

    private static void variableSet(ControlRig rig, String name, float value) {
        rig.variables().setFloat(rig.variables().index(name), value);
    }
}
