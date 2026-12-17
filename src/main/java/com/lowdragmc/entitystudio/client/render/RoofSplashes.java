package com.lowdragmc.entitystudio.client.render;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A rain splash put on a model's roof hands its drop the roof's face there ({@code LevelRendererWeatherMixin},
 * {@code WaterDropParticleMixin}, doc 83 §14.6): the drop lands on that face's plane and asks the roofs nothing more,
 * as one ray a drop each tick cost too much. Client thread only.
 */
public final class RoofSplashes {

    /** A face whose normal's up is under this is steep: a drop back down to it is gone, not landed, off a far plane. */
    private static final float STEEPEST = 0.5F;

    /** Where a splash's drop was put and the plane of the roof's face there. */
    public record Face(double x, double y, double z, double slopeX, double slopeZ, boolean steep) {

        /** The plane's height at {@code x}, {@code z}. */
        public double heightAt(double atX, double atZ) {
            return y + slopeX * (atX - x) + slopeZ * (atZ - z);
        }
    }

    @Nullable
    private static Face pending;

    private RoofSplashes() {}

    /** For the drop made next, until {@link #handed}. */
    public static void handing(double x, double y, double z, Vector3f normal) {
        boolean steep = !(normal.y >= STEEPEST);
        pending = steep
                ? new Face(x, y, z, 0, 0, true)
                : new Face(x, y, z, -normal.x / normal.y, -normal.z / normal.y, false);
    }

    /** No drop was made, or it took the face. */
    public static void handed() {
        pending = null;
    }

    /** The face for a drop made now, once. */
    @Nullable
    public static Face take() {
        Face face = pending;
        pending = null;
        return face;
    }
}
