package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import org.joml.Vector3fc;

/**
 * The thing a {@link MovementComponent} actually moves — Unreal's {@code UpdatedComponent}.
 *
 * <p>An interface so the solver's output has somewhere to land that is not necessarily an entity:
 * the editor previews a prefab with no entity anywhere, and a projectile or a moving part inside a
 * tree is the same problem again. In the world it wraps a Minecraft {@code Entity}.
 *
 * <p>It extends {@link MoveExecutor} because "attempt this displacement and tell me what you hit" is
 * the one thing the solver needs from the world, and whatever owns the position is what can answer
 * it.
 *
 * <h2>Two rotations, and why they are not one</h2>
 *
 * <p>A body <b>looks</b> somewhere and <b>points</b> somewhere, and they are only the same while
 * nothing is steering. Unreal keeps them on different objects — {@code AActor}'s rotation is the
 * body, {@code AController::ControlRotation} is the camera — and Minecraft keeps them on the same
 * object under confusingly similar names: {@code yRot} is the <i>look</i> (and is what every vanilla
 * system means by facing: ray casts, aggro, {@code getLookAngle}, the camera), while
 * {@code yBodyRot} is the body. So this interface has one setter for each, and the mover decides
 * which of them it is entitled to write.
 */
public interface IMovementTarget extends MoveExecutor {

    double x();

    double y();

    double z();

    /** Where this is <b>looking</b>, in Minecraft's terms — {@code yRot}. */
    float yaw();

    /** Where this is <b>looking</b>, in Minecraft's terms — {@code xRot}. */
    float pitch();

    /**
     * Which way the <b>body</b> points, as this target currently has it.
     *
     * <p>Read rather than written, and it exists for the mover that is only <i>watching</i>: a
     * prefab mounted on a pig must report the pig's real facing to the animation graph on it, and
     * asking {@link #yaw()} would answer with where the pig is looking, which is a different angle
     * the moment its head turns.
     */
    default float bodyYaw() {
        return yaw();
    }

    /**
     * Points this where the controller is looking. On a Minecraft entity that is
     * {@code yRot}/{@code xRot}.
     *
     * <p>Only called by a mover that is <i>deciding</i> the look — never on a copy that is being
     * told where its subject is looking by the network, and never on a host somebody else is
     * driving.
     */
    void setLookRotation(float yaw, float pitch);

    /**
     * Points the <b>body</b>, in full.
     *
     * <p>Three angles because that is what an orientation is (see
     * {@link com.lowdragmc.entitystudio.core.movement.Orientation}), and a Minecraft entity can hold
     * at most one of them: {@code yBodyRot}. Pitch and roll are therefore <b>dropped</b> by the
     * entity implementation and live on the mover, which is where our own renderers read them from.
     * Said in the signature rather than left to each caller to remember, so that the day a dragon
     * banks, the thing that has to change is the renderer and not this contract.
     *
     * <p>Default no-op: a target that is not an entity has no body to point.
     */
    default void setBodyOrientation(float yaw, float pitch, float roll) {}

    /** Position without a sweep — teleports and server corrections, never ordinary movement. */
    void teleportTo(double x, double y, double z);

    /**
     * The same, but <b>refusing a destination the body does not fit in</b> — Unreal's
     * {@code TeleportTo}, which resolves encroachment and returns whether it managed.
     *
     * <p>⚠️ Separate from {@link #teleportTo} on purpose. A server correction must land exactly
     * where it was told, whatever is there; a gameplay teleport must not put a body inside a wall.
     * One method that did both would have to guess which caller it had.
     *
     * <p>The default takes the destination as given, for a target with no world to ask.
     *
     * @return whether the body was moved
     */
    default boolean teleportResolved(double x, double y, double z) {
        teleportTo(x, y, z);
        return true;
    }

    /**
     * {@link #teleportResolved(double, double, double)} for a body whose up is {@code up} (doc 43):
     * a blocked destination is lifted along that, and the body tried there as it stands. The default
     * is the world's way up, for a target that has nothing turned to try.
     */
    default boolean teleportResolved(double x, double y, double z, Vector3fc up) {
        return teleportResolved(x, y, z);
    }
}
