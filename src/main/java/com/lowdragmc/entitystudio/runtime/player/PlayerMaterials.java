package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's materials, by the slot names its model file gives them.
 *
 * <p>The skin is the engine's player material: the wearer's own skin. The second layer is the same texture drawn as
 * vanilla draws the whole player ({@code RenderType.entityTranslucent}): both faces, blended, so a hat's inside shows
 * through its gaps and a half-transparent pixel stays half transparent. The base layer keeps cutout and culling:
 * vanilla makes those regions of every skin opaque when it loads one, and a closed box shows no inside.
 *
 * <p>The armour slots are the engine's equipped-armour materials, which draw nothing when the slot is empty.
 */
public final class PlayerMaterials {

    public static final String SKIN = "skin";
    public static final String SKIN_LAYER = "skin_layer";

    private PlayerMaterials() {}

    @Nullable
    static Material create(String slot) {
        return switch (slot) {
            case SKIN -> MaterialData.player();
            case SKIN_LAYER ->
                MaterialData.player()
                        .withName(MaterialData.PLAYER + "_layer")
                        .withBlend(BlendMode.TRANSLUCENT)
                        .withTwoSided(true);
            case "armor_head" -> RuntimeMaterials.armor(ArmorSlot.HEAD);
            case "armor_chest" -> RuntimeMaterials.armor(ArmorSlot.CHEST);
            case "armor_legs" -> RuntimeMaterials.armor(ArmorSlot.LEGS);
            case "armor_feet" -> RuntimeMaterials.armor(ArmorSlot.FEET);
            default -> null;
        };
    }
}
