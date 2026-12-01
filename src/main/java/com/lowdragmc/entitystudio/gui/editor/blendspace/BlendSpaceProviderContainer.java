package com.lowdragmc.entitystudio.gui.editor.blendspace;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.NewResourceNames;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;

/**
 * Resource panel behaviour for blend spaces — the {@code es_blendspace} counterpart of
 * {@code AbpResourceProviderContainer}: {@code +} creates an empty 1D space, double-click opens the
 * editor, and that editor's Save routes the asset back into the provider.
 */
public class BlendSpaceProviderContainer extends ResourceProviderContainer<BlendSpace> {

    /** Static: a rename made through another container — the Asset Browser's — has to reach the tab this one opened. */
    private static final Map<UUID, Tuple<IResourcePath, BlendSpaceEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public BlendSpaceProviderContainer(IResourceProvider<BlendSpace> provider) {
        super(provider);
        // dragging a tile carries its path, so a reference target records the path and not a copy
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> BlendSpace.empty("Blend Space"));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.BLEND_SPACE_BG)));
        // a built-in cannot be edited but still opens, to be looked at
        setCanOpen(path -> true);
        setOnEdit(this::openForEdit);
    }

    /** A new one is named after its file, as a log or a warning names it, not "Blend Space" like every other. */
    @Override
    protected void addNewResource() {
        if (supportAdd.getAsBoolean()) {
            addNewResource(BlendSpace.empty(NewResourceNames.next(resourceProvider)), null);
        }
    }

    protected void openForEdit(ResourceProviderContainer<BlendSpace> container, IResourcePath path) {
        if (OPENED_VIEWS.values().stream().map(Tuple::getA).anyMatch(path::equals)) {
            return; // already open: do not stack a second editor on one asset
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
        var view = new BlendSpaceEditorView(
                document,
                saved -> {
                    var opened = OPENED_VIEWS.get(uuid);
                    var realPath = opened == null ? pathCache.get() : opened.getA();
                    resourceProvider.addResource(realPath, saved);
                    container.reloadSpecificResource(realPath);
                },
                resourceProvider.canEdit(path));
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPENED_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPENED_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(BlendSpaceResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view); // opening an asset should also bring it to the front
        }
    }

    /**
     * A rename — and its undo and redo — moves the sidecar record and carries the open tab along. Told before the old
     * path is removed, which would otherwise forget the record before it had moved.
     */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        EditorMeta.rename(from, to);
        for (var opened : OPENED_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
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
