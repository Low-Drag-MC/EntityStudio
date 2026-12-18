package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.find;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineCanvas;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CcdIkEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ControlRigEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CopyPoseFromMeshEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FabrikEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.FootPlacementEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.InertialBlendEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.MakeDynamicAdditiveEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ObserveBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OrientationWarpingEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.PoseSnapshotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RigidBodyEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SplineIkEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.TwoBoneIKEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphInspector;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPanel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A node's Details at the pane's default width and at its narrowest: every row keeps its parts side by side inside the
 * pane — a name too long for the row is cut short (rolling on hover) rather than pushing the value, the pin switch or
 * the help icon past the edge or under one another, and a flag's checkbox is always there to click. Over every node
 * whose Details are a settings table.
 */
@LDLRegisterClient(
        name = "es_node_settings_rows",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NodeSettingsRowsScenario implements UIScenario {

    private static final String ASSET = "es_uitest_node_settings_rows";
    /** From the panel's default 200 to 120. */
    private static final float NARROWED_BY = 80f;

    /**
     * Every node whose Details are a settings table, then some whose rows are built otherwise: pinnable settings, a
     * dropdown, the graph's own rows for a flag and a number.
     */
    private static final List<Class<? extends Node>> NODES = List.of(
            RigidBodyEditorNode.class,
            StrideWarpingEditorNode.class,
            InertialBlendEditorNodes.DeadBlending.class,
            InertialBlendEditorNodes.Inertialization.class,
            LayeredBlendPerBoneEditorNode.class,
            AnimDynamicsEditorNode.class,
            FootPlacementEditorNode.class,
            LegIKEditorNode.class,
            TwoBoneIKEditorNode.class,
            CcdIkEditorNode.class,
            FabrikEditorNode.class,
            SplineIkEditorNode.class,
            LookAtEditorNode.class,
            ModifyBoneEditorNode.class,
            ObserveBoneEditorNode.class,
            OrientationWarpingEditorNode.class,
            ControlRigEditorNode.class,
            BlendEditorNode.class,
            BlendByEditorNodes.ByBool.class,
            SequencePlayerEditorNode.class,
            CopyPoseFromMeshEditorNode.class,
            MakeDynamicAdditiveEditorNode.class,
            BlendByEditorNodes.ByInt.class,
            PoseSnapshotEditorNode.class,
            SlotEditorNode.class,
            LinkedAnimLayerEditorNode.class);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);
        s.step(
                "open a blueprint holding one of each",
                ctx -> EsUiTest.addAndOpen(
                        ctx,
                        AnimationBlueprintResource.INSTANCE,
                        ASSET,
                        AnimationBlueprintResource.INSTANCE.serializeBlueprint(fixture())));
        s.timeoutMs(20_000).waitUntil("its graph is in front", ctx -> graph(ctx) != null);

        defaultWidth(s, "the Details panel");
        everyNode(s, "default");
        narrow(s, "the Details panel");
        everyNode(s, "narrow");

        // a state machine's transitions and states, whose Details the canvas builds itself
        s.step("dive into the state machine", ctx -> {
            ABPEditorView view = EsUiTest.blueprintView(ctx);
            for (var node : view.graphEditor().getGraph().graphModel.getNodeModels()) {
                if (node instanceof StateMachineNodeModel machine) {
                    view.graphEditor().enterSubgraph(machine);
                    return;
                }
            }
            throw new IllegalStateException("no state machine in the graph");
        });
        s.timeoutMs(10_000).waitUntil("the state machine canvas is up", ctx -> canvas(ctx) != null);
        defaultWidth(s, "the state machine's Details panel");
        stateMachine(s, "default");
        narrow(s, "the state machine's Details panel");
        stateMachine(s, "narrow");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown(
                "take the blueprint back out of the library",
                ctx -> EsFixtures.removeAsset(ctx, AnimationBlueprintResource.INSTANCE, ASSET));
    }

    private static void defaultWidth(ScenarioBuilder s, String what) {
        s.check(what + " at its default width", ctx -> {
            float width = ElementBounds.of(panel(ctx)).width();
            ctx.log("panel width " + width);
            return Math.abs(width - 200f) < 1f;
        });
    }

    /** As narrow as a panel still showing values gets: below it the values themselves stop fitting. */
    private static void narrow(ScenarioBuilder s, String what) {
        float[] grip = new float[2];
        EsUiTest.drag(
                s,
                "drag " + what + "'s left edge to the right",
                ctx -> {
                    ElementBounds panel = ElementBounds.of(panel(ctx));
                    grip[0] = panel.x() + 1f;
                    grip[1] = panel.y() + 60f;
                    return grip.clone();
                },
                ctx -> new float[] {grip[0] + NARROWED_BY, grip[1]});
        s.settleMs(300).check(what + " is narrow", ctx -> {
            float width = ElementBounds.of(panel(ctx)).width();
            ctx.log("panel width " + width);
            return width < 125f;
        });
    }

    private static void everyNode(ScenarioBuilder s, String width) {
        for (Class<? extends Node> node : NODES) {
            details(s, node.getSimpleName(), width, ctx -> select(ctx, node));
        }
    }

    private static void stateMachine(ScenarioBuilder s, String width) {
        details(s, "Transition", width, ctx -> canvas(ctx).selectLink(transition(ctx)));
        details(s, "State", width, ctx -> canvas(ctx).selectNode(state(ctx)));
    }

    private static void details(ScenarioBuilder s, String name, String width, Consumer<TestContext> select) {
        s.step("select the " + name, select::accept);
        s.timeoutMs(5_000).waitUntil(name + "'s Details", ctx -> !rows(ctx).isEmpty());
        s.step("open every group of the " + name, ctx -> {
            for (Configurator row : rows(ctx)) {
                if (row instanceof ConfiguratorGroup group) {
                    group.setCollapse(false);
                }
            }
        });
        s.settleMs(300).check("⭐ " + name + " (" + width + "): every row inside the pane, nothing overlapping", ctx -> {
            List<String> problems = new ArrayList<>();
            int[] counts = new int[3];
            for (Configurator row : rows(ctx)) {
                inspect(ctx, row, problems, counts);
            }
            ctx.log(name + " " + width + ": " + counts[0] + " rows, " + counts[1] + " names cut short, " + counts[2]
                    + " checkboxes; " + problems.size() + " problems");
            problems.stream().limit(12).forEach(ctx::log);
            return counts[0] > 0 && problems.isEmpty();
        });
        s.screenshot(width + "_" + name);
    }

    /** Counts are rows, names cut short and checkboxes. */
    private static void inspect(TestContext ctx, Configurator row, List<String> problems, int[] counts) {
        if (!shown(row)
                || !row.label.isDisplayed()
                || row.label.getText().getString().isEmpty()) {
            return;
        }
        counts[0]++;
        String name = row.label.getText().getString();
        float paneRight = ElementBounds.of(paneOf(ctx)).right() + 0.5f;
        ElementBounds before = null;
        for (UIElement part : row.lineContainer.getChildren()) {
            if (!part.isDisplayed()) {
                continue;
            }
            ElementBounds at = ElementBounds.of(part);
            if (before != null && before.right() > at.x() + 0.5f) {
                problems.add("'" + name + "': " + part.getClass().getSimpleName() + " at " + at.x()
                        + " starts under the part before it, which ends at " + before.right());
            }
            if (at.right() > paneRight) {
                problems.add("'" + name + "': " + part.getClass().getSimpleName() + " ends at " + at.right()
                        + ", past the pane's edge " + paneRight);
            }
            before = at;
        }
        ElementBounds value = ElementBounds.of(row.inlineContainer);
        boolean holds = row.inlineContainer.getChildren().stream().anyMatch(UIElement::isDisplayed);
        if (row.inlineContainer.isDisplayed() && holds && value.width() < 12f) {
            problems.add("'" + name + "': its value squeezed to " + value.width());
        }
        if (row.inlineContainer.isDisplayed()) {
            for (UIElement part : row.inlineContainer.getChildren()) {
                if (part.isDisplayed() && ElementBounds.of(part).right() > value.right() + 0.5f) {
                    problems.add(
                            "'" + name + "': its value's " + part.getClass().getSimpleName() + " ends at "
                                    + ElementBounds.of(part).right() + ", past the value's room " + value.right());
                }
            }
        }
        float needs = ctx.mc().font.width(row.label.getText());
        ElementBounds label = ElementBounds.of(row.label);
        if (needs > label.width() + 0.5f) {
            counts[1]++;
            // a label draws its whole line past its box unless told to clip it
            if (row.label.getStyle().overflowVisible()
                    || row.label.getTextStyle().textWrap() != TextWrap.HOVER_ROLL) {
                problems.add(
                        "'" + name + "': cut to " + label.width() + " of " + needs + " but not clipped and rolling");
            }
        }
        if (row instanceof BooleanConfigurator flag && row.inlineContainer.isDisplayed()) {
            counts[2]++;
            ElementBounds box = ElementBounds.of(flag.toggle);
            if (box.width() < 8f || box.x() < value.x() - 0.5f || box.right() > paneRight) {
                problems.add("'" + name + "': its checkbox is at " + box + ", the pane ends at " + paneRight);
            }
        }
    }

    /** One of each, unwired beside an idle that runs the preview, and a state machine of two states. */
    private static AnimationBlueprint fixture() {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        var model = main.graphModel;
        NodeModel idle = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-300f, 0f));
        setOption(idle, "clip", PlayerModelAssets.clipRef("idle"));
        wire(model, idle, "pose", require(model, OutputPoseEditorNode.class), "result");
        for (int i = 0; i < NODES.size(); i++) {
            if (NODES.get(i) != SequencePlayerEditorNode.class) {
                addNode(model, NODES.get(i), new Vector2f(-600f - 250f * (i % 5), 200f * (i / 5)));
            }
        }
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        model.createNodeWithType(
                        StateMachineNodeModel.class,
                        "Locomotion",
                        new Vector2f(-300f, -200f),
                        null,
                        node -> node.setLocalSubgraph(machine.graphModel),
                        SpawnFlags.DEFAULT)
                .defineNode();
        var states = (AnimStateMachineGraphModel) machine.graphModel;
        NodeModel still = EsFixtures.addState(states, "Idle", new Vector2f(-60f, 20f));
        NodeModel walking = EsFixtures.addState(states, "Walk", new Vector2f(220f, 200f));
        wire(states, require(states, EntryEditorNode.class), "out", still, "in");
        wire(states, still, "out", walking, "in");
        return blueprint;
    }

    @Nullable
    private static StateMachineCanvas canvas(TestContext ctx) {
        ESAnimGraphView graph = graph(ctx);
        return graph == null ? null : graph.stateMachineCanvas();
    }

    /** Idle → Walk. */
    private static WireModel transition(TestContext ctx) {
        for (WireModel wire : graph(ctx).getGraph().graphModel.getWireModels()) {
            if (wire.getFromPort().getNodeModel() instanceof StateNodeModel
                    && wire.getToPort().getNodeModel() instanceof StateNodeModel) {
                return wire;
            }
        }
        throw new IllegalStateException("no transition between two states");
    }

    private static StateNodeModel state(TestContext ctx) {
        for (var node : graph(ctx).getGraph().graphModel.getNodeModels()) {
            if (node instanceof StateNodeModel state) {
                return state;
            }
        }
        throw new IllegalStateException("no state");
    }

    @Nullable
    private static ESAnimGraphView graph(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        return view != null
                        && view.graphEditor().getCurrentView() instanceof ESAnimGraphView graph
                        && graph.getGraph() != null
                ? graph
                : null;
    }

    private static void select(TestContext ctx, Class<?> nodeClass) {
        ESAnimGraphView graph = graph(ctx);
        if (graph == null) {
            throw new IllegalStateException("no graph in front");
        }
        graph.clearAllSelected();
        NodeModel node = find((CustomGraphModelImpl) graph.getGraph().graphModel, nodeClass);
        if (node == null) {
            throw new IllegalStateException("no " + nodeClass.getSimpleName() + " in the graph");
        }
        graph.addSelected(node);
    }

    /** What the rows are drawn in: past its right edge a row is cut off. */
    private static UIElement paneOf(TestContext ctx) {
        UIElement inspector = inspector(ctx);
        if (inspector == null) {
            throw new IllegalStateException("no node Details shown");
        }
        return inspector;
    }

    /** The graph's floating panel the node's Details are in, top right over the graph. */
    private static GraphPanel panel(TestContext ctx) {
        for (UIElement at = paneOf(ctx); at != null; at = at.getParent()) {
            if (at instanceof GraphPanel panel) {
                return panel;
            }
        }
        throw new IllegalStateException("the node's Details are in no graph panel");
    }

    @Nullable
    private static UIElement inspector(TestContext ctx) {
        for (var found : ctx.query("*").type(GraphInspector.class).list()) {
            if (shown(found.element())) {
                return found.element();
            }
        }
        return null;
    }

    private static List<Configurator> rows(TestContext ctx) {
        List<Configurator> rows = new ArrayList<>();
        UIElement inspector = inspector(ctx);
        if (inspector != null) {
            collect(inspector, rows);
        }
        return rows;
    }

    private static void collect(UIElement element, List<Configurator> into) {
        for (UIElement child : element.getChildren()) {
            if (child instanceof Configurator row) {
                into.add(row);
            }
            collect(child, into);
        }
    }

    /** Whether the element and every element it sits in are laid out. */
    private static boolean shown(UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (!at.isDisplayed()) {
                return false;
            }
        }
        return true;
    }
}
