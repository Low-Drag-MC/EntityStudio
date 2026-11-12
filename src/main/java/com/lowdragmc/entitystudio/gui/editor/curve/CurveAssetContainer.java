package com.lowdragmc.entitystudio.gui.editor.curve;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.curve.CurveFloat;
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

/**
 * <b>Curve assets are made and opened here</b> — Unreal's curve asset factory and {@code FCurveAssetEditor}: {@code +} in the
 * panel makes one (Unreal's bare new {@code UCurveFloat}: no keys), a double-click opens it in its own tab
 * ({@link CurveAssetEditorView}), and Save writes the tab's copy back.
 *
 * <p>{@code InputAssetContainer}'s shape, for the reasons its javadoc gives: a detached copy in the tab, one open editor per
 * asset, a read-only asset opening to be read with <i>Create Editable Copy</i>, a rename carrying the tab with it.
 */
public class CurveAssetContainer extends ResourceProviderContainer<CurveFloat> {

    /** Open editors by the asset they edit — static, as {@code InputAssetContainer}'s, so an asset is never opened twice. */
    private static final Map<UUID, Tuple<IResourcePath, CurveAssetEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public CurveAssetContainer(IResourceProvider<CurveFloat> provider) {
        super(provider);
        setAddDefault(CurveFloat::new);
        // read each frame, not at build: the cell is built before the file is decoded (lazy) and outlives edits to it
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(84);
                    layout.heightPercent(84);
                })
                .style(style -> style.backgroundTexture(new CurveThumbnail(() -> {
                    CurveFloat curve = resourceProvider.getResource(path);
                    return curve == null ? null : curve.floatCurve;
                }))));
        // ⚠️ canOpen, not canEdit: a built-in is looked at even though it cannot be saved
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /** Opens the curve in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        CurveFloat asset = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("curve editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        boolean writable = resourceProvider.canEdit(path);
        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        CurveAssetEditorView view = new CurveAssetEditorView(
                asset.copy(),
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

    /** The tab's copy, copied again, put under the path it was opened at; false when that did not happen. */
    private boolean save(IResourcePath path, CurveFloat edited) {
        if (!resourceProvider.hasResource(path) || !resourceProvider.canEdit(path)) {
            return false;
        }
        if (!resourceProvider.addResource(path, edited.copy())) {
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

    private static void bringToFront(CurveAssetEditorView view) {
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
            CurveAssetEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }
}
