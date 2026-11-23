package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.AbilitySetCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The ability set asset — {@code .es_ability_set.nbt} files: abilities granted together, each bound
 * to an input (Unreal's {@code UGameplayAbilitySet}).
 *
 * <p>No built-ins: Unreal's set is only ever a data asset, and nothing in Java registers one.
 */
public class AbilitySetResource extends Resource<AbilitySetDocument> {

    public static final AbilitySetResource INSTANCE = new AbilitySetResource();

    protected AbilitySetResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.ABILITY_SET;
    }

    @Override
    public String getName() {
        return AbilitySetCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<AbilitySetDocument> createResourceProviderContainer(
            IResourceProvider<AbilitySetDocument> provider) {
        return RegisteredFolders.decorate(new InputAssetContainer<>(
                provider, getIcon(), ESIcons.ABILITY_SET_BG, AbilitySetDocument::new, AbilitySetDocument::copy));
    }

    @Override
    public Tag serializeResource(AbilitySetDocument value, HolderLookup.Provider provider) {
        return AbilitySetCodec.write(value.toDef(""));
    }

    @Override
    public AbilitySetDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new AbilitySetDocument();
        }
        return AbilitySetDocument.of(AbilitySetCodec.read("", tag));
    }
}
