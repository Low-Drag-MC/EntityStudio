package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.PhysicalMaterialCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Physical materials: a surface and a density for physics bodies (UE's {@code UPhysicalMaterial}). Its few numbers
 * open in an Inspector tab, as the collision and team settings do.
 */
public class PhysicalMaterialResource extends Resource<PhysicalMaterial> {

    public static final PhysicalMaterialResource INSTANCE = new PhysicalMaterialResource();

    protected PhysicalMaterialResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.PHYSICAL_MATERIAL;
    }

    @Override
    public String getName() {
        return PhysicalMaterialCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<PhysicalMaterial> createResourceProviderContainer(
            IResourceProvider<PhysicalMaterial> provider) {
        return RegisteredFolders.decorate(new InputAssetContainer<>(
                provider, getIcon(), ESIcons.PHYSICAL_MATERIAL_BG, PhysicalMaterial::new, PhysicalMaterial::copy));
    }

    @Override
    public Tag serializeResource(PhysicalMaterial value, HolderLookup.Provider provider) {
        return PhysicalMaterialCodec.write(value);
    }

    @Override
    public PhysicalMaterial deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return PhysicalMaterialCodec.read(nbt instanceof CompoundTag tag ? tag : null);
    }
}
