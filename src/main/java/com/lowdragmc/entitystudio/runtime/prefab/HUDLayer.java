package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Where among vanilla's HUD a {@link HUDComponent} is drawn. Within one place, Z Order decides.
 *
 * <p>Two places rather than a number, because vanilla's HUD is not one thing to be above or below: what belongs behind
 * the hotbar (a vignette, a hurt flash, a frame round the screen) and what belongs on top of everything the game draws
 * (a status panel, a minimap) want different neighbours, and neither should cover the debug screen or the chat.
 */
public enum HUDLayer implements StringRepresentable {

    /**
     * Over vanilla's HUD — crosshair, hotbar, health, effects, boss bars — and under the sleep fade, the debug screen,
     * the scoreboard, titles, the chat and the player list. The default.
     */
    ABOVE_VANILLA("above_vanilla"),

    /**
     * Under vanilla's HUD, over only what is laid on the view itself (a carved pumpkin, the vignette, powder snow): for
     * what should sit behind the crosshair and the hotbar.
     */
    BELOW_VANILLA("below_vanilla");

    private final String serializedName;

    HUDLayer(String serializedName) {
        this.serializedName = serializedName;
    }

    @Override
    public String getSerializedName() {
        return serializedName;
    }
}
