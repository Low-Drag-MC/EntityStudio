package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonProviderContainer;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.io.File;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Project container for {@link Skeleton} assets.
 *
 * <p>Rigs arrive by import and live in {@code cache/}, so there is no add menu, but they are not inert:
 * {@link SkeletonProviderContainer} opens one read-only and LDLib2's Copy entry forks it into a writable provider,
 * which is where an author adds the per-bone tables Unreal keeps on a Skeleton.
 */
public class SkeletonResource extends Resource<Skeleton> {
    public static final SkeletonResource INSTANCE = new SkeletonResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.SKELETON;
    }

    @Override
    public String getName() {
        return "es_skeleton";
    }

    @Override
    public Tag serializeResource(Skeleton skeleton, HolderLookup.Provider provider) {
        return SkeletonCodec.write(skeleton);
    }

    @Override
    public Skeleton deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            return SkeletonCodec.read(compound);
        }
        return new Skeleton(new Joint[] {new Joint("Root", -1)}, new LocalPose(1));
    }

    @Override
    public ResourceProviderContainer<Skeleton> createResourceProviderContainer(IResourceProvider<Skeleton> provider) {
        var container = new SkeletonProviderContainer(provider);
        container.setOnMenu((c, menu) -> ModelImportDialog.importMenu(c, menu, ImportedKind.SKELETON));
        return RegisteredFolders.decorate(container);
    }

    /** Skeleton files, and model files, whose rig the import dialog writes out as a skeleton. */
    @Override
    public boolean canImportFile(File file) {
        return super.canImportFile(file) || ModelImport.canImport(file);
    }

    @Override
    public void importFile(ResourceImportContext<Skeleton> context) {
        if (ModelImport.canImport(context.getFile())) {
            ModelImportDialog.importInto(context, ImportedKind.SKELETON);
        } else {
            super.importFile(context);
        }
    }
}
