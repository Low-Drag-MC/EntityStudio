package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.sense.SenseResourceProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.SenseCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A sense written as a graph: Unreal's {@code UAISense_Blueprint}, as an asset (doc 50 §6). A plain {@link Resource}
 * over the payload tag, as {@link CalculationResource} is: a graph and the class defaults beside it, so a double-click
 * opens the two-pane editor rather than the stock graph one.
 */
public class SenseResource extends Resource<CompoundTag> {

    public static final SenseResource INSTANCE = new SenseResource();

    protected SenseResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.SENSE;
    }

    @Override
    public String getName() {
        return SenseCodec.TYPE;
    }

    @Override
    public Tag serializeResource(CompoundTag value, HolderLookup.Provider provider) {
        return value;
    }

    /** Copies, so a duplicate is not the original's instance; see {@code AnimationBlueprintResource}'s. */
    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return RegisteredFolders.decorate(new SenseResourceProviderContainer(provider));
    }
}
