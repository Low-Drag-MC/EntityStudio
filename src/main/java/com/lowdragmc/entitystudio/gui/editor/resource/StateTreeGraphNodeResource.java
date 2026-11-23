package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeGraphNodeResourceProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A state tree task, condition, evaluator or consideration written as a graph: Unreal's Blueprint StateTree node
 * (doc 52 §4.1), as an asset. A plain {@link Resource} over the payload, as {@link SenseResource} is, so a compiled
 * tree's "saved again" check by identity holds; a double-click opens the two-pane editor
 * ({@link StateTreeGraphNodeResourceProviderContainer}).
 */
public class StateTreeGraphNodeResource extends Resource<CompoundTag> {

    public static final StateTreeGraphNodeResource INSTANCE = new StateTreeGraphNodeResource();

    protected StateTreeGraphNodeResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.STATE_TREE_NODE;
    }

    @Override
    public String getName() {
        return StateTreeNodeGraphCodec.TYPE;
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
        return RegisteredFolders.decorate(new StateTreeGraphNodeResourceProviderContainer(provider));
    }
}
