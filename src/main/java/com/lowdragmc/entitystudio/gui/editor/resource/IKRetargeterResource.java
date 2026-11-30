package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.retarget.IKRetargeterEditorView;
import com.lowdragmc.entitystudio.runtime.asset.IKRetargeterCodec;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.io.File;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Project resource for {@link IKRetargeter} assets ({@code .es_ik_retargeter}).
 */
public class IKRetargeterResource extends Resource<IKRetargeter> {
    public static final IKRetargeterResource INSTANCE = new IKRetargeterResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.IK_RETARGETER;
    }

    @Override
    public String getName() {
        return "es_ik_retargeter";
    }

    @Override
    public Tag serializeResource(IKRetargeter retargeter, HolderLookup.Provider provider) {
        return IKRetargeterCodec.write(retargeter);
    }

    @Override
    public IKRetargeter deserializeResource(Tag tag, HolderLookup.Provider provider) {
        return tag instanceof CompoundTag compound ? IKRetargeterCodec.read(compound) : IKRetargeter.empty();
    }

    @Override
    public ResourceProviderContainer<IKRetargeter> createResourceProviderContainer(
            IResourceProvider<IKRetargeter> provider) {
        var container = new ResourceProviderContainer<>(provider);
        container.setAddDefault(IKRetargeter::empty);
        container.setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.IK_RETARGETER_BG)));
        container.setCanOpen(path -> true);
        container.setOnDragProvider(path -> new DraggedAsset(provider.getResource(path), path));
        container.setOnEdit((c, path) -> {
            Editor editor = c.getEditor();
            if (editor == null) {
                return;
            }
            IKRetargeter retargeter = provider.getResource(path);
            if (retargeter == null) {
                retargeter = IKRetargeter.empty();
            }
            boolean writable = provider.canEdit(path);
            IKRetargeterEditorView view = new IKRetargeterEditorView(
                    retargeter, writable, saved -> save(provider, path, saved), IKRetargeterResource::saveBakedClip);
            view.setCanRemove(true);
            view.setIcon(getIcon());
            editor.placeView(view, () -> editor.centerWindow.getLeftTop());
            if (view.getViewContainer() != null) {
                view.getViewContainer().selectView(view);
            }
        });
        return RegisteredFolders.decorate(container);
    }

    private static boolean save(IResourceProvider<IKRetargeter> provider, IResourcePath path, IKRetargeter saved) {
        if (!provider.canEdit(path)) {
            return false;
        }
        provider.addResource(path, saved);
        return true;
    }

    private static void saveBakedClip(Clip baked) {
        File dir = new File(LDLib2.getAssetsDir(), "ldlib2/resources/global");
        String safeName = (baked.name() == null || baked.name().isBlank() ? "retargeted" : baked.name())
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        File out = new File(dir, safeName + "_retargeted.es_animation.nbt");
        if (ClipFiles.write(out, baked)) {
            ClipResource.INSTANCE.getResourceInstance().clearCache();
            AssetLookup.invalidate();
        }
    }
}
