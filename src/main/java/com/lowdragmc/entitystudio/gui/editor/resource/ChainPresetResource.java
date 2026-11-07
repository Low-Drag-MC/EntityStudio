package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * <b>Chain presets</b> (doc 56 §17.14) — a chain's settings kept to be copied into a chain, the curve library's way (doc 53):
 * the built-in ones ({@link ChainPresets}) beside those saved from a chain; loading one copies it in, nothing is linked.
 */
public class ChainPresetResource extends Resource<PhysicsChain> {

    public static final ChainPresetResource INSTANCE = new ChainPresetResource();
    public static final String TYPE = "es_physics_chain_preset";

    protected ChainPresetResource() {
    }

    @Override
    public void buildBuiltin(BuiltinResourceProvider<PhysicsChain> provider) {
        for (ChainPresets.Preset preset : ChainPresets.ALL) {
            provider.addResource(preset.name(), preset.settings().get());
        }
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.CHAIN_PRESET;
    }

    @Override
    public ResourceProviderContainer<PhysicsChain> createResourceProviderContainer(IResourceProvider<PhysicsChain> provider) {
        return super.createResourceProviderContainer(provider).setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(ESIcons.CHAIN_PRESET_BG)));
    }

    @Override
    public String getName() {
        return TYPE;
    }

    @Override
    public Tag serializeResource(PhysicsChain value, HolderLookup.Provider provider) {
        return PhysicsAssetCodec.writeChainSettings(value);
    }

    @Override
    public PhysicsChain deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        PhysicsChain chain = new PhysicsChain();
        PhysicsAssetCodec.readChainSettings(nbt instanceof CompoundTag tag ? tag : new CompoundTag(), chain);
        return chain;
    }
}
