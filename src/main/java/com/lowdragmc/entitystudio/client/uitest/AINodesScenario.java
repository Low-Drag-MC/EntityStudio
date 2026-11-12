package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilters;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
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
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The AI and navigation nodes, as an author meets them</b> (doc 50 §5.11): AI MoveTo a wait with its two ends and
 * what it says on them; Move To Actor's filter and Has Capability's capability picked from what is registered, not
 * spelled; Move To Actor's pins at the one set of defaults; On Move Completed handing out the move's id; and in the
 * Inspector the AI controller's Default Navigation Filter a dropdown of the registered filters, undoable.
 *
 * <p>What the nodes do is {@code AINodesGameTest}'s; this is whether they are drawn as what they are meant to be — which
 * only a drawn node can say: every filter and capability pin is a string underneath, and a search instead of a text box
 * is decided by the parameter's kind alone.
 */
@LDLRegisterClient(
        name = "es_ai_nodes",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AINodesScenario implements UIScenario {

    private static final String ASSET = "UiTestAINodes";
    private static final String SUBJECT = "AISubject";
    /** Registered by this scenario, as an add-on would: there for the rest of the client's run, used by nobody. */
    private static final String FILTER = "entitystudio:uitest_wary";

    private static final String AI_MOVE_TO = "aiMoveTo";
    private static final String MOVE_TO_ACTOR = "moveToActor";
    private static final String HAS_CAPABILITY = "hasCapability";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script", "ai")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("register a filter, as an add-on would", ctx -> {
            if (NavQueryFilters.byId(FILTER) == null) {
                NavQueryFilters.register(FILTER, NavQueryFilter.defaults());
            }
        });
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "create and open a script holding AI MoveTo, Move To Actor, Has Capability and On Move "
                                + "Completed",
                        ctx -> EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil(
                        "the graph editor is open on it",
                        ctx -> scriptView(ctx) != null
                                && node(ctx, AI_MOVE_TO) != null
                                && node(ctx, MOVE_TO_ACTOR) != null)
                // ⚠️ opened behind the Scene, its tab not chosen: what is drawn — the screenshot — is the Scene
                .step(
                        "bring its tab to the front",
                        ctx -> scriptView(ctx).getViewContainer().selectView(scriptView(ctx)));
        EsUiTest.collapseScene(s, AINodesScenario::scriptView);
        // into the visible canvas, clear of the panels in its corners — see ScriptEventParamsScenario
        s.step("bring the nodes into the visible canvas", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    var container = view.getContentViewContainer();
                    // right of the Blackboard, left of the canvas's own Inspector
                    node(ctx, AI_MOVE_TO)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 190f, view.getPositionY() + 80f)));
                    node(ctx, MOVE_TO_ACTOR)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 680f, view.getPositionY() + 80f)));
                    node(ctx, HAS_CAPABILITY)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 190f, view.getPositionY() + 420f)));
                    moveCompleted(ctx)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 680f, view.getPositionY() + 460f)));
                    view.clearAllSelected();
                })
                .settleMs(500);

        s.group("AI MoveTo is a wait with two ends", g -> g.check("titled as Unreal's", ctx -> {
                    String title = node(ctx, AI_MOVE_TO).getTitle().getString();
                    ctx.log("title '" + title + "'");
                    return "AI MoveTo".equals(title);
                })
                .check("Then, On Success and On Fail, and the Movement Result they say", ctx -> {
                    List<String> outputs = outputs(node(ctx, AI_MOVE_TO));
                    ctx.log("outputs " + outputs);
                    return outputs.containsAll(List.of(MemberNodes.NEXT, "onSuccess", "onFail", "movementResult"));
                })
                .check("taking Unreal's pins, a Pawn first", ctx -> {
                    List<String> inputs = inputs(node(ctx, AI_MOVE_TO));
                    ctx.log("inputs " + inputs);
                    return inputs.equals(List.of(
                            MemberNodes.TRIGGER,
                            "pawn",
                            "destination",
                            "targetActor",
                            "acceptanceRadius",
                            "stopOnOverlap"));
                })
                .check("at the one set of defaults — a tenth of the body's radius, its own radius counted", ctx -> {
                    Object radius = constant(node(ctx, AI_MOVE_TO), "acceptanceRadius");
                    Object overlap = constant(node(ctx, AI_MOVE_TO), "stopOnOverlap");
                    ctx.log("acceptance " + radius + ", stop on overlap " + overlap);
                    return Float.valueOf(-1f).equals(radius) && Boolean.TRUE.equals(overlap);
                }));

        s.group("Move To Actor's pins are Unreal's, at the one set of defaults", g -> g.check(
                        "Goal, Acceptance Radius, Stop On Overlap, Use Pathfinding, Can Strafe, Filter Class, Allow "
                                + "Partial Path",
                        ctx -> {
                            List<String> inputs = inputs(node(ctx, MOVE_TO_ACTOR));
                            ctx.log("inputs " + inputs);
                            return inputs.containsAll(List.of(
                                    "goal",
                                    "acceptanceRadius",
                                    "stopOnOverlap",
                                    "usePathfinding",
                                    "canStrafe",
                                    "filterClass",
                                    "allowPartialPath"));
                        })
                .check("not strafing, partial paths allowed", ctx -> {
                    NodeModel move = node(ctx, MOVE_TO_ACTOR);
                    ctx.log("strafe " + constant(move, "canStrafe") + ", partial "
                            + constant(move, "allowPartialPath"));
                    return !Boolean.TRUE.equals(constant(move, "canStrafe"))
                            && Boolean.TRUE.equals(constant(move, "allowPartialPath"));
                })
                .check("handing back the result and the request id", ctx -> {
                    List<String> outputs = outputs(node(ctx, MOVE_TO_ACTOR));
                    ctx.log("outputs " + outputs);
                    return outputs.containsAll(List.of("result", "requestId"));
                }));

        s.group("a filter and a capability are picked, not spelled", g -> g.check(
                        "Filter Class is a search offering every registered filter, an add-on's too", ctx -> {
                            List<String> found = new ArrayList<>();
                            SearchComponentConfigurator<String> filters = searchOffering(ctx, NavQueryFilters.DEFAULT);
                            ctx.require("a search offering the default filter", filters != null);
                            filters.search("", found::add);
                            ctx.log("the filter search offers " + found);
                            // blank first: the default where it is used, to put back once a filter was picked (review
                            // M4)
                            return !found.isEmpty()
                                    && found.get(0).isEmpty()
                                    && found.contains(NavQueryFilters.DEFAULT)
                                    && found.contains(FILTER);
                        })
                .check("and Capability a search offering the capabilities, found by a word", ctx -> {
                    SearchComponentConfigurator<String> capabilities = searchOffering(ctx, NavCapabilities.SWIM.id());
                    ctx.require("a search offering the capabilities", capabilities != null);
                    List<String> found = new ArrayList<>();
                    capabilities.search("door", found::add);
                    ctx.log("'door' finds " + found);
                    return found.contains(NavCapabilities.OPEN_DOORS.id())
                            && !found.contains(NavCapabilities.SWIM.id());
                })
                .screenshot("99_ai_nodes"));
        s.step("pick the add-on's filter on Move To Actor", ctx -> searchOffering(ctx, NavQueryFilters.DEFAULT)
                .searchComponent
                .setSelected(FILTER, true));
        s.waitUntil("it is written to the pin", ctx -> {
            Object picked = constant(node(ctx, MOVE_TO_ACTOR), "filterClass");
            ctx.log("filter class " + picked);
            return FILTER.equals(picked);
        });
        s.step("and the default picked again", ctx -> searchOffering(ctx, NavQueryFilters.DEFAULT)
                .searchComponent
                .setSelected("", true));
        s.waitUntil("the pin is blank again: the controller's default", ctx -> {
            Object picked = constant(node(ctx, MOVE_TO_ACTOR), "filterClass");
            ctx.log("filter class " + picked);
            return "".equals(picked);
        });

        s.check("On Move Completed hands out the move's id, how it went, and whether its path stopped short", ctx -> {
            List<String> outputs = outputs(moveCompleted(ctx));
            ctx.log("outputs " + outputs);
            return outputs.containsAll(List.of("requestId", "result", "partialPath"));
        });

        // ---- the Inspector, beside the script: the default filter a dropdown of the registered ones
        EsUiTest.collapseView(
                s,
                "the Hierarchy, so the whole component is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView,
                ctx -> EsUiTest.editor(ctx).inspectorView);
        s.settleMs(400)
                .step("an object with an AI controller, selected", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject subject = new ESObject(SUBJECT);
                    root.addChild(subject);
                    ESComponent created = ESComponents.create(AIControllerComponent.TYPE);
                    ctx.require("the AI controller exists", created != null);
                    subject.addComponent(created);
                    EsUiTest.editor(ctx).onObjectSelected(subject);
                })
                .settleMs(500)
                // a component's group comes up folded; its bar's title is the fold control
                .click("#es_component_label_" + AIControllerComponent.TYPE)
                .settleMs(400)
                .waitUntil("the Default Navigation Filter dropdown came up", ctx -> filterDropdown(ctx) != null)
                .check("offering the default, every registered filter, an add-on's too", ctx -> {
                    List<String> candidates = filterDropdown(ctx).selector.getCandidates();
                    ctx.log("candidates " + candidates);
                    return candidates.contains("")
                            && candidates.contains(NavQueryFilters.DEFAULT)
                            && candidates.contains(FILTER);
                })
                .check(
                        "set to the default",
                        ctx -> controller(ctx).defaultNavigationFilterName().isBlank())
                .check("beside it Allow Strafe, off, and Set Control Rotation From Pawn Orientation, on", ctx -> {
                    BooleanConfigurator strafe = tick(ctx, "Allow Strafe");
                    BooleanConfigurator fromPawn = tick(ctx, "Set Control Rotation From Pawn Orientation");
                    ctx.log("strafe " + (strafe == null ? "none" : strafe.toggle.isOn()) + ", from pawn "
                            + (fromPawn == null ? "none" : fromPawn.toggle.isOn()));
                    return strafe != null && !strafe.toggle.isOn() && fromPawn != null && fromPawn.toggle.isOn();
                })
                .screenshot("99_ai_controller_inspector")
                // two edits, so that undoing the second lands on the first: undoing the only one goes back to the
                // project as it was opened, before this scenario put its object in
                .step(
                        "tick Allow Strafe",
                        ctx -> tick(ctx, "Allow Strafe").toggle.setOn(true, true))
                .settleMs(200)
                .check("the controller strafes for AI MoveTo", ctx -> controller(ctx)
                        .allowStrafe())
                .step(
                        "pick the add-on's filter",
                        ctx -> filterDropdown(ctx).selector.setSelected(FILTER))
                .settleMs(200)
                .check("the controller's default filter is it", ctx -> NavFilterName.of(FILTER)
                        .equals(controller(ctx).defaultNavigationFilterName()))
                .step("undo", ctx -> {
                    List<String> names = new ArrayList<>();
                    EsUiTest.editor(ctx)
                            .historyView
                            .getUndoStack()
                            .forEach(item -> names.add(item.name().getString()));
                    ctx.log("history before undo: " + names);
                    EsUiTest.editor(ctx).historyView.undo();
                })
                .settleMs(300)
                .check(
                        "undo puts the default filter back, and leaves Allow Strafe ticked",
                        ctx -> controller(ctx).defaultNavigationFilterName().isBlank()
                                && controller(ctx).allowStrafe());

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
        GraphAuthoring.addFunction(model, AIMoveToTask.class, AI_MOVE_TO, new Vector2f(0, 0));
        GraphAuthoring.addFunction(model, AIControllerComponent.class, MOVE_TO_ACTOR, new Vector2f(500, 0));
        GraphAuthoring.addFunction(model, NavMoverComponent.class, HAS_CAPABILITY, new Vector2f(0, 400));
        GraphAuthoring.addEvent(model, AIControllerComponent.ON_MOVE_COMPLETED, new Vector2f(500, 400));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The search whose candidates hold {@code candidate} — the filter search, or the capability search. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SearchComponentConfigurator<String> searchOffering(TestContext ctx, String candidate) {
        List<SearchComponentConfigurator<?>> searches = collect(scriptView(ctx), SearchComponentConfigurator.class);
        for (SearchComponentConfigurator<?> search : searches) {
            List<String> found = new ArrayList<>();
            ((SearchComponentConfigurator<String>) search).search("", found::add);
            if (found.contains(candidate)) {
                return (SearchComponentConfigurator<String>) search;
            }
        }
        return null;
    }

    /** The Inspector's Default Navigation Filter: the dropdown offering the registered filters. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> filterDropdown(TestContext ctx) {
        List<SelectorConfigurator<?>> rows = collect(EsUiTest.editor(ctx).inspectorView, SelectorConfigurator.class);
        for (SelectorConfigurator<?> row : rows) {
            if (row.selector.getCandidates().contains(NavQueryFilters.DEFAULT) && row.getSizeWidth() > 0) {
                return (SelectorConfigurator<String>) row;
            }
        }
        return null;
    }

    /** The Inspector's tick labelled {@code label}, or none. */
    @Nullable
    private static BooleanConfigurator tick(TestContext ctx, String label) {
        List<BooleanConfigurator> rows = collect(EsUiTest.editor(ctx).inspectorView, BooleanConfigurator.class);
        for (BooleanConfigurator row : rows) {
            if (row.getLabel() != null && label.equals(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    private static AIControllerComponent controller(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ESObject subject = root == null ? null : root.findByName(SUBJECT);
        AIControllerComponent controller = subject == null ? null : subject.getComponent(AIControllerComponent.class);
        if (controller == null) {
            throw new IllegalStateException("no AI controller on the subject");
        }
        return controller;
    }

    private static List<String> inputs(NodeModel node) {
        List<String> names = new ArrayList<>();
        for (PortModel port : node.getInputsByDisplayOrder()) {
            names.add(port.getName());
        }
        return names;
    }

    private static List<String> outputs(NodeModel node) {
        List<String> names = new ArrayList<>();
        for (PortModel port : node.getOutputsByDisplayOrder()) {
            names.add(port.getName());
        }
        return names;
    }

    @Nullable
    private static Object constant(NodeModel node, String port) {
        PortModel model = node.getInputsById().get(port);
        return model == null || model.getEmbeddedValue() == null
                ? null
                : model.getEmbeddedValue().getValue();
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

    /** The script member called {@code name} on the canvas — a call, or a task's (AI MoveTo is one). */
    @Nullable
    private static NodeModel node(TestContext ctx, String name) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNodes.MemberNode<?> call
                    && call.member() != null
                    && name.equals(call.member().name())
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    /** The On Move Completed entry: the node handing out Partial Path. */
    private static NodeModel moveCompleted(TestContext ctx) {
        for (var node : scriptView(ctx).getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof NodeModel model && outputs(model).contains("partialPath")) {
                return model;
            }
        }
        throw new IllegalStateException("no On Move Completed in the graph");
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
