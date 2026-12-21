package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import net.minecraft.resources.ResourceLocation;

/**
 * The damage numbers on their own, to mount on a player and try, and the look they use unless told otherwise:
 *
 * <pre>{@code /es mount @s damage_numbers es:damage_numbers additive}</pre>
 */
public final class DamageNumberPresets {

    /**
     * The built-in look: the bars' own digits ({@code es:bar_digits}) at twice their size with a dark outline, by kind
     * of damage in colour, a critical hit larger. Its interface is built by the client.
     */
    public static final String DIGITS = "es:damage_numbers/digits";

    public static final ResourceLocation PREFAB =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "damage_numbers");

    private DamageNumberPresets() {}

    /** From common setup, both sides. Idempotent. */
    public static void register() {
        Prefabs.register(PREFAB, () -> {
            ESObject root = new ESObject("DamageNumbers");
            root.addComponent(new DamageNumbersComponent());
            return root;
        });
    }
}
