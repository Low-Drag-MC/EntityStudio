package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * <b>How a renderer is bounded and culled</b> (doc 62 §7) — Unreal's primitive component's bounds and cull settings
 * ({@code BoundsScale}, {@code bNeverDistanceCull}, {@code LDMaxDrawDistance}, {@code MinDrawDistance}), Unity's renderer's
 * own bounds ({@code Renderer.localBounds}; Niagara's Fixed Bounds), and Minecraft's never-culled entity
 * ({@code Entity.noCulling}). Untouched, the renderer is culled by what it draws, at any distance its entity is drawn at.
 */
public final class BoundsSettings {

    /**
     * A box of its own instead of what it draws: in its object's space — a skinned mesh's root bone's — round
     * {@link #customCenter}, {@link #customSize} across — Unity's renderer bounds, Niagara's Fixed Bounds. For what cannot
     * say where it draws (an effect), or says it wrong.
     */
    @Configurable(name = "es.bounds.use_custom", tips = "es.bounds.use_custom.tips")
    public boolean useCustomBounds;

    @Configurable(name = "es.bounds.custom_center", tips = "es.bounds.custom_center.tips")
    @ConfigNumber(range = {-256, 256}, wheel = 0.1)
    public final Vector3f customCenter = new Vector3f();

    @Configurable(name = "es.bounds.custom_size", tips = "es.bounds.custom_size.tips")
    @ConfigNumber(range = {0, 512}, wheel = 0.1)
    public final Vector3f customSize = new Vector3f(1, 1, 1);

    /** Unreal's {@code BoundsScale}: the bounds grown about their middle — what keeps a part animated past them drawn. */
    @Configurable(name = "es.bounds.scale", tips = "es.bounds.scale.tips")
    @ConfigNumber(range = {0, 100}, wheel = 0.1)
    public float boundsScale = 1f;

    /**
     * Never culled for being out of view — Minecraft's {@code noCulling}: it is drawn whenever its entity is in range, and
     * its entity with it. The distance still counts, as vanilla's does ({@link #neverDistanceCull} for that).
     */
    @Configurable(name = "es.bounds.never_culled", tips = "es.bounds.never_culled.tips")
    public boolean neverCulled;

    /**
     * Unreal's {@code bNeverDistanceCull}: drawn however far — past its entity's distance too, it alone of the entity,
     * as far as the entity is sent — and past its own max draw distance; its min draw distance still holds, as Unreal's
     * does.
     */
    @Configurable(name = "es.bounds.never_distance_cull", tips = "es.bounds.never_distance_cull.tips")
    public boolean neverDistanceCull;

    /** Unreal's {@code LDMaxDrawDistance}: blocks from the camera past which it is not drawn; 0 for none. */
    @Configurable(name = "es.bounds.max_draw_distance", tips = "es.bounds.max_draw_distance.tips")
    @ConfigNumber(range = {0, 1024}, wheel = 1)
    public float maxDrawDistance;

    /** Unreal's {@code MinDrawDistance}: blocks from the camera nearer than which it is not drawn; 0 for none. */
    @Configurable(name = "es.bounds.min_draw_distance", tips = "es.bounds.min_draw_distance.tips")
    @ConfigNumber(range = {0, 1024}, wheel = 1)
    public float minDrawDistance;

    public BoundsSettings() {
    }

    /** Drawn no further than {@code maxDrawDistance}, as the World UI's 32 has it. */
    public BoundsSettings(float maxDrawDistance) {
        this.maxDrawDistance = maxDrawDistance;
    }

    /**
     * Whether its draw distances can keep it from being drawn at all: the far one unless it is never culled by distance,
     * the near one whatever — Unreal's {@code bNeverDistanceCull} zeroes the far one alone
     * ({@code PrimitiveComponent.cpp:2487}).
     */
    public boolean cullsByDistance() {
        return !neverDistanceCull && maxDrawDistance > 0 || minDrawDistance > 0;
    }

    /**
     * Whether it is drawn with the nearest point of its bounds {@code closest} blocks from the camera and the furthest
     * {@code furthest}, both distances stretched by {@code scale} — Unreal's distance culling
     * ({@code SceneVisibility.cpp:1002}): past the far one by its nearest point, as {@code r.DistanceCullToSphereEdge} has
     * it by default, nearer than the near one by its furthest, each times the view distance scale (Minecraft's Entity
     * Distance). A distance of 0 or less — or no number at all — is no limit, as Unreal's 0 is.
     */
    public boolean drawnAt(double closest, double furthest, double scale) {
        boolean far = !neverDistanceCull && maxDrawDistance > 0 && closest > maxDrawDistance * scale;
        boolean near = minDrawDistance > 0 && furthest < minDrawDistance * scale;
        return !far && !near;
    }
}
