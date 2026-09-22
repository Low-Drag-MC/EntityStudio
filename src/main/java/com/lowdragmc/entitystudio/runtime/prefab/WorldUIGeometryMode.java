package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * The surface a world UI is mapped onto — Unreal's {@code EWidgetGeometryMode}, same two answers.
 */
public enum WorldUIGeometryMode implements StringRepresentable {

    /** A flat quad. */
    PLANE("plane"),

    /**
     * Bent around a cylinder, so the far edges curve towards the viewer.
     *
     * <p>How far it bends is {@code cylinderArcAngle}. For a wide panel this keeps the ends from
     * being read at a glancing angle, which is what it is for; on something the size of a health
     * bar the difference is invisible and it is only cost.
     */
    CYLINDER("cylinder");

    private final String name;

    WorldUIGeometryMode(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
