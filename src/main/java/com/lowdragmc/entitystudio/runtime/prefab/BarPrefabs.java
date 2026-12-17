package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarsComponent;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import net.minecraft.resources.ResourceLocation;

/**
 * The bar components on their own, to mount on any body and see them work — mounted {@code additive}, which draws and
 * touches nothing else:
 *
 * <pre>{@code
 * /es mount @s bars es:hud_bars additive
 * /es mount @e[type=zombie] bars es:world_bars additive
 * }</pre>
 */
public final class BarPrefabs {

    public static final ResourceLocation HUD = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_bars");
    public static final ResourceLocation WORLD =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_bars");

    private BarPrefabs() {}

    public static void register() {
        Prefabs.register(HUD, () -> {
            ESObject root = new ESObject("HUDBars");
            root.addComponent(new HUDBarsComponent());
            return root;
        });
        Prefabs.register(WORLD, () -> {
            ESObject root = new ESObject("WorldBars");
            root.addComponent(new WorldBarsComponent());
            return root;
        });
    }
}
