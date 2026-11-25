package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigEditorView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigGraphEditorView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigHierarchyPanel;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigOutlinerPanel;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigDropNodes;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigNodeLibrary;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderExample;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderRigExample;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.utils.HistoryStack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.NodeCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The Control Rig editor, as an author meets it: the spider's walking rig, which the example writes as a rig
 * asset, opened from the library.
 *
 * <p>What is checked is what cannot be seen in a picture and what a picture would not show to be wrong: the graph
 * that opened is the rig's and compiles clean, opening it is not an edit, the viewport runs the rig on the spider and
 * the tree lists what it runs with (the model's bones among them, which the rig as saved has none of), an element
 * added is the rig's and is taken back by Undo, and so is a variable; a value typed in Details on a node of a function
 * is undone and done again by that function's tab, beside the node made before it. What it all looks like is what the
 * screenshots are for.
 *
 * <p>A change to the rig reaches the viewport a frame or two later (the rig that runs is made anew from the rig as
 * it then stands), so what is asked of the viewport is waited for and not checked on the spot.
 */
@LDLRegisterClient(
        name = "es_control_rig_editor",
        group = "entitystudio_editor",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlRigEditorScenario implements UIScenario {

    private static final String NAME = "SpiderRigEdit";
    private static final RigElementKey ROOT_BONE = RigElementKey.bone("Root");
    private static final RigElementKey CONTROL = RigElementKey.control("Control");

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

    private static int nodes(ControlRigDocument document) {
        int count = 0;
        for (var each : document.mainGraph().graphModel.getNodeModels()) {
            if (each instanceof ICustomNodeModel custom && custom.getNode() instanceof RigGraphNode) {
                count++;
            }
        }
        return count;
    }

    /** A point of the graph's canvas clear of the panels that float over its right side. */
    private static float[] canvasPoint(TestContext ctx) {
        var canvas = view(ctx).mainEditor().getCurrentView();
        return new float[] {
            canvas.getPositionX() + canvas.getSizeWidth() * 0.3f, canvas.getPositionY() + canvas.getSizeHeight() * 0.5f
        };
    }

    /** What is typed on a pin of the one node of the main graph that is a library node called {@code ref}. */
    @Nullable
    private static String typedOn(ControlRigDocument document, String ref, String pin) {
        for (var node : document.built().graph().nodes()) {
            if (node.kind().equals(RigNodeKinds.UNIT) && node.ref().equals(ref)) {
                return node.values().get(pin);
            }
        }
        return null;
    }

    private static void undo(TestContext ctx) {
        view(ctx).mainEditor().getCurrentView().getHistoryStack().undo();
    }

    private static void redo(TestContext ctx) {
        view(ctx).mainEditor().getCurrentView().getHistoryStack().redo();
    }

    /** Whether the rig the viewport runs has an element. */
    private static boolean runs(TestContext ctx, RigElementKey key) {
        ControlRig running = view(ctx).preview().liveRig();
        return running != null && running.hierarchy().contains(key);
    }

    /** Lets the editor draw for a while with nothing happening, and says how fast it did. Nothing is asserted. */
    private static void frameRate(ScenarioBuilder s, String when) {
        s.settleMs(4000).step("let it draw, " + when, ctx -> {});
        s.step(
                "how fast it draws, " + when,
                ctx -> ctx.log("fps " + when + ": " + Minecraft.getInstance().getFps()));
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
        frameRate(s, "before the rig is open");
        s.step(
                "open the rig",
                ctx -> EsUiTest.openByRef(ctx, ControlRigResource.INSTANCE, NAME + SpiderRigExample.RIG_ASSET_SUFFIX));
        s.timeoutMs(20_000).waitUntil("the rig editor is open", ctx -> view(ctx) != null);
        s.check("with the rig's graph drawn in it, compiled clean", ctx -> {
            ControlRigDocument document = view(ctx).document();
            ctx.log(nodes(document) + " nodes, messages " + document.messages());
            return nodes(document) > 40 && document.messages().isEmpty() && document.definition() != null;
        });
        s.check(
                "and its variables listed",
                // two a host sets, and four of the graph's own
                ctx -> view(ctx).document().variables().size() == 6);
        s.timeoutMs(30_000)
                .waitUntil(
                        "the viewport runs the rig on the spider",
                        ctx -> view(ctx).preview().liveRig() != null);
        s.check("the tree lists what the rig runs with, the model's bones among them", ctx -> {
            ControlRigDocument document = view(ctx).document();
            ctx.log("authored " + document.asset().hierarchy().size() + ", running "
                    + document.hierarchy().size());
            return document.hierarchy().contains(ROOT_BONE)
                    && !document.isAuthored(ROOT_BONE)
                    && document.hierarchy().size()
                            > document.asset().hierarchy().size();
        });
        frameRate(s, "with the rig running");
        s.check(
                "and nothing to save: opening a rig is not an edit",
                ctx -> !view(ctx).mainEditor().isDirty());
        s.screenshot("01_rig_open");

        // close enough to read: titles, pin names, the boxes values are typed in
        s.settleMs(800)
                .step(
                        "look at where the graph starts",
                        ctx -> view(ctx).mainEditor().getCurrentView().fitGraph(-40f, -40f, 620f, 380f, 0f));
        s.screenshot("02_graph_close");

        s.settleMs(400).click("#" + RigHierarchyPanel.rowId(ROOT_BONE));
        s.check(
                "a row clicked in the tree is the element selected",
                ctx -> ROOT_BONE.equals(view(ctx).selectedElement())
                        && view(ctx).inspectorHasContent());
        s.screenshot("03_model_bone_selected");

        // ---- an element of the rig's own, and Undo
        s.step("add a control", ctx -> {
            RigElementKey made = view(ctx).hierarchyPanel().addElement(RigElementType.CONTROL, null);
            ctx.log("made " + made);
        });
        s.check("it is the rig's, and selected, and something to save", ctx -> {
            ControlRigEditorView view = view(ctx);
            return view.document().isAuthored(CONTROL)
                    && CONTROL.equals(view.selectedElement())
                    && view.inspectorHasContent();
        });
        s.timeoutMs(10_000).waitUntil("the viewport runs the rig with it", ctx -> runs(ctx, CONTROL));
        // the editor looks for something to save a few times a second, not every tick
        s.timeoutMs(5_000).waitUntil("and there is something to save", ctx -> view(ctx)
                .mainEditor()
                .isDirty());
        s.check(
                "and it is selected still: the pane did not let go of it while the viewport caught up",
                ctx -> CONTROL.equals(view(ctx).selectedElement()) && view(ctx).inspectorHasContent());
        s.screenshot("04_control_added");

        s.step("only put the rig together", ctx -> view(ctx).preview().setMode(RigPreviewPanel.Mode.SETUP));
        frameRate(s, "with the rig only put together");
        s.check("the rig still stands in the viewport, with the control", ctx -> runs(ctx, CONTROL));
        s.screenshot("05_setup_mode");
        s.step("run it again", ctx -> view(ctx).preview().setMode(RigPreviewPanel.Mode.RUN));

        s.step("undo", ControlRigEditorScenario::undo);
        s.check("Undo takes the control back, and the selection with it", ctx -> {
            ControlRigEditorView view = view(ctx);
            return !view.document().isAuthored(CONTROL)
                    && view.selectedElement() == null
                    && nodes(view.document()) > 40;
        });
        s.timeoutMs(10_000).waitUntil("and the viewport runs the rig without it", ctx -> !runs(ctx, CONTROL));
        s.step("redo", ControlRigEditorScenario::redo);
        s.check("and Redo puts it back", ctx -> view(ctx).document().isAuthored(CONTROL));

        // ---- a node made by dragging what it is about onto the graph
        int[] before = new int[1];
        s.settleMs(600).step("look at a part of the canvas with nothing on it", ctx -> {
            before[0] = nodes(view(ctx).document());
            view(ctx).mainEditor().getCurrentView().fitGraph(6000f, 6000f, 6600f, 6400f, 0f);
        });
        EsUiTest.drag(
                s,
                "drag the control from the tree onto the graph",
                EsUiTest.at("#" + RigHierarchyPanel.rowId(CONTROL)),
                ControlRigEditorScenario::canvasPoint);
        EsUiTest.clickMenuLeaf(s, "the node that reads the control", "Get Control Transform");
        s.timeoutMs(5_000).waitUntil("that node is in the graph, with the control named on its pin", ctx -> {
            ControlRigDocument document = view(ctx).document();
            return nodes(document) == before[0] + 1
                    && CONTROL.name().equals(typedOn(document, "control.get_transform", "control"));
        });
        s.settleMs(600).screenshot("05b_dropped_element");
        s.step("undo", ControlRigEditorScenario::undo);
        s.check("Undo takes the node back", ctx -> nodes(view(ctx).document()) == before[0]);

        // ---- the other tab of the left column
        s.settleMs(400).step("show the rig's own list", ctx -> view(ctx).showOutliner());
        EsUiTest.drag(
                s,
                "drag a variable from the list onto the graph",
                EsUiTest.at("#es_rig_row_variable_0"),
                ControlRigEditorScenario::canvasPoint);
        EsUiTest.clickMenuLeaf(s, "the node that reads the variable", "Get ");
        s.timeoutMs(5_000).waitUntil("the node that reads it is in the graph", ctx -> {
            ControlRigDocument document = view(ctx).document();
            String name = document.variables().get(0).name();
            int reading = 0;
            for (var node : document.built().graph().nodes()) {
                if (node.kind().equals(RigNodeKinds.GET_VARIABLE) && node.ref().equals(name)) {
                    reading++;
                }
            }
            ctx.log(reading + " nodes read " + name);
            return nodes(document) == before[0] + 1 && reading >= 1;
        });
        s.step("undo", ControlRigEditorScenario::undo);
        s.check("and Undo takes that back too", ctx -> nodes(view(ctx).document()) == before[0]);
        s.settleMs(600).click("#" + RigOutlinerPanel.ADD_VARIABLE_ID);
        s.check("a variable added in the left pane is the rig's", ctx -> {
            ControlRigDocument document = view(ctx).document();
            return document.variables().size() == 7 && view(ctx).inspectorHasContent();
        });
        s.screenshot("06_variable_added");
        s.settleMs(600).step("undo", ControlRigEditorScenario::undo);
        s.check(
                "and Undo takes it back, with the rows that showed it",
                ctx -> view(ctx).document().variables().size() == 6
                        && !view(ctx).inspectorHasContent());

        // ---- a value typed in Details on a node of a function is that function's tab's to undo
        s.settleMs(600).click("#" + RigOutlinerPanel.ADD_FUNCTION_ID);
        s.timeoutMs(5_000)
                .waitUntil(
                        "a function is added, its tab open",
                        ctx -> !view(ctx).document().functionDocuments().isEmpty() && functionCanvas(ctx) != null);
        s.step("put an Add node in it with the canvas's own command, as its menu does", ctx -> functionCanvas(ctx)
                .dispatchCommand(new NodeCommands.CreateNodeCommand()
                        .onGraph(
                                RigNodeLibrary.itemFor(new RigDropNodes.Offer(
                                        Component.literal("Add"), RigNodeKinds.UNIT, ADD, null, null)),
                                new Vector2f(200f, 160f),
                                null)));
        s.timeoutMs(5_000).waitUntil("it is in the function's graph", ctx -> addNode(ctx) != null);
        s.step("select it, and note what its A is", ctx -> {
            ctx.put(A_BEFORE, typedInFunction(ctx, "a"));
            ctx.put(MAIN_STEPS, mainHistory(ctx).getUndoStack().size());
            view(ctx).reveal(addedFunction(ctx).graph(), addNode(ctx).getUid());
        });
        s.timeoutMs(5_000).waitUntil("its values are in the Details pane", ctx -> valueRow(ctx) != null);
        s.step("type 5 for its A there", ctx -> valueRow(ctx).textField.setText("5", true));
        s.timeoutMs(5_000).waitUntil("A is 5 in the rig", ctx -> isFive(typedInFunction(ctx, "a")));
        s.check(
                "⭐ kept by the function's tab, not the main graph's",
                ctx -> functionHistoryTop(ctx)
                                .equals(Component.translatable("es.control_rig.edit.node_value")
                                        .getString())
                        && mainHistory(ctx).getUndoStack().size() == ctx.<Integer>get(MAIN_STEPS));
        s.step(
                "undo on the function's tab",
                ctx -> functionCanvas(ctx).getHistoryStack().undo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ A is what it was, and the node is still there",
                        ctx -> addNode(ctx) != null && Objects.equals(typedInFunction(ctx, "a"), ctx.get(A_BEFORE)));
        s.step(
                "redo on the function's tab",
                ctx -> functionCanvas(ctx).getHistoryStack().redo());
        s.timeoutMs(5_000)
                .waitUntil("⭐ A is 5 again: the redo did not lose it", ctx -> isFive(typedInFunction(ctx, "a")));
        s.step(
                "undo on the function's tab again",
                ctx -> functionCanvas(ctx).getHistoryStack().undo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ only the value is taken back: the node made before it stays",
                        ctx -> addNode(ctx) != null && Objects.equals(typedInFunction(ctx, "a"), ctx.get(A_BEFORE)));
        s.step(
                "and redo it, to be saved",
                ctx -> functionCanvas(ctx).getHistoryStack().redo());
        s.timeoutMs(5_000).waitUntil("A is 5", ctx -> isFive(typedInFunction(ctx, "a")));

        s.settleMs(800).step("save", ctx -> view(ctx).mainEditor().notifySaved());
        s.check(
                "saved, there is nothing to save",
                ctx -> !view(ctx).mainEditor().isDirty());
        s.timeoutMs(5_000).waitUntil("⭐ and the file has the 5 typed in the function", ctx -> {
            CompoundTag file =
                    AssetLookup.findByRef(ControlRigResource.INSTANCE, NAME + SpiderRigExample.RIG_ASSET_SUFFIX);
            RigGraph.Function saved = file == null
                    ? null
                    : ControlRigCodec.readAsset(file)
                            .graph()
                            .functions()
                            .get(addedFunction(ctx).name());
            return saved != null
                    && saved.body().nodes().stream()
                            .anyMatch(node -> node.ref().equals(ADD)
                                    && isFive(node.values().get("a")));
        });
    }

    private static final String ADD = "math.float.add";
    private static final String A_BEFORE = "es.control_rig_editor.a_before";
    private static final String MAIN_STEPS = "es.control_rig_editor.main_steps";

    private static HistoryStack mainHistory(TestContext ctx) {
        return view(ctx).mainEditor().getCurrentView().getHistoryStack();
    }

    /** The function the scenario added: the rig's last. */
    private static ControlRigDocument.FunctionDocument addedFunction(TestContext ctx) {
        List<ControlRigDocument.FunctionDocument> functions =
                view(ctx).document().functionDocuments();
        ctx.require("the rig has a function", !functions.isEmpty());
        return functions.getLast();
    }

    /** The canvas of the tab open on the added function; null while there is none. */
    @Nullable
    private static GraphView functionCanvas(TestContext ctx) {
        var graph = addedFunction(ctx).graph();
        for (var found : ctx.query("*").type(RigGraphEditorView.class).list()) {
            GraphView canvas = ((RigGraphEditorView) found.element()).getCurrentView();
            if (canvas.getGraph() == graph) {
                return canvas;
            }
        }
        return null;
    }

    private static String functionHistoryTop(TestContext ctx) {
        var top = functionCanvas(ctx).getHistoryStack().getCurrentHistory();
        String name = top == null ? "" : top.name().getString();
        ctx.log("the function's tab's last step: " + name);
        return name;
    }

    /** The Add node in the added function's graph; null for none. */
    @Nullable
    private static NodeModel addNode(TestContext ctx) {
        for (var each : addedFunction(ctx).graph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig
                    && rig.ref().equals(ADD)) {
                return node;
            }
        }
        return null;
    }

    /** What is typed on a pin of the Add node in the added function, as the rig is built now; null for no node. */
    @Nullable
    private static String typedInFunction(TestContext ctx, String pin) {
        RigGraph.Function function = view(ctx)
                .document()
                .built()
                .graph()
                .functions()
                .get(addedFunction(ctx).name());
        if (function == null) {
            return null;
        }
        for (RigGraph.Node node : function.body().nodes()) {
            if (node.kind().equals(RigNodeKinds.UNIT) && node.ref().equals(ADD)) {
                return node.values().getOrDefault(pin, "");
            }
        }
        return null;
    }

    private static boolean isFive(@Nullable String typed) {
        try {
            return typed != null && Float.parseFloat(typed) == 5f;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** The first number row of the node's values in the Details pane: its A. Null while there is none. */
    @Nullable
    private static NumberConfigurator valueRow(TestContext ctx) {
        List<UIElement> values =
                EsUiTest.descendantsWithIdPrefix(view(ctx).inspectorForTests(), ControlRigEditorView.NODE_VALUES_ID);
        List<NumberConfigurator> rows =
                values.isEmpty() ? List.of() : EsUiTest.descendantsOfType(values.getFirst(), NumberConfigurator.class);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
