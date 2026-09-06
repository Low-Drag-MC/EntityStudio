package com.lowdragmc.entitystudio.gui.editor.blendspace;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.util.Tuple;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Resource panel behaviour for blend spaces — the {@code es_blendspace} counterpart of
 * {@code AbpResourceProviderContainer}: {@code +} creates an empty 1D space, double-click opens the
 * editor, and that editor's Save routes the asset back into the provider.
 */
public class BlendSpaceProviderContainer extends ResourceProviderContainer<BlendSpace> {

    private final Map<UUID, Tuple<IResourcePath, BlendSpaceEditorView>> openedViews = Maps.newHashMap();

    public BlendSpaceProviderContainer(IResourceProvider<BlendSpace> provider) {
        super(provider);
        // dragging a tile carries its path, so a reference target records the path and not a copy
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> BlendSpace.empty("Blend Space"));
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(ESIcons.BLEND_SPACE_BG)));
        setOnEdit(this::openForEdit);
    }

    protected void openForEdit(ResourceProviderContainer<BlendSpace> container, IResourcePath path) {
        if (openedViews.values().stream().map(Tuple::getA).anyMatch(path::equals)) {
            return;   // already open: do not stack a second editor on one asset
        }
        BlendSpace space = resourceProvider.getResource(path);
        var editor = container.getEditor();
        if (space == null || editor == null) {
            return;
        }
        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        BlendSpaceDocument document = BlendSpaceDocument.fromAsset(space);
        // the subject is not in the asset: the sidecar's record, a pre-sidecar file's own, or what
        // the first sample's clip would preview on
        document.setPreviewSubject(PreviewSubjects.inferForSamples(path, document.clipRefs()));
        var view = new BlendSpaceEditorView(document, saved -> {
            var opened = openedViews.get(uuid);
            var realPath = opened == null ? pathCache.get() : opened.getA();
            resourceProvider.addResource(realPath, saved);
            container.reloadSpecificResource(realPath);
        });
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> openedViews.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = openedViews.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(BlendSpaceResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);   // opening an asset should also bring it to the front
        }
    }

    @Override
    protected void onRename(IResourcePath oldPath, IResourcePath newPath) {
        // the sidecar record first: LDLib2's rename is an add-then-remove, and the remove below
        // would otherwise forget the record before it had moved
        EditorMeta.rename(oldPath, newPath);
        super.onRename(oldPath, newPath);
        for (var opened : openedViews.values()) {
            if (opened.getA().equals(oldPath)) {
                opened.setA(newPath);
                opened.getB().setAssetPath(newPath);
            }
        }
    }

    /** A removed space takes its sidecar record with it — the record is about the asset, not the path. */
    @Override
    public void removeResource(IResourcePath path, boolean confirmed) {
        super.removeResource(path, confirmed);
        if (path != null && !resourceProvider.hasResource(path)) {
            EditorMeta.forget(path);
        }
    }
}
