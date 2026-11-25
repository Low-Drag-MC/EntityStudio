package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Arrays;
import java.util.Objects;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One primitive of a body — UE's {@code FKShapeElem} family — in its bone's space, blocks.
 *
 * <p>Our conventions, not UE's: a box keeps half extents (UE's X/Y/Z are full lengths), a capsule runs along its local
 * Y and {@link #halfHeight} is half the straight part ({@code EsShape}; UE's runs along Z).
 */
public final class PhysicsShape {

    public enum Kind {
        SPHERE,
        BOX,
        CAPSULE,
        /** Generated from the mesh, its points not edited by hand (UE) */
        CONVEX,
        /**
         * UE's {@code FKTaperedCapsuleElem}: a capsule whose two ends have their own radius — {@link #radius} at the +Y
         * end (UE's Radius0, at its +Z), {@link #bottomRadius} at the -Y end — optionally stretched sideways along X by
         * {@link #halfWidth}, or pushing only towards +X ({@link #oneSided}). Cloth collides with it as it is; rigid
         * bodies, ragdolls and physical animation take it as UE 5.8's do, a straight capsule of the two radii's mean
         * without the width or the one side ({@link #rigidRadius}).
         */
        TAPERED_CAPSULE
    }

    /** The smallest a shape's size may go — UE's MinPrimSize, half a centimetre */
    public static final double MIN_SIZE = 0.005;

    @Configurable(name = "es.physics.shape.name", tips = "es.physics.shape.name.tips")
    public String name = "";

    public Kind kind = Kind.BOX;

    @Configurable(name = "es.physics.shape.center", tips = "es.physics.shape.center.tips")
    @ConfigNumber(
            range = {-16, 16},
            wheel = 0.01)
    public final Vector3f center = new Vector3f();

    public final Quaternionf rotation = new Quaternionf();

    @Configurable(name = "es.physics.shape.half_extents", tips = "es.physics.shape.half_extents.tips")
    @ConfigNumber(
            range = {MIN_SIZE, 16},
            wheel = 0.01)
    public final Vector3f halfExtents = new Vector3f(0.1f);

    @Configurable(name = "es.physics.shape.radius", tips = "es.physics.shape.radius.tips")
    @ConfigNumber(
            range = {MIN_SIZE, 16},
            wheel = 0.01)
    public float radius = 0.1f;

    @Configurable(name = "es.physics.shape.half_height", tips = "es.physics.shape.half_height.tips")
    @ConfigNumber(
            range = {0, 16},
            wheel = 0.01)
    public float halfHeight = 0.1f;

    /** {@link Kind#TAPERED_CAPSULE}: the radius of its -Y end (UE's Radius1) */
    @Configurable(name = "es.physics.shape.bottom_radius", tips = "es.physics.shape.bottom_radius.tips")
    @ConfigNumber(
            range = {MIN_SIZE, 16},
            wheel = 0.01)
    public float bottomRadius = 0.1f;

    /** {@link Kind#TAPERED_CAPSULE}: how far it is stretched either way along its X (half UE's Width); 0 for none */
    @Configurable(name = "es.physics.shape.half_width", tips = "es.physics.shape.half_width.tips")
    @ConfigNumber(
            range = {0, 16},
            wheel = 0.01)
    public float halfWidth;

    /**
     * {@link Kind#TAPERED_CAPSULE}: pushes cloth out towards its +X side only (UE's {@code bOneSidedCollision}); not with
     * a {@link #halfWidth}, as UE
     */
    @Configurable(name = "es.physics.shape.one_sided", tips = "es.physics.shape.one_sided.tips")
    public boolean oneSided;
    /** {@link Kind#CONVEX}: the hull's corners {@code [x, y, z, ...]} and its outward triangles, in the shape's own frame */
    public float[] convexPoints = NONE;

    public int[] convexTriangles = NO_TRIANGLES;

    @Configurable(name = "es.physics.shape.contribute_to_mass", tips = "es.physics.shape.contribute_to_mass.tips")
    public boolean contributeToMass = true;

    @Configurable(name = "es.physics.shape.collision_enabled", tips = "es.physics.shape.collision_enabled.tips")
    public boolean collisionEnabled = true;

    private static final float[] NONE = new float[0];
    private static final int[] NO_TRIANGLES = new int[0];

    public static PhysicsShape sphere(float radius) {
        PhysicsShape shape = new PhysicsShape();
        shape.kind = Kind.SPHERE;
        shape.radius = radius;
        return shape;
    }

    public static PhysicsShape box(float hx, float hy, float hz) {
        PhysicsShape shape = new PhysicsShape();
        shape.kind = Kind.BOX;
        shape.halfExtents.set(hx, hy, hz);
        return shape;
    }

    public static PhysicsShape capsule(float radius, float halfHeight) {
        PhysicsShape shape = new PhysicsShape();
        shape.kind = Kind.CAPSULE;
        shape.radius = radius;
        shape.halfHeight = halfHeight;
        return shape;
    }

    /** A tapered capsule along local Y: {@code topRadius} at its +Y end, {@code bottomRadius} at its -Y end. */
    public static PhysicsShape taperedCapsule(float topRadius, float bottomRadius, float halfHeight) {
        PhysicsShape shape = new PhysicsShape();
        shape.kind = Kind.TAPERED_CAPSULE;
        shape.radius = topRadius;
        shape.bottomRadius = bottomRadius;
        shape.halfHeight = halfHeight;
        return shape;
    }

    /** Stretched sideways along X by {@code halfWidth} either way (UE's extruded tapered capsule). */
    public PhysicsShape widened(float halfWidth) {
        this.halfWidth = halfWidth;
        return this;
    }

    /**
     * The radius a rigid body has this shape at: for a tapered capsule, the mean of its two — UE 5.8 builds rigid
     * physics a straight capsule of that along the same axis and length, its width and one side left out
     * ({@code CREATE_STRAIGHT_CAPSULE_GEOMETRY_FOR_TAPERED_CAPSULES}, {@code ChaosInterfaceUtils.cpp:22, 196-218});
     * otherwise its radius.
     */
    public float rigidRadius() {
        return kind == Kind.TAPERED_CAPSULE ? 0.5f * (radius + bottomRadius) : radius;
    }

    /**
     * Half the straight part a rigid body has this shape with: a tapered capsule's below zero is none (UE clamps it to
     * {@code UE_KINDA_SMALL_NUMBER}, which leaves the sphere-of-the-larger-radius branch after it unreachable — so a
     * tapered capsule with no length is a sphere of the mean radius in UE too).
     */
    public float rigidHalfHeight() {
        return kind == Kind.TAPERED_CAPSULE ? Math.max(halfHeight, 0) : halfHeight;
    }

    /** UE's {@code IsExtruded}: a width over {@code UE_SMALL_NUMBER} cm. */
    public boolean extruded() {
        return halfWidth > 0.5e-10f;
    }

    /** UE's {@code IsOneSidedCollision}: one-sided only when not extruded. */
    public boolean pushesOneSide() {
        return oneSided && !extruded();
    }

    public static PhysicsShape convex(float[] points, int[] triangles) {
        PhysicsShape shape = new PhysicsShape();
        shape.kind = Kind.CONVEX;
        shape.convexPoints = points.clone();
        shape.convexTriangles = triangles.clone();
        return shape;
    }

    public PhysicsShape at(float x, float y, float z) {
        center.set(x, y, z);
        return this;
    }

    public PhysicsShape turned(Quaternionf rotation) {
        this.rotation.set(rotation);
        return this;
    }

    /**
     * Cubic blocks, what a body's mass is made of. A tapered capsule's is its straight capsule's ({@link #rigidRadius}):
     * the simulated mass is UE's {@code BodyUtils::ComputeMassProperties} over the shapes the body was built with, which
     * hold that capsule ({@code UBodySetup::CalculateMass} leaves tapered capsules out, but a simulating body does not
     * weigh by it).
     */
    public float volume() {
        return switch (kind) {
            case SPHERE -> (float) (4.0 / 3.0 * Math.PI * radius * radius * radius);
            case BOX -> 8 * halfExtents.x * halfExtents.y * halfExtents.z;
            case CAPSULE, TAPERED_CAPSULE -> {
                float r = rigidRadius();
                yield (float) (Math.PI * r * r * (2 * rigidHalfHeight() + 4.0 / 3.0 * r));
            }
            case CONVEX -> convexVolume();
        };
    }

    private float convexVolume() {
        double six = 0;
        float[] p = convexPoints;
        for (int t = 0; t + 2 < convexTriangles.length; t += 3) {
            int a = 3 * convexTriangles[t], b = 3 * convexTriangles[t + 1], c = 3 * convexTriangles[t + 2];
            six += p[a] * (p[b + 1] * p[c + 2] - p[b + 2] * p[c + 1])
                    - p[a + 1] * (p[b] * p[c + 2] - p[b + 2] * p[c])
                    + p[a + 2] * (p[b] * p[c + 1] - p[b + 1] * p[c]);
        }
        return (float) Math.abs(six / 6);
    }

    public PhysicsShape set(PhysicsShape other) {
        name = other.name;
        kind = other.kind;
        center.set(other.center);
        rotation.set(other.rotation);
        halfExtents.set(other.halfExtents);
        radius = other.radius;
        halfHeight = other.halfHeight;
        bottomRadius = other.bottomRadius;
        halfWidth = other.halfWidth;
        oneSided = other.oneSided;
        convexPoints = other.convexPoints.length == 0 ? NONE : other.convexPoints.clone();
        convexTriangles = other.convexTriangles.length == 0 ? NO_TRIANGLES : other.convexTriangles.clone();
        contributeToMass = other.contributeToMass;
        collisionEnabled = other.collisionEnabled;
        return this;
    }

    public PhysicsShape copy() {
        return new PhysicsShape().set(this);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PhysicsShape s
                && name.equals(s.name)
                && kind == s.kind
                && center.equals(s.center)
                && rotation.equals(s.rotation)
                && halfExtents.equals(s.halfExtents)
                && Float.compare(radius, s.radius) == 0
                && Float.compare(halfHeight, s.halfHeight) == 0
                && Float.compare(bottomRadius, s.bottomRadius) == 0
                && Float.compare(halfWidth, s.halfWidth) == 0
                && oneSided == s.oneSided
                && Arrays.equals(convexPoints, s.convexPoints)
                && Arrays.equals(convexTriangles, s.convexTriangles)
                && contributeToMass == s.contributeToMass
                && collisionEnabled == s.collisionEnabled;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, kind, center, rotation, halfExtents, radius, halfHeight);
    }

    @Override
    public String toString() {
        return switch (kind) {
            case SPHERE -> "Sphere(" + radius + ") at " + center;
            case BOX -> "Box" + halfExtents + " at " + center;
            case CAPSULE -> "Capsule(" + radius + ", " + halfHeight + ") at " + center;
            case CONVEX -> "Convex(" + convexPoints.length / 3 + " points) at " + center;
            case TAPERED_CAPSULE ->
                "TaperedCapsule(" + radius + "/" + bottomRadius + ", " + halfHeight
                        + (extruded() ? ", width " + halfWidth : oneSided ? ", one-sided" : "") + ") at " + center;
        };
    }
}
