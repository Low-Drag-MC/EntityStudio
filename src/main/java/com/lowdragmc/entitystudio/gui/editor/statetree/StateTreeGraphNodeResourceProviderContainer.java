package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Tuple;

/**
 * <b>The Resources panel's page of state tree nodes written as graphs</b>: Add asks which kind first — a task, a condition,
 * an evaluator or a consideration, Unreal's parent class picked as a Blueprint is made — and a double-click opens it in
 * {@link StateTreeGraphNodeEditorView}.
 */
public class StateTreeGraphNodeResourceProviderContainer extends ResourceProviderContainer<CompoundTag> {

    /**
     * Open editors by tab. Static: a rename made through another container — the Asset Browser's — has to reach the tab this
     * one opened, and one asset must not open twice (two documents over one file: the later save throws the other away).
     */
    private static final Map<UUID, Tuple<IResourcePath, StateTreeGraphNodeEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public StateTreeGraphNodeResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> StateTreeGraphNodeDocument.newPayload(StateTreeNodeTypes.Kind.TASK));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.STATE_TREE_NODE_BG)));
        setOnEdit(this::openForEdit);
    }

    /** Add — the kind first, as Unreal's Pick Parent Class does for a new Blueprint. */
    @Override
    protected void addNewResource() {
        ModularUI ui = getModularUI();
        if (editor == null || ui == null) {
            super.addNewResource();
            return;
        }
        var menu = TreeBuilder.Menu.start();
        for (StateTreeNodeTypes.Kind kind : StateTreeNodeTypes.Kind.GRAPH_KINDS) {
            menu.leaf(
                    StateTreeNodeEditor.kindKey(kind),
                    () -> addNewResource(StateTreeGraphNodeDocument.newPayload(kind)));
        }
        editor.openMenu(ui.getLastMouseX(), ui.getLastMouseY(), menu);
    }

    /** Opens the graph in an editor tab, or brings the one already open forward. */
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
        StateTreeGraphNodeDocument document = StateTreeGraphNodeDocument.fromPayload(payload);

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        StateTreeGraphNodeEditorView view = new StateTreeGraphNodeEditorView(document, saved -> {
            var opened = OPENED_VIEWS.get(uuid);
            IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
            if (resourceProvider.canEdit(realPath) && resourceProvider.addResource(realPath, saved)) {
                container.reloadSpecificResource(realPath);
            }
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
        view.setIcon(StateTreeGraphNodeResource.INSTANCE.getIcon());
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
