package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of bar there are ({@link StatBar}): the standard ones, and what mods add. The bar rows name them by id; one
 * they name that nobody registered shows nothing.
 */
public final class StatBars {

    private static final Map<String, StatBar> BARS = Collections.synchronizedMap(new LinkedHashMap<>());

    private static final StatBar.Reader HEALTH_ATTRIBUTES =
            StatBar.attributes(AttributeSets.HEALTH, AttributeSets.MAX_HEALTH, null);
    private static final StatBar.Reader FOOD_ATTRIBUTES =
            StatBar.attributes(AttributeSets.FOOD, AttributeSets.MAX_FOOD, AttributeSets.SATURATION);

    /**
     * A living body's own health, absorption on top — what every client has, a vanilla mob with no ability system too,
     * and what an ability system's {@code es:health} follows; the attribute only on a body that is not living.
     */
    public static final StatBar HEALTH = register(new StatBar("es:health", 0xD8323C, (body, system, into) -> {
                if (body instanceof LivingEntity living) {
                    into[0] = living.getHealth();
                    into[1] = living.getMaxHealth();
                    into[2] = living.getAbsorptionAmount();
                    return true;
                }
                return HEALTH_ATTRIBUTES.read(body, system, into);
            })
            .replacing(ResourceLocation.withDefaultNamespace("player_health"))
            .withIcons(new StatBar.Icons(
                    ResourceLocation.withDefaultNamespace("hud/heart/container"),
                    ResourceLocation.withDefaultNamespace("hud/heart/full"),
                    ResourceLocation.withDefaultNamespace("hud/heart/half"))));

    public static final StatBar STAMINA =
            register(StatBar.ofAttributes("es:stamina", 0x4CC45A, AttributeSets.STAMINA, AttributeSets.MAX_STAMINA)
                    .withIcons(icons("stamina")));
    public static final StatBar MANA =
            register(StatBar.ofAttributes("es:mana", 0x3C7CE6, AttributeSets.MANA, AttributeSets.MAX_MANA)
                    .withIcons(icons("mana")));
    public static final StatBar POISE =
            register(StatBar.ofAttributes("es:poise", 0xE6B43C, AttributeSets.POISE, AttributeSets.MAX_POISE)
                    .withIcons(icons("poise")));

    /**
     * A player's hunger, saturation on top, where the player's own is known — on the server, and on the client for the
     * player it is — as Minecraft keeps it, whether or not its ability system has the hunger set; the hunger attributes
     * otherwise. Minecraft sends a player's hunger to that player alone.
     */
    public static final StatBar FOOD = register(new StatBar("es:food", 0xB8723A, (body, system, into) -> {
                if (body instanceof Player player && (!player.level().isClientSide() || player.isLocalPlayer())) {
                    FoodData food = player.getFoodData();
                    into[0] = food.getFoodLevel();
                    into[1] = 20f;
                    into[2] = food.getSaturationLevel();
                    return true;
                }
                return FOOD_ATTRIBUTES.read(body, system, into);
            })
            .replacing(ResourceLocation.withDefaultNamespace("food_level"))
            .withIcons(new StatBar.Icons(
                    ResourceLocation.withDefaultNamespace("hud/food_empty"),
                    ResourceLocation.withDefaultNamespace("hud/food_full"),
                    ResourceLocation.withDefaultNamespace("hud/food_half"))));

    private StatBars() {}

    private static StatBar.Icons icons(String name) {
        return new StatBar.Icons(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud/" + name + "_container"),
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud/" + name + "_full"),
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "hud/" + name + "_half"));
    }

    /** Adds a kind, or replaces the one of the same id. */
    public static StatBar register(StatBar bar) {
        BARS.put(bar.id(), bar);
        return bar;
    }

    @Nullable
    public static StatBar get(String id) {
        return BARS.get(id);
    }

    public static Collection<StatBar> all() {
        synchronized (BARS) {
            return List.copyOf(BARS.values());
        }
    }
}
