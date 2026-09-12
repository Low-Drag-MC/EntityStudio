package com.lowdragmc.entitystudio.core.animdynamics;

import org.joml.Vector3f;

/**
 * <b>The shapes a chain is not allowed through</b>, in the simulation's space, rebuilt every frame.
 *
 * <p>Unreal's {@code FAnimPhysSphericalLimit} and {@code FAnimPhysPlanarLimit} — and the important
 * thing about them is what they are <i>not</i>. An Anim Dynamics chain does not collide against the world,
 * against other entities, or against a physics engine. It collides against a handful of spheres and
 * planes that somebody attached to bones of this same rig, and nothing else. That is the whole of
 * collision for secondary motion in Unreal, and it is enough: a braid needs to miss the head and the
 * shoulders, and a tail needs to miss the hind legs.
 *
 * <p>⚠️ <b>Rebuilt, not kept.</b> Every shape here is bound to a bone that moves, so its position is
 * only true for one frame. Filling this is the game-thread half's job; the solver only reads it.
 */
public final class AnimDynamicsColliders {

    /** Grown, never shrunk — the count of shapes a rig carries does not change from frame to frame. */
    private Vector3f[] centres = new Vector3f[8];
    private float[] radii = new float[8];
    private boolean[] inner = new boolean[8];
    private int sphereCount;

    private Vector3f[] planePoints = new Vector3f[4];
    private Vector3f[] planeNormals = new Vector3f[4];
    private int planeCount;

    public void clear() {
        sphereCount = 0;
        planeCount = 0;
    }

    public int sphereCount() {
        return sphereCount;
    }

    public int planeCount() {
        return planeCount;
    }

    /**
     * @param inside {@code true} to keep the chain <b>inside</b> the sphere rather than outside —
     *               Unreal's {@code ESphericalLimitType::Inner}, which is how a cape is stopped from
     *               billowing further than a certain distance from the shoulders
     */
    public void addSphere(Vector3f centre, float radius, boolean inside) {
        if (sphereCount == centres.length) {
            centres = grow(centres);
            radii = java.util.Arrays.copyOf(radii, radii.length * 2);
            inner = java.util.Arrays.copyOf(inner, inner.length * 2);
        }
        if (centres[sphereCount] == null) {
            centres[sphereCount] = new Vector3f();
        }
        centres[sphereCount].set(centre);
        radii[sphereCount] = radius;
        inner[sphereCount] = inside;
        sphereCount++;
    }

    public void addPlane(Vector3f point, Vector3f normal) {
        if (planeCount == planePoints.length) {
            planePoints = grow(planePoints);
            planeNormals = grow(planeNormals);
        }
        if (planePoints[planeCount] == null) {
            planePoints[planeCount] = new Vector3f();
            planeNormals[planeCount] = new Vector3f();
        }
        planePoints[planeCount].set(point);
        planeNormals[planeCount].set(normal);
        planeCount++;
    }

    /**
     * Adds this frame's shapes to the constraint set, for one body.
     *
     * <p>⚠️ <b>A shape the body is already clear of is skipped rather than added.</b> These limits are
     * one-sided — a body outside an outer sphere produces a positive target speed and a force range
     * that starts at zero, so the solver computes an impulse of exactly nothing for it, five times
     * over. Most bodies are clear of most shapes on most frames (a braid meets the head, never the
     * far shoulder), so this is the difference between a handful of constraints and one per body per
     * shape. The test is the constraint's own condition, so nothing is skipped that would have done
     * anything.
     */
    void constrain(float deltaTime, AnimPhysBody body, AnimPhysLimits limits) {
        for (int i = 0; i < sphereCount; i++) {
            float gap = body.position.distance(centres[i]) - radii[i];
            if (inner[i]) {
                if (gap + body.collisionRadius < 0f) {
                    limits.sphericalInner(deltaTime, body, centres[i], radii[i]);
                }
            } else if (gap - body.collisionRadius < 0f) {
                limits.sphericalOuter(deltaTime, body, centres[i], radii[i]);
            }
        }
        for (int i = 0; i < planeCount; i++) {
            if (body.position.sub(planePoints[i], scratch).dot(planeNormals[i])
                    - body.collisionRadius < 0f) {
                limits.planar(deltaTime, body, planePoints[i], planeNormals[i]);
            }
        }
    }

    private final Vector3f scratch = new Vector3f();

    private static Vector3f[] grow(Vector3f[] array) {
        Vector3f[] grown = new Vector3f[array.length * 2];
        System.arraycopy(array, 0, grown, 0, array.length);
        return grown;
    }
}
