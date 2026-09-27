package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.client.render.TextureSources;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/** Project container for {@link MaterialData} assets (.esmat payloads). */
public class MaterialResource extends Resource<MaterialData> {
    public static final MaterialResource INSTANCE = new MaterialResource();

    @Override
    public IGuiTexture getIcon() {
        return Icons.MATERIAL;
    }

    @Override
    public String getName() {
        return "es_material";
    }

    /**
     * The materials every installation has: {@link MaterialData#PLAYER}, the wearer's own skin, and
     * {@link MaterialData#WORLD_UI}, the object's World UI. Built-ins for the reason the built-in
     * inputs are: they exist whether or not any code has run, cannot be deleted out from under a
     * prefab that names them, and resolve on a client that never opened the editor.
     */
    @Override
    public void buildBuiltin(BuiltinResourceProvider<MaterialData> provider) {
        provider.addResource(MaterialData.PLAYER, MaterialData.player());
        provider.addResource(MaterialData.WORLD_UI, MaterialData.worldUi());
    }

    @Override
    public Tag serializeResource(MaterialData material, HolderLookup.Provider provider) {
        return MaterialCodec.write(material);
    }

    @Override
    public MaterialData deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            return MaterialCodec.read(compound);
        }
        return MaterialData.defaultMaterial("material");
    }

    /**
     * Tiles show the base color texture (tinted by the base color), or a flat swatch when untextured;
     * {@code +} creates a material and a double-click edits one — see {@link MaterialAssetContainer}.
     */
    @Override
    public ResourceProviderContainer<MaterialData> createResourceProviderContainer(IResourceProvider<MaterialData> provider) {
        return new MaterialAssetContainer(provider);
    }

    /**
     * Material files, and model files — whose materials the import dialog writes out, each with its
     * textures beside it.
     */
    @Override
    public boolean canImportFile(File file) {
        return super.canImportFile(file) || ModelImport.canImport(file);
    }

    @Override
    public void importFile(ResourceImportContext<MaterialData> context) {
        if (ModelImport.canImport(context.getFile())) {
            ModelImportDialog.importInto(context, ImportedKind.MATERIAL);
        } else {
            super.importFile(context);
        }
    }

    /** The stale-texture case self-heals: a reimport rewrites the cache files and the tile is rebuilt. */
    static IGuiTexture previewTexture(@Nullable MaterialData material) {
        if (material == null) {
            return Icons.MATERIAL;
        }
        int tint = colorARGB(material.tint());
        if (material.baseColor().isEmpty()) {
            return new ColorRectTexture(tint);
        }
        // a tile has no wearer: an engine source answers for the person looking, as the preview does
        return SpriteTexture.of(TextureSources.resolve(material.baseColor(), null, null)).setColor(tint);
    }

    private static int colorARGB(float[] rgba) {
        int r = Mth.clamp((int) (rgba[0] * 255), 0, 255);
        int g = Mth.clamp((int) (rgba[1] * 255), 0, 255);
        int b = Mth.clamp((int) (rgba[2] * 255), 0, 255);
        int a = Mth.clamp((int) (rgba[3] * 255), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
