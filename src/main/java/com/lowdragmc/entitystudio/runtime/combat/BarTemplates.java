package com.lowdragmc.entitystudio.runtime.combat;

/**
 * The bar interfaces EntityStudio ships, by the UI reference a {@code HUDComponent} or a {@link WorldBarsComponent}
 * names them by. Built in code on the client ({@code client/bars/BarUIs}) out of {@link StatBarElement}s, as any UI of
 * one's own can be; named here so both sides can point at them.
 */
public final class BarTemplates {

    /** Health and hunger over the hotbar where vanilla's are, values written on them; the rest thin above. */
    public static final String HUD_COLUMNS = "es:hud_bars/columns";

    /** Health, the rest thin under it while not full. */
    public static final String WORLD_PLAIN = "es:world_bars/plain";

    private BarTemplates() {}
}
