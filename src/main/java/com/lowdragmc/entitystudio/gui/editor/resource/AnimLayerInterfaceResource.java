package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimLayerInterfaceDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.AnimLayerInterfaceCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Animation layer interface assets ({@code .es_anim_layer_interface.nbt}, doc 76): the layers a blueprint implementing
 * it promises. Its few rows open in an Inspector tab; the registered ones (the built-in player's) are listed in the
 * registered folder, to look at.
 */
public class AnimLayerInterfaceResource extends Resource<AnimLayerInterfaceDocument> {

    public static final AnimLayerInterfaceResource INSTANCE = new AnimLayerInterfaceResource();

    protected AnimLayerInterfaceResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.ANIM_LAYER_INTERFACE;
    }

    @Override
    public String getName() {
        return AnimLayerInterfaceCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<AnimLayerInterfaceDocument> createResourceProviderContainer(
            IResourceProvider<AnimLayerInterfaceDocument> provider) {
        return RegisteredFolders.decorate(new InputAssetContainer<>(
                provider,
                getIcon(),
                ESIcons.ANIM_LAYER_INTERFACE_BG,
                AnimLayerInterfaceDocument::new,
                AnimLayerInterfaceDocument::copy));
    }

    @Override
    public Tag serializeResource(AnimLayerInterfaceDocument value, HolderLookup.Provider provider) {
        return AnimLayerInterfaceCodec.write(value.toInterface());
    }

    @Override
    public AnimLayerInterfaceDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag
                ? AnimLayerInterfaceDocument.of(AnimLayerInterfaceCodec.read(tag))
                : new AnimLayerInterfaceDocument();
    }
}
