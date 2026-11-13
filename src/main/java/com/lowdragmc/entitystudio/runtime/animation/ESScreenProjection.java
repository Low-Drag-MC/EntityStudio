package com.lowdragmc.entitystudio.runtime.animation;

/**
 * How big a thing is on screen, as one number — Unreal's {@code ComputeBoundsScreenRadiusSquared}.
 *
 * <p>The measurement Unreal picks mesh LODs with, and the same one it picks animation update rates
 * with ({@code MaxDistanceFactor}). One measurement for both is the point: an entity too small to
 * justify its full mesh is too small to justify its full graph, and two separate distance heuristics
 * would eventually disagree about which is which.
 *
 * <p>Distance alone is the tempting shortcut and is not enough: it says a boss and a bee twenty
 * blocks away deserve the same treatment, and it does not notice the field of view changing when a
 * player aims a spyglass.
 *
 * <p>Squared, and a radius. Unreal's LOD comparisons are all against the squared screen radius,
 * purely to avoid a square root per object per frame — {@code ComputeBoundsScreenSize} (the
 * diameter) exists but is only used for display. Its own thresholds ({@code 0.24f}, {@code 0.12f})
 * are therefore squared radii, and mixing the two forms silently puts everything in one tier.
 *
 * <p>Unreal is in centimetres and Minecraft is in blocks, so the divide-by-zero guard cannot be
 * copied across: {@code FMath::Max(1.0f, DistSqr)} is one square centimetre ("closer than this is
 * the camera being inside the object"). Copied literally it becomes one square metre, which flattens
 * everything within a block of the camera onto the same value — a small prefab held up to the face
 * would be measured as if it were far away and animate at a third rate while filling the screen.
 * {@link #MIN_DISTANCE_SQUARED} is Unreal's guard converted rather than transcribed.
 */
public final class ESScreenProjection {

    /**
     * Unreal's {@code FMath::Max(1.0f, DistSqr)} in blocks: one square centimetre is
     * {@code (0.01 block)² = 1e-4}.
     */
    public static final float MIN_DISTANCE_SQUARED = 1e-4f;

    private ESScreenProjection() {}

    /**
     * The projection scale of a view, from its projection matrix — Unreal's {@code ScreenMultiple}.
     *
     * <p>{@code max} of the two axes rather than the vertical one alone, so an ultrawide window does
     * not make everything in it count as smaller than it looks. For a normal aspect ratio the
     * vertical term wins and this is {@code 0.5 / tan(fov/2)}.
     *
     * @param m00 the projection matrix's [0][0], the horizontal scale
     * @param m11 the projection matrix's [1][1], the vertical scale
     */
    public static float screenMultiple(float m00, float m11) {
        return Math.max(0.5f * m00, 0.5f * m11);
    }

    /**
     * The squared screen radius of a sphere of {@code sphereRadius} blocks whose centre is
     * {@code (dx, dy, dz)} blocks from the camera.
     *
     * @param screenMultiple from {@link #screenMultiple}; zero or less returns zero, which reads as
     *                       "too small to matter" — the caller has to treat "not measured yet" as its
     *                       own case rather than letting it fall into the slowest tier
     */
    public static float radiusSquared(double dx, double dy, double dz, float sphereRadius, float screenMultiple) {
        if (screenMultiple <= 0f || sphereRadius <= 0f) {
            return 0f;
        }
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        float projected = screenMultiple * sphereRadius;
        return (float) (projected * (double) projected / Math.max(MIN_DISTANCE_SQUARED, distanceSquared));
    }

    /**
     * The same value as a fraction of screen height, for anything a person reads.
     *
     * <p>1.0 means the sphere's diameter spans the viewport. Nothing decides anything from this — it
     * is the form the thresholds are impossible to reason about without.
     */
    public static float asScreenDiameter(float radiusSquared) {
        return (float) Math.sqrt(radiusSquared) * 2f;
    }
}
