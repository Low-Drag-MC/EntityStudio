package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.prefab.CodeAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * The built-in kinds of texture source and of material, the shaders that need them, and the built-in
 * material assets made of them. The kinds are registered from common setup ({@link #bootstrap}), before
 * anything reads a material asset, because a kind registered by its class loading would otherwise read
 * back as unknown the first time it was met; the assets are registered with them ({@link #registerAssets}, design
 * doc 48).
 */
public final class RuntimeMaterials {

    private RuntimeMaterials() {}

    /** Vanilla's {@code ItemRenderer.ENCHANTED_GLINT_ENTITY}, named here because that class is a client one. */
    public static final ResourceLocation ENCHANTED_GLINT_ENTITY =
            ResourceLocation.withDefaultNamespace("textures/misc/enchanted_glint_entity.png");

    /**
     * Minecraft's enchantment glint as a shader ({@link BuiltinShaders#GLINT_ID}): vanilla's glint texture
     * by default, added over what is there, both faces, and no depth write — it only lights up the
     * surface already drawn.
     *
     * <p>Depth is tested for equality, as vanilla's {@code armorEntityGlint} does, not less-or-equal as
     * Unreal's overlay pass is. A cutout base discards its transparent pixels and writes no depth there, so
     * less-or-equal lets the glint through those holes onto whatever is behind (it showed below a
     * chestplate's hem where the texture is clear). Equality needs the two passes' depths to agree to the
     * last bit, which is what {@code invariant gl_Position} in every one of our vertex stages is for.
     */
    public static final ShaderDescription GLINT = Shaders.register(new ShaderDescription(
            BuiltinShaders.GLINT_ID,
            List.of(
                    new MaterialParam(
                            BuiltinShaders.BASE_COLOR,
                            MaterialParamType.TEXTURE,
                            // blurred, as every vanilla glint render type asks of it
                            // (TextureStateShard(..., true, false))
                            MaterialValue.texture(
                                    TextureBinding.of(new GameTextureSource(ENCHANTED_GLINT_ENTITY, true))),
                            0f,
                            0f,
                            MaterialParam.UnboundTexture.WHITE),
                    MaterialParam.color(BuiltinShaders.TINT, 1f, 1f, 1f, 1f)),
            new RenderState(BlendMode.ADDITIVE, true, 0.1f),
            ShaderDescription.DepthTest.EQUAL,
            false,
            BuiltinShaders.TINT));

    /**
     * The built-in glint material — what an armor piece with a glint draws over itself, and any mesh can as an overlay.
     */
    public static final String ENCHANT_GLINT = "es_enchant_glint";

    /** The built-in armor materials, one per slot, by name. */
    public static final Map<ArmorSlot, String> ARMOR = Map.of(
            ArmorSlot.HEAD, "es_armor_head",
            ArmorSlot.CHEST, "es_armor_chest",
            ArmorSlot.LEGS, "es_armor_legs",
            ArmorSlot.FEET, "es_armor_feet");

    public static MaterialData enchantGlint() {
        return new MaterialData(ENCHANT_GLINT, BuiltinShaders.GLINT_ID, Map.of(), RenderStateOverrides.NONE);
    }

    public static EquippedArmorMaterial armor(ArmorSlot slot) {
        return (EquippedArmorMaterial) new EquippedArmorMaterial(slot).withName(ARMOR.get(slot));
    }

    public static void bootstrap() {
        BuiltinShaders.bootstrap();
        BuiltinTextureSources.bootstrap();
        touch(GameTextureSource.TYPE, AtlasSpriteSource.TYPE, GLINT, MaterialTypes.SHADER, EquippedArmorMaterial.TYPE);
        registerAssets();
    }

    /**
     * The materials every installation has: {@link MaterialData#PLAYER}, the wearer's own skin;
     * {@link MaterialData#WORLD_UI}, the object's World UI; one armor material per slot; and the glint. Registered
     * code, as a mod's would be: they exist whether or not the editor was opened, cannot be deleted out from under a
     * prefab that names them, and are listed in the Materials page's {@code registered} folder. Idempotent.
     */
    private static void registerAssets() {
        CodeAssets.register(ESAssetKinds.MATERIAL, MaterialData.PLAYER, MaterialData.player());
        CodeAssets.register(ESAssetKinds.MATERIAL, MaterialData.WORLD_UI, MaterialData.worldUi());
        for (ArmorSlot slot : ArmorSlot.values()) {
            CodeAssets.register(ESAssetKinds.MATERIAL, ARMOR.get(slot), armor(slot));
        }
        CodeAssets.register(ESAssetKinds.MATERIAL, ENCHANT_GLINT, enchantGlint());
    }

    private static void touch(Object... registered) {}
}
