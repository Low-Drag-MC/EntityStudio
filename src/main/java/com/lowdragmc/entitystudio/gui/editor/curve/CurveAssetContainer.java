package com.lowdragmc.entitystudio.gui.editor.curve;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.NewResourceNames;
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
 * Curve assets are made and opened here — Unreal's curve asset factory and {@code FCurveAssetEditor}: {@code +} in the
 * panel makes one (Unreal's bare new {@code UCurveFloat}: no keys), a double-click opens it in its own tab
 * ({@link CurveAssetEditorView}), and Save writes the tab's copy back.
 *
 * <p>{@code InputAssetContainer}'s shape, for the reasons its javadoc gives: a detached copy in the tab, one open editor per
 * asset, a read-only asset opening to be read with Create Editable Copy, a rename carrying the tab with it.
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
        // canOpen, not canEdit: a built-in is looked at even though it cannot be saved
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /** Opens the curve in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        open(resourceProvider, path);
    }

    /**
     * {@link #openForEdit} for a curve in {@code provider}, which a copy just made from a tab usually is: the original
     * is a built-in, and the copy lands in a library this panel does not show.
     */
    private void open(IResourceProvider<CurveFloat> provider, IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        CurveFloat asset = provider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("curve editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        boolean writable = provider.canEdit(path);
        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        CurveAssetEditorView view = new CurveAssetEditorView(
                asset.copy(),
                writable,
                saved -> save(provider, pathOf(uuid, pathCache), saved),
                () -> copyAndOpen(provider, pathOf(uuid, pathCache)));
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
    private boolean save(IResourceProvider<CurveFloat> provider, IResourcePath path, CurveFloat edited) {
        if (!provider.hasResource(path) || !provider.canEdit(path)) {
            return false;
        }
        if (!provider.addResource(path, edited.copy())) {
            return false;
        }
        if (provider == resourceProvider) {
            reloadSpecificResource(path);
        }
        return true;
    }

    /**
     * Create Editable Copy: the panel's own "copy to" prompt, then the copy opened in its tab, as the button says.
     * The saved curve is what is copied, as the panel's Copy does.
     */
    private void copyAndOpen(IResourceProvider<CurveFloat> provider, IResourcePath path) {
        CurveFloat asset = provider.getResource(path);
        var targets = resourceProvider.getResourceInstance().listWritableProviders();
        if (asset == null || targets.isEmpty() || !canCopy.test(path)) {
            copyResource(path); // which says why there is nowhere to copy to
            return;
        }
        CurveFloat copied = asset.copy();
        var defaultTarget = targets.contains(provider) ? provider : targets.getFirst();
        showCopyDialog(targets, defaultTarget, copyNameOf(path), (target, name) -> {
            String free = NewResourceNames.free(target, name);
            copyResourceTo(copied, target, free);
            IResourcePath at = target.createSubPath(free);
            if (target.hasResource(at)) {
                open(target, at);
            }
        });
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
