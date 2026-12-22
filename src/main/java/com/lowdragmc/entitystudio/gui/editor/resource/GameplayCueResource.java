package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyCodec;
import com.lowdragmc.entitystudio.runtime.cue.StandardCues;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/**
 * The cue notify asset ({@code .es_gameplay_cue.nbt} files): what a cue tag looks like (doc 33 §29). Double-click
 * opens it in its own tab, as an effect does.
 */
public class GameplayCueResource extends Resource<GameplayCueDocument> {

    public static final GameplayCueResource INSTANCE = new GameplayCueResource();

    protected GameplayCueResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.GAMEPLAY_CUE;
    }

    @Override
    public String getName() {
        return GameplayCueNotifyCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<GameplayCueDocument> createResourceProviderContainer(
            IResourceProvider<GameplayCueDocument> provider) {
        var container = new InputAssetContainer<>(
                provider, getIcon(), ESIcons.GAMEPLAY_CUE_BG, GameplayCueDocument::new, GameplayCueDocument::copy);
        container.setAfterSave((path, saved) -> sayIfTagShared(container, path, saved));
        return RegisteredFolders.decorate(container);
    }

    /**
     * A cue saved with a tag another cue asset already answers is told so: only one of them plays, the one the library
     * lists first, and the other is silent with nothing else saying why. The running game logs it once as well. Not of
     * one that ships, which gives way ({@link StandardCues}).
     */
    private static void sayIfTagShared(
            InputAssetContainer<GameplayCueDocument> container, IResourcePath path, GameplayCueDocument saved) {
        GameplayTag tag = saved.toDef().cueTag();
        Editor editor = container.getEditor();
        if (!tag.isValid() || editor == null || StandardCues.contains(path.getPathWithType(), tag)) {
            return;
        }
        List<String> others = new ArrayList<>();
        for (var entry : AssetLookup.listEntries(INSTANCE)) {
            if (!entry.getKey().getPathWithType().equals(path.getPathWithType())
                    && !StandardCues.contains(entry.getKey().getPathWithType(), tag)
                    && tag.equals(entry.getValue().toDef().cueTag())) {
                others.add(AssetLookup.displayName(entry.getKey()));
            }
        }
        if (!others.isEmpty()) {
            Dialog.showNotification(
                            "es.cue.shared_tag.title",
                            Component.translatable("es.cue.shared_tag", tag.name(), String.join(", ", others))
                                    .getString(),
                            null)
                    .show(editor);
        }
    }

    @Override
    public Tag serializeResource(GameplayCueDocument value, HolderLookup.Provider provider) {
        return GameplayCueNotifyCodec.write(value.toDef());
    }

    @Override
    public GameplayCueDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag
                ? GameplayCueDocument.of(GameplayCueNotifyCodec.read(tag))
                : new GameplayCueDocument();
    }
}
