package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.browser.FileOps;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.DialogSizeStore;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventDispatcher;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.io.File;
import java.util.List;

/**
 * <b>A mesh dragged out of the asset browser onto a renderer's mesh row</b>, from a folder the author made
 * there and imported a model into.
 *
 * <p>What a user reported: the drop did nothing until they left the folder and came back, and nothing at all
 * once the folder's provider was deleted. A mesh drags as its value and the row looks its path up by that
 * value, while the browser had read it through a provider of its own that no lookup could see into — so the
 * row stored nothing (it cleared what it had). The same drag is made here with no provider on the folder, after
 * an import lists the folder in the panels while it is on show, and after that provider is deleted again.
 *
 * <p>Then the library dialog the row opens: it comes back at the size it was last resized to, and a size the
 * screen cannot hold is fitted to it.
 */
@LDLRegisterClient(name = "es_asset_browser_drag", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AssetBrowserDragScenario implements UIScenario {

    private static final File FOLDER = new File(LDLib2.getAssetsDir(), "uitest_browser_drag");
    private static final String SELECTOR = "resource_selector";

    private static final String MODEL = "model";
    private static final String RENDERER = "renderer";
    private static final String STORED_SIZE = "stored_size";
    private static final String RESIZED = "resized";
    private static final String DELETED = "deleted";
    private static final String OPENED = "opened";
    private static final String OWN = "own";
    private static final String KNOWN_AWAY = "known_away";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "resource", "import").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("start without the folder, and the selector at a known size", ctx -> {
            cleanUp();
            Vector2f stored = DialogSizeStore.get(SELECTOR);
            // windowMode's own default when nothing is remembered
            ctx.put(STORED_SIZE, stored == null ? new Vector2f(200, 150) : stored);
            // a shard's library is seeded from the author's client, remembered size included
            DialogSizeStore.put(SELECTOR, 200, 150);
        });
        s.step("write a model file", ctx -> ctx.put(MODEL, ModelImportScenario.writeFixture()));
        s.step("put a mesh renderer with no mesh in the prefab, and select it", ctx -> {
            var editor = EsUiTest.editor(ctx);
            ESObject object = new ESObject("DragTarget");
            MeshRendererComponent renderer = new MeshRendererComponent();
            object.addComponent(renderer);
            editor.prefabRoot().addChild(object);
            ctx.put(RENDERER, renderer);
            editor.onObjectSelected(object);
        }).settleMs(600);
        // a new component's group opens folded; the name on its header bar opens it
        EsUiTest.clickPoint(s, "unfold the mesh renderer in the Inspector", ctx -> {
            var icons = EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx).rootWindow,
                    "es_component_icon_" + renderer(ctx).type());
            ctx.require("the Inspector has a mesh renderer header", icons.size() == 1);
            UIElement icon = icons.get(0);
            return new float[]{icon.getPositionX() + icon.getSizeWidth() + 30f,
                    icon.getPositionY() + icon.getSizeHeight() / 2f};
        });
        s.waitUntil("the mesh row is on screen", ctx -> meshPick(ctx) != null);

        // ---- 1. the user's gesture: a new folder, a model dropped on it, imported as a mesh
        s.step("show a new folder in the asset browser", ctx -> {
            ctx.require("the folder was made", FOLDER.mkdirs());
            var editor = EsUiTest.editor(ctx);
            editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
            browser(ctx).openDirectory(FOLDER);
        }).waitUntil("the folder is on show", ctx -> FOLDER.equals(browser(ctx).getCurrentDirectory()));
        importAsMesh(s, "import the model into it");
        s.check("it asks whether to list the folder in the panels, and says no until told", ctx ->
                        ctx.exists("#es_import_list_folder") && !listFolder(ctx).toggle.isOn());
        EsUiTest.clickPoint(s, "import", EsUiTest.at("#es_import_confirm"));
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("the mesh is written in the folder, and no panel lists the folder", ctx ->
                        meshFile(ModelImportScenario.HAND).isFile() && registered() == null)
                .step("close the report", ctx -> ctx.el("#es_import_report").as(Dialog.class).close());
        s.waitUntil("the grid lists the mesh, read through a provider of the browser's own", ctx ->
                browserCell(ctx, ModelImportScenario.HAND) != null && browsedThrough(ctx) != null);
        dragMeshOntoRow(s, "drag the mesh out of the browser onto the mesh row", ModelImportScenario.HAND);
        s.waitUntil("the renderer names it by its path", ctx -> meshRef(ModelImportScenario.HAND)
                .equals(renderer(ctx).meshName()));

        // ---- the browser taken off screen and put back, as floating its view or closing the editor does: the
        // library forgets what its own provider read only while it is away, and it keeps its behaviors
        s.step("take the browser off screen, and put it back", ctx -> {
            AssetBrowser browser = browser(ctx);
            ctx.put(OWN, browsedThrough(ctx));
            UIElement parent = browser.getParent();
            int at = parent.getChildren().indexOf(browser);
            browser.removeSelf();
            ctx.put(KNOWN_AWAY, resolves(ctx.get(OWN)));
            parent.addChildAt(browser, at);
        }).check("while it was away, the library did not know its own provider", ctx -> !ctx.<Boolean>get(KNOWN_AWAY))
                .check("back, it does again, and the browser still reads through that provider", ctx ->
                        resolves(ctx.get(OWN)) && browsedThrough(ctx) == ctx.get(OWN));

        // ---- 2. imported again with the folder listed, while it is on show: the browser runs over that
        // provider from then on, without leaving the folder
        s.step("clear the row", ctx -> renderer(ctx).setMeshName(""))
                .waitUntil("the row is empty", ctx -> renderer(ctx).meshName().isEmpty());
        importAsMesh(s, "import the model again");
        s.step("tick 'List in resource panels' :scroll to it", ctx -> EsUiTest.scrollToShow(listFolder(ctx).toggle));
        s.frames(2);
        EsUiTest.clickPoint(s, "tick 'List in resource panels'", ctx -> {
            var bounds = ElementBounds.of(listFolder(ctx).toggle.toggleButton);
            return new float[]{bounds.centerX(), bounds.centerY()};
        });
        s.waitUntil("it is ticked", ctx -> listFolder(ctx).toggle.isOn());
        EsUiTest.clickPoint(s, "import", EsUiTest.at("#es_import_confirm"));
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("the mesh panel lists the folder now", ctx -> registered() != null)
                .step("close the report", ctx -> ctx.el("#es_import_report").as(Dialog.class).close());
        s.waitUntil("the browser reads the folder's meshes through that provider, not one of its own beside it",
                ctx -> registered() != null && browsedThrough(ctx) == registered());
        dragMeshOntoRow(s, "drag the mesh onto the row again", ModelImportScenario.HAND);
        s.waitUntil("the renderer names it", ctx -> meshRef(ModelImportScenario.HAND).equals(renderer(ctx).meshName()));

        // ---- 3. the provider deleted, the way the panel's delete does it
        s.step("clear the row, and delete the folder's provider", ctx -> {
            renderer(ctx).setMeshName("");
            ctx.put(DELETED, registered());
            MeshResource.INSTANCE.getResourceInstance().removeCustomProvider(registered());
        }).waitUntil("no panel lists the folder", ctx -> registered() == null)
                .waitUntil("and the browser has let the deleted provider go", ctx -> browsedThrough(ctx) != null
                        && browsedThrough(ctx) != ctx.get(DELETED) && browserCell(ctx, ModelImportScenario.HAND) != null);
        dragMeshOntoRow(s, "drag the mesh onto the row once more", ModelImportScenario.HAND);
        s.waitUntil("the renderer names it all the same", ctx ->
                meshRef(ModelImportScenario.HAND).equals(renderer(ctx).meshName()));

        // ---- 4. the library dialog keeps the size it was resized to
        openSelector(s, "open the mesh row's library dialog");
        s.step("note the size it opened at", ctx -> ctx.put(OPENED, sizeOf(selector(ctx))));
        EsUiTest.drag(s, "resize it by its bottom right corner", ctx -> {
            var bounds = ElementBounds.of(selector(ctx).overlay);
            return new float[]{bounds.right() - 1, bounds.bottom() - 1};
        }, ctx -> {
            var bounds = ElementBounds.of(selector(ctx).overlay);
            return new float[]{bounds.right() + 40, bounds.bottom() + 30};
        });
        s.settleMs(200).step("note its size", ctx -> {
            ctx.put(RESIZED, sizeOf(selector(ctx)));
            ctx.log("opened at " + ctx.get(OPENED) + ", resized to " + ctx.get(RESIZED));
        }).check("it grew", ctx -> {
            Vector2f opened = ctx.get(OPENED);
            Vector2f resized = ctx.get(RESIZED);
            return resized.x > opened.x + 20 && resized.y > opened.y + 15;
        });
        EsUiTest.clickPoint(s, "cancel", EsUiTest.at(".__cancel-button__"));
        s.waitUntil("it closed", ctx -> selector(ctx) == null)
                .check("and the size is remembered", ctx -> near(DialogSizeStore.get(SELECTOR), ctx.get(RESIZED)));
        openSelector(s, "open it again");
        s.check("it opens at that size", ctx -> near(sizeOf(selector(ctx)), ctx.get(RESIZED)))
                .step("close it", ctx -> selector(ctx).close());
        s.step("remember a size bigger than the screen", ctx -> DialogSizeStore.put(SELECTOR, 5000, 5000));
        openSelector(s, "open it once more");
        s.check("it is fitted to the screen", ctx -> {
            var bounds = ElementBounds.of(selector(ctx).overlay);
            var ui = ctx.requireUI();
            ctx.log("dialog " + bounds + " on a screen " + ui.getScreenWidth() + "x" + ui.getScreenHeight());
            return bounds.x() >= 0 && bounds.y() >= 0 && bounds.width() > 50 && bounds.height() > 50
                    && bounds.right() <= ui.getScreenWidth() + 0.5f && bounds.bottom() <= ui.getScreenHeight() + 0.5f;
        }).step("close it", ctx -> selector(ctx).close());

        s.teardown("remove the folder and the model file, and put the remembered size back", ctx -> {
            cleanUp();
            File model = ctx.get(MODEL);
            if (model != null) {
                FileOps.deleteRecursively(model.getParentFile());
            }
            Vector2f stored = ctx.get(STORED_SIZE);
            if (stored != null) {
                DialogSizeStore.put(SELECTOR, stored.x, stored.y);
            }
        });
    }

    // ------------------------------------------------------------------ gestures

    /** The model file dropped on the browser from outside the game, then "Import as Mesh" from its menu. */
    private static void importAsMesh(ScenarioBuilder s, String label) {
        s.step(label + " :drop the file", ctx -> {
            AssetBrowser browser = browser(ctx);
            UIEvent event = UIEvent.create(UIEvents.FILE_DROP);
            event.droppedFiles = List.of((File) ctx.get(MODEL));
            event.target = browser;
            event.x = browser.getPositionX() + browser.getSizeWidth() / 2f;
            event.y = browser.getPositionY() + browser.getSizeHeight() / 2f;
            UIEventDispatcher.dispatchEvent(event);
        });
        EsUiTest.clickMenuLeaf(s, label + " :as a mesh", "Import as Mesh");
        s.waitUntil(label + " :the import dialog opened", ctx -> ctx.exists("#es_import_dialog"));
    }

    /**
     * ⚠️ Pressed on a cell the grid then rebuilds, a drag never starts. The grid used to rebuild once more after
     * an import, for the folder change its poll had not seen yet, however it had been rebuilt meanwhile (LDLib2
     * {@code AssetBrowser.rebuildGrid} takes the folder's stamp now) — a drag made right after one was lost, so
     * this deliberately does not wait for the grid to settle.
     */
    private static void dragMeshOntoRow(ScenarioBuilder s, String label, String name) {
        EsUiTest.drag(s, label, ctx -> {
            UIElement cell = browserCell(ctx, name);
            ctx.require("the grid shows " + name, cell != null);
            var bounds = ElementBounds.of(cell);
            return new float[]{bounds.centerX(), bounds.centerY()};
        }, ctx -> {
            UIElement pick = meshPick(ctx);
            ctx.require("the mesh row is on screen", pick != null);
            var bounds = ElementBounds.of(pick);
            return new float[]{bounds.centerX(), bounds.centerY()};
        });
    }

    private static void openSelector(ScenarioBuilder s, String label) {
        EsUiTest.clickPoint(s, label, ctx -> {
            UIElement pick = meshPick(ctx);
            ctx.require("the mesh row is on screen", pick != null);
            var bounds = ElementBounds.of(pick);
            return new float[]{bounds.centerX(), bounds.centerY()};
        });
        s.waitUntil(label + " :it is there", ctx -> selector(ctx) != null).settleMs(200);
    }

    // ------------------------------------------------------------------ what is looked at

    private static MeshRendererComponent renderer(TestContext ctx) {
        return ctx.get(RENDERER);
    }

    private static AssetBrowser browser(TestContext ctx) {
        return EsUiTest.editor(ctx).resourceView.getAssetBrowser();
    }

    private static BooleanConfigurator listFolder(TestContext ctx) {
        return ctx.el("#es_import_list_folder").as(BooleanConfigurator.class);
    }

    /** The mesh row's picker box: the renderer's first asset row, the material rows following it. */
    @Nullable
    private static UIElement meshPick(TestContext ctx) {
        for (UIElement pick : EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx).rootWindow, "es_asset_pick")) {
            if (pick.isDisplayed() && pick.getSizeWidth() > 0 && pick.getSizeHeight() > 0) {
                return pick;
            }
        }
        return null;
    }

    /** The asset browser's cell for the resource called {@code name}, or null while it is not in the grid. */
    @Nullable
    private static UIElement browserCell(TestContext ctx, String name) {
        for (var ref : ctx.query().select(".__asset-browser_entry__").list()) {
            if (ref.element().isDisplayed() && EsUiTest.textOf(ref.element()).equals(name)) {
                return ref.element();
            }
        }
        return null;
    }

    @Nullable
    private static Dialog selector(TestContext ctx) {
        var dialogs = ctx.query().type(Dialog.class).list();
        return dialogs.isEmpty() ? null : (Dialog) dialogs.get(0).element();
    }

    @Nullable
    private static FileResourceProvider<Mesh> registered() {
        return ResourceFolders.find(MeshResource.INSTANCE, FOLDER);
    }

    /** The provider the browser's mesh behavior — a hidden container of the browser's — reads the folder through. */
    @Nullable
    private static IResourceProvider<?> browsedThrough(TestContext ctx) {
        for (UIElement child : browser(ctx).getChildren()) {
            if (child instanceof ResourceProviderContainer<?> container
                    && container.resourceProvider.getResourceInstance() == MeshResource.INSTANCE.getResourceInstance()) {
                return container.resourceProvider;
            }
        }
        return null;
    }

    /** Whether the library maps the mesh {@code provider} read back to its path — what a drop onto a row asks. */
    private static boolean resolves(IResourceProvider<?> provider) {
        var path = new FilePath(meshFile(ModelImportScenario.HAND));
        return provider.getResource(path) instanceof Mesh mesh
                && path.equals(MeshResource.INSTANCE.getResourceInstance().findResourcePath(mesh));
    }

    private static File meshFile(String name) {
        return new File(FOLDER, name + ImportedKind.MESH.extension());
    }

    private static String meshRef(String name) {
        return new FilePath(meshFile(name)).getPathWithType();
    }

    @Nullable
    private static Vector2f sizeOf(@Nullable Dialog dialog) {
        return dialog == null ? null : new Vector2f(dialog.overlay.getSizeWidth(), dialog.overlay.getSizeHeight());
    }

    private static boolean near(@Nullable Vector2f a, @Nullable Vector2f b) {
        return a != null && b != null && Math.abs(a.x - b.x) <= 1 && Math.abs(a.y - b.y) <= 1;
    }

    private static void cleanUp() {
        var provider = registered();
        if (provider != null) {
            MeshResource.INSTANCE.getResourceInstance().removeCustomProvider(provider);
        }
        if (FOLDER.exists() && !FileOps.deleteRecursively(FOLDER)) {
            throw new IllegalStateException("cannot remove " + FOLDER);
        }
    }
}
