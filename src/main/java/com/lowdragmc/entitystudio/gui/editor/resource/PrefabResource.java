package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.io.File;

/**
 * Prefabs in the resource library (design doc 17).
 *
 * <p><b>The resource is an index, not a second copy of the data.</b> A prefab IS a document — a
 * file holding one object tree — and the provider surfaces the files that exist rather than
 * storing anything of its own. What being a {@code Resource} buys is everything built on top of
 * that concept: the resource panel, {@code AssetRefConfigurator} pickers, drag-and-drop,
 * {@code IResourcePath} addressing, and therefore an entity that carries a path like every other
 * reference in the system.
 *
 * <p>That is the whole reason this type exists. Prefabs could have stayed plain files, but then
 * every one of those mechanisms would have needed a parallel implementation for exactly one type.
 */
public class PrefabResource extends Resource<PrefabFile> {
    public static final PrefabResource INSTANCE = new PrefabResource();

    protected PrefabResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return Icons.MESH;
    }

    @Override
    public String getName() {
        return "es_prefab";
    }

    @Override
    public com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer<PrefabFile>
            createResourceProviderContainer(
            com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider<PrefabFile> provider) {
        return new PrefabProviderContainer(provider);
    }

    @Override
    public String getFileExtension() {
        return PrefabFile.EXTENSION;
    }

    /**
     * A prefab's content lives in its own file, so the resource value only has to name it.
     *
     * <p>These two exist because {@link Resource} requires them; the provider never round-trips a
     * prefab through them.
     */
    @Override
    public Tag serializeResource(PrefabFile value, HolderLookup.Provider provider) {
        return StringTag.valueOf(value.file().getAbsolutePath());
    }

    @Override
    public PrefabFile deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return new PrefabFile(new File(nbt instanceof CompoundTag ? "" : nbt.getAsString()));
    }
}
