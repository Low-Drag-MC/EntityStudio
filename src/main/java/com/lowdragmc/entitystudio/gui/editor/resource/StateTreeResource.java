package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeResourceProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A state tree: Unreal's {@code UStateTree} asset (doc 52). A plain {@link Resource} over the file's payload, as
 * {@link SenseResource} is, so the runtime's "saved again" check by identity holds; a double-click opens the
 * three-pane editor ({@link StateTreeResourceProviderContainer}).
 */
public class StateTreeResource extends Resource<CompoundTag> {

    public static final StateTreeResource INSTANCE = new StateTreeResource();

    protected StateTreeResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.STATE_TREE;
    }

    @Override
    public String getName() {
        return StateTreeCodec.TYPE;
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
        return RegisteredFolders.decorate(new StateTreeResourceProviderContainer(provider));
    }
}
