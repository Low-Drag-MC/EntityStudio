package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.asset.ClothAssetCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Cloths (doc 72 §4.1): which part of a mesh is cloth, its painted masks and its parameters, as a library resource. No
 * {@code +}: a cloth is made on a mesh, which the cloth editor picks (doc 72 batch 2); until then they come from Java
 * ({@code ClothAsset.create}) and from files. Dragged onto a skinned renderer's Cloth row to put it on.
 */
public class ClothResource extends Resource<ClothAsset> {

    public static final ClothResource INSTANCE = new ClothResource();

    protected ClothResource() {}

    /** The physical material's swatch until the cloth has a picture of its own. */
    @Override
    public IGuiTexture getIcon() {
        return ESIcons.PHYSICAL_MATERIAL;
    }

    @Override
    public String getName() {
        return ClothAssetCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<ClothAsset> createResourceProviderContainer(
            IResourceProvider<ClothAsset> provider) {
        var container = new ResourceProviderContainer<>(provider);
        container.setOnDragProvider(provider::getResource);
        return RegisteredFolders.decorate(container);
    }

    @Override
    public Tag serializeResource(ClothAsset value, HolderLookup.Provider provider) {
        return ClothAssetCodec.write(value);
    }

    @Override
    public ClothAsset deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return ClothAssetCodec.read(nbt instanceof CompoundTag tag ? tag : null);
    }
}
