package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.combo.ComboGraphContainer;
import com.lowdragmc.entitystudio.runtime.asset.ComboGraphCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A combo graph (doc 57 §11): a character's moves and the ways from one to the next, as a browsable library
 * resource. The ability that names it runs it ({@code AbilitySettings.comboGraph}). A double-click opens it in its
 * own tab ({@link ComboGraphContainer}).
 */
public class ComboGraphResource extends Resource<ComboGraph> {

    public static final ComboGraphResource INSTANCE = new ComboGraphResource();

    protected ComboGraphResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.COMBO_GRAPH;
    }

    @Override
    public String getName() {
        return ComboGraphCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<ComboGraph> createResourceProviderContainer(
            IResourceProvider<ComboGraph> provider) {
        return RegisteredFolders.decorate(new ComboGraphContainer(provider));
    }

    @Override
    public Tag serializeResource(ComboGraph value, HolderLookup.Provider provider) {
        return ComboGraphCodec.write(value);
    }

    @Override
    public ComboGraph deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return ComboGraphCodec.read(nbt instanceof CompoundTag tag ? tag : null);
    }

    /** A detached copy: what an editor tab edits, and what a save puts in the library. */
    public static ComboGraph copyOf(ComboGraph graph) {
        return ComboGraphCodec.read(ComboGraphCodec.write(graph));
    }
}
