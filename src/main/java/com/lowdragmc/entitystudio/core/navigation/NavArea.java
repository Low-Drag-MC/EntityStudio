package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>What kind of ground a cell is</b> — the terrain areas of doc 50 §4.5, Unreal's {@code UNavArea}
 * for the ones a voxel world has built in.
 *
 * <p>One per cell, chosen by severity: what is in the body's space or under its feet first (lava, fire,
 * a cactus), then the water it stands in, then what is next to it. The defaults are vanilla's
 * {@code PathType} malus; what an agent pays for each is its query filter's business (G2), not the
 * cell's.
 *
 * <p>The movement kinds — jump, drop, climb, swim, door — are not here: they are properties of an
 * edge, not of a cell, and get areas of their own when edges do.
 */
public final class NavArea {

    private NavArea() {
    }

    public static final int DEFAULT = 0;
    /** Standing in water shallow enough to walk. Vanilla {@code WATER}. */
    public static final int WATER = 1;
    /** In lava. Vanilla {@code LAVA}: nothing walks here by default. */
    public static final int LAVA = 2;
    /** In fire or on something burning. Vanilla {@code DAMAGE_FIRE}. */
    public static final int DAMAGE_FIRE = 3;
    /** Next to something burning. Vanilla {@code DANGER_FIRE}. */
    public static final int DANGER_FIRE = 4;
    /** In a berry bush, on a cactus. Vanilla {@code DAMAGE_OTHER}. */
    public static final int DAMAGE_OTHER = 5;
    /** Next to one. Vanilla {@code DANGER_OTHER}. */
    public static final int DANGER_OTHER = 6;
    /** In powder snow. Vanilla {@code POWDER_SNOW}. */
    public static final int POWDER_SNOW = 7;
    /** On honey. Vanilla {@code STICKY_HONEY}. */
    public static final int STICKY_HONEY = 8;
    /** In a cobweb — vanilla charges nothing for this; we charge the time it costs (doc 50 §4.9 ⑧). */
    public static final int COBWEB = 9;
    /** By a wither rose, pointed dripstone. Vanilla {@code DAMAGE_CAUTIOUS}. */
    public static final int CAUTIOUS = 10;
    /** Next to water. Vanilla {@code WATER_BORDER}. */
    public static final int WATER_BORDER = 11;
    /** On a rail. */
    public static final int RAIL = 12;
    /** On a shut trapdoor. Vanilla {@code DANGER_TRAPDOOR}. */
    public static final int TRAPDOOR = 13;

    public static final int COUNT = 14;

    private static final String[] NAMES = {
            "default", "water", "lava", "damage_fire", "danger_fire", "damage_other", "danger_other",
            "powder_snow", "sticky_honey", "cobweb", "cautious", "water_border", "rail", "trapdoor"
    };

    public static String name(int area) {
        return area >= 0 && area < NAMES.length ? NAMES[area] : "area_" + area;
    }
}
