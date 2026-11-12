package com.lowdragmc.entitystudio.core.animgraph.control;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>What Foot Placement asks the world</b> — Unreal's two dependencies on the game behind one
 * interface: the sphere sweep it does in {@code FindPlantTraceImpact}
 * ({@code AnimNode_FootPlacement.cpp:141-202}) and the four things it reads off the character's
 * movement component ({@code FEvaluationContext}: on the ground or not, where the floor is, which
 * way it faces, how fast the character moves). {@code core} names no level and no entity, so the
 * host hands the graph one of these ({@code AnimGraphInstance.setGroundProbe}): the runtime a scan
 * of the block column under the foot, the editor's preview a flat plane, a test whatever ground it
 * is testing.
 *
 * <p><b>⚠️ Called on the evaluation worker, every frame, per foot</b> — doc 36 §7 Q1. An
 * implementation may not allocate, may not lock, and may not touch anything the game thread could
 * be mutating without a reason it can write down; the runtime's writes that reason down in its own
 * class note. Everything is in world units and world space.
 */
public interface GroundProbe {

    /**
     * Unreal's {@code SweepSingleByChannel} with a sphere: from {@code start} along {@code direction}
     * (unit length) for {@code length}, with a sphere of {@code radius}.
     *
     * @param hitOut    where the ground was met, when it was
     * @param normalOut the ground's normal there, when it was
     * @return whether anything walkable was hit; on {@code false} the outputs are untouched
     */
    boolean sweep(
            Vector3fc start, Vector3fc direction, float length, float radius, Vector3f hitOut, Vector3f normalOut);

    /** Unreal's {@code MovementMode == MOVE_Walking && CurrentFloor.bBlockingHit}: standing on something. */
    boolean isOnGround();

    /**
     * Where the mover says its floor is — Unreal's {@code CurrentFloor.HitResult.ImpactPoint}, the
     * fallback ground when a sweep finds nothing.
     *
     * @return whether the host knows; on {@code false} the node uses the rig's origin instead
     */
    boolean floorLocation(Vector3f dest);

    /** The floor's normal as the mover knows it — straight up on every block top. */
    Vector3f floorNormal(Vector3f dest);

    /** The host's velocity, world units per second — Unreal's {@code AActor::GetVelocity}. */
    Vector3f velocity(Vector3f dest);

    /**
     * Whether there is a body behind {@link #velocity} at all — a mover carrying the rig through
     * the world, as opposed to a preview or a test, where the rig goes nowhere but where the graph's
     * own root motion puts it. ⚠️ It decides what a foot's speed is made of in Foot Placement's
     * Graph mode (doc 36 §4): with a body, the body's motion; without one, the graph's root motion.
     */
    default boolean hasBody() {
        return false;
    }

    /**
     * No world at all: nothing is ever hit, the character counts as on the ground (Unreal without a
     * movement component), the floor is wherever the rig's origin is, and it is not moving.
     */
    GroundProbe NONE = new GroundProbe() {
        @Override
        public boolean sweep(
                Vector3fc start, Vector3fc direction, float length, float radius, Vector3f hitOut, Vector3f normalOut) {
            return false;
        }

        @Override
        public boolean isOnGround() {
            return true;
        }

        @Override
        public boolean floorLocation(Vector3f dest) {
            return false;
        }

        @Override
        public Vector3f floorNormal(Vector3f dest) {
            return dest.set(0f, 1f, 0f);
        }

        @Override
        public Vector3f velocity(Vector3f dest) {
            return dest.set(0f, 0f, 0f);
        }
    };

    /**
     * An endless flat floor at {@code height}, facing up — the editor's preview ground, and the
     * ground a test starts from. The sweep hits it when the column crosses it.
     */
    static GroundProbe flat(float height) {
        return new GroundProbe() {
            @Override
            public boolean sweep(
                    Vector3fc start,
                    Vector3fc direction,
                    float length,
                    float radius,
                    Vector3f hitOut,
                    Vector3f normalOut) {
                float endY = start.y() + direction.y() * length;
                float top = Math.max(start.y(), endY);
                float bottom = Math.min(start.y(), endY);
                if (height > top || height < bottom || Math.abs(direction.y()) < 1e-6f) {
                    return false;
                }
                float t = (height - start.y()) / direction.y();
                hitOut.set(start.x() + direction.x() * t, height, start.z() + direction.z() * t);
                normalOut.set(0f, 1f, 0f);
                return true;
            }

            @Override
            public boolean isOnGround() {
                return true;
            }

            @Override
            public boolean floorLocation(Vector3f dest) {
                dest.set(0f, height, 0f);
                return true;
            }

            @Override
            public Vector3f floorNormal(Vector3f dest) {
                return dest.set(0f, 1f, 0f);
            }

            @Override
            public Vector3f velocity(Vector3f dest) {
                return dest.set(0f, 0f, 0f);
            }
        };
    }
}
