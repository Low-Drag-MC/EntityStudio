package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * How a renderer is bounded and culled (doc 62 §7): Unreal's {@code BoundsScale}, {@code bNeverDistanceCull},
 * {@code LDMaxDrawDistance} and {@code MinDrawDistance}, Unity's renderer bounds, and Minecraft's {@code noCulling}.
 * Untouched, the renderer is culled by what it draws, at any distance its entity is drawn at.
 */
public final class BoundsSettings {

    /** In its object's space (a skinned mesh's: its root bone's). */
    @Configurable(name = "es.bounds.use_custom", tips = "es.bounds.use_custom.tips")
    public boolean useCustomBounds;

    @Configurable(name = "es.bounds.custom_center", tips = "es.bounds.custom_center.tips")
    @ConfigNumber(
            range = {-256, 256},
            wheel = 0.1)
    public final Vector3f customCenter = new Vector3f();

    @Configurable(name = "es.bounds.custom_size", tips = "es.bounds.custom_size.tips")
    @ConfigNumber(
            range = {0, 512},
            wheel = 0.1)
    public final Vector3f customSize = new Vector3f(1, 1, 1);

    @Configurable(name = "es.bounds.scale", tips = "es.bounds.scale.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.1)
    public float boundsScale = 1f;

    @Configurable(name = "es.bounds.never_culled", tips = "es.bounds.never_culled.tips")
    public boolean neverCulled;

    @Configurable(name = "es.bounds.never_distance_cull", tips = "es.bounds.never_distance_cull.tips")
    public boolean neverDistanceCull;

    /** Blocks; 0 for none. */
    @Configurable(name = "es.bounds.max_draw_distance", tips = "es.bounds.max_draw_distance.tips")
    @ConfigNumber(
            range = {0, 1024},
            wheel = 1)
    public float maxDrawDistance;

    /** Blocks; 0 for none. */
    @Configurable(name = "es.bounds.min_draw_distance", tips = "es.bounds.min_draw_distance.tips")
    @ConfigNumber(
            range = {0, 1024},
            wheel = 1)
    public float minDrawDistance;

    public BoundsSettings() {}

    public BoundsSettings(float maxDrawDistance) {
        this.maxDrawDistance = maxDrawDistance;
    }

    /** Whether a draw distance can hide it: {@code bNeverDistanceCull} zeroes the far one only ({@code PrimitiveComponent.cpp:2487}). */
    public boolean cullsByDistance() {
        return !neverDistanceCull && maxDrawDistance > 0 || minDrawDistance > 0;
    }

    /**
     * Unreal's distance culling ({@code SceneVisibility.cpp:1002}, {@code r.DistanceCullToSphereEdge} on): the far limit
     * against the nearest point of its bounds' sphere, the near limit against the furthest, both times the view distance
     * scale. A limit of 0, negative or NaN is none.
     */
    public boolean drawnAt(double closest, double furthest, double scale) {
        boolean far = !neverDistanceCull && maxDrawDistance > 0 && closest > maxDrawDistance * scale;
        boolean near = minDrawDistance > 0 && furthest < minDrawDistance * scale;
        return !far && !near;
    }
}
