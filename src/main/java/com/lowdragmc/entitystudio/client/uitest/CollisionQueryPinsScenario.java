package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQuery;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.script.EsCollisionQueryNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A query node's debug pins, as an author meets them</b> (doc 41 §5.4): Unreal's four —
 * {@code Draw Debug Type}, {@code Trace Color}, {@code Trace Hit Color}, {@code Draw Time} — at the
 * bottom of every trace and overlap node, the colours as colour pickers and the type as a dropdown of
 * Unreal's four modes, starting at Unreal's defaults.
 *
 * <p>What the pins do is {@code CollisionNodesGameTest}'s; this is whether they are drawn as the
 * controls they are meant to be — which only a drawn node can say: the colour pins are integers
 * underneath, and a picker instead of a number box is decided by the field's annotation alone.
 */
@LDLRegisterClient(name = "es_collision_query_pins", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CollisionQueryPinsScenario implements UIScenario {

    private static final String ASSET = "UiTestQueryPins";
    private static final List<String> DEBUG_PINS = List.of("drawDebugType", "traceColor", "traceHitColor", "drawTime");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script", "collision").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding a Line Trace and a Sphere Overlap Actors", ctx ->
                        EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null
                        && node(ctx, EsCollisionQueryNodes.LineTrace.class) != null);
        EsUiTest.collapseScene(s, CollisionQueryPinsScenario::scriptView);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario
        s.step("bring both nodes into the visible canvas", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            node(ctx, EsCollisionQueryNodes.LineTrace.class).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 420f, view.getPositionY() + 200f)));
            node(ctx, EsCollisionQueryNodes.SphereOverlapActors.class).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 900f, view.getPositionY() + 200f)));
            view.clearAllSelected();
        }).settleMs(500);

        s.group("the four debug pins close every query node's inputs", g -> g
                .check("Line Trace's last four inputs", ctx -> lastFour(ctx, EsCollisionQueryNodes.LineTrace.class))
                .check("and Sphere Overlap Actors'", ctx -> lastFour(ctx, EsCollisionQueryNodes.SphereOverlapActors.class))
                .check("starting at Unreal's: None, red, green, five seconds", ctx -> {
                    NodeModel trace = node(ctx, EsCollisionQueryNodes.LineTrace.class);
                    Object type = constant(trace, "drawDebugType");
                    Object traceColor = constant(trace, "traceColor");
                    Object hitColor = constant(trace, "traceHitColor");
                    Object time = constant(trace, "drawTime");
                    ctx.log("defaults " + type + ", " + traceColor + ", " + hitColor + ", " + time);
                    return type == DrawDebugTrace.NONE && Integer.valueOf(DebugDraw.RED).equals(traceColor)
                            && Integer.valueOf(DebugDraw.GREEN).equals(hitColor)
                            && Float.valueOf(CollisionQuery.DEFAULT_DRAW_TIME).equals(time);
                })
                .screenshot("99_query_debug_pins"));

        s.group("drawn as a colour picker each, and a dropdown of the four modes", g -> g
                .check("two colour pickers on each node", ctx -> {
                    int pickers = collect(scriptView(ctx), ColorConfigurator.class).size();
                    ctx.log("colour pickers in the graph: " + pickers);
                    return pickers == 4;
                })
                .check("and on each a dropdown offering None, For One Frame, For Duration and Persistent", ctx -> {
                    int dropdowns = 0;
                    List<SelectorConfigurator<?>> rows = collect(scriptView(ctx), SelectorConfigurator.class);
                    for (SelectorConfigurator<?> row : rows) {
                        if (row.selector.getCandidates().containsAll(List.of(DrawDebugTrace.values()))) {
                            dropdowns++;
                        }
                    }
                    ctx.log("debug-type dropdowns: " + dropdowns);
                    return dropdowns == 2;
                }));

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the script back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(ScriptResource.INSTANCE);
            if (provider == null) {
                return;
            }
            List<IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            doomed.forEach(provider::removeResource);
        });
    }

    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        ESGameTestHelpers.addNode(model, EsCollisionQueryNodes.LineTrace.class);
        NodeModel overlap = ESGameTestHelpers.addNode(model, EsCollisionQueryNodes.SphereOverlapActors.class);
        overlap.setPosition(new Vector2f(500, 0));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static boolean lastFour(TestContext ctx, Class<?> type) {
        List<String> inputs = new ArrayList<>();
        for (PortModel port : node(ctx, type).getInputsByDisplayOrder()) {
            inputs.add(port.getName());
        }
        ctx.log(type.getSimpleName() + " inputs " + inputs);
        return inputs.size() > DEBUG_PINS.size()
                && inputs.subList(inputs.size() - DEBUG_PINS.size(), inputs.size()).equals(DEBUG_PINS);
    }

    @Nullable
    private static Object constant(NodeModel node, String port) {
        PortModel model = node.getInputsById().get(port);
        return model == null || model.getEmbeddedValue() == null ? null : model.getEmbeddedValue().getValue();
    }

    @Nullable
    private static GraphEditorView scriptView(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof GraphEditorView graph && graph.getGraph() instanceof EsScriptGraph) {
                return graph;
            }
        }
        return null;
    }

    @Nullable
    private static NodeModel node(TestContext ctx, Class<?> type) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof NodeModel model && model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && type.isInstance(custom.getNode())) {
                return model;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> collect(@Nullable UIElement root, Class<?> type) {
        List<T> out = new ArrayList<>();
        if (root != null) {
            for (UIElement child : root.getChildren()) {
                if (type.isInstance(child)) {
                    out.add((T) child);
                }
                out.addAll(collect(child, type));
            }
        }
        return out;
    }
}
