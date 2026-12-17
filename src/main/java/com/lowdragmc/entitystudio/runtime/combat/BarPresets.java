package com.lowdragmc.entitystudio.runtime.combat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made rows for the bar components: picking one fills the component's rows, which can be edited from there. A
 * mod adds its own with {@link #registerHUD} and {@link #registerWorld}.
 */
public final class BarPresets {

    /** What the preset picker shows once the rows are none of the presets. */
    public static final String CUSTOM = "es:custom";

    /** Health and hunger over the hotbar where vanilla's are, values written on them; the rest thin above. */
    public static final String COLUMNS = "es:columns";
    /** Rows of icons, as vanilla's hearts and food. */
    public static final String ICONS = "es:icons";
    /** Health across the whole hotbar, the rest thin above it. */
    public static final String WIDE = "es:wide";
    /** Rows of cells. */
    public static final String CELLS = "es:cells";
    /** Long thin bars, as long as their ceilings are large. */
    public static final String LONG = "es:long";
    /** Health and mana in flasks beside the hotbar. */
    public static final String ORBS = "es:orbs";
    /** Health and stamina in arcs around the crosshair, shown only while not full. */
    public static final String CROSSHAIR = "es:crosshair";
    /** Bare lines. */
    public static final String LINES = "es:lines";

    /** Health, the rest thin under it while not full. */
    public static final String PLAIN = "es:plain";
    /** Health cut into notches with its value; the rest thin under it while not full. */
    public static final String SEGMENTED = "es:segmented";
    /** Health as a row of hearts. */
    public static final String HEARTS = "es:hearts";
    /** Health as a bare line, the rest thinner under it while not full. */
    public static final String LINE = "es:line";
    /** Health, and over it what poise is gone, from the middle out. */
    public static final String POSTURE = "es:posture";
    /** Health's value, written. */
    public static final String NUMBER = "es:number";

    private static final Map<String, Supplier<List<HUDBarRow>>> HUD = new LinkedHashMap<>();
    private static final Map<String, Supplier<List<WorldBarRow>>> WORLD = new LinkedHashMap<>();

    private static final String HEALTH = "es:health";
    private static final String FOOD = "es:food";
    private static final String STAMINA = "es:stamina";
    private static final String MANA = "es:mana";
    private static final String POISE = "es:poise";

    static {
        registerHUD(
                COLUMNS,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.LEFT, BarLooks.BAR).numbers(true),
                        HUDBarRow.of(STAMINA, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.BAR).numbers(true),
                        HUDBarRow.of(MANA, HUDPlace.RIGHT, BarLooks.BAR).thin(true)));
        registerHUD(
                ICONS,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.LEFT, BarLooks.ICONS),
                        HUDBarRow.of(STAMINA, HUDPlace.LEFT, BarLooks.ICONS),
                        HUDBarRow.of(POISE, HUDPlace.LEFT, BarLooks.ICONS),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.ICONS),
                        HUDBarRow.of(MANA, HUDPlace.RIGHT, BarLooks.ICONS)));
        registerHUD(
                WIDE,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.WIDE, BarLooks.BAR).numbers(true),
                        HUDBarRow.of(STAMINA, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(MANA, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.RIGHT, BarLooks.BAR).thin(true)));
        registerHUD(
                CELLS,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.LEFT, BarLooks.CELLS),
                        HUDBarRow.of(STAMINA, HUDPlace.LEFT, BarLooks.CELLS).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.LEFT, BarLooks.CELLS).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.CELLS),
                        HUDBarRow.of(MANA, HUDPlace.RIGHT, BarLooks.CELLS).thin(true)));
        registerHUD(
                LONG,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.WIDE, BarLooks.LONG).numbers(true),
                        HUDBarRow.of(STAMINA, HUDPlace.WIDE, BarLooks.LONG).thin(true),
                        HUDBarRow.of(MANA, HUDPlace.WIDE, BarLooks.LONG).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.WIDE, BarLooks.LONG).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.LONG).thin(true)));
        registerHUD(
                ORBS,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.HOTBAR_LEFT, BarLooks.ORB).numbers(true),
                        HUDBarRow.of(MANA, HUDPlace.HOTBAR_RIGHT, BarLooks.ORB).numbers(true),
                        HUDBarRow.of(STAMINA, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.BAR).thin(true)));
        registerHUD(
                CROSSHAIR,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.CROSSHAIR_LEFT, BarLooks.ARC)
                                .hideWhenFull(true),
                        HUDBarRow.of(STAMINA, HUDPlace.CROSSHAIR_RIGHT, BarLooks.ARC)
                                .hideWhenFull(true),
                        HUDBarRow.of(MANA, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.LEFT, BarLooks.BAR).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.ICONS)));
        registerHUD(
                LINES,
                () -> List.of(
                        HUDBarRow.of(HEALTH, HUDPlace.LEFT, BarLooks.LINE),
                        HUDBarRow.of(STAMINA, HUDPlace.LEFT, BarLooks.LINE).thin(true),
                        HUDBarRow.of(POISE, HUDPlace.LEFT, BarLooks.LINE).thin(true),
                        HUDBarRow.of(FOOD, HUDPlace.RIGHT, BarLooks.LINE),
                        HUDBarRow.of(MANA, HUDPlace.RIGHT, BarLooks.LINE).thin(true)));

        registerWorld(PLAIN, () -> withThinRest(WorldBarRow.of(HEALTH, BarLooks.BAR), BarLooks.BAR));
        registerWorld(SEGMENTED, () -> withThinRest(WorldBarRow.of(HEALTH, BarLooks.SEGMENTED), BarLooks.BAR));
        registerWorld(HEARTS, () -> List.of(WorldBarRow.of(HEALTH, BarLooks.ICONS)));
        registerWorld(LINE, () -> withThinRest(WorldBarRow.of(HEALTH, BarLooks.LINE), BarLooks.LINE));
        registerWorld(
                POSTURE, () -> List.of(WorldBarRow.of(POISE, BarLooks.POSTURE), WorldBarRow.of(HEALTH, BarLooks.BAR)));
        registerWorld(NUMBER, () -> List.of(WorldBarRow.of(HEALTH, BarLooks.NUMBER)));
    }

    private BarPresets() {}

    private static List<WorldBarRow> withThinRest(WorldBarRow first, String look) {
        return List.of(
                first,
                WorldBarRow.of(STAMINA, look).thin(true).hideWhenFull(true),
                WorldBarRow.of(MANA, look).thin(true).hideWhenFull(true),
                WorldBarRow.of(POISE, look).thin(true).hideWhenFull(true));
    }

    /** Adds a HUD preset, or replaces the one of the same id. {@code rows} makes new rows each time. */
    public static synchronized void registerHUD(String id, Supplier<List<HUDBarRow>> rows) {
        HUD.put(id, rows);
    }

    /** Adds a world preset, or replaces the one of the same id. {@code rows} makes new rows each time. */
    public static synchronized void registerWorld(String id, Supplier<List<WorldBarRow>> rows) {
        WORLD.put(id, rows);
    }

    public static synchronized List<String> hud() {
        return List.copyOf(HUD.keySet());
    }

    public static synchronized List<String> world() {
        return List.copyOf(WORLD.keySet());
    }

    /** New rows of a HUD preset — {@link #COLUMNS}'s for one nobody registered. */
    public static synchronized List<HUDBarRow> hudRows(String id) {
        Supplier<List<HUDBarRow>> rows = HUD.getOrDefault(id, HUD.get(COLUMNS));
        return new ArrayList<>(rows.get());
    }

    /** New rows of a world preset — {@link #PLAIN}'s for one nobody registered. */
    public static synchronized List<WorldBarRow> worldRows(String id) {
        Supplier<List<WorldBarRow>> rows = WORLD.getOrDefault(id, WORLD.get(PLAIN));
        return new ArrayList<>(rows.get());
    }

    /** The HUD preset {@code rows} are, or null. */
    @Nullable
    public static synchronized String hudPresetOf(List<HUDBarRow> rows) {
        for (Map.Entry<String, Supplier<List<HUDBarRow>>> preset : HUD.entrySet()) {
            if (HUDBarRow.sameRows(rows, preset.getValue().get())) {
                return preset.getKey();
            }
        }
        return null;
    }

    /** The world preset {@code rows} are, or null. */
    @Nullable
    public static synchronized String worldPresetOf(List<WorldBarRow> rows) {
        for (Map.Entry<String, Supplier<List<WorldBarRow>>> preset : WORLD.entrySet()) {
            if (WorldBarRow.sameRows(rows, preset.getValue().get())) {
                return preset.getKey();
            }
        }
        return null;
    }

    public static Component name(String id) {
        return Component.translatableWithFallback("es.bar_preset." + id.replace(':', '.'), id);
    }
}
