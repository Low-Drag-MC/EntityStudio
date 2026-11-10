package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.physics.ChainPreset;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * <b>Chain presets</b> (doc 56 §17.14) — a chain's settings kept to be copied into a chain, the curve library's way (doc 53):
 * the built-in ones ({@link ChainPresets}) beside those saved from a chain or made here; loading one copies it in, nothing is
 * linked. Made with the panel's Add like any other asset, and opened — a built-in to look at — in a tab of its own.
 */
public class ChainPresetResource extends Resource<ChainPreset> {

    public static final ChainPresetResource INSTANCE = new ChainPresetResource();
    public static final String TYPE = "es_physics_chain_preset";

    protected ChainPresetResource() {
    }

    @Override
    public void buildBuiltin(BuiltinResourceProvider<ChainPreset> provider) {
        for (ChainPresets.Preset preset : ChainPresets.ALL) {
            provider.addResource(preset.name(), new ChainPreset(preset.settings().get()));
        }
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.CHAIN_PRESET;
    }

    @Override
    public ResourceProviderContainer<ChainPreset> createResourceProviderContainer(IResourceProvider<ChainPreset> provider) {
        return new InputAssetContainer<>(provider, getIcon(), ESIcons.CHAIN_PRESET_BG, ChainPreset::new, ChainPreset::copy);
    }

    @Override
    public String getName() {
        return TYPE;
    }

    @Override
    public Tag serializeResource(ChainPreset value, HolderLookup.Provider provider) {
        return PhysicsAssetCodec.writeChainSettings(value.settings);
    }

    @Override
    public ChainPreset deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAssetCodec.readChainSettings(nbt instanceof CompoundTag tag ? tag : new CompoundTag(), chain);
        return new ChainPreset(chain);
    }
}
