package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import org.joml.Vector3fc;

/**
 * The thing a {@link MovementComponent} actually moves — Unreal's {@code UpdatedComponent}. An interface so the
 * solver's output can land somewhere that is not an entity (the editor previews a prefab with none); in the world it
 * wraps a Minecraft {@code Entity}. It extends {@link MoveExecutor} because "attempt this displacement and tell me
 * what you hit" is the one thing the solver needs from the world, and whatever owns the position answers it.
 *
 * <p>Two rotations: a body looks somewhere and points somewhere, the same only while nothing steers. Unreal keeps them
 * on different objects ({@code AActor}'s rotation is the body, {@code AController::ControlRotation} the camera);
 * Minecraft keeps both on the entity — {@code yRot} is the look (what every vanilla system means by facing: ray
 * casts, aggro, {@code getLookAngle}, the camera) and {@code yBodyRot} the body. So there is one setter for each, and
 * the mover decides which it may write.
 */
public interface IMovementTarget extends MoveExecutor {

    double x();

    double y();

    double z();

    /** Where this is looking — {@code yRot}. */
    float yaw();

    /** Where this is looking — {@code xRot}. */
    float pitch();

    /**
     * Which way the body points, as this target currently has it. For a mover that only watches: a prefab mounted on a
     * pig must report the pig's body facing to its animation graph, and {@link #yaw()} differs the moment the head
     * turns.
     */
    default float bodyYaw() {
        return yaw();
    }

    /**
     * Points this where the controller is looking ({@code yRot}/{@code xRot} on an entity). Only called by a mover
     * deciding the look — never on a copy told by the network, never on a host somebody else drives.
     */
    void setLookRotation(float yaw, float pitch);

    /**
     * Points the body, in full: three angles because that is an orientation
     * ({@link com.lowdragmc.entitystudio.core.movement.Orientation}). An entity holds only {@code yBodyRot}, so the
     * entity implementation drops pitch and roll; they live on the mover, where our renderers read them. Default
     * no-op: a target that is not an entity has no body to point.
     */
    default void setBodyOrientation(float yaw, float pitch, float roll) {}

    /** Position without a sweep — teleports and server corrections, never ordinary movement. */
    void teleportTo(double x, double y, double z);

    /**
     * The same, but refusing a destination the body does not fit in — Unreal's {@code TeleportTo}, which resolves
     * encroachment and returns whether it managed.
     *
     * <p>Separate from {@link #teleportTo} on purpose: a server correction must land exactly where it was told, a
     * gameplay teleport must not put a body inside a wall. The default takes the destination as given, for a target
     * with no world to ask.
     *
     * @return whether the body was moved
     */
    default boolean teleportResolved(double x, double y, double z) {
        teleportTo(x, y, z);
        return true;
    }

    /**
     * {@link #teleportResolved(double, double, double)} for a body whose up is {@code up} (doc 43): a blocked
     * destination is lifted along that, and the body tried there as it stands. The default uses the world's up.
     */
    default boolean teleportResolved(double x, double y, double z, Vector3fc up) {
        return teleportResolved(x, y, z);
    }

    /**
     * Puts a body whose up just turned from {@code was} to {@code up} where its box fits — see
     * {@code InstantMoveEffect.Context.fitAfterTurn}. The default leaves it, for a target with no world to ask.
     *
     * @return whether the body was moved
     */
    default boolean fitAfterTurn(Vector3fc was, Vector3fc up) {
        return false;
    }
}
