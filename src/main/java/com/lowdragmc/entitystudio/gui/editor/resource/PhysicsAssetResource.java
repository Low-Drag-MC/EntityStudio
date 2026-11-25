package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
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
 * Physics assets (doc 56 §17.2): rigid bodies on a skeleton's bones and the joints between them, as a library
 * resource. {@code +} makes an empty one, a double-click opens the physics asset editor
 * ({@link PhysicsAssetContainer}).
 */
public class PhysicsAssetResource extends Resource<PhysicsAsset> {

    public static final PhysicsAssetResource INSTANCE = new PhysicsAssetResource();

    protected PhysicsAssetResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.PHYSICS_ASSET;
    }

    @Override
    public String getName() {
        return PhysicsAssetCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<PhysicsAsset> createResourceProviderContainer(
            IResourceProvider<PhysicsAsset> provider) {
        var container = new PhysicsAssetContainer(provider);
        container.setOnMenu((c, menu) -> ModelImportDialog.importMenu(c, menu, ImportedKind.PHYSICS));
        return RegisteredFolders.decorate(container);
    }

    /** Physics asset files, and model files: the physics asset their import makes. */
    @Override
    public boolean canImportFile(File file) {
        return super.canImportFile(file) || ModelImport.canImport(file);
    }

    @Override
    public void importFile(ResourceImportContext<PhysicsAsset> context) {
        if (ModelImport.canImport(context.getFile())) {
            ModelImportDialog.importInto(context, ImportedKind.PHYSICS);
        } else {
            super.importFile(context);
        }
    }

    @Override
    public Tag serializeResource(PhysicsAsset value, HolderLookup.Provider provider) {
        return PhysicsAssetCodec.write(value);
    }

    @Override
    public PhysicsAsset deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return PhysicsAssetCodec.read(nbt instanceof CompoundTag tag ? tag : null);
    }
}
