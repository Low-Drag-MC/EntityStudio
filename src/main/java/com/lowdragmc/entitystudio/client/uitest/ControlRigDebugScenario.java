package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigEditorView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigDebugSession;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphAuthoring;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphView;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderExample;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderRigExample;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Debugging a rig in its editor, as an author does it: the spider's walking rig open and running in the viewport,
 * its times turned on from the graph's bar, stopped after a node from that node's menu, stepped on, let go again,
 * and a value watched.
 *
 * <p>What is checked is what a picture cannot say: that the rig really is stopped where the canvas says (the node
 * ran once, the node after it did not, and runs again once the rig is let go), that a step runs another node, and
 * that what the rig says as it runs is said of the node that said it. What it all looks like is what the screenshots
 * are for.
 */
@LDLRegisterClient(
        name = "es_control_rig_debug",
        group = "entitystudio_editor",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlRigDebugScenario implements UIScenario {

    private static final String NAME = "SpiderRigDebug";

    /** The node that bends a leg: inside the loop over the legs, with nodes after it in the loop. */
    private static final String REACH = "ik.fabrik";
    /** The node after it in the loop. */
    private static final String MARK = "debug.draw_point";

    private static final String SAID = "the legs are solved";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "editor", "animation", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Nullable
    private static ControlRigEditorView view(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof ControlRigEditorView rig) {
                return rig;
            }
        }
        return null;
    }

    private static RigDebugSession debug(TestContext ctx) {
        return view(ctx).debug();
    }

    private static RigGraphView graphView(TestContext ctx) {
        return (RigGraphView) view(ctx).mainEditor().getCurrentView();
    }

    /** The one node of the main graph that is a library node called {@code ref}. */
    private static NodeModel unit(TestContext ctx, String ref) {
        NodeModel found = null;
        int count = 0;
        for (var each : view(ctx).document().mainGraph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig
                    && rig.kind().equals(RigNodeKinds.UNIT)
                    && rig.ref().equals(ref)) {
                found = node;
                count++;
            }
        }
        ctx.require("one " + ref + " in the graph, not " + count, count == 1);
        return found;
    }

    private static UUID uid(TestContext ctx, String ref) {
        return unit(ctx, ref).getUid();
    }

    /** The node whose value is where a foot's marker is drawn: the one wired into the marker's position. */
    private static NodeModel placeOf(TestContext ctx) {
        NodeModel mark = unit(ctx, MARK);
        for (var wire : view(ctx).document().mainGraph().graphModel.getWireModels()) {
            if (wire != null
                    && wire.getToPort() != null
                    && wire.getFromPort() != null
                    && wire.getToPort().getNodeModel() == mark
                    && wire.getToPort().getPortId().equals("position")
                    && wire.getFromPort().getNodeModel() instanceof NodeModel from) {
                return from;
            }
        }
        ctx.require("something is wired into the marker's position", false);
        throw new IllegalStateException();
    }

    /** The middle of a node's title, as it is drawn now. */
    private static float[] titleOf(TestContext ctx, String ref) {
        return titleOf(ctx, unit(ctx, ref));
    }

    private static float[] titleOf(TestContext ctx, NodeModel node) {
        UIElement element = graphView(ctx).getModelElements().get(node);
        ctx.require("the node is drawn", element != null);
        ElementBounds bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.y() + 6f};
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.timeoutMs(60_000).waitUntil("the library can see the spider's clips", ctx -> SpiderExample.clipsReady());
        s.settleMs(1500)
                .step(
                        "build the spider whose rig is an asset",
                        ctx -> ctx.log("prefab " + SpiderRigExample.installGraph(NAME)));
        s.settleMs(1500)
                .step(
                        "open the rig",
                        ctx -> EsUiTest.openByRef(
                                ctx, ControlRigResource.INSTANCE, NAME + SpiderRigExample.RIG_ASSET_SUFFIX));
        s.timeoutMs(20_000).waitUntil("the rig editor is open", ctx -> view(ctx) != null);
        s.timeoutMs(30_000)
                .waitUntil(
                        "the viewport runs the rig, and the editor is watching it",
                        ctx -> view(ctx).preview().liveRig() != null
                                && debug(ctx).isShown());
        s.timeoutMs(5_000)
                .waitUntil(
                        "the node that bends a leg ran, and the one after it",
                        ctx -> debug(ctx).ran(uid(ctx, REACH)) && debug(ctx).ran(uid(ctx, MARK)));
        s.check(
                "nothing is stopped, and no time is written until it is asked for",
                ctx -> !debug(ctx).isStopping() && debug(ctx).timeLabel(uid(ctx, REACH)) == null);
        s.step("bring the leg's nodes into view", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), uid(ctx, REACH)));
        shot(s, "01_running");

        // ---- times, from the bar
        s.click("#" + RigGraphView.TIMES_ID);
        s.timeoutMs(5_000)
                .waitUntil(
                        "each node's time is written under it",
                        ctx -> debug(ctx).showsTimes() && debug(ctx).timeLabel(uid(ctx, REACH)) != null);
        s.check("the leg's node ran once for each of the six legs", ctx -> {
            RigDebugger.Node name = view(ctx).document().runName(uid(ctx, REACH));
            long runs = debug(ctx).debugger().stats(name).runs();
            ctx.log("runs " + runs + ", label " + debug(ctx).timeLabel(uid(ctx, REACH)));
            return runs == 6;
        });
        // off the button, whose tip would lie over the graph
        s.step("move the pointer away", ctx -> {
            float[] at = titleOf(ctx, REACH);
            ctx.input().moveTo(at[0], at[1] + 60f);
        });
        shot(s, "02_times");

        // ---- stopped after a node, from the node's menu
        EsUiTest.rightClickPoint(s, "right-click the node that bends a leg", ctx -> titleOf(ctx, REACH));
        EsUiTest.clickMenuLeaf(s, "Stop After This Node", "Stop After This Node");
        s.timeoutMs(5_000)
                .waitUntil("the rig is stopped after it", ctx -> debug(ctx).isHaltedAt(uid(ctx, REACH)));
        s.check("it has run, once: the first leg is bent and no other", ctx -> {
            RigDebugger.Node name = view(ctx).document().runName(uid(ctx, REACH));
            return debug(ctx).ran(uid(ctx, REACH))
                    && debug(ctx).debugger().stats(name).runs() == 1;
        });
        s.check("and the node after it has not run", ctx -> !debug(ctx).ran(uid(ctx, MARK)));
        shot(s, "03_stopped");

        // ---- a step
        s.click("#" + RigGraphView.STEP_ID);
        s.timeoutMs(5_000)
                .waitUntil(
                        "a step later another node has run, and the rig is stopped after that one",
                        ctx -> debug(ctx).isHalted()
                                && !debug(ctx).isHaltedAt(uid(ctx, REACH))
                                && debug(ctx).ran(uid(ctx, REACH)));
        shot(s, "04_stepped");

        // ---- the program, and where it is
        s.step("show the rig's instructions", ctx -> view(ctx).showExecution());
        shot(s, "05_execution");

        // ---- let go. By where the button is and not by the button: it goes away the moment it is pressed, and
        // there is nothing to let the press go on
        EsUiTest.clickPoint(s, "Resume", EsUiTest.at("#" + RigGraphView.RESUME_ID));
        s.timeoutMs(5_000)
                .waitUntil(
                        "let go, the rig runs through: the node after the stop runs again",
                        ctx -> !debug(ctx).isStopping() && debug(ctx).ran(uid(ctx, MARK)));

        // ---- a value watched, from its node's menu: where each foot's marker is drawn
        s.step("bring the node that gives the marker's place into view", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), placeOf(ctx).getUid()));
        s.check("selected, the one node shows every value it gives", ctx -> {
            List<String> lines = debug(ctx).valueLines(placeOf(ctx).getUid(), true);
            ctx.log("selected: " + lines);
            return lines.size() == 3 && lines.get(0).startsWith("Translation = (");
        });
        s.settleMs(500).step("let it draw", ctx -> {});
        EsUiTest.rightClickPoint(s, "right-click that node", ctx -> titleOf(ctx, placeOf(ctx)));
        EsUiTest.hoverMenuBranch(s, "open Watch Value", "Watch Value");
        EsUiTest.clickMenuLeaf(s, "Translation", "Translation");
        s.check("its translation is watched", ctx -> debug(ctx)
                .isWatched(placeOf(ctx).getUid(), "translation"));
        s.step("select nothing", ctx -> graphView(ctx).clearAllSelected());
        s.timeoutMs(5_000).waitUntil("and its value is written beside the node, selected or not", ctx -> {
            List<String> lines = debug(ctx).valueLines(placeOf(ctx).getUid(), false);
            return lines.size() == 1
                    && lines.get(0).startsWith("Translation = (")
                    && graphView(ctx).getSelected().isEmpty();
        });
        shot(s, "06_watched");

        // ---- the other ways the viewport runs the rig: which events run is seen on the nodes
        s.step("run only the backwards solve", ctx -> view(ctx).preview().setMode(RigPreviewPanel.Mode.BACKWARDS));
        s.timeoutMs(8_000)
                .waitUntil(
                        "this rig has no backwards solve: nothing of its solve runs, and the nodes say so",
                        ctx -> debug(ctx).isShown()
                                && !debug(ctx).ran(uid(ctx, REACH))
                                && !debug(ctx).ran(uid(ctx, MARK)));
        shot(s, "06b_backwards");
        s.step(
                "backwards, then forwards",
                ctx -> view(ctx).preview().setMode(RigPreviewPanel.Mode.BACKWARDS_AND_FORWARDS));
        s.timeoutMs(8_000)
                .waitUntil(
                        "the forwards solve runs again",
                        ctx -> debug(ctx).isShown() && debug(ctx).ran(uid(ctx, REACH)));
        s.step("run it as it was", ctx -> view(ctx).preview().setMode(RigPreviewPanel.Mode.RUN));
        s.timeoutMs(8_000)
                .waitUntil(
                        "and it runs", ctx -> debug(ctx).isShown() && debug(ctx).ran(uid(ctx, MARK)));

        // ---- what the rig says as it runs
        UUID[] says = new UUID[1];
        s.step("add a node that says something after the solve", ctx -> {
            ControlRigEditorView view = view(ctx);
            ControlRigDocument document = view.document();
            view.edit("test_say", null, () -> {
                NodeModel event = RigGraphAuthoring.add(
                        document.mainGraph(),
                        RigNodeKinds.EVENT,
                        RigEvents.POST_FORWARDS_SOLVE,
                        List.of(),
                        0,
                        new Vector2f(0f, 900f));
                NodeModel report = RigGraphAuthoring.add(
                        document.mainGraph(),
                        RigNodeKinds.UNIT,
                        "debug.report",
                        List.of(),
                        0,
                        new Vector2f(260f, 900f));
                GraphAuthoring.setInputConstant(report, "text", SAID);
                says[0] = report.getUid();
                GraphAuthoring.wire(
                        (CustomGraphModelImpl) document.mainGraph().graphModel,
                        event,
                        RigNodeKinds.THEN,
                        report,
                        RigNodeKinds.EXECUTE);
            });
            view.mainEditor().getCurrentView().rebuildGraphUI();
        });
        s.timeoutMs(10_000).waitUntil("the rig says it, and it is said of the node that said it", ctx -> {
            var said = debug(ctx).saidBy(says[0]);
            return said != null && said.text().equals(SAID) && !said.error();
        });
        s.step("bring that node into view", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), says[0]));
        shot(s, "07_said");

        // ---- what a node does, said where it is selected
        s.step("select the node that bends a leg", ctx -> {
            var graph = graphView(ctx);
            graph.clearAllSelected();
            graph.addSelected(unit(ctx, REACH));
        });
        s.timeoutMs(5_000).waitUntil("the Details say what it does and what its pins are for", ctx -> {
            String said = EsUiTest.textOf(view(ctx).inspectorForTests());
            String doc =
                    com.lowdragmc.entitystudio.core.rigvm.RigUnits.get(REACH).doc();
            return said.contains(doc.substring(0, Math.min(40, doc.length()))) && said.contains("Inputs");
        });
        shot(s, "08_node_described");

        // ---- the animation under the rig: the example's rig is tried on its idle, as its blueprint plays it
        s.check(
                "the example's rig names its idle as the viewport's animation",
                ctx -> view(ctx).document().previewAnimation().contains("idle"));
        s.timeoutMs(8_000).waitUntil("an arm the rig leaves alone is posed by the idle, not left at rest", ctx -> {
            float off = armOffRest(ctx);
            ctx.log("arm off its rest pose by " + off);
            return off > 1e-3f;
        });
        s.step("play nothing under it", ctx -> {
            ctx.put(IDLE, view(ctx).document().previewAnimation());
            view(ctx).document().setPreviewAnimation("");
        });
        s.timeoutMs(8_000).waitUntil("the arm is at its rest pose", ctx -> armOffRest(ctx) < 1e-4f);
        s.step("and the idle again", ctx -> view(ctx).document().setPreviewAnimation(ctx.get(IDLE)));
        s.timeoutMs(8_000).waitUntil("posed by it again", ctx -> armOffRest(ctx) > 1e-3f);

        // ---- the body walked about in the viewport, for a rig that steps after it
        s.step("walk the body forwards", ctx -> {
            RigPreviewPanel preview = view(ctx).preview();
            ctx.put(START, new Vector3f(preview.bodyForTests().transform().localPosition()));
            preview.setMovement(RigPreviewPanel.Movement.FORWARDS);
            preview.setMoveSpeed(2f);
        });
        s.timeoutMs(10_000).waitUntil("the body has gone over a block, and the rig walked it there", ctx -> {
            RigPreviewPanel preview = view(ctx).preview();
            Vector3f now = preview.bodyForTests().transform().localPosition();
            ControlRig rig = preview.liveRig();
            return now.distance(ctx.<Vector3f>get(START)) > 1.2f && rig != null && !rig.hasFailed();
        });
        shot(s, "09_walking_in_the_viewport");
        s.step("and stand it still", ctx -> view(ctx).preview().setMovement(RigPreviewPanel.Movement.STILL));

        // ---- a variable's type is looked for by typing, not scrolled for
        s.step("show the first variable", ctx -> view(ctx).inspectVariable(0));
        s.timeoutMs(5_000).waitUntil("its type is a box to type into", ctx -> !ctx.query("*")
                .type(com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator.class)
                .list()
                .isEmpty());
    }

    private static final String START = "start";
    private static final String IDLE = "idle";

    /**
     * How far the spider's arms (its first pair of legs, which the walk leaves to the animation) are from their rest
     * pose in the viewport's rig, as the largest angle any of their bones is turned off it, in radians: nothing on
     * the reference pose, something while an animation moves them.
     */
    private static float armOffRest(TestContext ctx) {
        ControlRig rig = view(ctx).preview().liveRig();
        if (rig == null) {
            return -1f;
        }
        RigHierarchy h = rig.hierarchy();
        Trs now = new Trs();
        Trs rest = new Trs();
        float most = 0f;
        for (RigElement element : h.elementsOfType(RigElementType.BONE)) {
            if (element instanceof RigTransformElement bone
                    && bone.key().name().startsWith("leg_1_")
                    && !bone.key().name().contains("ik")) {
                h.getLocalTransform(bone, now);
                h.getInitialLocalTransform(bone, rest);
                // the turn from one to the other: rest's inverse, then now
                float turned = new Quaternionf(rest.rotation)
                        .conjugate()
                        .mul(now.rotation)
                        .angle();
                most = Math.max(most, Math.min(turned, (float) (2 * Math.PI) - turned));
            }
        }
        return most;
    }

    /** A picture of how things stand once they have had time to: what is written on the canvas is made anew a few
     * times a second, and a wait asked for with a picture is a wait after it. */
    private static void shot(ScenarioBuilder s, String name) {
        // off whatever was last pressed, whose tip would lie over the picture
        s.settleMs(900).step("let it draw, for " + name, ctx -> {
            ElementBounds tab = ElementBounds.of(view(ctx).mainEditor());
            ctx.input().moveTo(tab.x() + 4f, tab.bottom() - 4f);
        });
        s.screenshot(name);
    }
}
