package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.retarget.IKRigEditorView;
import com.lowdragmc.entitystudio.runtime.asset.IKRigCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Project resource for {@link IKRig} assets ({@code .es_ik_rig}).
 */
public class IKRigResource extends Resource<IKRig> {
    public static final IKRigResource INSTANCE = new IKRigResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.IK_RIG;
    }

    @Override
    public String getName() {
        return "es_ik_rig";
    }

    @Override
    public Tag serializeResource(IKRig rig, HolderLookup.Provider provider) {
        return IKRigCodec.write(rig);
    }

    @Override
    public IKRig deserializeResource(Tag tag, HolderLookup.Provider provider) {
        return tag instanceof CompoundTag compound ? IKRigCodec.read(compound) : IKRig.empty();
    }

    @Override
    public ResourceProviderContainer<IKRig> createResourceProviderContainer(IResourceProvider<IKRig> provider) {
        var container = new ResourceProviderContainer<>(provider);
        container.setAddDefault(IKRig::empty);
        container.setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.IK_RIG_BG)));
        container.setCanOpen(path -> true);
        container.setOnDragProvider(path -> new DraggedAsset(provider.getResource(path), path));
        container.setOnEdit((c, path) -> {
            Editor editor = c.getEditor();
            if (editor == null) {
                return;
            }
            IKRig rig = provider.getResource(path);
            if (rig == null) {
                rig = IKRig.empty();
            }
            boolean writable = provider.canEdit(path);
            IKRigEditorView view = new IKRigEditorView(rig, writable, saved -> save(provider, path, saved));
            view.setCanRemove(true);
            view.setIcon(getIcon());
            editor.placeView(view, () -> editor.centerWindow.getLeftTop());
            if (view.getViewContainer() != null) {
                view.getViewContainer().selectView(view);
            }
        });
        return RegisteredFolders.decorate(container);
    }

    private static boolean save(IResourceProvider<IKRig> provider, IResourcePath path, IKRig saved) {
        if (!provider.canEdit(path)) {
            return false;
        }
        provider.addResource(path, saved);
        return true;
    }
}
