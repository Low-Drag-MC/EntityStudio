package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQuery;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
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
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A query function's pins, as an author meets them</b> (doc 41 §5.4, doc 47): what it asks as — a channel or a
 * profile searched among those there are, object types ticked one by one — and Unreal's four debug pins —
 * {@code Draw Debug Type}, {@code Trace Color}, {@code Trace Hit Color}, {@code Draw Time} — at the bottom of every
 * trace and overlap, the colours as colour pickers and the type as a dropdown of Unreal's four modes, starting at
 * Unreal's defaults.
 *
 * <p>What the pins do is {@code CollisionNodesGameTest}'s; this is whether they are drawn as the controls they are
 * meant to be — which only a drawn node can say: every filter pin is a string underneath, and a search or a row of
 * ticks instead of a text box is decided by the parameter's kind alone.
 */
@LDLRegisterClient(name = "es_collision_query_pins", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CollisionQueryPinsScenario implements UIScenario {

    private static final String ASSET = "UiTestQueryPins";
    private static final String TRACE = "lineTraceByChannel";
    private static final String OVERLAP = "sphereOverlapActorsByProfile";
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
                .step("create and open a script holding a Line Trace By Channel and a Sphere Overlap Actors By Profile",
                        ctx -> EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null
                        && node(ctx, TRACE) != null && node(ctx, OVERLAP) != null);
        EsUiTest.collapseScene(s, CollisionQueryPinsScenario::scriptView);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario
        s.step("bring both nodes into the visible canvas", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            node(ctx, TRACE).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 420f, view.getPositionY() + 120f)));
            node(ctx, OVERLAP).setPosition(container.worldToLocalLayoutOffset(
                    new Vector2f(view.getPositionX() + 900f, view.getPositionY() + 120f)));
            view.clearAllSelected();
        }).settleMs(500);

        s.group("the four debug pins close every query's inputs", g -> g
                .check("Line Trace By Channel's last four inputs", ctx -> lastFour(ctx, TRACE))
                .check("and Sphere Overlap Actors By Profile's", ctx -> lastFour(ctx, OVERLAP))
                .check("starting at Unreal's: None, red, green, five seconds", ctx -> {
                    NodeModel trace = node(ctx, TRACE);
                    Object type = constant(trace, "drawDebugType");
                    Object traceColor = constant(trace, "traceColor");
                    Object hitColor = constant(trace, "traceHitColor");
                    Object time = constant(trace, "drawTime");
                    ctx.log("defaults " + type + ", " + traceColor + ", " + hitColor + ", " + time);
                    // a colour pin holds what its picker edits: red, green, blue, alpha, each 0..1
                    return type == DrawDebugTrace.NONE && new Vector4f(1f, 0f, 0f, 1f).equals(traceColor)
                            && new Vector4f(0f, 1f, 0f, 1f).equals(hitColor)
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

        s.group("what a query asks as is picked, not spelled", g -> g
                .check("a search for the channel, on Visibility, one for the profile, on none, and the collider's "
                        + "object type, on Trigger", ctx -> {
                    List<Object> values = new ArrayList<>();
                    List<SearchComponentConfigurator<?>> searches = collect(scriptView(ctx),
                            SearchComponentConfigurator.class);
                    for (SearchComponentConfigurator<?> search : searches) {
                        values.add(search.getValue());
                    }
                    ctx.log("searches in the graph: " + values);
                    return values.size() == 3 && values.contains(CollisionChannels.VISIBILITY_ID)
                            && values.contains("") && values.contains(CollisionChannels.TRIGGER_ID);
                })
                .check("an object type's search offers the object types and nothing else", ctx -> {
                    List<String> found = new ArrayList<>();
                    search(ctx, CollisionChannels.TRIGGER_ID).search("", found::add);
                    ctx.log("an object type's search offers " + found);
                    return found.containsAll(CollisionChannels.ids(CollisionChannels.Kind.OBJECT))
                            && !found.contains(CollisionChannels.VISIBILITY_ID);
                })
                .check("and Only Object Types a tick per object type on each, none ticked", ctx -> {
                    List<String> types = CollisionChannels.ids(CollisionChannels.Kind.OBJECT);
                    List<BooleanConfigurator> ticks = typeTicks(ctx, null);
                    long on = ticks.stream().filter(tick -> tick.toggle.isOn()).count();
                    ctx.log(types.size() + " object types, " + ticks.size() + " ticks, " + on + " on");
                    return !types.isEmpty() && ticks.size() == 2 * types.size() && on == 0;
                }));

        EsUiTest.clickPoint(s, "tick Hurt on the overlap's Only Object Types", ctx -> {
            BooleanConfigurator hurt = overlapsHurtTick(ctx);
            ctx.require("the overlap has a Hurt tick", hurt != null);
            // ⚠️ the canvas is panned and zoomed: an element's place is the canvas's own, a click is the screen's
            UIElement box = hurt.toggle.toggleButton;
            Vector2f at = box.localToWorld(new Vector2f(box.getPositionX() + box.getSizeWidth() / 2f,
                    box.getPositionY() + box.getSizeHeight() / 2f));
            ctx.log("the Hurt tick is on the screen at " + at);
            return new float[]{at.x, at.y};
        });
        s.waitUntil("the overlap's Only Object Types now holds Hurt, and the trace's still nothing", ctx -> {
            Object overlap = constant(node(ctx, OVERLAP), "onlyObjectTypes");
            Object trace = constant(node(ctx, TRACE), "onlyObjectTypes");
            ctx.log("only object types: overlap " + overlap + ", trace " + trace);
            return CollisionChannels.HURT_ID.equals(overlap) && "".equals(trace);
        }).screenshot("99_query_filter_pins");

        // what the search offers and what a pick writes — the editors' own work, past being drawn
        s.check("a word finds the profiles that hold it, and only those", ctx -> {
            List<String> found = new ArrayList<>();
            profileSearch(ctx).search("hurt", found::add);
            ctx.log("'hurt' finds " + found);
            return found.contains(CollisionProfiles.HURT_BOX) && !found.contains(CollisionProfiles.BLOCK_ALL);
        });
        s.step("pick the hurt box profile, and a half see-through blue for the trace", ctx -> {
            // the way a pick from the list arrives: the search component selecting it, and saying so
            profileSearch(ctx).searchComponent.setSelected(CollisionProfiles.HURT_BOX, true);
            traceColourPicker(ctx).colorSelector.setColor(PICKED, true);
        });
        s.waitUntil("each is written to its pin, the colour as the 0..1 vector a colour pin holds", ctx -> {
            Object profile = constant(node(ctx, OVERLAP), "profileName");
            Object colour = constant(node(ctx, TRACE), "traceColor");
            ctx.log("profile " + profile + ", trace colour " + colour);
            return CollisionProfiles.HURT_BOX.equals(profile) && new Vector4f((PICKED >> 16 & 0xFF) / 255f,
                    (PICKED >> 8 & 0xFF) / 255f, (PICKED & 0xFF) / 255f, (PICKED >>> 24) / 255f).equals(colour);
        });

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
        GraphAuthoring.addFunction(model, CollisionLibrary.class, TRACE, new Vector2f(0, 0));
        GraphAuthoring.addFunction(model, CollisionLibrary.class, OVERLAP, new Vector2f(500, 0));
        // a collider's own setter, its object type typed in already — what tells its search from the others
        NodeModel type = GraphAuthoring.addFunction(model, ColliderComponent.class, "setCollisionObjectType",
                new Vector2f(0, 500));
        GraphAuthoring.setInputConstant(type, "objectType", CollisionChannels.TRIGGER_ID);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The search showing {@code value}. */
    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<String> search(TestContext ctx, String value) {
        List<SearchComponentConfigurator<?>> searches = collect(scriptView(ctx), SearchComponentConfigurator.class);
        for (SearchComponentConfigurator<?> search : searches) {
            if (value.equals(search.getValue())) {
                return (SearchComponentConfigurator<String>) search;
            }
        }
        ctx.require("a search showing '" + value + "'", false);
        return null;
    }

    /** The object-type ticks in the graph, or only those for {@code type}, left to right. */
    private static List<BooleanConfigurator> typeTicks(TestContext ctx, @Nullable String type) {
        List<String> types = CollisionChannels.ids(CollisionChannels.Kind.OBJECT);
        List<BooleanConfigurator> ticks = new ArrayList<>();
        List<BooleanConfigurator> all = collect(scriptView(ctx), BooleanConfigurator.class);
        for (BooleanConfigurator tick : all) {
            String label = tick.getLabel() == null ? "" : tick.getLabel().getString();
            if (type == null ? types.contains(label) : type.equals(label)) {
                ticks.add(tick);
            }
        }
        ticks.sort((a, b) -> Float.compare(a.getPositionX(), b.getPositionX()));
        return ticks;
    }

    /** A colour with every channel its own, alpha included, so a swapped or dropped one shows. */
    private static final int PICKED = 0x80112233;

    /** The overlap's Profile Name: the search on none — the trace's is on its channel, the collider's on Trigger. */
    private static SearchComponentConfigurator<String> profileSearch(TestContext ctx) {
        return search(ctx, "");
    }

    /** The trace's Trace Color: the left-hand picker still red. */
    private static ColorConfigurator traceColourPicker(TestContext ctx) {
        List<ColorConfigurator> red = new ArrayList<>();
        List<ColorConfigurator> all = collect(scriptView(ctx), ColorConfigurator.class);
        for (ColorConfigurator picker : all) {
            if (Integer.valueOf(0xFFFF0000).equals(picker.getValue())) {
                red.add(picker);
            }
        }
        red.sort((a, b) -> Float.compare(a.getPositionX(), b.getPositionX()));
        ctx.require("a red picker on each node", red.size() == 2);
        return red.get(0);
    }

    /** The overlap is the right-hand node: its Hurt tick is the right-hand one. */
    @Nullable
    private static BooleanConfigurator overlapsHurtTick(TestContext ctx) {
        List<BooleanConfigurator> hurt = typeTicks(ctx, CollisionChannels.HURT_ID);
        return hurt.size() == 2 ? hurt.get(1) : null;
    }

    private static boolean lastFour(TestContext ctx, String function) {
        List<String> inputs = new ArrayList<>();
        for (PortModel port : node(ctx, function).getInputsByDisplayOrder()) {
            inputs.add(port.getName());
        }
        ctx.log(function + " inputs " + inputs);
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

    /** The collision library's function called {@code name}, on the canvas. */
    @Nullable
    private static NodeModel node(TestContext ctx, String name) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.CallFunction call
                    && call.member() != null && name.equals(call.member().name()) && node instanceof NodeModel model) {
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
