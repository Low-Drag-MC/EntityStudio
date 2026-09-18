package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The gameplay effect asset — {@code .es_effect.nbt} files.
 *
 * <p>An effect is the noun the gameplay layer is built out of: damage is one, a poison is one, a
 * cooldown is one, the cost of an ability is one. Making it an asset rather than a class is the
 * point — doc 33 §4.3 — because the alternative is Unreal's, where adding a new kind of damage to a
 * shipped game is a code change.
 *
 * <p>⚠️ The effect's <b>id is the file's name</b>, not a field inside it. Renaming the asset renames
 * the effect, and nothing in the payload has to be kept in agreement with it — the same rule clips
 * and montages follow.
 */
public class EffectResource extends Resource<EffectDocument> {

    public static final EffectResource INSTANCE = new EffectResource();

    protected EffectResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return Icons.FILE;
    }

    @Override
    public String getName() {
        return EffectCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<EffectDocument> createResourceProviderContainer(
            IResourceProvider<EffectDocument> provider) {
        return new InputAssetContainer<>(provider, getIcon(), EffectDocument::new, EffectDocument::copy);
    }

    @Override
    public Tag serializeResource(EffectDocument value, HolderLookup.Provider provider) {
        // the id is the file's, so anything will do here — the codec does not write it
        return EffectCodec.write(value.toDef(""));
    }

    @Override
    public EffectDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new EffectDocument();
        }
        return EffectDocument.of(EffectCodec.read("", tag));
    }
}
