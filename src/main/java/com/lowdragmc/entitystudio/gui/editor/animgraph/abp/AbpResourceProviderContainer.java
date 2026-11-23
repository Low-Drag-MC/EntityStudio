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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Tuple;

/**
 * Resource panel behaviour for Animation Blueprints — the ABP counterpart of LDLib2's
 * {@code GraphResourceProviderContainer}, minus the cross-library subgraph machinery an ABP never uses (design doc 14
 * §2.2). Double-clicking a blueprint opens an {@link ABPEditorView}, whose Save routes the whole document tag back into
 * the provider.
 */
public class AbpResourceProviderContainer extends ResourceProviderContainer<CompoundTag> {

    /** Static: a rename made through another container — the Asset Browser's — has to reach the tab this one opened. */
    private static final Map<UUID, Tuple<IResourcePath, ABPEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public AbpResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        // dragging a blueprint tile carries its path, so reference targets record the path and not an
        // anonymous tag copy (see DraggedAsset)
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);

        setAddDefault(() -> AnimationBlueprintResource.INSTANCE.serializeBlueprint(new AnimationBlueprint()));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.ABP_BG)));
        // canOpen, not canEdit: a built-in blueprint is opened to be looked at, though it cannot be saved
        setCanOpen(path -> true);
        setOnEdit(this::openBlueprintForEdit);
    }

    /** Double-click-to-edit: decode the document, open the three-pane editor, wire save-back. */
    protected void openBlueprintForEdit(ResourceProviderContainer<CompoundTag> container, IResourcePath path) {
        // already open? don't stack a second editor on the same asset
        if (OPENED_VIEWS.values().stream().map(Tuple::getA).anyMatch(path::equals)) {
            return;
        }
        var tag = resourceProvider.getResource(path);
        var editor = container.getEditor();
        if (tag == null || editor == null) {
            return;
        }
        AnimationBlueprint blueprint = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag);

        var uuid = UUID.randomUUID();
        // the path can change under us (rename); OPENED_VIEWS is the live answer, pathCache the
        // last known value for the window between construction and attachment
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        // a built-in opens to be read: its graphs read only, nothing saved back (copy it to change it)
        boolean writable = resourceProvider.canEdit(path);
        var view = new ABPEditorView(
                blueprint,
                savedTag -> {
                    var opened = OPENED_VIEWS.get(uuid);
                    var realPath = opened == null ? pathCache.get() : opened.getA();
                    resourceProvider.addResource(realPath, savedTag);
                    container.reloadSpecificResource(realPath);
                },
                writable);
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPENED_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPENED_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(AnimationBlueprintResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        // placeView only docks the tab; bring it to the front, or a blueprint landing behind the Scene tab
        // appears not to have opened
        var hostContainer = view.getViewContainer();
        if (hostContainer != null) {
            hostContainer.selectView(view);
        }
    }

    /** A rename — and its undo and redo — carries the open tab with it: its title and where its Save writes. */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        for (var opened : OPENED_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
    }
}
