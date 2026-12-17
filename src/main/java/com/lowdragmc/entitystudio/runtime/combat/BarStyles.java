package com.lowdragmc.entitystudio.runtime.combat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

/**
 * The looks a bar component can pick, by id — the built-in ones and what mods add. Only the names live here, on both
 * sides; each look is drawn by the client's painter of the same id ({@code client/bars/BarPainters}), and an id with
 * no painter there is drawn in the kind's first look.
 */
public final class BarStyles {

    /** A screen's own bars ({@link HUDBarsComponent}), or bars over bodies in the world ({@link WorldBarsComponent}). */
    public enum Kind {
        HUD,
        WORLD
    }

    /** Stacked bars in the top left corner, the value written on the first. */
    public static final String CLASSIC = "es:classic";
    /** Long thin bars in the top left corner, as long as the ceiling is large. */
    public static final String SOULS = "es:souls";
    /** Health in an orb at the bottom left, mana (or stamina) at the bottom right, the rest above the hotbar. */
    public static final String ORBS = "es:orbs";
    /** A short bar over the head, the others under it only while not full. */
    public static final String PLAIN = "es:plain";
    /** A wider health bar cut into notches, with its value. */
    public static final String SEGMENTED = "es:segmented";

    private static final Map<Kind, List<String>> STYLES = new EnumMap<>(Kind.class);

    static {
        register(Kind.HUD, CLASSIC);
        register(Kind.HUD, SOULS);
        register(Kind.HUD, ORBS);
        register(Kind.WORLD, PLAIN);
        register(Kind.WORLD, SEGMENTED);
    }

    private BarStyles() {}

    /** Names a look for the editor's list; its client painter is registered on its own. */
    public static synchronized void register(Kind kind, String id) {
        List<String> ids = STYLES.computeIfAbsent(kind, k -> new ArrayList<>());
        if (!ids.contains(id)) {
            ids.add(id);
        }
    }

    public static synchronized List<String> of(Kind kind) {
        return List.copyOf(STYLES.getOrDefault(kind, List.of()));
    }

    public static Component name(String id) {
        return Component.translatableWithFallback("es.bar_style." + id.replace(':', '.'), id);
    }
}
