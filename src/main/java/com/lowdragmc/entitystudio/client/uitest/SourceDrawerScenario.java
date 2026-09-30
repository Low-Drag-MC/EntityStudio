package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The source model panel's expandable sub-resources — the layout nothing else covers — and what a
 * sub-resource does once it is on screen: dragged onto a row, opened, and found again from the row.
 *
 * <p>Clicks are synthesized at coordinates rather than through {@code #id} selectors, because a
 * selector does not resolve for these cells — see {@link EsUiTest#resourceGrid}.
 *
 * <p>⚠️ <b>The drag starts with the object already in the Inspector.</b> What a user reported: pressing
 * a sub-tile emptied the Inspector (it deselected the panel's own cell, and deselecting cleared the
 * Inspector outright), so the row it was being dragged to was gone before the drag began.
 *
 * <p><b>What this does not check.</b> The expand assertion counts sub-tiles anywhere under the grid,
 * which would also pass if they were nested back inside the cell; it catches "expanding does
 * nothing", not "expanding lays them out wrong". The layout is the screenshot's job.
 */
@LDLRegisterClient(name = "es_source_drawer", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SourceDrawerScenario implements UIScenario {

    private static final String RENDERER = "renderer";
    private static final String MESH = "mesh";
    private static final String CLIP = "clip";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "resource").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        EsUiTest.selectNewMeshRenderer(s, RENDERER);

        s.settleMs(800)
                .step("show the source models",
                        ctx -> EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE))
                .settleMs(500)
                .check("the grid has the sources in it", ctx -> {
                    UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
                    int toggles = grid == null ? 0
                            : EsUiTest.descendantsWithIdPrefix(grid, "es_expand_").size();
                    ctx.log("expandable sources = " + toggles);
                    return toggles > 0;
                })
                .step("expand every source", ctx -> {
                    UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
                    List<UIElement> toggles = EsUiTest.descendantsWithIdPrefix(grid, "es_expand_");
                    for (UIElement toggle : toggles) {
                        float x = toggle.getPositionX() + toggle.getSizeWidth() / 2f;
                        float y = toggle.getPositionY() + toggle.getSizeHeight() / 2f;
                        ctx.input().mouseDown(x, y, 0);
                        ctx.input().mouseUp(x, y, 0);
                    }
                })
                .settleMs(800)
                .check("the sub-resources are in the grid now", ctx -> {
                    UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
                    int tiles = EsUiTest.descendantsWithIdPrefix(grid, "es_sub_").size();
                    ctx.log("sub-resource tiles = " + tiles);
                    return tiles > 0;
                })
                .screenshot("90_source_drawer_expanded");

        // ---- a mesh of a source, dragged onto the row of the object the Inspector shows
        s.step("pick a mesh and a clip whose tiles no other tile shares a name with", ctx -> {
            File mesh = uniqueSubResource(ctx, ImportedKind.MESH);
            File clip = uniqueSubResource(ctx, ImportedKind.ANIMATION);
            ctx.require("the library has a mesh and a clip to pick", mesh != null && clip != null);
            ctx.log("mesh " + mesh + ", clip " + clip);
            ctx.put(MESH, mesh);
            ctx.put(CLIP, clip);
        });
        s.step("scroll the mesh's tile into view", ctx -> EsUiTest.scrollToShow(subTile(ctx, MESH))).frames(2);
        EsUiTest.drag(s, "drag the mesh's tile onto the mesh row", ctx -> centre(subTile(ctx, MESH)),
                ctx -> centre(EsUiTest.firstAssetPick(ctx)));
        s.waitUntil("the renderer names the mesh in the source's cache", ctx ->
                refOf(ctx.get(MESH)).equals(renderer(ctx).meshName()))
                .screenshot("91_mesh_row_with_its_folder_button");

        // ---- the row's folder button: the mesh's file, in the Assets tab
        EsUiTest.clickPoint(s, "press the mesh row's folder button", ctx -> {
            List<UIElement> shown = new ArrayList<>();
            for (UIElement locate : EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx).rootWindow, "es_asset_locate")) {
                if (locate.isDisplayed() && locate.getSizeWidth() > 0) {
                    shown.add(locate);
                }
            }
            // the material rows' values are empty, so theirs are hidden
            ctx.require("exactly the mesh row offers one (found " + shown.size() + ")", shown.size() == 1);
            return centre(shown.get(0));
        });
        s.waitUntil("the Assets tab is on show, at the mesh's folder, with the mesh selected", ctx -> {
            var browser = EsUiTest.editor(ctx).resourceView.getAssetBrowser();
            File mesh = ctx.get(MESH);
            return browser.isDisplayed() && sameFile(mesh.getParentFile(), browser.getCurrentDirectory())
                    && sameFile(mesh, browser.getSelectedFile());
        });

        // ---- a double-click opens a part the way its own type's cache tab does: a clip, read-only
        s.step("back to the source models", ctx -> EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE))
                .settleMs(300)
                .step("scroll the clip's tile into view", ctx -> EsUiTest.scrollToShow(subTile(ctx, CLIP))).frames(2);
        EsUiTest.doubleClick(s, "double-click the clip's tile", ctx -> centre(subTile(ctx, CLIP)));
        s.waitUntil("a clip editor opened on it", ctx -> EsUiTest.clipViewFor(ctx, clipPath(ctx)) != null)
                .check("read-only, as its cache tab opens it", ctx ->
                        !EsUiTest.clipViewFor(ctx, clipPath(ctx)).state().writable);

        s.teardown("close the clip editor", ctx -> {
            if (ctx.get(CLIP) != null) {
                var view = EsUiTest.clipViewFor(ctx, clipPath(ctx));
                if (view != null && view.getViewContainer() != null) {
                    view.getViewContainer().removeView(view);
                }
            }
        });
    }

    /**
     * A cached file of {@code kind} whose sub-tile is the only one with its id — every source is expanded,
     * and two sources may well both have a part called {@code Body}.
     */
    @Nullable
    private static File uniqueSubResource(TestContext ctx, ImportedKind kind) {
        UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            SourceModel source = entry.getValue();
            File[] files = new File(SourceCache.cacheDir(source.uuid()), kind.folder)
                    .listFiles((dir, name) -> name.endsWith(kind.extension()));
            if (files == null) continue;
            for (File file : files) {
                String id = tileId(file, kind);
                long same = EsUiTest.descendantsWithIdPrefix(grid, id).stream()
                        .filter(tile -> id.equals(tile.getId())).count();
                if (same == 1) {
                    return file;
                }
            }
        }
        return null;
    }

    /** The drawer tile's id — {@code SourceModelResource.createSubResourceTile}'s rule. */
    private static String tileId(File file, ImportedKind kind) {
        String name = file.getName().substring(0, file.getName().length() - kind.extension().length());
        return "es_sub_" + name.replaceAll("[^A-Za-z0-9_]", "_");
    }

    private static UIElement subTile(TestContext ctx, String key) {
        File file = ctx.get(key);
        ImportedKind kind = MESH.equals(key) ? ImportedKind.MESH : ImportedKind.ANIMATION;
        String id = tileId(file, kind);
        UIElement grid = EsUiTest.resourceGrid(ctx, SourceModelResource.INSTANCE);
        for (UIElement tile : EsUiTest.descendantsWithIdPrefix(grid, id)) {
            if (id.equals(tile.getId())) {
                return tile;
            }
        }
        throw new IllegalStateException("no tile " + id);
    }

    private static float[] centre(@Nullable UIElement element) {
        if (element == null) {
            throw new IllegalStateException("nothing to aim at");
        }
        var bounds = ElementBounds.of(element);
        return new float[]{bounds.centerX(), bounds.centerY()};
    }

    private static MeshRendererComponent renderer(TestContext ctx) {
        return ctx.get(RENDERER);
    }

    private static String refOf(File file) {
        return new FilePath(file).getPathWithType();
    }

    private static FilePath clipPath(TestContext ctx) {
        return new FilePath((File) ctx.get(CLIP));
    }

    private static boolean sameFile(@Nullable File a, @Nullable File b) {
        return a != null && b != null
                && a.toPath().toAbsolutePath().normalize().equals(b.toPath().toAbsolutePath().normalize());
    }
}
