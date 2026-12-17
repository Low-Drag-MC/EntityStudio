package com.lowdragmc.entitystudio.runtime.combat;

import java.util.Locale;

/**
 * Where a HUD bar row goes. The columns are vanilla's own, measured from the bottom of the screen as vanilla's hearts
 * and food are: a row stands on what is already there — the hotbar, or a vanilla row it does not stand for — and what
 * vanilla draws after (armour, air, a mount's health, another mod's rows) stands on it. So they sit right at any GUI
 * scale and stack with everybody's.
 */
public enum HUDPlace {
    /** Over the left half of the hotbar, where the hearts are. */
    LEFT(Kind.COLUMN),
    /** Over the right half, where the food is. */
    RIGHT(Kind.COLUMN),
    /** Over the whole hotbar, under both columns. */
    WIDE(Kind.COLUMN),
    /** Beside the hotbar on the left, past the offhand slot. */
    HOTBAR_LEFT(Kind.BESIDE_HOTBAR),
    /** Beside the hotbar on the right, past the attack indicator. */
    HOTBAR_RIGHT(Kind.BESIDE_HOTBAR),
    /** Around the crosshair, on its left. */
    CROSSHAIR_LEFT(Kind.CROSSHAIR),
    /** Around the crosshair, on its right. */
    CROSSHAIR_RIGHT(Kind.CROSSHAIR);

    /** Which looks a place can take: each look says which kinds it is drawn in ({@link BarLooks}). */
    public enum Kind {
        COLUMN,
        BESIDE_HOTBAR,
        CROSSHAIR
    }

    private final Kind kind;

    HUDPlace(Kind kind) {
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    /** Whether rows here fill from the right, the outer side, as vanilla's food does. */
    public boolean mirrored() {
        return this == RIGHT || this == HOTBAR_RIGHT || this == CROSSHAIR_RIGHT;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static HUDPlace byId(String id) {
        for (HUDPlace place : values()) {
            if (place.id().equals(id)) {
                return place;
            }
        }
        return LEFT;
    }

    public String nameKey() {
        return "es.hud_place." + id();
    }
}
