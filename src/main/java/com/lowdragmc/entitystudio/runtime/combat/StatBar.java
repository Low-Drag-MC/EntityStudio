package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One kind of bar a body can show — how full something of its is: health, hunger, stamina, mana, poise, or what a mod
 * registers ({@link StatBars#register}). Read on whichever side asks; a client has what the bars draw, a living body's
 * health and every attribute an ability system sends whoever sees it.
 *
 * @param id       what the bar rows name it by
 * @param color    the fill, {@code 0xRRGGBB}
 * @param reader   the value, its ceiling and an extra on top, or false where the body has none — a bar a body does not
 *                 have is not drawn
 * @param replaces the GUI layer this bar stands for on the screen of whoever looks through the body — hidden while a
 *                 HUD row of it is on a body that has it, so the two are not drawn twice; null for none
 * @param icons    what the icon look draws it with; null draws it as cells
 */
public record StatBar(String id, int color, Reader reader, @Nullable ResourceLocation replaces, @Nullable Icons icons) {

    @FunctionalInterface
    public interface Reader {
        /**
         * Writes the value into {@code into[0]}, its ceiling into {@code into[1]} and an extra into {@code into[2]} — what
         * is on top of the value, as absorption is of health and saturation of hunger, 0 when there is none — and
         * answers whether the body has this at all.
         */
        boolean read(Entity body, @Nullable AbilitySystemComponent system, float[] into);
    }

    /** Sprites of the GUI atlas, 9 × 9, as vanilla's hearts: the empty slot, a whole one over it, half of one. */
    public record Icons(ResourceLocation container, ResourceLocation full, ResourceLocation half) {}

    public StatBar(String id, int color, Reader reader) {
        this(id, color, reader, null, null);
    }

    /** One attribute over another, off the body's ability system; none without both. */
    public static StatBar ofAttributes(String id, int color, String current, String max) {
        return new StatBar(id, color, attributes(current, max, null));
    }

    /** The reader of {@link #ofAttributes}, with {@code extra} as the extra when it is given and the body has it. */
    public static Reader attributes(String current, String max, @Nullable String extra) {
        return (body, system, into) -> {
            if (system == null
                    || !system.attributes().has(current)
                    || !system.attributes().has(max)) {
                return false;
            }
            into[0] = system.attributes().current(current);
            into[1] = system.attributes().current(max);
            into[2] = extra != null && system.attributes().has(extra)
                    ? system.attributes().current(extra)
                    : 0f;
            return true;
        };
    }

    public StatBar withIcons(Icons icons) {
        return new StatBar(id, color, reader, replaces, icons);
    }

    public StatBar replacing(ResourceLocation guiLayer) {
        return new StatBar(id, color, reader, guiLayer, icons);
    }

    public String nameKey() {
        return "es.stat_bar." + id.replace(':', '.');
    }

    public Component name() {
        return Component.translatableWithFallback(nameKey(), id);
    }
}
