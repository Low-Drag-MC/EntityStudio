package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One kind of bar a body can show — how full something of its is: health, stamina, mana, poise, or what a mod
 * registers ({@link StatBars#register}). Read on whichever side asks; a client has what the bars draw, a living body's
 * health and every attribute an ability system sends whoever sees it.
 *
 * @param id     what the bar components name it by
 * @param color  the fill, {@code 0xRRGGBB}
 * @param reader the value and its ceiling, or false where the body has none — a bar a body does not have is not drawn
 */
public record StatBar(String id, int color, Reader reader) {

    @FunctionalInterface
    public interface Reader {
        /** Writes the value into {@code into[0]} and its ceiling into {@code into[1]}; false when the body has none. */
        boolean read(Entity body, @Nullable AbilitySystemComponent system, float[] into);
    }

    /** One attribute over another, off the body's ability system; none without both. */
    public static StatBar ofAttributes(String id, int color, String current, String max) {
        return new StatBar(id, color, (body, system, into) -> {
            if (system == null
                    || !system.attributes().has(current)
                    || !system.attributes().has(max)) {
                return false;
            }
            into[0] = system.attributes().current(current);
            into[1] = system.attributes().current(max);
            return true;
        });
    }

    public String nameKey() {
        return "es.stat_bar." + id.replace(':', '.');
    }

    public Component name() {
        return Component.translatableWithFallback(nameKey(), id);
    }
}
