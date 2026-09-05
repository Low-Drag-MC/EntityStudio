package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.material.AlphaMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.util.Mth;

/**
 * A material as the Inspector edits it — the rows of {@link MaterialData}, which is a record in
 * {@code core} and so cannot carry {@code @Configurable} itself.
 *
 * <p>Two rows where the record has one field: the base color texture is either a texture name or
 * <b>the wearer's own skin</b> ({@link MaterialData#PLAYER_SKIN}), and a checkbox says which. Typing
 * the sentinel into a text field is not a thing anybody should have to know.
 *
 * <p>Colours are ARGB ints here and float arrays there, because that is what a colour picker edits
 * and what a shader reads.
 */
public final class MaterialDocument implements IConfigurable {

    @Configurable(name = "es.material.texture", tips = "es.material.texture.tip")
    public String texture = "";

    @Configurable(name = "es.material.player_skin", tips = "es.material.player_skin.tip")
    public boolean playerSkin;

    @Configurable(name = "es.material.color", tips = "es.material.color.tip")
    @ConfigColor
    public int color = 0xFFFFFFFF;

    @Configurable(name = "es.material.alpha_mode", tips = "es.material.alpha_mode.tip")
    public AlphaMode alphaMode = AlphaMode.OPAQUE;

    @Configurable(name = "es.material.alpha_cutoff", tips = "es.material.alpha_cutoff.tip")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float alphaCutoff = 0.5f;

    @Configurable(name = "es.material.double_sided", tips = "es.material.double_sided.tip")
    public boolean doubleSided;

    @Configurable(name = "es.material.emissive_texture", tips = "es.material.emissive_texture.tip")
    public String emissiveTexture = "";

    @Configurable(name = "es.material.emissive", tips = "es.material.emissive.tip")
    @ConfigColor
    public int emissive = 0xFF000000;

    /** Kept, not edited: the name is the asset's, and the tile renames it. */
    private String name = "material";

    public static MaterialDocument of(MaterialData data) {
        MaterialDocument document = new MaterialDocument();
        document.name = data.name();
        document.playerSkin = data.usesPlayerSkin();
        document.texture = document.playerSkin ? "" : data.baseColorTex();
        document.color = argb(data.baseColor());
        document.alphaMode = data.alphaMode();
        document.alphaCutoff = data.alphaCutoff();
        document.doubleSided = data.doubleSided();
        document.emissiveTexture = data.emissiveTex();
        document.emissive = 0xFF000000 | argb(new float[]{data.emissive()[0], data.emissive()[1],
                data.emissive()[2], 1f});
        return document;
    }

    public MaterialData toData() {
        return new MaterialData(name, playerSkin ? MaterialData.PLAYER_SKIN : texture,
                rgba(color),
                emissiveTexture,
                new float[]{channel(emissive, 16), channel(emissive, 8), channel(emissive, 0)},
                alphaMode, alphaCutoff, doubleSided);
    }

    public String name() {
        return name;
    }

    static int argb(float[] rgba) {
        int r = Mth.clamp(Math.round(rgba[0] * 255), 0, 255);
        int g = Mth.clamp(Math.round(rgba[1] * 255), 0, 255);
        int b = Mth.clamp(Math.round(rgba[2] * 255), 0, 255);
        int a = Mth.clamp(Math.round(rgba[3] * 255), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static float[] rgba(int argb) {
        return new float[]{channel(argb, 16), channel(argb, 8), channel(argb, 0), channel(argb, 24)};
    }

    private static float channel(int argb, int shift) {
        return ((argb >>> shift) & 0xFF) / 255f;
    }
}
