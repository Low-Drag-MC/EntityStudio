package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;

/**
 * The wearer's cape, drawn on a mesh whose UVs follow vanilla's cape sheet (64×32, the cloak box of
 * {@code PlayerModel} at its origin) — the built-in {@code es:player_cape} kind of material.
 *
 * <p>What it draws is decided on the client, draw by draw, as vanilla's {@code CapeLayer} decides: nothing on a
 * wearer who is invisible, has switched the cape off in Skin Customisation, has no cape, or wears an elytra (which
 * takes the cape's picture instead); otherwise the cape, opaque. On anything but a player, the cape of the person
 * looking, as the player skin material shows their skin.
 */
public final class PlayerCapeMaterial extends ConfiguredMaterial {

    public static final MaterialType<PlayerCapeMaterial> TYPE =
            MaterialTypes.register(type("es:player_cape", PlayerCapeMaterial.class, PlayerCapeMaterial::new));

    @Override
    public MaterialType<?> materialType() {
        return TYPE;
    }
}
