package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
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
 * The Resources panel's page of Control Rigs: Add makes an empty rig that takes its bones from whatever it is put
 * on, a tile is dragged onto a Control Rig node's row to choose it, and a double click opens the rig in
 * {@link ControlRigEditorView}, a read-only one to be looked at.
 */
public class ControlRigContainer extends ResourceProviderContainer<CompoundTag> {

    /**
     * Open editors by tab. Static: a rename made through another container (the Asset Browser's) has to reach the
     * tab this one opened, and one rig must not be open twice (two documents over one file: the later save throws
     * the other's work away).
     */
    private static final Map<UUID, Tuple<IResourcePath, ControlRigEditorView>> OPENED_VIEWS = Maps.newHashMap();

    public ControlRigContainer(IResourceProvider<CompoundTag> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(ControlRigContainer::newPayload);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.CONTROL_RIG_BG)));
        setCanOpen(path -> true);
        setOnEdit(this::openForEdit);
    }

    /**
     * What a new rig is: no elements of its own, no graph, and its bones taken from the character it is bound to,
     * which is what a rig that is about to be drawn on some character wants.
     */
    public static CompoundTag newPayload() {
        return ControlRigCodec.write(new ControlRigAsset().setImportBonesOnBind(true));
    }

    /** Opens the rig in an editor tab, or brings the one already open forward. */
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
        ControlRigDocument document = ControlRigDocument.fromPayload(payload, resourceProvider.canEdit(path));

        UUID uuid = UUID.randomUUID();
        // the path can change under an open tab (a rename): OPENED_VIEWS has it as it is now, and this what it was
        // between the tab being made and being attached
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        ControlRigEditorView view = new ControlRigEditorView(document, saved -> {
            var opened = OPENED_VIEWS.get(uuid);
            IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
            if (!resourceProvider.hasResource(realPath) || !resourceProvider.canEdit(realPath)) {
                return;
            }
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
        view.setIcon(ControlRigResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        // placing a tab does not bring it forward, and one that lands behind the Scene looks as if nothing opened
        var hostContainer = view.getViewContainer();
        if (hostContainer != null) {
            hostContainer.selectView(view);
        }
    }

    /** A rename, and its undo and redo, takes the open tab with it: its title, and where its Save writes. */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        for (var opened : OPENED_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
    }

    /** Opens the rig at a path in this container's editor: for a test, which has no tile to double-click. */
    public void openOn(IResourcePath path) {
        openForEdit(this, path);
    }

    /** The editor open on a path, or null: for a test to find the tab it opened. */
    public static ControlRigEditorView openedOn(IResourcePath path) {
        for (var opened : OPENED_VIEWS.values()) {
            if (opened.getA().equals(path)) {
                return opened.getB();
            }
        }
        return null;
    }
}
