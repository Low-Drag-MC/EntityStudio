package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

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

    /** Tiles show the base color texture (tinted by the base color), or a flat swatch when untextured. */
    @Override
    public ResourceProviderContainer<MaterialData> createResourceProviderContainer(IResourceProvider<MaterialData> provider) {
        var container = super.createResourceProviderContainer(provider);
        // drag a material tile onto a renderer's material slot (AssetRefConfigurator) to assign it
        container.setOnDragProvider(provider::getResource);
        container.setUiSupplier(path -> new UIElement().layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                }).style(style -> style.backgroundTexture(previewTexture(provider.getResource(path)))));
        return container;
    }

    /** The stale-texture case self-heals: a reimport rewrites the cache files and the tile is rebuilt. */
    private static IGuiTexture previewTexture(@Nullable MaterialData material) {
        if (material == null) {
            return Icons.MATERIAL;
        }
        int tint = colorARGB(material.baseColor());
        if (material.baseColorTex().isEmpty()) {
            return new ColorRectTexture(tint);
        }
        return SpriteTexture.of(ESTextureCache.get(material.baseColorTex())).setColor(tint);
    }

    private static int colorARGB(float[] rgba) {
        int r = Mth.clamp((int) (rgba[0] * 255), 0, 255);
        int g = Mth.clamp((int) (rgba[1] * 255), 0, 255);
        int b = Mth.clamp((int) (rgba[2] * 255), 0, 255);
        int a = Mth.clamp((int) (rgba[3] * 255), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
