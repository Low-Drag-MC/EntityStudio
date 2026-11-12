package com.lowdragmc.entitystudio.gui.editor.combo;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Combo graphs are made and opened here</b>: {@code +} in the panel makes an empty one, a double-click opens it in its own
 * tab ({@link ComboGraphEditorView}), Save writes the tab's copy back, and a graph is dragged onto an ability's
 * <i>Combo Graph</i> row like any asset.
 *
 * <p>{@code CurveAssetContainer}'s shape, for the reasons its javadoc gives: a detached copy in the tab, one open editor per
 * asset, a read-only asset opening to be read with <i>Create Editable Copy</i>, a rename carrying the tab with it.
 */
public class ComboGraphContainer extends ResourceProviderContainer<ComboGraph> {

    /** Open editors by the asset they edit — static, so an asset is never opened twice, whichever panel opened it. */
    private static final Map<UUID, Tuple<IResourcePath, ComboGraphEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public ComboGraphContainer(IResourceProvider<ComboGraph> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(ComboGraph::new);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.COMBO_GRAPH_BG)));
        // ⚠️ canOpen, not canEdit: a read-only graph is looked at even though it cannot be saved
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /** Opens the graph in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        ComboGraph asset = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("combo graph editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        boolean writable = resourceProvider.canEdit(path);
        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        ComboGraphEditorView view = new ComboGraphEditorView(
                ComboGraphResource.copyOf(asset),
                writable,
                saved -> save(pathOf(uuid, pathCache), saved),
                () -> copyResource(pathOf(uuid, pathCache)));
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPEN_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPEN_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    /** The tab's graph, copied again, put under the path it was opened at; false when that did not happen. */
    private boolean save(IResourcePath path, ComboGraph edited) {
        if (!resourceProvider.hasResource(path) || !resourceProvider.canEdit(path)) {
            return false;
        }
        if (!resourceProvider.addResource(path, ComboGraphResource.copyOf(edited))) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    /** A rename — and its undo and redo — carries the open tab with it: its title and where its Save writes. */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
    }

    private static IResourcePath pathOf(UUID uuid, AtomicReference<IResourcePath> pathCache) {
        var opened = OPEN_VIEWS.get(uuid);
        return opened == null ? pathCache.get() : opened.getA();
    }

    private static void bringToFront(ComboGraphEditorView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    /** Brings an open editor for the path forward; one whose container is gone is dropped instead. */
    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            ComboGraphEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** The editor open on {@code path}, or null — what a test drives. */
    @Nullable
    public static ComboGraphEditorView openOn(IResourcePath path) {
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(path)) {
                return opened.getB();
            }
        }
        return null;
    }
}
