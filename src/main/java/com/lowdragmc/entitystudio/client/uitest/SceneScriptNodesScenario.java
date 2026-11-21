package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.scene.PlaceSceneTask;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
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
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The scene placement nodes, as an author meets them</b> (doc 65 §10.26, §10.27): Place Scene a wait with its two
 * ends and the placement on them, its Scene a search of the saved scenes rather than a text box, its entities on and
 * its record kept by default, nothing cleared unless asked; Get Scene Anchor taking that placement by a wire, and
 * handing out where the anchor is, which way it faces, its tags and whether it was found.
 *
 * <p>What the nodes do is {@code AINodesGameTest}'s and {@code ScenePlacingGameTest}'s; this is whether they are drawn as
 * what they are meant to be.
 */
@LDLRegisterClient(
        name = "es_scene_script_nodes",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SceneScriptNodesScenario implements UIScenario {

    private static final String ASSET = "UiTestSceneScriptNodes";
    private static final ResourceLocation SCENE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_scene_script_nodes");

    private static final String PLACE_SCENE = "placeScene";
    private static final String GET_SCENE_ANCHOR = "getSceneAnchor";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script", "scene")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step(
                "save a scene to pick",
                ctx -> ctx.require(
                        "the scene written",
                        SceneFile.write(
                                SceneLoader.fileFor(SCENE),
                                SceneFile.compose(
                                        SceneSettings.DEFAULT,
                                        SceneTerrain.EMPTY.write(Platform.getFrozenRegistry()),
                                        new ListTag()))));
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step(
                        "create and open a script holding Place Scene and Get Scene Anchor",
                        ctx -> EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil(
                        "the graph editor is open on it",
                        ctx -> scriptView(ctx) != null
                                && node(ctx, PLACE_SCENE) != null
                                && node(ctx, GET_SCENE_ANCHOR) != null)
                .step(
                        "bring its tab to the front",
                        ctx -> scriptView(ctx).getViewContainer().selectView(scriptView(ctx)));
        EsUiTest.collapseScene(s, SceneScriptNodesScenario::scriptView);
        s.step("bring the nodes into the visible canvas", ctx -> {
                    GraphView view = scriptView(ctx).getCurrentView();
                    var container = view.getContentViewContainer();
                    node(ctx, PLACE_SCENE)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 190f, view.getPositionY() + 80f)));
                    node(ctx, GET_SCENE_ANCHOR)
                            .setPosition(container.worldToLocalLayoutOffset(
                                    new Vector2f(view.getPositionX() + 680f, view.getPositionY() + 80f)));
                    view.clearAllSelected();
                })
                .settleMs(500);

        s.group("Place Scene is a wait with two ends", g -> g.check("titled Place Scene", ctx -> {
                    String title = node(ctx, PLACE_SCENE).getTitle().getString();
                    ctx.log("title '" + title + "'");
                    return "Place Scene".equals(title);
                })
                .check("Then, On Placed and On Failed, and the placement", ctx -> {
                    List<String> outputs = outputs(node(ctx, PLACE_SCENE));
                    ctx.log("outputs " + outputs);
                    return outputs.containsAll(List.of(MemberNodes.NEXT, "onPlaced", "onFailed", "placement"));
                })
                .check(
                        "taking the scene, where, how it is turned and mirrored, its blocks, its entities, whether to "
                                + "clear and whether to keep its record",
                        ctx -> {
                            List<String> inputs = inputs(node(ctx, PLACE_SCENE));
                            ctx.log("inputs " + inputs);
                            return inputs.equals(List.of(
                                    MemberNodes.TRIGGER,
                                    "scene",
                                    "location",
                                    "rotation",
                                    "mirror",
                                    "blocks",
                                    "entities",
                                    "clearEntities",
                                    "keepRecord"));
                        })
                .check("its entities on and its record kept unless turned off, nothing cleared unless asked", ctx -> {
                    Object entities = constant(node(ctx, PLACE_SCENE), "entities");
                    Object keepRecord = constant(node(ctx, PLACE_SCENE), "keepRecord");
                    Object clearEntities = constant(node(ctx, PLACE_SCENE), "clearEntities");
                    ctx.log("entities " + entities + ", keepRecord " + keepRecord + ", clearEntities " + clearEntities);
                    return Boolean.TRUE.equals(entities)
                            && Boolean.TRUE.equals(keepRecord)
                            && Boolean.FALSE.equals(clearEntities);
                }));

        s.group("a scene is picked, not spelled", g -> g.check("Scene is a search offering the saved scenes", ctx -> {
                    SearchComponentConfigurator<String> scenes = searchOffering(ctx, SCENE.toString());
                    ctx.require("a search offering the saved scene", scenes != null);
                    List<String> found = new ArrayList<>();
                    scenes.search("uitest_scene_script", found::add);
                    ctx.log("'uitest_scene_script' finds " + found);
                    return found.equals(List.of(SCENE.toString()));
                })
                .screenshot("99_scene_script_nodes"));
        s.step(
                "pick the scene",
                ctx -> searchOffering(ctx, SCENE.toString()).searchComponent.setSelected(SCENE.toString(), true));
        s.waitUntil("it is written to the pin", ctx -> {
            Object picked = constant(node(ctx, PLACE_SCENE), "scene");
            ctx.log("scene " + picked);
            return SCENE.toString().equals(picked);
        });

        s.check("Get Scene Anchor takes the placement Place Scene hands over, by a wire", ctx -> {
            PortModel from = node(ctx, PLACE_SCENE).getOutputsById().get("placement");
            PortModel into = node(ctx, GET_SCENE_ANCHOR).getInputsById().get("placement");
            ctx.require("both pins there", from != null && into != null);
            ctx.log("from " + from.getDataTypeHandle() + " into " + into.getDataTypeHandle());
            return scriptView(ctx).getCurrentView().getGraph().graphModel.isCompatiblePort(from, into);
        });
        s.check("Get Scene Anchor hands out where, which way, its tags and whether it was found", ctx -> {
            List<String> outputs = outputs(node(ctx, GET_SCENE_ANCHOR));
            ctx.log("outputs " + outputs);
            return outputs.containsAll(List.of("location", "rotation", "tags", "found"));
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
        s.teardown("and the scene", ctx -> {
            try {
                Files.deleteIfExists(SceneLoader.fileFor(SCENE).toPath());
            } catch (IOException e) {
                ctx.log("the scene was left behind: " + e);
            }
        });
    }

    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addFunction(model, PlaceSceneTask.class, PLACE_SCENE, new Vector2f(0, 0));
        GraphAuthoring.addFunction(model, ScenePlacementLibrary.class, GET_SCENE_ANCHOR, new Vector2f(500, 0));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The search whose candidates hold {@code candidate}. */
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

    /** The script member called {@code name} on the canvas. */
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
