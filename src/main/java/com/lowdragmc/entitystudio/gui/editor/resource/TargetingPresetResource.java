package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresetCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The Targeting Preset asset: Unreal's {@code UTargetingPreset}, as a browsable library resource (doc 41 §10.6). An
 * ordered list of targeting tasks, edited in its own tab the way an input action is.
 */
public class TargetingPresetResource extends Resource<TargetingPreset> {

    public static final TargetingPresetResource INSTANCE = new TargetingPresetResource();

    protected TargetingPresetResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.TARGETING_PRESET;
    }

    @Override
    public String getName() {
        return TargetingPresetCodec.TYPE;
    }

    /** Double-click opens the preset's task list in its own tab ({@link InputAssetContainer}). */
    @Override
    public ResourceProviderContainer<TargetingPreset> createResourceProviderContainer(
            IResourceProvider<TargetingPreset> provider) {
        return RegisteredFolders.decorate(new InputAssetContainer<>(
                provider,
                getIcon(),
                ESIcons.TARGETING_PRESET_BG,
                TargetingPreset::new,
                preset -> TargetingPresetCodec.read(TargetingPresetCodec.write(preset))));
    }

    @Override
    public Tag serializeResource(TargetingPreset value, HolderLookup.Provider provider) {
        return TargetingPresetCodec.write(value);
    }

    @Override
    public TargetingPreset deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? TargetingPresetCodec.read(tag) : new TargetingPreset();
    }
}
