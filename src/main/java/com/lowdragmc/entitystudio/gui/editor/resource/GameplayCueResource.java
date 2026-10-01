package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The cue notify asset — {@code .es_gameplay_cue.nbt} files: what a cue tag looks like (doc 33 §28). Double-click opens
 * it in its own tab, as an effect does.
 */
public class GameplayCueResource extends Resource<GameplayCueDocument> {

    public static final GameplayCueResource INSTANCE = new GameplayCueResource();

    protected GameplayCueResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return Icons.EYE;
    }

    @Override
    public String getName() {
        return GameplayCueNotifyCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<GameplayCueDocument> createResourceProviderContainer(
            IResourceProvider<GameplayCueDocument> provider) {
        return new InputAssetContainer<>(provider, getIcon(), GameplayCueDocument::new, GameplayCueDocument::copy);
    }

    @Override
    public Tag serializeResource(GameplayCueDocument value, HolderLookup.Provider provider) {
        return GameplayCueNotifyCodec.write(value.toDef());
    }

    @Override
    public GameplayCueDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? GameplayCueDocument.of(GameplayCueNotifyCodec.read(tag))
                : new GameplayCueDocument();
    }
}
