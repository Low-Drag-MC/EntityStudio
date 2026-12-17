package com.lowdragmc.entitystudio.runtime.combat;

/**
 * The bar interfaces EntityStudio ships, by the UI reference a {@code HUDComponent} or a {@link WorldBarsComponent}
 * names them by. Built in code on the client ({@code client/bars/BarUIs}) out of {@link StatBarElement}s, as any UI of
 * one's own can be; named here so both sides can point at them.
 */
public final class BarTemplates {

    /** Health and hunger over the hotbar where vanilla's are, values written on them; the rest thin above. */
    public static final String HUD_COLUMNS = "es:hud_bars/columns";
    /** Rows of icons, as vanilla's hearts and food. */
    public static final String HUD_ICONS = "es:hud_bars/icons";
    /** Health across the whole hotbar, the rest thin above it. */
    public static final String HUD_WIDE = "es:hud_bars/wide";
    /** Rows of cells. */
    public static final String HUD_CELLS = "es:hud_bars/cells";
    /** Long thin bars, as long as their ceilings are large. */
    public static final String HUD_LONG = "es:hud_bars/long";
    /** Health and mana in flasks beside the hotbar. */
    public static final String HUD_ORBS = "es:hud_bars/orbs";
    /** Health and stamina in arcs around the crosshair, shown only while not full. */
    public static final String HUD_CROSSHAIR = "es:hud_bars/crosshair";
    /** Bare lines. */
    public static final String HUD_LINES = "es:hud_bars/lines";

    /** Health, the rest thin under it while not full. */
    public static final String WORLD_PLAIN = "es:world_bars/plain";
    /** Health cut into notches with its value; the rest thin under it while not full. */
    public static final String WORLD_SEGMENTED = "es:world_bars/segmented";
    /** Health as a row of hearts. */
    public static final String WORLD_HEARTS = "es:world_bars/hearts";
    /** Health as a bare line, the rest thinner under it while not full. */
    public static final String WORLD_LINE = "es:world_bars/line";
    /** What poise is gone, from the middle out, over the health. */
    public static final String WORLD_POSTURE = "es:world_bars/posture";
    /** Health's value, written. */
    public static final String WORLD_NUMBER = "es:world_bars/number";

    private BarTemplates() {}
}
