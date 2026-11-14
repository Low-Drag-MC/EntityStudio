package com.lowdragmc.entitystudio.gui.editor.ability;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Tuple;

/**
 * Resource panel behaviour for gameplay abilities, as the Animation Blueprint's container: an ability
 * is a graph plus class defaults, so double-clicking one opens {@link AbilityEditorView} rather than
 * LDLib2's stock graph editor.
 */
public class AbilityResourceProviderContainer extends ResourceProviderContainer<CompoundTag> {

    /**
     * Static, as {@code InputAssetContainer}'s is: one asset is reachable from more than one container — the
     * Resources panel's, the Asset Browser's — and a rename made through either has to reach the tab the other opened.
     */
    private static final Map<UUID, Tuple<IResourcePath, AbilityEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public AbilityResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> new AbilityDocument().toPayload());
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.ABILITY_BG)));
        setOnEdit(this::openForEdit);
    }

    /** Double-click-to-edit: decode the document, open the two-pane editor, wire save-back. */
    protected void openForEdit(ResourceProviderContainer<CompoundTag> container, IResourcePath path) {
        if (bringOpenToFront(path)) {
            return; // already open; do not stack a second editor on the same asset
        }
        var payload = resourceProvider.getResource(path);
        var editor = container.getEditor();
        if (payload == null || editor == null) {
            return;
        }
        AbilityDocument document = AbilityDocument.fromPayload(payload);

        var uuid = UUID.randomUUID();
        // the path can change under us (rename); OPENED_VIEWS is the live answer, pathCache the last
        // known value for the window between construction and attachment
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        var view = new AbilityEditorView(document, saved -> {
            var opened = OPENED_VIEWS.get(uuid);
            var realPath = opened == null ? pathCache.get() : opened.getA();
            if (!resourceProvider.addResource(realPath, saved)) {
                Dialog.showNotification("es.input.save.failed", "es.input.save.write_error", null)
                        .show(editor);
                return false;
            }
            container.reloadSpecificResource(realPath);
            return true;
        });
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPENED_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPENED_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(AbilityResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        // placeView only docks the tab; opening an asset should also bring it to the front, or the
        // ability appears not to have opened at all when it lands behind the Scene tab
        var hostContainer = view.getViewContainer();
        if (hostContainer != null) {
            hostContainer.selectView(view);
        }
    }

    /**
     * Brings an already-open editor for this path forward. A view whose container is gone is dropped rather than
     * raised: the {@code REMOVED} listener keeps the map in step when a tab closes, but not when a whole editor window
     * goes away, and a stale entry would make every later open of that asset raise nothing.
     */
    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPENED_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            AbilityEditorView open = entry.getValue().getB();
            var host = open.getViewContainer();
            if (host == null) {
                entries.remove();
                return false;
            }
            host.selectView(open);
            return true;
        }
        return false;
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
