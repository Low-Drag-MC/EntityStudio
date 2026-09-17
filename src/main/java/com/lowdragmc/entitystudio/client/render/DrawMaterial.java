package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What a material means to one draw: a texture, a tint, and the three fixed-function switches.
 *
 * <p>It exists because those switches were being decided in two places and honoured in neither.
 * {@code RenderState} has carried {@code blend}, {@code twoSided} and {@code cutoff} since the
 * material system was written — they are the three things Unreal lets a material instance override
 * on top of its parent, and the inspector has a row for each — and the renderer read exactly one of
 * them. Every draw was hard-coded two-sided with a cutoff of 0.1, so an author could set those rows
 * to anything at all and watch nothing happen.
 *
 * <p>One record, resolved once per section, and the GL state applied from it — so the batched path
 * and the single-subject path cannot disagree about what a material said, which is the whole reason
 * the editor preview is allowed to stand in for the game.
 *
 * @param cutoff the alpha below which a pixel is discarded, <b>already reduced to what the shader
 *               should use</b> — see {@link #discardBelow}, which is where a blend mode becomes a
 *               number and the one place the fragment shader is kept free of a mode enum
 */
public record DrawMaterial(ResourceLocation texture, float r, float g, float b, float a,
                           BlendMode blend, boolean twoSided, float cutoff) {

    /**
     * What an unassigned material slot draws as: the missing texture, untinted, and the state the
     * renderer used before any of this was honoured.
     *
     * <p>Unassigned renders visibly unassigned rather than silently falling back to whatever the
     * mesh file happened to carry (Unity {@code sharedMaterials} semantics), so the point is to be
     * seen — which means two-sided, because a slot that is wrong on one side and invisible on the
     * other is harder to notice than one that is simply wrong.
     */
    public static final DrawMaterial UNASSIGNED = new DrawMaterial(
            MissingTextureAtlasSprite.getLocation(), 1f, 1f, 1f, 1f, BlendMode.CUTOUT, true, 0.1f);

    /**
     * Resolves a material for this wearer, or {@link #UNASSIGNED} for a slot with none.
     *
     * @param wearer whose skin to use when the base colour is bound to it — a material may name the
     *               wearer's own skin, and which texture that is depends on who is wearing the mesh
     */
    public static DrawMaterial of(@Nullable MaterialData material, @Nullable Entity wearer) {
        if (material == null) {
            return UNASSIGNED;
        }
        // the base colour by whatever its binding means — a texture by name, or a source the game
        // supplies for this wearer, asked per draw and never cached by name
        ResourceLocation texture = TextureSources.resolve(material.baseColor(), wearer);
        float[] tint = material.tint();
        BlendMode blend = material.blend();
        return new DrawMaterial(texture, tint[0], tint[1], tint[2], tint[3], blend,
                material.twoSided(), discardBelow(blend, material.cutoff()));
    }

    /**
     * The alpha a pixel has to reach to survive, for a mode — <b>Minecraft's own table, shader for
     * shader</b>.
     *
     * <p>Every entity shader the game ships discards below {@value #BLEND_FLOOR} except the three
     * genuinely opaque ones: {@code rendertype_entity_solid}, {@code _alpha} and {@code _no_outline}
     * discard nothing, and <b>every cutout and every translucent one discards below
     * {@value #BLEND_FLOOR}</b> — {@code rendertype_entity_translucent}, {@code _translucent_cull}
     * and {@code _translucent_emissive} included. So "it blends" does not mean "it keeps its
     * invisible pixels" here, and it never did.
     *
     * <p>⚠️⚠️⚠️ <b>This is the line that cost a release.</b> It used to read "a mode that does not
     * mask discards nothing", which sent zero for translucent — and a translucent pixel that is not
     * discarded still <b>writes depth</b>, so the invisible half of every quad punched a hole in
     * whatever was drawn after it. What a player saw was water and the shadow under a character's
     * own feet disappearing behind an invisible rectangle. Every glTF exported with {@code alphaMode:
     * BLEND} is affected, which is most of them: of the nine sources in the dev library, six say
     * BLEND, and three of those are the shipped example characters.
     *
     * <p>It reads as a depth bug and is not one: depth writes are right for an entity here, because
     * that is what the game does with its own translucent entities. What was wrong is that we were
     * the only entity shader in the game keeping a fully transparent texel.
     */
    static float discardBelow(BlendMode blend, float cutoff) {
        return switch (blend) {
            case OPAQUE -> 0f;
            case CUTOUT -> cutoff;
            case TRANSLUCENT, ADDITIVE -> BLEND_FLOOR;
        };
    }

    /** What every cutout and translucent entity shader in the game discards below. */
    public static final float BLEND_FLOOR = 0.1f;

    /** Whether this material blends with what is behind it — what a batcher groups on. */
    public boolean blends() {
        return blend == BlendMode.TRANSLUCENT || blend == BlendMode.ADDITIVE;
    }

    /**
     * Sets the two pieces of fixed-function state a material owns.
     *
     * <p>⚠️ Not depth, and not the write mask. Those belong to the shader and to the pass — a
     * material that could turn off depth testing would be a material that can draw a character
     * through a wall, and Unreal draws the same line ({@code FMaterialInstanceBasePropertyOverrides}
     * is blend mode, two-sidedness and the mask clip value, and nothing else about the pipeline).
     */
    public void applyState() {
        if (twoSided) {
            RenderSystem.disableCull();
        } else {
            RenderSystem.enableCull();
        }
        switch (blend) {
            case TRANSLUCENT -> {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
            }
            case ADDITIVE -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(
                        com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                        com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE,
                        com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ZERO,
                        com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
            }
            default -> RenderSystem.disableBlend();
        }
    }
}
