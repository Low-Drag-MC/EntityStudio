package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Tuple;

/**
 * <b>The Resources panel's page of state trees</b>: Add makes a new tree ({@link StateTreeDocument#newPayload}), and a
 * double-click opens it in {@link StateTreeEditorView} — a read-only one to be looked at.
 */
public class StateTreeResourceProviderContainer extends ResourceProviderContainer<CompoundTag> {

    /**
     * Open editors by tab. Static: a rename made through another container — the Asset Browser's — has to reach the tab this
     * one opened, and one asset must not open twice (two documents over one file: the later save throws the other away).
     */
    private static final Map<UUID, Tuple<IResourcePath, StateTreeEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public StateTreeResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(StateTreeDocument::newPayload);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.STATE_TREE_BG)));
        // a built-in or locked tree opens to be read, as the input assets' do
        setCanOpen(path -> true);
        setOnEdit(this::openForEdit);
    }

    /**
     * Add — Unreal's factory ({@code StateTreeFactory.cpp:58-112}): with more than one kind of tree registered, the kind is
     * picked first (Unreal's "Pick Schema for State Tree"); with only the built-in one there is nothing to pick.
     */
    @Override
    protected void addNewResource() {
        List<StateTreeSchemas.Type> types = StateTreeSchemas.all();
        ModularUI ui = getModularUI();
        if (types.size() <= 1 || editor == null || ui == null) {
            super.addNewResource();
            return;
        }
        var menu = TreeBuilder.Menu.start();
        for (StateTreeSchemas.Type type : types) {
            menu.leaf(type.nameKey(), () -> addNewResource(StateTreeDocument.newPayload(type.create())));
        }
        editor.openMenu(ui.getLastMouseX(), ui.getLastMouseY(), menu);
    }

    /** Opens the tree in an editor tab, or brings the one already open forward. */
    protected void openForEdit(ResourceProviderContainer<CompoundTag> container, IResourcePath path) {
        for (var opened : OPENED_VIEWS.values()) {
            if (opened.getA().equals(path) && opened.getB().getViewContainer() != null) {
                opened.getB().getViewContainer().selectView(opened.getB());
                return;
            }
        }
        CompoundTag payload = resourceProvider.getResource(path);
        var editor = container.getEditor();
        if (payload == null || editor == null) {
            return;
        }
        boolean writable = resourceProvider.canEdit(path);
        StateTreeDocument document = StateTreeDocument.fromPayload(payload, writable, path.getPathWithType());

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        StateTreeEditorView view = new StateTreeEditorView(document, saved -> {
            var opened = OPENED_VIEWS.get(uuid);
            IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
            if (!resourceProvider.hasResource(realPath)
                    || !resourceProvider.canEdit(realPath)
                    || !resourceProvider.addResource(realPath, saved)) {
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
