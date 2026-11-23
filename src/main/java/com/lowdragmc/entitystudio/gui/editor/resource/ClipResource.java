package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.player.PlayerBuiltins;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.io.File;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Library container for {@link Clip} assets: {@code .es_animation.nbt} files, whose extension is derived from
 * {@link #getName()} by {@link Resource#getFileExtension()}.
 *
 * <p>Most of them are import products under {@code cache/<uuid>/animation/} and so read-only;
 * {@link ClipProviderContainer} is where "double-click opens it, and a copy is how you edit one" lives.
 */
public class ClipResource extends Resource<Clip> {
    public static final ClipResource INSTANCE = new ClipResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.ANIMATION_CLIP;
    }

    @Override
    public String getName() {
        return "es_animation";
    }

    /** And the built-in player's clips ({@link PlayerBuiltins}). */
    @Override
    public void buildBuiltin(ResourceInstance<Clip> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(PlayerBuiltins.provider(instance, ESAssetKinds.CLIP));
    }

    @Override
    public Tag serializeResource(Clip clip, HolderLookup.Provider provider) {
        return ClipCodec.write(clip);
    }

    @Override
    public Clip deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            return ClipCodec.read(compound);
        }
        return new Clip("empty", 1f / 60f, false, new Track[0], Clip.NO_NOTIFIES, null);
    }

    @Override
    public ResourceProviderContainer<Clip> createResourceProviderContainer(IResourceProvider<Clip> provider) {
        return RegisteredFolders.decorate(new ClipProviderContainer(provider));
    }

    /** Clip files, and model files, whose animations the import dialog writes out as clips. */
    @Override
    public boolean canImportFile(File file) {
        return super.canImportFile(file) || ModelImport.canImport(file);
    }

    @Override
    public void importFile(ResourceImportContext<Clip> context) {
        if (ModelImport.canImport(context.getFile())) {
            ModelImportDialog.importInto(context, ImportedKind.ANIMATION);
        } else {
            super.importFile(context);
        }
    }
}
