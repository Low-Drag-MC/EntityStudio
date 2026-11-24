package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;

/**
 * The built-in player's materials, by the slot names its model file gives them.
 *
 * <p>The skin is the engine's player material ({@value MaterialData#PLAYER}): the wearer's own skin. The second layer
 * ({@value PlayerModelAssets#LAYER_MATERIAL}) is the same texture drawn as vanilla draws the whole player
 * ({@code RenderType.entityTranslucent}): both faces, blended, so a hat's inside shows through its gaps and a
 * half-transparent pixel stays so. The base layer keeps cutout and culling: vanilla makes those regions of every skin
 * opaque when it loads one, and a closed box shows no inside.
 *
 * <p>The armour, cape and elytra slots are the engine's built-in materials, which draw them as vanilla does, when
 * vanilla would.
 */
public final class PlayerMaterials {

    public static final String SKIN = "skin";
    public static final String SKIN_LAYER = "skin_layer";

    private PlayerMaterials() {}

    /** The built-in material a slot of the model file is filled with, by name. */
    public static String materialFor(String slot) {
        return switch (slot) {
            case SKIN -> MaterialData.PLAYER;
            case SKIN_LAYER -> PlayerModelAssets.LAYER_MATERIAL;
            case "armor_head" -> RuntimeMaterials.ARMOR.get(ArmorSlot.HEAD);
            case "armor_chest" -> RuntimeMaterials.ARMOR.get(ArmorSlot.CHEST);
            case "armor_legs" -> RuntimeMaterials.ARMOR.get(ArmorSlot.LEGS);
            case "armor_feet" -> RuntimeMaterials.ARMOR.get(ArmorSlot.FEET);
            case "player_cape" -> RuntimeMaterials.PLAYER_CAPE;
            case "worn_elytra" -> RuntimeMaterials.ELYTRA;
            default -> throw new IllegalArgumentException("the built-in player model has no material slot " + slot);
        };
    }

    static Material layer() {
        return MaterialData.player()
                .withName(PlayerModelAssets.LAYER_MATERIAL)
                .withBlend(BlendMode.TRANSLUCENT)
                .withTwoSided(true);
    }
}
