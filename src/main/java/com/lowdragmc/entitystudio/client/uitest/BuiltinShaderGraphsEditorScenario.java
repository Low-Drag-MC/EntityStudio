package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.shadergraph.BuiltinShaderGraphs;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphContainer;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialPreviewShapes;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The shipped shader graphs in the editor</b> (doc 77 §8.9): listed in the graphs' registered folder by their names,
 * opened read-only with Create Editable Copy beside, and a material made on one from the panel's menu, drawn in its
 * tab's preview on the shape picked, following its rows as they are edited, and let go when the tab closes.
 */
@LDLRegisterClient(
        name = "es_builtin_shader_graphs_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BuiltinShaderGraphsEditorScenario implements UIScenario {

    private static final String COPY = "bsg_rim_light_copy";
    private static final String GRAPHS_BEFORE = "es.builtin_graphs_editor.graphs_before";
    private static final String MATERIALS_BEFORE = "es.builtin_graphs_editor.materials_before";
    private static final String SHAPE = "es.builtin_graphs_editor.shape";
    private static final String TAB = "es.builtin_graphs_editor.tab";
    private static final String TREE = "es.builtin_graphs_editor.tree";
    private static final String SPHERE = "es.builtin_graphs_editor.sphere";
    private static final String NOTHING = "es.builtin_graphs_editor.nothing";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.teardown("the preview's shape as it was", ctx -> {
            MaterialPreviewShapes shape = ctx.get(SHAPE);
            if (shape != null) {
                MaterialPreviewShapes.set(shape);
            }
        });
        s.teardown("the copy and the material this made deleted", ctx -> {
            removeNew(ESShaderGraphResource.INSTANCE, ctx.get(GRAPHS_BEFORE));
            removeNew(MaterialResource.INSTANCE, ctx.get(MATERIALS_BEFORE));
        });
        s.step("what the libraries hold before", ctx -> {
            ctx.put(GRAPHS_BEFORE, names(ESShaderGraphResource.INSTANCE));
            ctx.put(MATERIALS_BEFORE, names(MaterialResource.INSTANCE));
            ctx.put(SHAPE, MaterialPreviewShapes.current());
        });

        // the folder is made at client setup, before the graphs are registered: shown, the panel lists them
        s.step("show the graphs' registered folder in the Resources panel", BuiltinShaderGraphsEditorScenario::panel);
        s.timeoutMs(5_000)
                .waitUntil("it lists every built-in graph", ctx -> {
                    var folder = folder(ctx);
                    return BuiltinShaderGraphs.all().keySet().stream()
                            .allMatch(id -> folder.hasResource(folder.createSubPath(id)));
                })
                .check("each by its name", ctx -> {
                    var folder = folder(ctx);
                    var names = RegisteredFolders.names(folder, path -> "");
                    List<String> wrong = new ArrayList<>();
                    for (String id : BuiltinShaderGraphs.all().keySet()) {
                        String name = Component.translatable("es.registered." + id.replace(':', '.'))
                                .getString();
                        String shown = names.apply(folder.createSubPath(id));
                        if (!shown.equals(name) || name.equals(id)) {
                            wrong.add(id + " as " + shown);
                        }
                    }
                    ctx.log("wrong " + wrong);
                    return wrong.isEmpty();
                });

        // ---- opened read-only, and copied ----
        s.step("double-click Rim Light in it", ctx -> panel(ctx).editResource(rimLight(ctx)));
        s.timeoutMs(10_000)
                .waitUntil(
                        "a graph tab opens on it",
                        ctx -> graphTab(ctx, tab -> rimLight(ctx).equals(tab.getRootPath())) != null)
                .check("read only, titled by its name, a copy offered", ctx -> {
                    GraphEditorView tab = graphTab(ctx, view -> rimLight(ctx).equals(view.getRootPath()));
                    String title = EsUiTest.tabText(ctx, tab);
                    ctx.log("title " + title + ", read only " + tab.isReadOnly());
                    return tab.isReadOnly()
                            && title.contains(Component.translatable("es.registered.es.rim_light")
                                    .getString())
                            && ctx.el("#" + ESShaderGraphContainer.MAKE_COPY_ID)
                                    .element()
                                    .isDisplayed();
                })
                .settleMs(400)
                .screenshot("builtin_graph_read_only");
        EsUiTest.clickPoint(s, "Create Editable Copy", EsUiTest.at("#" + ESShaderGraphContainer.MAKE_COPY_ID));
        s.timeoutMs(3_000)
                .waitUntil(
                        "asked where the copy goes",
                        ctx -> ctx.query(".__copy-name-field__").count() == 1)
                .step("name it", ctx -> ((TextField)
                                ctx.query(".__copy-name-field__").nth(0).one().element())
                        .setText(COPY, true));
        EsUiTest.clickPoint(s, "confirm", EsUiTest.at(".__confirm-button__"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the copy opened in a tab that takes edits",
                        ctx -> graphTab(
                                        ctx,
                                        tab -> !tab.isReadOnly()
                                                && tab.getRootPath() != null
                                                && tab.getRootPath().getPath().contains(COPY))
                                != null)
                .check("the copy offers no copy of itself", ctx -> {
                    GraphEditorView copy = graphTab(ctx, tab -> !tab.isReadOnly());
                    return ctx.query("#" + ESShaderGraphContainer.MAKE_COPY_ID).list().stream()
                            .noneMatch(handle -> handle.element().isDisplayed() && isUnder(handle.element(), copy));
                })
                .step("close both graph tabs", ctx -> {
                    for (GraphEditorView tab : graphTabs(ctx)) {
                        tab.removeSelf();
                    }
                });

        // ---- Create Material, from the panel's menu ----
        s.step("Create Material on Rim Light, from the panel's right-click menu", ctx -> {
            var panel = panel(ctx);
            panel.selectResource(rimLight(ctx));
            Runnable create = entry(
                    menuOf(panel),
                    Component.translatable("es.shader_graph.create_material").getString());
            ctx.require("the entry is there", create != null);
            create.run();
        });
        s.timeoutMs(5_000)
                .waitUntil("a material tab opens, one that takes edits", ctx -> materialTab(ctx) != null)
                .check("named after the graph, on it, in the library", ctx -> {
                    MaterialEditorView tab = materialTab(ctx);
                    ctx.log("named " + tab.working().name() + ", on "
                            + tab.working().shaderRef());
                    return tab.working().name().startsWith("rim_light")
                            && tab.working().shader().id().equals(BuiltinShaderGraphs.RIM_LIGHT)
                            && !names(MaterialResource.INSTANCE).equals(ctx.get(MATERIALS_BEFORE));
                })
                .check(
                        "its rows are the graph's parameters",
                        ctx -> materialTab(ctx).working().shader().params().stream()
                                .map(MaterialParam::name)
                                .toList()
                                .equals(List.of("BaseColor", "Tint", "RimColor", "RimPower")))
                .step("on the sphere", ctx -> MaterialPreviewShapes.set(MaterialPreviewShapes.SPHERE))
                .timeoutMs(5_000)
                .waitUntil("the preview draws it on the sphere", ctx -> {
                    MaterialEditorView tab = materialTab(ctx);
                    return tab.renderer().mesh() != null
                            && MaterialPreviewShapes.SPHERE
                                    .ref()
                                    .equals(tab.renderer().meshName())
                            && tab.shown() != null;
                })
                .settleMs(600)
                .step("photograph the preview", ctx -> ctx.put(SPHERE, preview(ctx)))
                .step("hide the sphere", ctx -> materialTab(ctx).renderer().setEnabled(false))
                .settleMs(300)
                .step("photograph the preview without it", ctx -> ctx.put(NOTHING, preview(ctx)))
                .step("show it again", ctx -> materialTab(ctx).renderer().setEnabled(true))
                .check("the sphere was drawn", ctx -> {
                    int drawn = EsUiTest.pixelsDiffering(ctx.get(SPHERE), ctx.get(NOTHING), 24);
                    ctx.log("drawn " + drawn);
                    return drawn > 800;
                })
                .screenshot("builtin_graph_material_preview");

        // ---- the shape, from the preview's menu ----
        EsUiTest.clickPoint(s, "open Shape", EsUiTest.at("#" + MaterialEditorView.SHAPE_ID));
        s.settleMs(200);
        EsUiTest.clickMenuLeafExactly(
                s,
                "pick Cube",
                Component.translatable("es.material_preview.shape.cube").getString());
        s.settleMs(400)
                .check(
                        "kept as the editor's setting",
                        ctx -> MaterialPreviewShapes.current() == MaterialPreviewShapes.CUBE)
                .check("and drawn on the cube", ctx -> MaterialPreviewShapes.CUBE
                        .ref()
                        .equals(materialTab(ctx).renderer().meshName()))
                .check("which looks otherwise", ctx -> {
                    int changed = EsUiTest.pixelsDiffering(ctx.get(SPHERE), preview(ctx), 24);
                    ctx.log("changed " + changed);
                    return changed > 300;
                })
                .screenshot("builtin_graph_material_cube");
        EsUiTest.clickPoint(s, "close the menu", ctx -> {
            ElementBounds bounds = ElementBounds.of(materialTab(ctx).viewport());
            return new float[] {bounds.x() + bounds.width() * 0.5f, bounds.y() + bounds.height() * 0.9f};
        });

        // ---- an edit reaches the preview ----
        s.step("Rim Power 8", ctx -> {
            NumberConfigurator row = row(
                    ctx, Component.translatable("es.material.param.RimPower").getString());
            ctx.require("the Rim Power row", row != null);
            row.textField.setText("8", true);
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "the preview draws the edit, unsaved",
                        ctx -> materialTab(ctx).shown() instanceof MaterialData shown
                                && shown.param("RimPower") != null
                                && shown.param("RimPower").asFloat() == 8f)
                .check("and the tab knows it is unsaved", ctx -> materialTab(ctx)
                        .isDirty());
        EsUiTest.clickPoint(s, "Save", EsUiTest.at("#es_input_save"));
        s.timeoutMs(3_000).waitUntil("saved", ctx -> !materialTab(ctx).isDirty());

        // ---- closed by its tab's close button ----
        s.step("remember the tab and its preview", ctx -> {
            ctx.put(TAB, materialTab(ctx));
            ctx.put(TREE, materialTab(ctx).renderer().owner().tree());
        });
        EsUiTest.clickPoint(s, "close the tab", ctx -> {
            View tab = ctx.get(TAB);
            var header =
                    tab.getViewContainer().tabView.getTabContents().inverse().get(tab);
            ctx.require("the tab has a header", header != null);
            var close = EsUiTest.descendantsOfType(header, Button.class);
            ctx.require("with a close button", !close.isEmpty());
            ElementBounds bounds = ElementBounds.of(close.getFirst());
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.timeoutMs(3_000)
                .waitUntil("closed", ctx -> materialTab(ctx) == null)
                .check("its preview let go", ctx -> ctx.<PrefabInstance>get(TREE)
                        .isDestroyed());
    }

    // ---- where things are

    @SuppressWarnings("unchecked")
    private static RegisteredFolders.Folder<CompoundTag> folder(TestContext ctx) {
        for (var providers : ESShaderGraphResource.INSTANCE
                .getResourceInstance()
                .getBuiltinProviders()
                .values()) {
            for (IResourceProvider<CompoundTag> provider : providers) {
                if (provider instanceof RegisteredFolders.Folder<?> folder) {
                    return (RegisteredFolders.Folder<CompoundTag>) folder;
                }
            }
        }
        ctx.require("the graphs have a registered folder", false);
        throw new IllegalStateException();
    }

    private static IResourcePath rimLight(TestContext ctx) {
        return folder(ctx).createSubPath(BuiltinShaderGraphs.RIM_LIGHT);
    }

    /** The Resources panel's page of the registered folder, brought to the front. */
    private static ResourceProviderContainer<?> panel(TestContext ctx) {
        var folder = folder(ctx);
        ctx.require(
                "the panel shows the graphs' registered folder",
                EsUiTest.openResourceType(ctx, ESShaderGraphResource.INSTANCE, folder));
        var panel = EsUiTest.providerContainer(ctx, ESShaderGraphResource.INSTANCE, folder);
        ctx.require("its page is on screen", panel != null);
        return panel;
    }

    private static List<GraphEditorView> graphTabs(TestContext ctx) {
        List<GraphEditorView> tabs = new ArrayList<>();
        for (var handle : ctx.query().type(GraphEditorView.class).list()) {
            if (handle.element() instanceof GraphEditorView tab) {
                tabs.add(tab);
            }
        }
        return tabs;
    }

    @Nullable
    private static GraphEditorView graphTab(TestContext ctx, Predicate<GraphEditorView> which) {
        for (GraphEditorView tab : graphTabs(ctx)) {
            if (which.test(tab)) {
                return tab;
            }
        }
        return null;
    }

    @Nullable
    private static MaterialEditorView materialTab(TestContext ctx) {
        for (var handle : ctx.query().type(MaterialEditorView.class).list()) {
            if (handle.element() instanceof MaterialEditorView tab && tab.isWritable()) {
                return tab;
            }
        }
        return null;
    }

    private static boolean isUnder(UIElement element, @Nullable View view) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at == view) {
                return true;
            }
        }
        return false;
    }

    private static int[] preview(TestContext ctx) {
        return EsUiTest.pixelSnapshot(materialTab(ctx).viewport().sceneEditor.scene);
    }

    /** The number row whose label reads {@code label}, in the material tab. */
    @Nullable
    private static NumberConfigurator row(TestContext ctx, String label) {
        for (NumberConfigurator row : EsUiTest.descendantsOfType(materialTab(ctx), NumberConfigurator.class)) {
            if (EsUiTest.textOf(row).startsWith(label)) {
                return row;
            }
        }
        return null;
    }

    /** What the panel's own menu adds, as a right-click puts it after the toolkit's entries. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TreeBuilder.Menu menuOf(ResourceProviderContainer container) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        if (container.getOnMenu() != null) {
            container.getOnMenu().accept(container, menu);
        }
        return menu;
    }

    @Nullable
    private static Runnable entry(TreeBuilder.Menu menu, String name) {
        for (var node : menu.build().getChildren()) {
            if (TreeBuilder.Menu.getName(node.getKey()).getString().equals(name)) {
                return node.getContent();
            }
        }
        return null;
    }

    // ---- what the libraries hold

    private static <T> Set<String> names(Resource<T> resource) {
        Set<String> names = new HashSet<>();
        for (var provider : resource.getResourceInstance().listWritableProviders()) {
            for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
                if (entry.provider() == provider) {
                    names.add(provider.getName() + "/" + entry.getResourceName());
                }
            }
        }
        return names;
    }

    /** What is in the writable libraries now and was not before. */
    private static <T> void removeNew(Resource<T> resource, @Nullable Set<String> before) {
        if (before == null) {
            return;
        }
        for (var provider : resource.getResourceInstance().listWritableProviders()) {
            for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
                if (entry.provider() == provider
                        && !before.contains(provider.getName() + "/" + entry.getResourceName())) {
                    provider.removeResource(entry.path());
                }
            }
        }
    }
}
