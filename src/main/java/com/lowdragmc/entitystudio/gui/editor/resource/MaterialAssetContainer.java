package com.lowdragmc.entitystudio.gui.editor.resource;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * Materials are created and edited here, the way input assets are: {@code +} in the panel makes one, a double-click
 * opens it in its own tab, and Save writes the copy back. Without it the only materials were the ones an import wrote
 * into its cache, which a reimport overwrites, so "this slot is the wearer's skin" needed code.
 *
 * <p>The shape is {@code InputAssetContainer}'s, for the reasons its javadoc gives: a detached copy in the tab, one
 * open editor per asset, and a read-only asset (an import's) opens to be read and offers Create Editable Copy.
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
        // and copied out of the read-only cache: SkeletonProviderContainer's reason — the cache's own "no" is about an
        // in-place copy, and hid the tab's Create Editable Copy, which asks for a writable library
        setCanCopy(path -> true);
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
        open(resourceProvider, path);
    }

    /**
     * The library's own folder for materials, where a material made outside this panel goes (a shader graph's Create
     * Material): the Resources panel's page of it when one is showing, so the new material shows there at once, else
     * one in no window. Null with no writable folder.
     */
    @Nullable
    public static MaterialAssetContainer library(Editor editor) {
        IResourceProvider<Material> provider = ResourceFolders.library(MaterialResource.INSTANCE);
        if (provider == null) {
            return null;
        }
        for (var page : ResourcePages.showing(editor, MaterialResource.INSTANCE, provider)) {
            if (page instanceof MaterialAssetContainer materials && page.getModularUI() != null) {
                return materials;
            }
        }
        MaterialAssetContainer container = new MaterialAssetContainer(provider);
        container.setEditor(editor);
        return container;
    }

    /**
     * A new material on {@code shaderRef}, its parameters at the shader's defaults, put in this page's folder under
     * {@code name} or the first free name after it, as one undo step. Where it went, or null when the folder did not
     * take it.
     */
    @Nullable
    public IResourcePath createOn(String shaderRef, String name) {
        String free = NewResourceNames.free(resourceProvider, name);
        addNewResource(MaterialData.defaultMaterial(free).withShader(shaderRef), free);
        IResourcePath at = resourceProvider.createSubPath(free);
        return resourceProvider.hasResource(at) ? at : null;
    }

    /**
     * {@link #openForEdit} for a material in {@code provider}, which a copy just made from a tab usually is: the
     * original is imported or built in, and the copy lands in a library this panel does not show.
     */
    private void open(IResourceProvider<Material> provider, IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Material asset = provider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("material editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        boolean writable = provider.canEdit(path);
        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        MaterialEditorView view = new MaterialEditorView(
                MaterialDocument.of(asset),
                writable,
                edited -> save(provider, pathOf(uuid, pathCache), edited),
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

    private boolean save(IResourceProvider<Material> provider, IResourcePath path, MaterialDocument edited) {
        if (!provider.hasResource(path) || !provider.canEdit(path)) {
            return false;
        }
        if (!provider.addResource(path, edited.toMaterial())) {
            return false;
        }
        if (provider == resourceProvider) {
            reloadSpecificResource(path);
        }
        MeshRendererBase.notifyMaterialsChanged();
        return true;
    }

    /**
     * Create Editable Copy: the panel's own "copy to" prompt, then the copy opened in its tab, as the button says.
     * The saved material is what is copied, as the panel's Copy does.
     */
    private void copyAndOpen(IResourceProvider<Material> provider, IResourcePath path) {
        Material asset = provider.getResource(path);
        var targets = resourceProvider.getResourceInstance().listWritableProviders();
        if (asset == null || targets.isEmpty() || !canCopy.test(path)) {
            copyResource(path); // which says why there is nowhere to copy to
            return;
        }
        Material copied = MaterialDocument.of(asset).toMaterial();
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

    /** A rename (and its undo and redo) carries the open tab with it: its title and where its Save writes. */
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
