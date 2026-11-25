package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkLimitType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigEditorView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.FullBodyIkRows;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigValueRows;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigDropNodes;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigNodeLibrary;
import com.lowdragmc.entitystudio.gui.editor.example.FullBodyIkArmExample;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.utils.HistoryStack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.NodeCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.Arrays;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/**
 * Full Body IK's limits in the rig editor, as an author edits them: the arm example's rig open, its Full Body IK node
 * selected, the elbow's range drawn in the viewport, a bone setting added with the list's {@code +} in the Details
 * pane, and the elbow's most angle typed there, the fan following. Then what was typed undone and done again, the rows
 * made again for the node drawn again, and gone with the node when it is deleted. Then the Details pane through two
 * more things: a Switch made to switch on an enum has its Index row made again for it, and a bone picked while a node
 * is selected stays what the pane shows through an undo, also one that draws the graph again.
 *
 * <p>What is asserted is what a picture cannot say: that the node's state is drawn only once it is selected, that the
 * added setting is on the node's pin a moment later and still there after (an element added to a list and not
 * written back is gone the next tick), and that the drawing is another one after the number changed. What the rows
 * look like, at the pane's own width and narrowed, is what the screenshots are for.
 */
@LDLRegisterClient(
        name = "es_full_body_ik_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FullBodyIkEditorScenario implements UIScenario {

    /** Not the example's own name: the library's copy of it is left as it is. */
    private static final String NAME = "FullBodyIkArmTest";

    private static final String PREFAB = "es.fbik.prefab";
    private static final String DRAWN = "es.fbik.drawn";
    private static final String MAX_BEFORE = "es.fbik.max_before";

    /** The main graph's history, which keeps the rig's own edits beside the graph's. */
    private static HistoryStack history(TestContext ctx) {
        return view(ctx).mainEditor().getCurrentView().getHistoryStack();
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "animation", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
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

    private static NodeModel solveNode(TestContext ctx) {
        for (var each : view(ctx).document().mainGraph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig
                    && rig.kind().equals(RigNodeKinds.UNIT)
                    && rig.ref().equals("ik.full_body")) {
                return node;
            }
        }
        ctx.require("the graph has its Full Body IK node", false);
        throw new IllegalStateException();
    }

    /** The bone settings typed on the node, as the rig as last built holds them. */
    private static RigArray boneSettings(ControlRigDocument document) {
        for (RigGraph.Node node : document.built().graph().nodes()) {
            if (node.ref().equals("ik.full_body")) {
                String typed = node.values().get("boneSettings");
                return typed == null
                        ? new RigArray(FullBodyIkBoneSetting.TYPE)
                        : RigType.arrayOf(FullBodyIkBoneSetting.TYPE).parse(typed);
            }
        }
        return new RigArray(FullBodyIkBoneSetting.TYPE);
    }

    /** What the selected node drew on the viewport's last frame, as its vertices. */
    private static float[] drawn(TestContext ctx) {
        RigDrawInterface draw = view(ctx).preview().selectedDrawingForTests();
        int count = draw.instructionCount();
        if (count == 0) {
            return new float[0];
        }
        int vertices = draw.firstVertex(count - 1) + draw.vertexCount(count - 1);
        return Arrays.copyOf(draw.vertices(), vertices * 3);
    }

    /** The first element of the Details pane with an id, which the node's own copy of the row is not. */
    private static UIElement inDetails(TestContext ctx, String id) {
        List<UIElement> found = EsUiTest.descendantsWithIdPrefix(view(ctx).inspectorForTests(), id);
        ctx.require("the Details pane has a " + id, !found.isEmpty());
        return found.getFirst();
    }

    private static float[] middleOf(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    /**
     * Moves the edge between the graphs and the Details pane, as dragging it does: {@code percent} of the width to the
     * graphs.
     */
    private static void detailsShare(TestContext ctx, float percent) {
        UIElement inspector = view(ctx).inspectorForTests();
        SplittableWindow own = inspector.getFirstAncestorOfType(SplittableWindow.class);
        SplittableWindow split = own == null ? null : own.getParentWindow();
        ctx.require("the Details pane is in a split", split != null && split.getSplitView() != null);
        split.getSplitView().setPercentage(percent);
    }

    private static float detailsWidth(TestContext ctx) {
        return ElementBounds.of(view(ctx).inspectorForTests()).width();
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("take the scenario's skeleton, rig, script and prefab back out", ctx -> {
            remove(SkeletonResource.INSTANCE, NAME);
            remove(ControlRigResource.INSTANCE, NAME + FullBodyIkArmExample.RIG_SUFFIX);
            remove(ScriptResource.INSTANCE, NAME + "Script");
            ResourceLocation prefab = ctx.get(PREFAB);
            if (prefab != null) {
                PrefabLoader.fileFor(prefab).delete();
            }
        });
        EsUiTest.openEditorWithProject(s);
        s.step("build the arm", ctx -> {
            ResourceLocation prefab = FullBodyIkArmExample.install(NAME);
            ctx.put(PREFAB, prefab);
            ctx.log("prefab " + prefab);
        });
        s.settleMs(800)
                .step(
                        "open its rig",
                        ctx -> EsUiTest.openByRef(
                                ctx, ControlRigResource.INSTANCE, NAME + FullBodyIkArmExample.RIG_SUFFIX));
        s.timeoutMs(20_000).waitUntil("the rig editor is open", ctx -> view(ctx) != null);
        s.check("the rig compiled clean", ctx -> {
            ctx.log("messages " + view(ctx).document().messages());
            return view(ctx).document().messages().isEmpty();
        });
        s.timeoutMs(30_000)
                .waitUntil(
                        "the viewport runs the rig on the arm's own skeleton, and the editor watches it",
                        ctx -> view(ctx).preview().liveRig() != null
                                && view(ctx).debug().isShown());
        s.check("nothing selected, nothing drawn of any node", ctx -> drawn(ctx).length == 0);

        // ---- the node selected: its range drawn, its values in Details
        s.step("select the Full Body IK node", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), solveNode(ctx).getUid()));
        s.timeoutMs(5_000).waitUntil("the elbow's range is drawn in the viewport", ctx -> drawn(ctx).length > 0);
        s.timeoutMs(5_000)
                .waitUntil(
                        "and the node's values are in the Details pane, the elbow's Max X among them",
                        ctx -> !EsUiTest.descendantsWithIdPrefix(
                                                view(ctx).inspectorForTests(), ControlRigEditorView.NODE_VALUES_ID)
                                        .isEmpty()
                                && !EsUiTest.descendantsWithIdPrefix(
                                                view(ctx).inspectorForTests(), FullBodyIkRows.fieldId("max_x"))
                                        .isEmpty());
        s.step("remember what is drawn, and the elbow's Max X", ctx -> {
            ctx.put(DRAWN, drawn(ctx));
            ctx.put(MAX_BEFORE, boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX);
        });
        shot(s, "es_fbik_01_selected");

        // ---- a bone setting added with the list's +
        EsUiTest.clickPoint(s, "press + under the bone settings", ctx -> middleOf(inDetails(ctx, RigValueRows.ADD_ID)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the node's pin holds two bone settings",
                        ctx -> boneSettings(view(ctx).document()).size() == 2);
        s.settleMs(600)
                .check(
                        "and still does a moment later: the list was written back, not only drawn",
                        ctx -> boneSettings(view(ctx).document()).size() == 2);
        shot(s, "es_fbik_02_setting_added");

        // ---- the elbow's most angle typed, and the fan follows
        EsUiTest.clickPoint(
                s, "click the elbow's Max X", ctx -> middleOf(inDetails(ctx, FullBodyIkRows.fieldId("max_x"))));
        s.key(GLFW.GLFW_KEY_A, Keys.MOD_CONTROL);
        s.key(Keys.BACKSPACE);
        s.type("60");
        s.key(Keys.ENTER);
        s.timeoutMs(5_000)
                .waitUntil(
                        "the elbow's Max X on the pin is 60",
                        ctx -> boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX == 60f);
        s.timeoutMs(5_000).waitUntil("and the drawing in the viewport is another one", ctx -> {
            float[] now = drawn(ctx);
            return now.length > 0 && !Arrays.equals(now, ctx.<float[]>get(DRAWN));
        });
        shot(s, "es_fbik_03_max_changed");

        // ---- the same rows with the Details pane narrowed
        float[] wide = new float[1];
        s.step("narrow the Details pane", ctx -> {
            wide[0] = detailsWidth(ctx);
            detailsShare(ctx, 86f);
        });
        s.timeoutMs(5_000).waitUntil("the Details pane is narrower", ctx -> {
            ctx.log("details " + wide[0] + " -> " + detailsWidth(ctx));
            return detailsWidth(ctx) < wide[0] * 0.7f;
        });
        shot(s, "es_fbik_04_details_narrow");
        s.step("put the Details pane back", ctx -> detailsShare(ctx, 76f));

        // ---- what is typed in Details is the rig's edit: undone and done again, the rows following the node
        s.check("⭐ typing it was a step of the rig's history", ctx -> {
            HistoryStack history = history(ctx);
            var top = history.getCurrentHistory();
            ctx.log("history: " + history.getUndoStack().size() + " steps, the last "
                    + (top == null ? null : top.name().getString()));
            return history.getUndoStack().size() > 1
                    && top != null
                    && top.name()
                            .getString()
                            .equals(Component.translatable("es.control_rig.edit.node_value")
                                    .getString());
        });
        s.step("undo", ctx -> history(ctx).undo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the elbow's Max X on the pin is what it was before it was typed",
                        ctx -> boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX
                                == ctx.<Float>get(MAX_BEFORE));
        s.step("redo", ctx -> history(ctx).redo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "and is 60 again",
                        ctx -> boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX == 60f);
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the node, drawn again, still selected and its rows in Details again",
                        ctx -> view(ctx).selectedNode() != null
                                && !EsUiTest.descendantsWithIdPrefix(
                                                view(ctx).inspectorForTests(), FullBodyIkRows.fieldId("max_x"))
                                        .isEmpty());
        EsUiTest.clickPoint(
                s,
                "click the elbow's Max X, drawn again",
                ctx -> middleOf(inDetails(ctx, FullBodyIkRows.fieldId("max_x"))));
        s.key(GLFW.GLFW_KEY_A, Keys.MOD_CONTROL);
        s.key(Keys.BACKSPACE);
        s.type("45");
        s.key(Keys.ENTER);
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ what is typed there reaches the node as it is now",
                        ctx -> boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX == 45f);

        s.step("delete the node", ctx -> view(ctx).mainEditor().getCurrentView().deleteSelectedElements());
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ its rows go with it: none left to write to a node that is gone",
                        ctx -> EsUiTest.descendantsWithIdPrefix(
                                        view(ctx).inspectorForTests(), ControlRigEditorView.NODE_VALUES_ID)
                                .isEmpty());
        s.step("undo the delete", ctx -> history(ctx).undo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "the node is back", ctx -> view(ctx).document().mainGraph().graphModel.getNodeModels().stream()
                                .anyMatch(each -> each instanceof ICustomNodeModel custom
                                        && custom.getNode() instanceof RigGraphNode rig
                                        && rig.ref().equals("ik.full_body")));

        s.step("nothing selected", ctx -> {
            var canvas = view(ctx).mainEditor().getCurrentView();
            canvas.batchSelection(canvas::clearAllSelected);
        });
        s.timeoutMs(5_000).waitUntil("nothing of the node is drawn", ctx -> drawn(ctx).length == 0);

        // ---- a pin that keeps its name and changes type: its row in Details is made again, for the new type
        s.step("put a Switch down with the canvas's own command, as its menu does", ctx -> view(ctx)
                .mainEditor()
                .getCurrentView()
                .dispatchCommand(new NodeCommands.CreateNodeCommand()
                        .onGraph(
                                RigNodeLibrary.itemFor(new RigDropNodes.Offer(
                                        Component.literal("Switch"), RigNodeKinds.SWITCH, "", null, null)),
                                new Vector2f(-420f, 640f),
                                null)));
        s.timeoutMs(5_000).waitUntil("it is in the graph", ctx -> switchNode(ctx) != null);
        s.step("select it", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), switchNode(ctx).getUid()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its Index is a number row in Details",
                        ctx -> valueRows(ctx, NumberConfigurator.class) == 1
                                && valueRows(ctx, SelectorConfigurator.class) == 0);
        s.step(
                "make it switch on an enum, as its type row does",
                ctx -> GraphAuthoring.setOption(
                        switchNode(ctx),
                        RigGraphNode.TYPES,
                        RigType.enumOf(FullBodyIkLimitType.class).id()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the same node, its Index row made again for the enum: a list to pick from, not a number",
                        ctx -> valueRows(ctx, SelectorConfigurator.class) == 1
                                && valueRows(ctx, NumberConfigurator.class) == 0);

        // ---- an element picked while a node is selected keeps the Details pane through an undo
        s.step("select the Full Body IK node", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), solveNode(ctx).getUid()));
        s.timeoutMs(5_000).waitUntil("its values are in Details", ctx -> valueRows(ctx, NumberConfigurator.class) > 0);
        pickLower(s);
        s.step("move it along X in Details", ctx -> {
            ctx.put(X_BEFORE, lowerX(ctx));
            initialX(ctx).textField.setText(String.valueOf(ctx.<Float>get(X_BEFORE) + 0.1f), true);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "its initial X moved", ctx -> Math.abs(lowerX(ctx) - ctx.<Float>get(X_BEFORE) - 0.1f) < 1e-4f);
        s.step("undo", ctx -> history(ctx).undo());
        s.timeoutMs(5_000)
                .waitUntil("its initial X is back", ctx -> Math.abs(lowerX(ctx) - ctx.<Float>get(X_BEFORE)) < 1e-4f);
        stillTheBone(s, "the bone undone");

        // the same with an undo that draws the graph again: the node selected there is another object afterwards
        s.step("nothing selected in the graph", ctx -> {
            var canvas = view(ctx).mainEditor().getCurrentView();
            canvas.batchSelection(canvas::clearAllSelected);
        });
        s.settleMs(300).step("then the Full Body IK node", ctx -> view(ctx)
                .reveal(view(ctx).document().mainGraph(), solveNode(ctx).getUid()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its values are in Details, the elbow's Max X among them",
                        ctx -> !EsUiTest.descendantsWithIdPrefix(
                                        view(ctx).inspectorForTests(), FullBodyIkRows.fieldId("max_x"))
                                .isEmpty());
        s.step(
                "type 50 for the elbow's Max X there",
                ctx -> ((TextField) inDetails(ctx, FullBodyIkRows.fieldId("max_x"))).setText("50", true));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the elbow's Max X on the pin is 50",
                        ctx -> boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX == 50f);
        pickLower(s);
        s.step("undo the 50, which draws the graph again", ctx -> history(ctx).undo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "the elbow's Max X is not 50",
                        ctx -> boneSettings(view(ctx).document()).<FullBodyIkBoneSetting>get(0).maxX != 50f);
        stillTheBone(s, "the node's value undone");
        s.check(
                "and the node is still selected in the graph",
                ctx -> solveNode(ctx).getUid().equals(view(ctx).selectedNode()));
    }

    private static final RigElementKey LOWER = RigElementKey.bone(FullBodyIkArmExample.LOWER);
    private static final String X_BEFORE = "es.fbik.x_before";

    /** Picks the lower arm's bone as a click on it in the tree or the viewport does: Details shows it, not the node. */
    private static void pickLower(ScenarioBuilder s) {
        s.step("pick the lower arm's bone", ctx -> view(ctx).selectElement(LOWER, null));
        s.check(
                "the bone is what Details shows",
                ctx -> LOWER.equals(view(ctx).selectedElement())
                        && valueRows(ctx, NumberConfigurator.class) < 0
                        && view(ctx).inspectorHasContent());
    }

    /** A few frames after an undo: the bone picked is still selected, and Details shows it and not the node. */
    private static void stillTheBone(ScenarioBuilder s, String after) {
        s.settleMs(500).step("a few frames on, " + after, ctx -> {});
        s.check("⭐ the bone is still selected and in Details, not the node, " + after, ctx -> {
            ctx.log("selected " + view(ctx).selectedElement() + ", node values in Details: "
                    + (valueRows(ctx, NumberConfigurator.class) >= 0));
            return LOWER.equals(view(ctx).selectedElement())
                    && valueRows(ctx, NumberConfigurator.class) < 0
                    && view(ctx).inspectorHasContent();
        });
    }

    /** The lower arm's initial local X, as the rig has it. */
    private static float lowerX(TestContext ctx) {
        var h = view(ctx).document().asset().hierarchy();
        return h.find(LOWER) instanceof RigTransformElement bone
                ? h.getInitialLocalTransform(bone, new Trs()).translation.x
                : Float.NaN;
    }

    /** The X of the Details pane's row of the selected bone's initial transform. */
    private static NumberConfigurator initialX(TestContext ctx) {
        for (ConfiguratorGroup group :
                EsUiTest.descendantsOfType(view(ctx).inspectorForTests(), ConfiguratorGroup.class)) {
            if (group.getLabel().getContents() instanceof TranslatableContents label
                    && label.getKey().equals("es.control_rig.element.initial")) {
                List<NumberConfigurator> numbers = EsUiTest.descendantsOfType(group, NumberConfigurator.class);
                ctx.require("the initial transform has numbers to type", !numbers.isEmpty());
                return numbers.getFirst();
            }
        }
        ctx.require("the Details pane has the bone's initial transform", false);
        throw new IllegalStateException();
    }

    /** How many rows of a kind the Details pane's node values have; -1 while it has no node values at all. */
    private static int valueRows(TestContext ctx, Class<?> kind) {
        List<UIElement> values =
                EsUiTest.descendantsWithIdPrefix(view(ctx).inspectorForTests(), ControlRigEditorView.NODE_VALUES_ID);
        return values.isEmpty()
                ? -1
                : EsUiTest.descendantsOfType(values.getFirst(), kind).size();
    }

    @Nullable
    private static NodeModel switchNode(TestContext ctx) {
        for (var each : view(ctx).document().mainGraph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig
                    && rig.kind().equals(RigNodeKinds.SWITCH)) {
                return node;
            }
        }
        return null;
    }

    /** A picture once things have had time to draw, with the pointer off whatever it last pressed. */
    private static void shot(ScenarioBuilder s, String name) {
        s.settleMs(700).step("let it draw, for " + name, ctx -> {
            ElementBounds tab = ElementBounds.of(view(ctx).mainEditor());
            ctx.input().moveTo(tab.x() + 4f, tab.bottom() - 4f);
        });
        s.screenshot(name);
    }

    private static <T> void remove(Resource<T> resource, String name) {
        IResourceProvider<T> provider = EsUiTest.fileProvider(resource);
        IResourcePath path = provider == null ? null : provider.createSubPath(name);
        if (path != null && provider.hasResource(path)) {
            provider.removeResource(path);
        }
    }
}
