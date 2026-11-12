package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * <b>Something a mover stands on and moves with</b> — Unreal's movement base (a movable primitive, optionally one of
 * its bones), as what the simulation asks of it. What it is — an entity, a rigid body, another mod's ship — is its
 * kind's business ({@code MovementBaseKind}); {@code core} only sees where it is, how it turns and how fast a point of
 * it moves.
 */
@ScriptClass(category = "es_movement")
public interface MovementBase {

    /** Its kind's position in the sorted registry — what a {@link BaseRef} carries. */
    int kind();

    /** Which one of its kind: the same number on both ends. */
    long key();

    /** Which part of it the body stands on (a bone), or {@link BaseRef#NO_PART}. */
    int part();

    /** Whether the base is still there: false once the entity has died or the rigid body has been destroyed. */
    @ScriptCallable(
            pure = true,
            keywords = {"is valid", "exists"})
    boolean isValidBase();

    /** Where it is and how it is turned, now, in the world. */
    void pose(Vector3d position, Quaterniond rotation);

    /**
     * How fast its point at {@code (x, y, z)} moves, blocks per second, world space — what a body leaving it takes
     * along. False when the kind cannot tell; the carry's own displacement over the tick stands in then.
     */
    boolean velocityAt(double x, double y, double z, Vector3d out);

    /**
     * Whether it can move — Unreal's {@code IsADynamicBase} (a Movable component). Every kind so far can: an entity, a
     * rigid body (a static one can still be put somewhere else).
     */
    default boolean isDynamic() {
        return true;
    }

    /** Whether a physics engine moves it — Unreal's {@code IsBaseSimulatingPhysics}. */
    default boolean simulatesPhysics() {
        return false;
    }
}
