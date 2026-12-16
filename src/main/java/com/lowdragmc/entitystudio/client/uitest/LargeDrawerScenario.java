package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.mesh.MeshViewerView;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A source of hundreds of assets opens into a drawer that builds only the tiles in view</b> (doc 79 §6.18.4): six
 * hundred parts, one drawer a row wide in the source panel, only the tiles near the view built; a tile of it opened
 * by a double-click; scrolled to its bottom, the last tile built and the first let go; the last one picked, let go when
 * scrolled away and lit again when built again; folded back, nothing of it left, and opened again, nothing picked; the
 * same drawer in a panel shown as a list, a row each.
 */
@LDLRegisterClient(
        name = "es_large_drawer",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LargeDrawerScenario implements UIScenario {

    private static final String FILE = "es_large_drawer.gltf";
    private static final String NAME = "es_large_drawer";
    private static final String SOURCE = "es.large_drawer.source";
    private static final String ENTRIES = "es.large_drawer.entries";
    private static final String MODE = "es.large_drawer.mode";

    /** Past {@code LargeDrawer.INLINE}, and some screens' worth of rows in the panel. */
    private static final int PARTS = 600;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "import").scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the scene out of the library, and its cache", ctx -> {
            SourceModel source = ctx.get(SOURCE);
            if (source == null) {
                new File(SourceCache.sourcesDir(), FILE).delete();
                return;
            }
            var listed = entry(source);
            if (listed != null) {
                listed.provider().removeResource(listed.path());
            }
            SourceCache.remove(source);
        });
        s.teardown("the panel shown as it was", ctx -> {
            Resource.DisplayMode mode = ctx.get(MODE);
            if (mode != null) {
                SourceModelResource.INSTANCE.getResourceInstance().setDisplayMode(mode);
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("a scene of six hundred parts in the source library", ctx -> {
            File dir = SourceCache.sourcesDir();
            try {
                Files.createDirectories(dir.toPath());
                Files.writeString(new File(dir, FILE).toPath(), ManyPartsImportScenario.gltf(PARTS));
            } catch (IOException e) {
                throw new IllegalStateException("could not write the scene into " + dir, e);
            }
            SourceModel source = SourceModel.create(FILE);
            ctx.put(SOURCE, source);
            List<ImportIssue> issues = SourceCache.ensureParsed(source);
            ctx.require(
                    "imported without an error",
                    issues.stream().noneMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR));
            SourceModelResource.addToLibrary(source, NAME);
            ctx.put(ENTRIES, tileIds(source));
            ctx.log(ctx.<List<String>>get(ENTRIES).size() + " assets in its cache");
            var listed = entry(source);
            ctx.require("listed in the library", listed != null);
            ctx.require(
                    "the panel shows its tab",
                    EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE, listed.provider()));
        });
        s.timeoutMs(5_000).waitUntil("its cell built, with its arrow", ctx -> !EsUiTest.descendantsWithIdPrefix(
                        ctx.requireUI().ui.rootElement, "es_expand_" + NAME)
                .isEmpty());
        s.step("opened out", LargeDrawerScenario::toggle);
        s.timeoutMs(5_000).waitUntil("one drawer", ctx -> drawers(ctx) == 1);
        s.step("scrolled to its top", ctx -> scroll(ctx, false));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its first tiles built",
                        ctx -> tile(ctx, ctx.<List<String>>get(ENTRIES).getFirst()) != null);
        s.check("only the tiles near the view built: the first, not the last", ctx -> {
            List<String> entries = ctx.get(ENTRIES);
            ctx.log(built(ctx) + " of " + entries.size() + " tiles built");
            return built(ctx) < entries.size() && onlyNearTheView(ctx) && tile(ctx, entries.getLast()) == null;
        });
        EsUiTest.doubleClick(s, "the first tile double-clicked", ctx -> {
            var bounds =
                    ElementBounds.of(tile(ctx, ctx.<List<String>>get(ENTRIES).getFirst()));
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.timeoutMs(5_000).waitUntil("its mesh open in a viewer", ctx -> MeshViewerView.opened(firstMesh(ctx)) != null);
        EsUiTest.clickPoint(
                s,
                "the viewer closed with the × on its tab",
                ctx -> EsUiTest.closeOnTab(ctx, MeshViewerView.opened(firstMesh(ctx))));
        s.timeoutMs(5_000).waitUntil("closed", ctx -> MeshViewerView.opened(firstMesh(ctx)) == null);

        s.step("scrolled to its bottom", ctx -> scroll(ctx, true));
        s.timeoutMs(5_000).waitUntil("the last tile built in view, the first let go", ctx -> {
            List<String> entries = ctx.get(ENTRIES);
            UIElement last = tile(ctx, entries.getLast());
            return last != null && inView(ctx, last) && tile(ctx, entries.getFirst()) == null && onlyNearTheView(ctx);
        });
        s.step("the last tile clicked", ctx -> {
            var bounds =
                    ElementBounds.of(tile(ctx, ctx.<List<String>>get(ENTRIES).getLast()));
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "picked: lit",
                        ctx -> lit(tile(ctx, ctx.<List<String>>get(ENTRIES).getLast())));
        s.step("scrolled to its top", ctx -> scroll(ctx, false));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the last tile let go",
                        ctx -> tile(ctx, ctx.<List<String>>get(ENTRIES).getLast()) == null);
        s.step("and to its bottom again", ctx -> scroll(ctx, true));
        s.timeoutMs(5_000)
                .waitUntil(
                        "built again, still lit",
                        ctx -> lit(tile(ctx, ctx.<List<String>>get(ENTRIES).getLast())));

        s.step("folded back", LargeDrawerScenario::toggle);
        s.timeoutMs(5_000)
                .waitUntil("the drawer gone, and every tile of it", ctx -> drawers(ctx) == 0 && built(ctx) == 0);
        // folding lets go of what was picked in it: opened again, the tile is not lit
        s.step("opened out again", LargeDrawerScenario::toggle);
        s.timeoutMs(5_000).waitUntil("one drawer again", ctx -> drawers(ctx) == 1 && built(ctx) > 0);
        s.step("scrolled to its bottom", ctx -> scroll(ctx, true));
        s.timeoutMs(5_000).waitUntil("the last tile built, not lit", ctx -> {
            UIElement last = tile(ctx, ctx.<List<String>>get(ENTRIES).getLast());
            return last != null && inView(ctx, last) && !lit(last);
        });
        s.step("folded back again", LargeDrawerScenario::toggle);
        s.timeoutMs(5_000).waitUntil("nothing of it left", ctx -> drawers(ctx) == 0 && built(ctx) == 0);

        s.step("the panel shown as a list", ctx -> {
            ctx.put(MODE, panel(ctx).resourceProvider.getResourceInstance().getDisplayMode());
            panel(ctx).setDisplayMode(Resource.DisplayMode.LIST);
        });
        s.timeoutMs(5_000).waitUntil("its cell built again, with its arrow", ctx -> !EsUiTest.descendantsWithIdPrefix(
                        ctx.requireUI().ui.rootElement, "es_expand_" + NAME)
                .isEmpty());
        s.step("opened out as a list", LargeDrawerScenario::toggle);
        s.timeoutMs(5_000).waitUntil("one drawer", ctx -> drawers(ctx) == 1);
        s.step("scrolled to its top", ctx -> scroll(ctx, false));
        s.timeoutMs(5_000)
                .waitUntil(
                        "its first rows built",
                        ctx -> tile(ctx, ctx.<List<String>>get(ENTRIES).getFirst()) != null);
        s.check("a row each, the drawer's width, only near the view", ctx -> {
            UIElement drawer = drawer(ctx);
            for (UIElement tile : EsUiTest.descendantsWithIdPrefix(drawer, "es_sub_")) {
                if (Math.abs(tile.getPositionX() - drawer.getPositionX()) > 0.5f
                        || Math.abs(tile.getSizeWidth() - drawer.getContentWidth()) > 0.5f) {
                    ctx.log(tile.getId() + " at " + tile.getPositionX() + ", " + tile.getSizeWidth() + " wide");
                    return false;
                }
            }
            return onlyNearTheView(ctx)
                    && tile(ctx, ctx.<List<String>>get(ENTRIES).getLast()) == null;
        });
        s.step("scrolled to its bottom", ctx -> scroll(ctx, true));
        s.timeoutMs(5_000).waitUntil("the last row built in view, the first let go", ctx -> {
            List<String> entries = ctx.get(ENTRIES);
            UIElement last = tile(ctx, entries.getLast());
            return last != null && inView(ctx, last) && tile(ctx, entries.getFirst()) == null && onlyNearTheView(ctx);
        });
        s.step("folded back", LargeDrawerScenario::toggle);
        s.timeoutMs(5_000).waitUntil("nothing of it left", ctx -> drawers(ctx) == 0 && built(ctx) == 0);
    }

    /** The first tile's mesh in the cache, as its double-click opens it. */
    private static IResourcePath firstMesh(TestContext ctx) {
        SourceModel source = ctx.get(SOURCE);
        return new FilePath(SourceCache.cached(SourceCache.cacheDir(source), ImportedKind.MESH.folder, ".nbt")[0]);
    }

    /** The scene's entry in the library. */
    @Nullable
    private static ResourceInstance.ResourceEntry<SourceModel> entry(SourceModel source) {
        for (var listed : SourceModelResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            SourceModel held = listed.provider().getResource(listed.path());
            if (held != null && held.uuid().equals(source.uuid())) {
                return listed;
            }
        }
        return null;
    }

    private static ResourceProviderContainer<?> panel(TestContext ctx) {
        var listed = entry(ctx.get(SOURCE));
        ctx.require("listed in the library", listed != null);
        var panel = EsUiTest.providerContainer(ctx, SourceModelResource.INSTANCE, listed.provider());
        ctx.require("its tab's panel", panel != null);
        return panel;
    }

    /** What its arrow, or a double-click, does. */
    private static void toggle(TestContext ctx) {
        IResourcePath path = entry(ctx.get(SOURCE)).path();
        panel(ctx).editResource(path);
    }

    /**
     * Scrolled so the drawer's bottom, or top, is at the view's: whatever the library lists before or after the
     * scene.
     */
    private static void scroll(TestContext ctx, boolean toBottom) {
        var view = panel(ctx).scrollerView;
        UIElement drawer = drawer(ctx);
        float port = view.viewPort.getContentHeight();
        float range = view.getContainerHeight() - port;
        float top = drawer.getTaffyLayout().location().y;
        float target = toBottom ? top + drawer.getSizeHeight() - port : top;
        view.verticalScroller.setNormalizedValue(range <= 0 ? 0 : Mth.clamp(target, 0, range) / range, true);
    }

    private static UIElement drawer(TestContext ctx) {
        List<UIElement> found = EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_drawer_" + NAME);
        ctx.require("its drawer open", found.size() == 1);
        return found.getFirst();
    }

    /**
     * Every tile built within three rows of the view: the rows it shows, part rows at its edges and the two built past
     * either edge. Whatever the panel's tile size and height.
     */
    private static boolean onlyNearTheView(TestContext ctx) {
        UIElement view = panel(ctx).scrollerView.viewPort;
        float top = view.getContentY();
        float bottom = top + view.getContentHeight();
        for (UIElement tile : EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_sub_")) {
            float rows = 3 * tile.getSizeHeight();
            if (tile.getContentY() + tile.getSizeHeight() < top - rows || tile.getContentY() > bottom + rows) {
                ctx.log(tile.getId() + " built at " + tile.getContentY() + ", the view " + top + " to " + bottom);
                return false;
            }
        }
        return true;
    }

    /**
     * The tiles of its drawer by id, in the drawer's order: each kind in turn, a file each, as the panel lists them.
     */
    private static List<String> tileIds(SourceModel source) {
        List<String> ids = new ArrayList<>();
        File dir = SourceCache.cacheDir(source);
        for (ImportedKind kind : ImportedKind.values()) {
            for (File file : SourceCache.cached(dir, kind.folder, ".nbt")) {
                String name = file.getName();
                if (name.endsWith(kind.extension())) {
                    name = name.substring(0, name.length() - kind.extension().length());
                }
                ids.add("es_sub_" + name.replaceAll("[^A-Za-z0-9_]", "_"));
            }
        }
        return ids;
    }

    private static int drawers(TestContext ctx) {
        return EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_drawer_" + NAME)
                .size();
    }

    private static int built(TestContext ctx) {
        return EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_sub_")
                .size();
    }

    @Nullable
    private static UIElement tile(TestContext ctx, String id) {
        List<UIElement> found = EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, id);
        for (UIElement each : found) {
            if (id.equals(each.getId())) {
                return each;
            }
        }
        return null;
    }

    private static boolean inView(TestContext ctx, UIElement tile) {
        UIElement view = panel(ctx).scrollerView.viewPort;
        float top = tile.getContentY();
        return tile.isDisplayed()
                && top >= view.getContentY()
                && top + tile.getContentHeight() <= view.getContentY() + view.getContentHeight() + 0.5f;
    }

    private static boolean lit(@Nullable UIElement tile) {
        return tile != null && tile.getStyle().overlayTexture() != IGuiTexture.EMPTY;
    }
}
