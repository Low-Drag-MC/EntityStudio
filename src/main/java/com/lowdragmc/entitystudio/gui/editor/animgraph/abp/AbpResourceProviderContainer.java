package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Tuple;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Resource panel behaviour for Animation Blueprints — the ABP counterpart of LDLib2's
 * {@code GraphResourceProviderContainer}, minus the cross-library subgraph machinery an ABP
 * never uses (design doc 14 §2.2). Double-clicking a blueprint opens an {@link ABPEditorView};
 * that view's Save button routes the whole document tag back into the provider.
 */
public class AbpResourceProviderContainer extends ResourceProviderContainer<CompoundTag> {

    private final Map<UUID, Tuple<IResourcePath, ABPEditorView>> openedViews = Maps.newHashMap();

    public AbpResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        // dragging a blueprint tile carries its path, so reference targets record the path and not
        // an anonymous tag copy (the DraggedAsset lesson from the source-model drawer)
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);

        setAddDefault(() -> AnimationBlueprintResource.INSTANCE.serializeBlueprint(new AnimationBlueprint()));
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(ESIcons.ABP_BG)));
        setOnEdit(this::openBlueprintForEdit);
    }

    /** Double-click-to-edit: decode the document, open the three-pane editor, wire save-back. */
    protected void openBlueprintForEdit(ResourceProviderContainer<CompoundTag> container, IResourcePath path) {
        // already open? don't stack a second editor on the same asset
        if (openedViews.values().stream().map(Tuple::getA).anyMatch(path::equals)) {
            return;
        }
        var tag = resourceProvider.getResource(path);
        var editor = container.getEditor();
        if (tag == null || editor == null) {
            return;
        }
        AnimationBlueprint blueprint = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag);

        var uuid = UUID.randomUUID();
        // the path can change under us (rename); openedViews is the live answer, pathCache the
        // last known value for the window between construction and attachment
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        var view = new ABPEditorView(blueprint, savedTag -> {
            var opened = openedViews.get(uuid);
            var realPath = opened == null ? pathCache.get() : opened.getA();
            resourceProvider.addResource(realPath, savedTag);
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
        view.setIcon(AnimationBlueprintResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        // placeView only docks the tab; opening an asset should also bring it to the front, or the
        // blueprint appears to not have opened at all when it lands behind the Scene tab
        var hostContainer = view.getViewContainer();
        if (hostContainer != null) {
            hostContainer.selectView(view);
        }
    }

    @Override
    protected void onRename(IResourcePath oldPath, IResourcePath newPath) {
        super.onRename(oldPath, newPath);
        for (var opened : openedViews.values()) {
            if (opened.getA().equals(oldPath)) {
                opened.setA(newPath);
                opened.getB().setAssetPath(newPath);
            }
        }
    }
}
