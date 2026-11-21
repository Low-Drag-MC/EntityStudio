package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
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
 * Resource panel behaviour for damage formulas — the calculation counterpart of the ability's
 * container, and for the same reason: a calculation is a document (a graph and the class
 * defaults around it), so double-clicking one opens {@link CalculationEditorView} rather than
 * LDLib2's stock graph editor.
 */
public class CalculationResourceProviderContainer extends ResourceProviderContainer<CompoundTag> {

    /** Static: a rename made through another container — the Asset Browser's — has to reach the tab this one opened. */
    private static final Map<UUID, Tuple<IResourcePath, CalculationEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public CalculationResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> new CalculationDocument().toPayload());
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.CALCULATION_BG)));
        setOnEdit(this::openForEdit);
        if (provider instanceof BuiltinResourceProvider<?>) {
            // a Java calculation: opened, it says what it does; copied, it would be an empty graph with its name
            canOpen = path -> true;
            canCopy = path -> false;
        }
    }

    /** Double-click-to-edit: decode the document, open the two-pane editor, wire save-back. */
    protected void openForEdit(ResourceProviderContainer<CompoundTag> container, IResourcePath path) {
        String registered = CalculationResource.registeredId(resourceProvider.getResource(path));
        if (registered != null) {
            BuiltinCalculationDialog.show(container.getModularUI(), registered);
            return;
        }
        if (OPENED_VIEWS.values().stream().map(Tuple::getA).anyMatch(path::equals)) {
            return;
        }
        var payload = resourceProvider.getResource(path);
        var editor = container.getEditor();
        if (payload == null || editor == null) {
            return;
        }
        CalculationDocument document = CalculationDocument.fromPayload(payload);

        var uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        var view = new CalculationEditorView(document, saved -> {
            var opened = OPENED_VIEWS.get(uuid);
            var realPath = opened == null ? pathCache.get() : opened.getA();
            resourceProvider.addResource(realPath, saved);
            container.reloadSpecificResource(realPath);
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
        view.setIcon(CalculationResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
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
