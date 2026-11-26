package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.cloth.ClothContainer;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBuiltins;
import com.lowdragmc.entitystudio.runtime.asset.ClothAssetCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Cloths (doc 72 §4.1): which part of a mesh is cloth, its painted layers and its parameters, as a library resource. The
 * panel menu's New Cloth… makes one on a mesh, a double-click opens the cloth editor ({@link ClothContainer}); dragged
 * onto a skinned renderer's Cloth row it is put on.
 */
public class ClothResource extends Resource<ClothAsset> {

    public static final ClothResource INSTANCE = new ClothResource();

    protected ClothResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.CLOTH;
    }

    @Override
    public String getName() {
        return ClothAssetCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<ClothAsset> createResourceProviderContainer(
            IResourceProvider<ClothAsset> provider) {
        return RegisteredFolders.decorate(new ClothContainer(provider));
    }

    /** The built-in player's cape among the built-ins. */
    @Override
    public void buildBuiltin(ResourceInstance<ClothAsset> instance) {
        super.buildBuiltin(instance);
        PlayerBuiltins.install(instance, ESAssetKinds.CLOTH);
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
