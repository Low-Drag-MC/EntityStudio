package com.lowdragmc.entitystudio.gui.editor.resource;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;

/**
 * <b>Materials are created and edited here</b>, the way input assets are: {@code +} in the panel
 * makes one, a double-click opens it in its own tab, and Save writes the copy back.
 *
 * <p>Before this, the only materials in a project were the ones an import wrote into its cache,
 * which a reimport overwrites — so there was no way to say "this slot is the wearer's skin" without
 * writing code. Now it is a material in the project like any other, dragged onto the renderer's slot.
 *
 * <p>The shape is {@code InputAssetContainer}'s, for the reasons its javadoc gives: a detached copy
 * in the tab, one open editor per asset, and a read-only asset (an import's) opens to be read and
 * offers <i>Create Editable Copy</i>.
 */
public class MaterialAssetContainer extends ResourceProviderContainer<Material> {

    private static final Map<UUID, Tuple<IResourcePath, InputAssetEditorView<?>>> OPEN_VIEWS = Maps.newHashMap();

    public MaterialAssetContainer(IResourceProvider<Material> provider) {
        super(provider);
        setAddDefault(() -> MaterialData.defaultMaterial("material"));
        // drag a material tile onto a renderer's material slot (AssetRefConfigurator) to assign it
        setOnDragProvider(provider::getResource);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(MaterialResource.previewTexture(provider.getResource(path)))));
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
    @Override
    protected void onFilesDropped(UIEvent event) {
        if (!ModelImportDialog.acceptDrop(this, event)) {
            super.onFilesDropped(event);
        }
    }

    /** Opens the material in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Material asset = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("material editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        boolean writable = resourceProvider.canEdit(path);
        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        InputAssetEditorView<MaterialDocument> view = new InputAssetEditorView<>(
                MaterialDocument.of(asset),
                writable,
                Icons.MATERIAL,
                edited -> save(pathOf(uuid, pathCache), edited),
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

    private boolean save(IResourcePath path, MaterialDocument edited) {
        if (!resourceProvider.hasResource(path) || !resourceProvider.canEdit(path)) {
            return false;
        }
        if (!resourceProvider.addResource(path, edited.toMaterial())) {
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

    /** Where the tab {@code uuid} edits now. */
    private static IResourcePath pathOf(UUID uuid, AtomicReference<IResourcePath> pathCache) {
        var opened = OPEN_VIEWS.get(uuid);
        return opened == null ? pathCache.get() : opened.getA();
    }

    private static void bringToFront(InputAssetEditorView<?> view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            InputAssetEditorView<?> open = entry.getValue().getB();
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
