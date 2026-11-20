package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a rig can ask the world, in world space: the host's side of every trace a rig makes. {@code core} names no
 * level, so the host hands the rig one of these; the game one that reads blocks, the editor's preview a flat floor, a
 * test whatever it is testing.
 *
 * <p>Called from wherever the rig is evaluated, which in the game is an animation worker. An implementation may not
 * allocate, may not lock, and may read only what it can say is safe to read off the game thread.
 *
 * @implNote Unreal's rig units call {@code UWorld::SweepSingleByChannel} straight from the animation thread
 *     ({@code RigUnit_WorldCollision.cpp}); here the question goes through the host, which knows what it may read.
 */
public interface RigWorld {

    /** Where a trace ended. */
    final class Hit {
        public final Vector3f location = new Vector3f();
        public final Vector3f normal = new Vector3f(0f, 1f, 0f);
        /** How far along the trace, in world units. */
        public float distance;
    }

    /**
     * Moves a sphere from {@code start} to {@code end} and reports the first solid thing it touches.
     *
     * @param radius zero for a line
     * @return whether anything was hit; {@code hit} is untouched when not
     */
    boolean sweepSphere(Vector3fc start, Vector3fc end, float radius, Hit hit);

    /** No world: nothing is ever hit. */
    RigWorld NONE = (start, end, radius, hit) -> false;

    /** An endless floor at {@code height} facing up: the editor preview's ground, and a test's. */
    static RigWorld flat(float height) {
        return (start, end, radius, hit) -> {
            float from = start.y() - radius;
            float to = end.y() - radius;
            if (from < height || to > height || from == to) {
                return false;
            }
            float t = (from - height) / (from - to);
            hit.location.set(start.x() + (end.x() - start.x()) * t, height, start.z() + (end.z() - start.z()) * t);
            hit.normal.set(0f, 1f, 0f);
            hit.distance = start.distance(end) * t;
            return true;
        };
    }

    /**
     * The world as a ground probe sees it: what the game already hands every foot-placing node. A probe sweeps along
     * a direction, so this is as good as the probe is for traces that do not point straight down.
     */
    static RigWorld of(GroundProbe probe) {
        Vector3f direction = new Vector3f();
        return (start, end, radius, hit) -> {
            float length = direction.set(end).sub(start).length();
            if (length < 1e-6f) {
                return false;
            }
            direction.div(length);
            if (!probe.sweep(start, direction, length, radius, hit.location, hit.normal)) {
                return false;
            }
            hit.distance = start.distance(hit.location);
            return true;
        };
    }
}
