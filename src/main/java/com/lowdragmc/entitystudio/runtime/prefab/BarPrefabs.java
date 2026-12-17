package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.combat.BarTemplates;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarsComponent;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * The bars on their own, to mount on any body and see them work — mounted {@code additive}, which leaves the body's
 * own prefab as it is:
 *
 * <pre>{@code
 * /es mount @s bars es:hud_bars additive
 * /es mount @e[type=zombie] bars es:world_bars additive
 * }</pre>
 *
 * The HUD is a plain {@link HUDComponent} showing the built-in {@link BarTemplates#HUD_COLUMNS}, under vanilla's HUD so
 * its armour and air stand on the bars, with vanilla's hearts and food hidden.
 */
public final class BarPrefabs {

    public static final ResourceLocation HUD = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud_bars");
    public static final ResourceLocation WORLD =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_bars");

    private BarPrefabs() {}

    public static void register() {
        Prefabs.register(HUD, () -> {
            ESObject root = new ESObject("HUDBars");
            HUDComponent hud = new HUDComponent();
            hud.setTemplate(AssetRef.of(BarTemplates.HUD_COLUMNS));
            hud.setLayer(HUDLayer.BELOW_VANILLA);
            hud.setHiddenGuiLayers(List.of("minecraft:player_health", "minecraft:food_level"));
            root.addComponent(hud);
            return root;
        });
        Prefabs.register(WORLD, () -> {
            ESObject root = new ESObject("WorldBars");
            root.addComponent(new WorldBarsComponent());
            return root;
        });
    }
}
