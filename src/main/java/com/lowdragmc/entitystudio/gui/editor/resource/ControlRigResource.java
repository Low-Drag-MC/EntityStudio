package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigContainer;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A Control Rig asset (doc 70): the file's payload as it is ({@link ControlRigCodec}), so the library stays lazy
 * and the runtime's "saved again" check by identity holds, as with an Animation Blueprint. What the game runs is
 * made from it when asked for ({@code EditorAssetBridge}); a double-click opens the rig editor
 * ({@link ControlRigContainer}).
 */
public class ControlRigResource extends Resource<CompoundTag> {

    public static final ControlRigResource INSTANCE = new ControlRigResource();

    protected ControlRigResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.CONTROL_RIG;
    }

    @Override
    public String getName() {
        return ControlRigCodec.TYPE;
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
        return RegisteredFolders.decorate(new ControlRigContainer(provider));
    }
}
