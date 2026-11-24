package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * An elytra the wearer has on, drawn on a mesh whose UVs follow vanilla's elytra sheet (64×32, the wings of
 * {@code ElytraModel}) — the built-in {@code es:equipped_elytra} kind of material.
 *
 * <p>What it draws is decided on the client, draw by draw, as vanilla's {@code ElytraLayer} decides: nothing unless
 * the chest slot holds an elytra; then a player's own elytra picture, or their cape's if they show it, or the elytra's
 * own; cut out, both faces; and the glint when the item has one.
 */
public final class EquippedElytraMaterial extends ConfiguredMaterial {

    public static final MaterialType<EquippedElytraMaterial> TYPE = MaterialTypes.register(
            type("es:equipped_elytra", EquippedElytraMaterial.class, EquippedElytraMaterial::new));

    @Configurable(name = "es.material.armor.show_glint", tips = "es.material.elytra.show_glint.tip")
    private boolean showGlint = true;

    @Override
    public MaterialType<?> materialType() {
        return TYPE;
    }

    public boolean showGlint() {
        return showGlint;
    }
}
