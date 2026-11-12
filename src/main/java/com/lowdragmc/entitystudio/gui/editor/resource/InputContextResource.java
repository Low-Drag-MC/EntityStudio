package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The Input Context asset — Unreal's {@code UInputMappingContext}: which key means which action,
 * while this context is pushed.
 *
 * <p>Separate from the action for the reason {@link InputContextDef} states: "Space" is jump on
 * foot and dismount on a horse, and the action is the same object throughout.
 *
 * <p>{@code Resource<InputContextDef>} — see {@link InputActionResource} for why it was a tag.
 */
public class InputContextResource extends Resource<InputContextDef> {

    public static final InputContextResource INSTANCE = new InputContextResource();

    protected InputContextResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.INPUT_CONTEXT;
    }

    @Override
    public String getName() {
        return "es_input_context";
    }

    /** Double-click puts the bindings list in the Inspector — see {@link InputAssetContainer}. */
    @Override
    public ResourceProviderContainer<InputContextDef> createResourceProviderContainer(
            IResourceProvider<InputContextDef> provider) {
        return new InputAssetContainer<>(
                provider,
                getIcon(),
                ESIcons.INPUT_CONTEXT_BG,
                InputContextDef::new,
                def -> InputCodecs.readContext(InputCodecs.writeContext(def)));
    }

    /** The default controls, as a built-in — see {@link BuiltinInputs}. */
    @Override
    public void buildBuiltin(BuiltinResourceProvider<InputContextDef> provider) {
        BuiltinInputs.contexts().forEach(provider::addResource);
    }

    @Override
    public Tag serializeResource(InputContextDef value, HolderLookup.Provider provider) {
        return InputCodecs.writeContext(value);
    }

    @Override
    public InputContextDef deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? InputCodecs.readContext(tag) : new InputContextDef();
    }
}
