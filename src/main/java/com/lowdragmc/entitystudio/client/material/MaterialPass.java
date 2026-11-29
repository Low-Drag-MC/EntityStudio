package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One draw of a section's geometry: a shader material, and what the drawer needs to know about it
 * beyond its look (design doc 48 §5.4). A section draws its slot's passes and then its overlays',
 * in that order, over the same vertices.
 *
 * @param overlay  drawn over what is already there and nothing more — Unreal's overlay batch: it casts
 *                 no shadow, and it is cut at the renderer's overlay draw distance
 * @param packItem the item a shader pack is told this draw is ({@code currentRenderedItemId}) — an
 *                 armor piece's item, a trim's {@code minecraft:trim_<material>}; null for none
 */
public record MaterialPass(
        MaterialData material,
        boolean overlay,
        @Nullable ResourceLocation packItem,
        @Nullable CustomShader customShader) {

    public MaterialPass(MaterialData material, boolean overlay, @Nullable ResourceLocation packItem) {
        this(material, overlay, packItem, null);
    }

    public static MaterialPass of(MaterialData material) {
        return new MaterialPass(material, false, null, null);
    }

    public static MaterialPass ofCustom(MaterialData material, CustomShader customShader) {
        return new MaterialPass(material, false, null, customShader);
    }

    /** The same pass as an overlay — what every pass of a material in an overlay list becomes. */
    public MaterialPass asOverlay() {
        return overlay ? this : new MaterialPass(material, true, packItem, customShader);
    }
}
