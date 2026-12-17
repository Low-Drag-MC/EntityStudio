package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of bar there are ({@link StatBar}): the four standard ones, and what mods add. The bar components name
 * them by id; one they name that nobody registered shows nothing.
 */
public final class StatBars {

    private static final Map<String, StatBar> BARS = Collections.synchronizedMap(new LinkedHashMap<>());

    private static final StatBar HEALTH_ATTRIBUTE =
            StatBar.ofAttributes("es:health", 0xD8323C, AttributeSets.HEALTH, AttributeSets.MAX_HEALTH);

    /**
     * A living body's own health — what every client has, a vanilla mob with no ability system too, and what an ability
     * system's {@code es:health} follows; the attribute only on a body that is not living.
     */
    public static final StatBar HEALTH = register(new StatBar("es:health", 0xD8323C, (body, system, into) -> {
        if (body instanceof LivingEntity living) {
            into[0] = living.getHealth();
            into[1] = living.getMaxHealth();
            return true;
        }
        return HEALTH_ATTRIBUTE.reader().read(body, system, into);
    }));

    public static final StatBar STAMINA =
            register(StatBar.ofAttributes("es:stamina", 0x4CC45A, AttributeSets.STAMINA, AttributeSets.MAX_STAMINA));
    public static final StatBar MANA =
            register(StatBar.ofAttributes("es:mana", 0x3C7CE6, AttributeSets.MANA, AttributeSets.MAX_MANA));
    public static final StatBar POISE =
            register(StatBar.ofAttributes("es:poise", 0xE6B43C, AttributeSets.POISE, AttributeSets.MAX_POISE));

    private StatBars() {}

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

    /** What a bar component shows until told otherwise: the four standard ones, which a body shows those it has of. */
    public static List<String> standard() {
        return new ArrayList<>(List.of(HEALTH.id(), STAMINA.id(), MANA.id(), POISE.id()));
    }
}
