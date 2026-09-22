package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Which way a world-space UI faces.
 *
 * <p>⚠️ <b>Unreal has no such option and this is a deliberate addition.</b>
 * {@code UWidgetComponent} declares twenty editable properties and not one of them concerns
 * orientation — a world-space widget there faces wherever its component transform points, and the
 * two ways to make one face the player are to rotate the component yourself every tick or to give
 * up world space entirely and use {@code EWidgetSpace::Screen} (which stops it scaling with
 * distance). Unreal does ship something that always faces the camera, but it is a sprite rather
 * than a widget: {@code UBillboardComponent}, "A 2d texture that will be rendered always facing the
 * camera".
 *
 * <p>Minecraft's own name tags are world-space billboards, so {@link #BILLBOARD} is the idiom here
 * rather than the exception, which is why it is the default.
 */
public enum WorldUIFacing implements StringRepresentable {

    /**
     * Face wherever the object's own transform points — <b>Unreal's only behaviour</b>.
     *
     * <p>A sign on a wall, a terminal screen, a readout on the side of a machine.
     */
    COMPONENT("component"),

    /**
     * Always square to the camera, pitch included — vanilla's name-tag behaviour.
     *
     * <p>The default, and what a health bar wants: legible from anywhere, including from above.
     */
    BILLBOARD("billboard"),

    /**
     * Turn about the vertical axis only, so the UI stays upright.
     *
     * <p>For something standing in the world that should not lie down when looked at from above — a
     * banner, a shop sign. Reads as part of the scene in a way {@link #BILLBOARD} does not.
     */
    BILLBOARD_Y("billboard_y");

    private final String name;

    WorldUIFacing(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
