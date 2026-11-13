package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Which way a world-space UI faces.
 *
 * <p>A deliberate addition: Unreal's {@code UWidgetComponent} has no orientation option. A world-space widget faces
 * where its component points, and making one face the player means rotating it yourself every tick or switching to
 * {@code EWidgetSpace::Screen} (which stops it scaling with distance); Unreal's camera-facing
 * {@code UBillboardComponent} is a sprite, not a widget. Minecraft's own name tags are world-space billboards, so
 * {@link #BILLBOARD} is the idiom here, and the default.
 */
public enum WorldUIFacing implements StringRepresentable {

    /** Face wherever the object's own transform points, Unreal's only behaviour: a sign on a wall, a terminal. */
    COMPONENT("component"),

    /**
     * Always square to the camera, pitch included, as vanilla's name tags. The default, and what a health bar wants:
     * legible from anywhere, including above.
     */
    BILLBOARD("billboard"),

    /**
     * Turn about the vertical axis only, so the UI stays upright: something standing in the world that should not lie
     * down when looked at from above, such as a banner. Reads as part of the scene where {@link #BILLBOARD} does not.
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
