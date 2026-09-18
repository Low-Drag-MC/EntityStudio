package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The gameplay ability asset — {@code .es_ability.nbt} files.
 *
 * <p>⚠️ As with an effect, the ability's <b>id is the file's name</b>: renaming the asset renames
 * the ability and nothing inside has to be kept in agreement.
 */
public class AbilityResource extends Resource<AbilityDocument> {

    public static final AbilityResource INSTANCE = new AbilityResource();

    protected AbilityResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return Icons.FILE;
    }

    @Override
    public String getName() {
        return AbilityCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<AbilityDocument> createResourceProviderContainer(
            IResourceProvider<AbilityDocument> provider) {
        return new InputAssetContainer<>(provider, getIcon(), AbilityDocument::new, AbilityDocument::copy);
    }

    @Override
    public Tag serializeResource(AbilityDocument value, HolderLookup.Provider provider) {
        return AbilityCodec.write(value.toDef(""));
    }

    @Override
    public AbilityDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new AbilityDocument();
        }
        return AbilityDocument.of(AbilityCodec.read("", tag));
    }
}
