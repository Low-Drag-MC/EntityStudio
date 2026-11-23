package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The Input Action asset: Unreal's {@code UInputAction}, as a browsable library resource.
 *
 * <p>One asset = one thing the game can be asked to do ("Jump", "Move", "Prone"). It names no key; that is
 * {@link InputContextResource}'s job, and keeping them apart lets the same action mean the same thing while bound to
 * different keys in different situations.
 *
 * <p>{@code Resource<InputActionDef>}, not {@code Resource<CompoundTag>}. It was the tag while the definition lived in
 * {@code core}, which may not name Minecraft, and everything downstream paid for that: the runtime decoded a tag on
 * every lookup, the built-ins were kept encoded, and the inspector was hand-written because the definition could not
 * implement {@code IConfigurable}. The definition is now the asset, and this class only puts it on disk.
 */
public class InputActionResource extends Resource<InputActionDef> {

    public static final InputActionResource INSTANCE = new InputActionResource();

    protected InputActionResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.INPUT_ACTION;
    }

    @Override
    public String getName() {
        return "es_input_action";
    }

    /** Double-click puts the definition's own fields in the Inspector ({@link InputAssetContainer}). */
    @Override
    public ResourceProviderContainer<InputActionDef> createResourceProviderContainer(
            IResourceProvider<InputActionDef> provider) {
        return RegisteredFolders.decorate(new InputAssetContainer<>(
                provider,
                getIcon(),
                ESIcons.INPUT_ACTION_BG,
                InputActionDef::new,
                def -> InputCodecs.readAction(InputCodecs.writeAction(def))));
    }

    @Override
    public Tag serializeResource(InputActionDef value, HolderLookup.Provider provider) {
        return InputCodecs.writeAction(value);
    }

    @Override
    public InputActionDef deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? InputCodecs.readAction(tag) : new InputActionDef();
    }
}
