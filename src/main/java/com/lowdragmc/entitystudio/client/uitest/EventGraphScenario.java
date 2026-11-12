package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The Event Graph end to end: authored in the editor's own graph model, saved, reloaded, compiled,
 * and actually driving a variable in the running preview.
 *
 * <p>The Event Graph is a KilaGraph blueprint now, run by KilaGraph's interpreter rather than
 * compiled to a program of our own. What can only be checked here is the path between: that the
 * graph survives the asset round trip, that ES's nodes and KilaGraph's resolve in the same graph,
 * and that the value it produces is the value the preview instance reads on the same update.
 */
@LDLRegisterClient(
        name = "es_event_graph",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EventGraphScenario implements UIScenario {

    private static final String FIRST = "first_blend";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "event")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1200)
                .step("author a blueprint with an Event Graph", EsFixtures::createAndOpenEventBlueprint)
                .waitUntil("the preview compiled a live instance", ctx -> instance(ctx) != null);

        s.group("the graph survived the round trip and compiled", g -> g.check(
                        "the live instance has an Event Graph installed", ctx -> {
                            boolean present = instance(ctx).hasEventGraph();
                            ctx.log("event graph installed = " + present);
                            return present;
                        })
                // the graph is a blueprint now, so "did it survive" is a question about its nodes
                .check("and the authored nodes came back with it", ctx -> {
                    EsEventGraph graph = eventGraph(ctx);
                    int nodes = graph.graphModel.getNodeModels().size();
                    ctx.log("event graph nodes = " + nodes + ", entry = " + (graph.entryNode() != null));
                    return nodes >= 8 && graph.entryNode() != null;
                })
                // the point of the migration: KilaGraph's library is available beside ES's nodes
                .check("KilaGraph's library is in this graph, and its Set Var is not", ctx -> {
                    var supported = eventGraph(ctx).getSupportNodes();
                    return supported.contains(com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class)
                            && supported.contains(EsEventNodes.SetVariable.class)
                            && !supported.contains(com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class);
                }));

        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        s.group("the outliner opens it as its own tab", g -> g.step("double click the Event Graph row", ctx -> {
                    var bounds = ctx.el(EsUiTest.row("event_graph")).bounds();
                    for (int i = 0; i < 2; i++) {
                        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), 0);
                        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), 0);
                    }
                })
                // Waited for rather than settled for. A fixed 300ms was enough until the fixture
                // grew a couple of variables and three nodes, at which point docking the tab
                // sometimes landed after the assertion — a failure that says "the tab did not
                // open" when what happened is "the tab had not opened YET". The distinction
                // matters: one is a regression, the other is the harness racing the editor.
                .waitUntil("the Event Graph tab comes to the front", ctx -> {
                    ABPEditorView view = EsUiTest.blueprintView(ctx);
                    var container =
                            view == null ? null : view.eventGraphEditor().getViewContainer();
                    return container != null && container.isViewSelected(view.eventGraphEditor());
                })
                .check("and it is showing an Event Graph, not the pose graph", ctx -> {
                    ABPEditorView view = EsUiTest.blueprintView(ctx);
                    var graph = view.eventGraphEditor().getCurrentView().getGraph();
                    return graph instanceof EsEventGraph;
                })
                // frame it, or the capture is a close-up of one node and says nothing about the
                // execution wire — which is the thing worth looking at
                .step("frame the graph", ctx -> EsUiTest.blueprintView(ctx)
                        .eventGraphEditor()
                        .getCurrentView()
                        .fitGraphChildren(40f))
                .settleMs(250)
                // Building the node UI is what crashed: a vector input pin asks for a constant
                // editor, and the editor read .x off a default the type never declared. Getting
                // this far at all is the assertion; the screenshot shows the X/Y/Z fields.
                .check(
                        "vector nodes drew their pins instead of taking the screen down",
                        ctx -> EsUiTest.blueprintView(ctx)
                                        .eventGraphEditor()
                                        .getCurrentView()
                                        .getGraph()
                                != null)
                // The object-valued pin, which is the one thing in this graph that is not a bundle
                // of floats. A GameTest can evaluate these nodes all day and never build a pin;
                // minting a TypeHandle for an interface, drawing a pin with no inline editor behind
                // it, and carrying the wire through the asset round trip are all only reachable
                // here. This is the assertion that goes red if any of the three regress — getting
                // this far without a crash is the other half.
                .check("the movement pin is an object type, and a wire survived on it", ctx -> {
                    var mover = com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers.fromType(
                            com.lowdragmc.entitystudio.runtime.movement.MovementView.class);
                    NodeModel owning = memberNode(
                            ctx,
                            com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                            "getOwningMovement",
                            false);
                    // ⚠️ the Get Ground Speed fed by THAT node: the fixture has another, fed by the Mount variable,
                    // and its wire surviving would say nothing about this one
                    NodeModel speed = fedBy(
                            ctx,
                            com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class,
                            "getGroundSpeed",
                            owning);
                    var out = owning == null
                            ? null
                            : owning.getOutputsById()
                                    .get(com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT)
                                    .getDataTypeHandle();
                    var in = speed == null
                            ? null
                            : speed.getInputsById()
                                    .get(com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT)
                                    .getDataTypeHandle();
                    ctx.log("owning-movement out = " + out + ", ground-speed target fed by it = " + in);
                    // the target takes a mover reference — what a mover variable carries — and the mover the member
                    // hands out wires into it
                    return out != null && in != null && in.equals(mover) && in.isAssignableFrom(out);
                })
                // The same object pin from the other direction: a VARIABLE that holds a mover. The
                // handle comes from VarType.valueClass() here rather than from a field's declared
                // type, and if the two disagreed this wire could not have been drawn — so the pin
                // being equal to the node's is the assertion, not a formality.
                .check("a reference variable's Get pin is the same object type", ctx -> {
                    var fromVariable = movementPin(ctx, EsEventNodes.GetVariable.class, "out", false, "var", "Mount");
                    ctx.log("get-variable out = " + fromVariable);
                    return fromVariable != null
                            && fromVariable.equals(
                                    com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers.fromType(
                                            com.lowdragmc.entitystudio.runtime.movement.MovementView.class));
                })
                // And the variable itself came back as a reference rather than being retyped to a
                // Float on the way through the asset — which is what an unregistered or mishandled
                // zero-width type would silently do.
                .check("the reference variable survived the asset round trip", ctx -> {
                    var mount = EsUiTest.blueprintView(ctx).blueprint().variable("Mount");
                    var type = mount == null
                            ? null
                            : com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint.typeOf(mount);
                    ctx.log("Mount = " + (type == null ? "<missing>" : String.valueOf(type)));
                    return type != null && type.isReference();
                })
                .screenshot("60_event_graph"));

        // The row an author edits the query in. Only reachable here: a reference variable has no
        // numeric default, so its inspector takes a branch nothing else takes — and the branch
        // builds a translatable tip out of the step registry, which is exactly the sort of thing
        // that throws on a missing key and takes the whole panel down. Clicking it IS the test.

        s.group("a vector variable feeds a vector node", g -> g.step("set Velocity to (3, 0, 4)", ctx -> {
                    AnimGraphInstance inst = instance(ctx);
                    int slot = inst.paramIndex("Velocity");
                    inst.setFloat(slot, 3f);
                    inst.setFloat(slot + 1, 0f);
                    inst.setFloat(slot + 2, 4f);
                })
                .settleMs(300)
                .check("Length wrote 5 into GroundSpeed", ctx -> {
                    AnimGraphInstance inst = instance(ctx);
                    float speed = inst.getParam(inst.paramIndex("GroundSpeed"));
                    ctx.log("GroundSpeed = " + speed);
                    return Math.abs(speed - 5f) < 1e-3f;
                })
                .check("a mod-registered width-4 type works the same way", ctx -> {
                    AnimGraphInstance inst = instance(ctx);
                    int slot = inst.paramIndex("Custom4");
                    inst.setFloat(slot, 1f);
                    inst.setFloat(slot + 1, 2f);
                    inst.setFloat(slot + 2, 2f);
                    inst.setFloat(slot + 3, 4f);
                    return slot >= 0;
                })
                .settleMs(300)
                .check("Length over FOUR components reached the variable", ctx -> {
                    AnimGraphInstance inst = instance(ctx);
                    float length = inst.getParam(inst.paramIndex("Custom4Length"));
                    ctx.log("Custom4Length = " + length + " (expect 5 = sqrt(1+4+4+16))");
                    return Math.abs(length - 5f) < 1e-3f;
                })
                // Reads the pin off the actual Get node. The previous version asked
                // forVarType(type) and then varTypeOf(handle) — but forVarType is what writes that
                // reverse entry, so the equality held unconditionally and never touched the graph:
                // pinTypeFor could have regressed to Float for every variable and it stayed green.
                .check("and the editor gave its getter a width-4 pin, not a Float one", ctx -> {
                    // ⚠️ The handle the fixture declared the variable with, asked for the same way it
                    // asks — types ARE handles now, and the old `VarType.get("estest:vector4")` went
                    // through a registry that no longer holds anything but the four built-ins, so it
                    // answered null and this check died before it could measure anything.
                    var expected =
                            com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.handleFor(org.joml.Vector4f.class);
                    var handle = getterPinOf(ctx, "Custom4");
                    ctx.log("Get(Custom4) pin = " + (handle == null ? "none" : handle.getIdentification())
                            + ", expected " + expected.getIdentification());
                    return handle == expected
                            && handle != com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.FLOAT;
                })
                .check("and the three components are three consecutive slots", ctx -> {
                    AnimGraphInstance inst = instance(ctx);
                    var params = inst.binding().graph().params();
                    int variable = -1;
                    for (int v = 0; v < params.variableCount(); v++) {
                        if (params.name(v).equals("Velocity")) {
                            variable = v;
                        }
                    }
                    return variable >= 0
                            && params.width(variable) == 3
                            && params.slotOf(variable) == inst.paramIndex("Velocity");
                }));

        // A retype changes BOTH ends of a Get->Set wire in one go. The framework parks a wire whose
        // ends momentarily disagree on a red placeholder and only revisits it when the node that
        // OWNS the placeholder is defined again — so a single refresh pass leaves it parked
        // forever, the front-end exports the port as "value!missing", and the graph compiles
        // "successfully" while silently no longer writing the variable. That is the worst shape a
        // bug can have, so it gets its own check rather than trust.
        s.group("retyping a variable keeps its wires alive", g -> g.step("retype Echo from Float to Vector3", ctx -> {
                    var blueprint = EsUiTest.blueprintView(ctx).blueprint();
                    blueprint.setVariableType(
                            blueprint.variable("Echo"), com.lowdragmc.entitystudio.core.animgraph.ir.VarType.VECTOR);
                })
                .settleMs(300)
                .check("the Set still has something wired into its value pin", ctx -> {
                    long wired = valueWiresInto(ctx, "Echo");
                    ctx.log("wires into Set(Echo).value = " + wired);
                    return wired == 1;
                })
                .step("put it back to Float", ctx -> {
                    var blueprint = EsUiTest.blueprintView(ctx).blueprint();
                    blueprint.setVariableType(
                            blueprint.variable("Echo"), com.lowdragmc.entitystudio.core.animgraph.ir.VarType.FLOAT);
                })
                .settleMs(300)
                .check("and back again, the wire is still there", ctx -> valueWiresInto(ctx, "Echo") == 1));

        s.group("renaming a variable follows through to the nodes", g -> g.step("rename Echo to Echoed", ctx -> {
                    var blueprint = EsUiTest.blueprintView(ctx).blueprint();
                    blueprint.renameVariable(blueprint.variable("Echo"), "Echoed");
                })
                .settleMs(300)
                .check("the Get/Set nodes point at the new name, with no dangling wire", ctx -> {
                    long stale = nodesNaming(ctx, "Echo");
                    long renamed = nodesNaming(ctx, "Echoed");
                    long wired = valueWiresInto(ctx, "Echoed");
                    ctx.log("stale=" + stale + " renamed=" + renamed + " wiredValue=" + wired);
                    return stale == 0 && renamed == 2 && wired == 1;
                })
                .check("and the blueprint still compiles", ctx -> instance(ctx) != null));

        s.group("it drives the variable in the running preview", g -> g
                // ⚠️ The rename above recompiles the preview. Without a beat here the setFloat below
                // lands on the instance that is about to be replaced, and Blend then sits at 0.0 for
                // the rest of the group — which reads as "the ease is broken", not as "the write
                // went nowhere". It used to get this beat by accident, from the idle after the
                // assertion that closed the previous group.
                .settleMs(300)
                .step("let the rename's recompile land", ctx -> {})
                .step("set Speed and let one update pass", ctx -> {
                    AnimGraphInstance inst = instance(ctx);
                    inst.setFloat(inst.paramIndex("Speed"), 10f);
                    ctx.put(FIRST, blend(ctx));
                })
                // eased, not snapped: the first update closes rate × dt of the gap, no more
                .check("Blend moved towards Speed without jumping to it", ctx -> {
                    float now = blend(ctx);
                    ctx.log("Blend " + ctx.<Float>get(FIRST) + " -> " + now + " (target 10)");
                    return now > 0.05f && now <= 10.001f;
                })
                // an idle step of its own: a settle runs AFTER the step it is attached to, so
                // `settleMs(600).check(..)` asked the question a frame in and slept once it had the
                // answer. The wait belongs between the two assertions, which is what this is.
                .settleMs(600)
                .step("give the ease time to finish", ctx -> {})
                .check("and it converges on the target", ctx -> {
                    float now = blend(ctx);
                    ctx.log("Blend settled at " + now);
                    return Math.abs(now - 10f) < 0.5f;
                })
                .screenshot("61_event_graph_driving"));

        // ---- the script members an Event Graph calls (doc 47 §12): in its menu, placed with their pins
        // the fixture already calls Get Ground Speed three times, all with the same pins: what the menu placed is the
        // one that was not there before, not whichever is last in the list
        s.step("write down the calls already there", ctx -> {
            ctx.put(SPEED_CALLS, calls(ctx, MovementComponent.class, "getGroundSpeed"));
            ctx.put(CURVE_CALLS, calls(ctx, AnimationBlueprintRun.class, "getCurveValue"));
        });
        EsUiTest.rightClickPoint(s, "right-click the Event Graph's empty canvas", ctx -> emptyCanvasPoint(ctx));
        EsUiTest.clickMenuLeaf(s, "Add Node", "Add Node");
        s.waitUntil("the node menu is open", ctx -> eventView(ctx).itemLibrary.getParent() != null)
                .type("ground speed")
                .waitUntil("typing finds the mover's Get Ground Speed", ctx -> groundSpeedRow(ctx) != null);
        EsUiTest.doubleClick(s, "place Get Ground Speed", ctx -> centre(groundSpeedRow(ctx)));
        s.waitUntil(
                        "the menu closed and the member is in the graph",
                        ctx -> eventView(ctx).itemLibrary.getParent() == null
                                && placed(ctx, MovementComponent.class, "getGroundSpeed", SPEED_CALLS) != null)
                .check("its Target takes a mover, unwired, and it hands back a number", ctx -> {
                    NodeModel placed = placed(ctx, MovementComponent.class, "getGroundSpeed", SPEED_CALLS);
                    var target = placed.getInputsById().get(ScriptTargets.PORT);
                    var result = placed.getOutputsById().get(MemberNodes.RESULT);
                    ctx.log("target " + (target == null ? null : target.getDataTypeHandle()) + ", result "
                            + (result == null ? null : result.getDataTypeHandle()));
                    return target != null
                            && result != null
                            && target.getConnectedWires().isEmpty()
                            && target.getDataTypeHandle()
                                    .equals(
                                            com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers
                                                    .fromType(MovementView.class));
                });
        // the blueprint's own function: offered here and nowhere a script runs
        EsUiTest.rightClickPoint(s, "right-click the canvas again", ctx -> emptyCanvasPoint(ctx));
        EsUiTest.clickMenuLeaf(s, "Add Node again", "Add Node");
        s.waitUntil(
                        "the node menu is open again",
                        ctx -> eventView(ctx).itemLibrary.getParent() != null)
                .type("curve value")
                .waitUntil("typing finds the blueprint's Get Curve Value", ctx -> curveRow(ctx) != null);
        EsUiTest.doubleClick(s, "place Get Curve Value", ctx -> centre(curveRow(ctx)));
        s.waitUntil("and it is in the graph, with no Target — it is the blueprint's own", ctx -> {
                    NodeModel placed = placed(ctx, AnimationBlueprintRun.class, "getCurveValue", CURVE_CALLS);
                    return eventView(ctx).itemLibrary.getParent() == null
                            && placed != null
                            && placed.getInputsById().get(ScriptTargets.PORT) == null;
                })
                .settleMs(300)
                .screenshot("62_event_graph_members");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static final String SPEED_CALLS = "es.event_graph.speed_calls";
    private static final String CURVE_CALLS = "es.event_graph.curve_calls";

    private static com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView eventView(TestContext ctx) {
        return EsUiTest.blueprintView(ctx).eventGraphEditor().getCurrentView();
    }

    @Nullable
    private static UIElement groundSpeedRow(TestContext ctx) {
        return menuRow(ctx, "Get Ground Speed");
    }

    @Nullable
    private static UIElement curveRow(TestContext ctx) {
        return menuRow(ctx, "Get Curve Value");
    }

    /** The drawn row of the node menu's entry titled {@code title}, or null while there is none. */
    @Nullable
    private static UIElement menuRow(TestContext ctx, String title) {
        for (var entry : eventView(ctx).itemLibrary.searchTree.getNodeUIs().entrySet()) {
            ItemLibraryItem item = entry.getKey().getKey();
            if (item != null && title.equals(item.getDisplayName().getString())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Where an element is drawn. ⚠️ Not {@code getPositionX()}: that is layout space, and the graph canvas is
     * scaled and panned — a press aimed at a row's layout position lands in empty canvas.
     */
    private static float[] centre(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    /**
     * A point of the visible canvas that no node, and none of the floating panels, covers — where a right-click opens
     * the canvas's own menu. Looked for rather than picked by hand: the section places a node where it clicked, and a
     * fixed point that was empty when written is a node's title bar the next time.
     */
    private static float[] emptyCanvasPoint(TestContext ctx) {
        GraphView view = eventView(ctx);
        List<UIElement> covering = new ArrayList<>();
        collectNodes(view, covering);
        covering.add(view.blackboard);
        covering.add(view.inspector);
        covering.add(view.preview);
        for (float down = 0.15f; down <= 0.85f; down += 0.05f) {
            for (float across = 0.15f; across <= 0.85f; across += 0.05f) {
                float x = view.getPositionX() + view.getSizeWidth() * across;
                float y = view.getPositionY() + view.getSizeHeight() * down;
                boolean clear = true;
                for (UIElement element : covering) {
                    if (element == null || !element.isDisplayed()) {
                        continue;
                    }
                    ElementBounds bounds = ElementBounds.of(element);
                    if (x > bounds.x() - 10
                            && x < bounds.right() + 10
                            && y > bounds.y() - 10
                            && y < bounds.bottom() + 10) {
                        clear = false;
                        break;
                    }
                }
                if (clear) {
                    return new float[] {x, y};
                }
            }
        }
        ctx.require("some of the canvas is empty", false);
        throw new IllegalStateException();
    }

    private static void collectNodes(UIElement element, List<UIElement> out) {
        if (element instanceof NodeElement) {
            out.add(element);
        }
        for (UIElement child : element.getChildren()) {
            collectNodes(child, out);
        }
    }

    /** How many nodes in the Event Graph call {@code owner}'s {@code member}. */
    private static java.util.List<NodeModel> calls(TestContext ctx, Class<?> owner, String member) {
        java.util.List<NodeModel> found = new java.util.ArrayList<>();
        String ref = ScriptMembers.ref(owner, member);
        for (var model : eventGraph(ctx).graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNodes.CallFunction call
                    && ref.equals(call.memberRef())
                    && model instanceof NodeModel node) {
                found.add(node);
            }
        }
        return found;
    }

    /** The one call of {@code owner}'s {@code member} that was not there when {@code before} was written down. */
    @org.jetbrains.annotations.Nullable
    private static NodeModel placed(TestContext ctx, Class<?> owner, String member, String before) {
        java.util.List<NodeModel> was = ctx.get(before);
        java.util.List<NodeModel> added = calls(ctx, owner, member).stream()
                .filter(node -> was.stream().noneMatch(old -> old == node))
                .toList();
        return added.size() == 1 ? added.getFirst() : null;
    }

    private static AnimGraphInstance instance(TestContext ctx) {
        var driver = EsUiTest.previewDriver(ctx);
        return driver == null ? null : driver.instance();
    }

    /** The output pin type of the Get node reading this variable, or null if there is no such node. */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle getterPinOf(
            TestContext ctx, String varName) {
        for (var model : eventGraph(ctx).graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsEventNodes.GetVariable get
                    && varName.equals(get.variableName())
                    && model instanceof NodeModel node) {
                var port = node.getOutputsById().get("out");
                return port == null ? null : port.getDataTypeHandle();
            }
        }
        return null;
    }

    /** The type handle on a named pin of the first node of a given class. */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle movementPin(
            TestContext ctx, Class<?> nodeClass, String pin, boolean input) {
        return movementPin(ctx, nodeClass, pin, input, null, null);
    }

    /**
     * The event graph's first node calling {@code owner}'s {@code member} — the one whose Target is wired, when
     * {@code wiredTarget}, so the wire's survival through the asset is what is being looked at.
     */
    @org.jetbrains.annotations.Nullable
    private static NodeModel fedBy(
            TestContext ctx, Class<?> owner, String member, @org.jetbrains.annotations.Nullable NodeModel source) {
        if (source == null) {
            return null;
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.ref(owner, member);
        for (var model : eventGraph(ctx).graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode()
                            instanceof com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallFunction call
                    && ref.equals(call.memberRef())
                    && model instanceof NodeModel node) {
                var target = node.getInputsById().get(com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
                if (target != null
                        && target.getConnectedWires().stream()
                                .anyMatch(wire -> wire.getFromPort() != null
                                        && wire.getFromPort().getNodeModel() == source)) {
                    return node;
                }
            }
        }
        return null;
    }

    private static NodeModel memberNode(TestContext ctx, Class<?> owner, String member, boolean wiredTarget) {
        String ref = com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers.ref(owner, member);
        for (var model : eventGraph(ctx).graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode()
                            instanceof com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.CallFunction call
                    && ref.equals(call.memberRef())
                    && model instanceof NodeModel node
                    && (!wiredTarget
                            || com.lowdragmc.entitystudio.runtime.script.ScriptTargets.wired(
                                    node, com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT))) {
                return node;
            }
        }
        return null;
    }

    /**
     * The same, narrowed to the node whose {@code optionId} currently reads {@code optionValue}.
     *
     * <p>Needed because the fixture has several Get Variable nodes and they are the same class —
     * taking the first would have read a Float variable's pin and passed the movement assertion for
     * the wrong reason, which is a worse outcome than failing.
     */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle movementPin(
            TestContext ctx,
            Class<?> nodeClass,
            String pin,
            boolean input,
            @org.jetbrains.annotations.Nullable String optionId,
            @org.jetbrains.annotations.Nullable String optionValue) {
        for (var model : eventGraph(ctx).graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())
                    && model instanceof NodeModel node) {
                if (optionId != null && !optionValue.equals(readOption(node, optionId))) {
                    continue;
                }
                var port = input
                        ? node.getInputsById().get(pin)
                        : node.getOutputsById().get(pin);
                if (port != null) {
                    return port.getDataTypeHandle();
                }
            }
        }
        return null;
    }

    /** A node option's current value, straight off the model. */
    @org.jetbrains.annotations.Nullable
    private static String readOption(NodeModel model, String optionId) {
        for (var option : model.getNodeOptions()) {
            if (!optionId.equals(option.id)) {
                continue;
            }
            var constant = model.getInputConstantsById().get(option.portModel.getUniqueName());
            Object value = constant == null ? null : constant.getValue();
            return value instanceof String text ? text : null;
        }
        return null;
    }

    private static EsEventGraph eventGraph(TestContext ctx) {
        return EsUiTest.blueprintView(ctx).blueprint().eventGraph();
    }

    /** The variable a Get or Set node names, or {@code null} if it is neither. */
    @org.jetbrains.annotations.Nullable
    private static String variableOf(NodeModel model) {
        if (!(model instanceof ICustomNodeModel custom)) {
            return null;
        }
        if (custom.getNode() instanceof EsEventNodes.GetVariable get) {
            return get.variableName();
        }
        if (custom.getNode() instanceof EsEventNodes.SetVariable set) {
            return set.variableName();
        }
        return null;
    }

    /** How many Get/Set nodes in the Event Graph name this variable. */
    private static long nodesNaming(TestContext ctx, String varName) {
        return eventGraph(ctx).graphModel.getNodeModels().stream()
                .filter(m -> m instanceof NodeModel node && varName.equals(variableOf(node)))
                .count();
    }

    /**
     * Wires landing on the {@code value} pin of the Set for this variable.
     *
     * <p>The thing a retype has to survive: LDLib2 parks a wire whose two ends momentarily disagree
     * and only revives it when the node owning the placeholder is defined again, so one refresh pass
     * can strand it forever — and a stranded wire means the graph runs and quietly stops writing the
     * variable. Counting the wire is the only way to see that; the value alone would look plausible.
     */
    private static long valueWiresInto(TestContext ctx, String varName) {
        return eventGraph(ctx).graphModel.getWireModels().stream()
                .filter(w -> w.getToPort() != null
                        && "value".equals(w.getToPort().getPortId())
                        && w.getToPort().getNodeModel() instanceof NodeModel owner
                        && varName.equals(variableOf(owner)))
                .count();
    }

    private static float blend(TestContext ctx) {
        AnimGraphInstance inst = instance(ctx);
        int slot = inst.paramIndex("Blend");
        return slot < 0 ? Float.NaN : inst.getParam(slot);
    }
}
