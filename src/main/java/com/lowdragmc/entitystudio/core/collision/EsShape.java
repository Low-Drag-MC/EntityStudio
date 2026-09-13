package com.lowdragmc.entitystudio.core.collision;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * The geometry of one collider, in blocks, in its own local space.
 *
 * <p>Three kinds and no more: a box, a sphere and a capsule are what a body is made of, and they are
 * exactly the three the backend has closed-form tests for. A convex hull is the obvious fourth and
 * is deliberately absent until something needs it — an author who reaches for one is usually
 * describing several capsules.
 *
 * <p><b>Local space, not world.</b> Where the shape ends up is the owning object's transform, which
 * for a collider on a bone is the pose. Baking a world position in here would freeze it at whatever
 * the body was doing when the prefab was saved.
 *
 * <p>⚠️ <b>The box is an OBB and the capsule has an axis</b>, which is the whole reason the query
 * layer exists: Minecraft can only express an axis-aligned box, so a rotated sword edge or a bent
 * tail is unrepresentable to it. Nothing here is limited that way (doc 28 §2.2).
 */
public final class EsShape {

    public enum Kind {
        /** Half-extents on each axis; rotated by the owner's transform. */
        BOX,
        /** A radius about the owner's origin. */
        SPHERE,
        /** A radius swept along the owner's local Y, {@code halfHeight} either way from the origin. */
        CAPSULE
    }

    @Configurable(name = "es.collider.kind", tips = "es.collider.kind.tips")
    public Kind kind = Kind.BOX;

    /** Half-extents for {@link Kind#BOX}, in blocks. Ignored by the other two. */
    @Configurable(name = "es.collider.half_extents", tips = "es.collider.half_extents.tips")
    public org.joml.Vector3f halfExtents = new org.joml.Vector3f(0.25f, 0.25f, 0.25f);

    /** Radius for {@link Kind#SPHERE} and {@link Kind#CAPSULE}, in blocks. */
    @Configurable(name = "es.collider.radius", tips = "es.collider.radius.tips")
    @ConfigNumber(range = {0.01, 16}, wheel = 0.05)
    public float radius = 0.25f;

    /** Half the straight section of a {@link Kind#CAPSULE}, in blocks. The caps are on top of it. */
    @Configurable(name = "es.collider.half_height", tips = "es.collider.half_height.tips")
    @ConfigNumber(range = {0, 16}, wheel = 0.05)
    public float halfHeight = 0.5f;

    public EsShape() {
    }

    public static EsShape box(float x, float y, float z) {
        EsShape shape = new EsShape();
        shape.kind = Kind.BOX;
        shape.halfExtents.set(x, y, z);
        return shape;
    }

    public static EsShape sphere(float radius) {
        EsShape shape = new EsShape();
        shape.kind = Kind.SPHERE;
        shape.radius = radius;
        return shape;
    }

    public static EsShape capsule(float radius, float halfHeight) {
        EsShape shape = new EsShape();
        shape.kind = Kind.CAPSULE;
        shape.radius = radius;
        shape.halfHeight = halfHeight;
        return shape;
    }

    /**
     * The radius of a sphere at the origin that contains the whole shape.
     *
     * <p>What a broad phase needs when it has a transform but has not looked at the geometry — and
     * what makes a body's query bounds computable without asking the backend anything.
     */
    public float boundingRadius() {
        return switch (kind) {
            case BOX -> halfExtents.length();
            case SPHERE -> radius;
            case CAPSULE -> halfHeight + radius;
        };
    }

    public EsShape copy() {
        return scaled(1f, new EsShape());
    }

    /**
     * This shape at {@code scale} times its size, written into {@code dest} — the same kind, every
     * dimension multiplied. What a volume on a scaled object is built at, and what an attack window
     * hands the query for a source it sampled this tick; into a caller's object so that a window
     * sampling its sources every tick allocates nothing.
     */
    public EsShape scaled(float scale, EsShape dest) {
        dest.kind = kind;
        dest.halfExtents.set(halfExtents).mul(scale);
        dest.radius = radius * scale;
        dest.halfHeight = halfHeight * scale;
        return dest;
    }

    @Override
    public String toString() {
        return switch (kind) {
            case BOX -> "Box" + halfExtents;
            case SPHERE -> "Sphere(" + radius + ")";
            case CAPSULE -> "Capsule(" + radius + ", " + halfHeight + ")";
        };
    }
}
