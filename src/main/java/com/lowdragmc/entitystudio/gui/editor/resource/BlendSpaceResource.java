package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.blendspace.BlendSpaceProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBuiltins;
import com.lowdragmc.entitystudio.runtime.asset.BlendSpaceCodec;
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
 * Project container for {@link BlendSpace} assets (doc 06 §5.7, Q5: a standalone asset rather than an inline node
 * option, decided 2026-08-09).
 *
 * <p>Standalone because a blend space is meant to be shared: several blueprints (and several weapon layers) reference
 * one locomotion set, and editing it has to reach all of them. Graph nodes therefore reference it by resource path,
 * as a Sequence Player references a clip, and it resolves at bind time.
 */
public class BlendSpaceResource extends Resource<BlendSpace> {
    public static final BlendSpaceResource INSTANCE = new BlendSpaceResource();

    protected BlendSpaceResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.BLEND_SPACE;
    }

    @Override
    public String getName() {
        return "es_blendspace";
    }

    /** And the built-in player's blend spaces ({@link PlayerBuiltins}). */
    @Override
    public void buildBuiltin(ResourceInstance<BlendSpace> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(PlayerBuiltins.provider(instance, ESAssetKinds.BLEND_SPACE));
    }

    @Override
    public Tag serializeResource(BlendSpace value, HolderLookup.Provider provider) {
        return BlendSpaceCodec.write(value);
    }

    @Override
    public BlendSpace deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? BlendSpaceCodec.read(tag) : BlendSpace.empty("empty");
    }

    @Override
    public ResourceProviderContainer<BlendSpace> createResourceProviderContainer(
            IResourceProvider<BlendSpace> provider) {
        return RegisteredFolders.decorate(new BlendSpaceProviderContainer(provider));
    }
}
