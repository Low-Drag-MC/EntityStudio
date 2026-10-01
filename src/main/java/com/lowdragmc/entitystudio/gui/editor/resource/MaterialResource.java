package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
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

/** Project container for {@link Material} assets — every kind of material (design doc 48 §5.2). */
public class MaterialResource extends Resource<Material> {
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
     * The materials every installation has: {@link MaterialData#PLAYER}, the wearer's own skin;
     * {@link MaterialData#WORLD_UI}, the object's World UI; one {@code es:equipped_armor} material per
     * armor slot; and the enchantment glint. Built-ins for the reason the built-in inputs are: they
     * exist whether or not any code has run, cannot be deleted out from under a prefab that names them,
     * and resolve on a client that never opened the editor.
     */
    @Override
    public void buildBuiltin(BuiltinResourceProvider<Material> provider) {
        provider.addResource(MaterialData.PLAYER, MaterialData.player());
        provider.addResource(MaterialData.WORLD_UI, MaterialData.worldUi());
        for (ArmorSlot slot : ArmorSlot.values()) {
            provider.addResource(RuntimeMaterials.ARMOR.get(slot), RuntimeMaterials.armor(slot));
        }
        provider.addResource(RuntimeMaterials.ENCHANT_GLINT, RuntimeMaterials.enchantGlint());
    }

    @Override
    public Tag serializeResource(Material material, HolderLookup.Provider provider) {
        return MaterialCodec.write(material);
    }

    @Override
    public Material deserializeResource(Tag tag, HolderLookup.Provider provider) {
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
    public ResourceProviderContainer<Material> createResourceProviderContainer(IResourceProvider<Material> provider) {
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
    public void importFile(ResourceImportContext<Material> context) {
        if (ModelImport.canImport(context.getFile())) {
            ModelImportDialog.importInto(context, ImportedKind.MATERIAL);
        } else {
            super.importFile(context);
        }
    }

    /**
     * A shader material's tile is its base colour; any other kind draws what the game decides at the
     * draw, so its tile is the material icon. The stale-texture case self-heals: a reimport rewrites the
     * cache files and the tile is rebuilt.
     */
    static IGuiTexture previewTexture(@Nullable Material asset) {
        if (!(asset instanceof MaterialData material)) {
            return Icons.MATERIAL;
        }
        int tint = colorARGB(material.tint());
        if (material.baseColor().isEmpty()) {
            return new ColorRectTexture(tint);
        }
        // a tile has no wearer: a source answers for the person looking, as the preview does
        return tileOf(TextureSourceResolvers.resolve(material.baseColor(),
                MaterialParam.UnboundTexture.MISSING, MaterialDrawContext.NONE)).setColor(tint);
    }

    /** What the UVs cover, as a tile: the whole texture, or a sprite's part of its atlas. */
    static SpriteTexture tileOf(ResolvedTexture texture) {
        SpriteTexture tile = SpriteTexture.of(texture.texture());
        if (!texture.isWhole()) {
            var size = tile.getImageSize();
            tile.setSprite(Math.round(texture.u0() * size.width), Math.round(texture.v0() * size.height),
                    Math.round((texture.u1() - texture.u0()) * size.width),
                    Math.round((texture.v1() - texture.v0()) * size.height));
        }
        return tile;
    }

    private static int colorARGB(float[] rgba) {
        int r = Mth.clamp((int) (rgba[0] * 255), 0, 255);
        int g = Mth.clamp((int) (rgba[1] * 255), 0, 255);
        int b = Mth.clamp((int) (rgba[2] * 255), 0, 255);
        int a = Mth.clamp((int) (rgba[3] * 255), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
