package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * "Is an EntityStudio mover in charge of this body?" — the question every suppression of vanilla movement asks,
 * spelled once. When two of them disagree, two things move one body: nothing throws or logs, and the entity travels at
 * about twice the speed it animates at.
 *
 * <p>Both halves matter:
 *
 * <ul>
 *   <li>A controlling mount. A mount without {@code ESMountFlags.CONTROL} changes nothing about the host, so wings on
 *       a player observe and vanilla keeps moving them.
 *   <li>Not a passenger. A body in a boat is moved by the boat ({@code Entity.rideTick}, {@code travelRidden}), which a
 *       velocity integrator cannot replace; vanilla's {@code aiStep} draws the same line. Getting it wrong drags a
 *       player out of their boat by their own mover.
 * </ul>
 *
 * <p>And which of them a player's client drives ({@link #steeredBody}): their own body, or what they ride when vanilla
 * names them its controlling passenger. Vanilla's rule, so a mod's own vehicle class works the same as a prefab's.
 */
public final class DrivenEntities {

    private DrivenEntities() {}

    public static boolean isDriven(Entity entity) {
        return drivingMover(entity) != null;
    }

    /**
     * The mover in charge of this body, or null — {@link #isDriven} answering with the thing, so a caller does not ask
     * twice and risk the two answers being about different objects.
     */
    @Nullable
    public static MovementComponent drivingMover(Entity entity) {
        return entity.isPassenger() ? null : ESEntityRuntime.drivingMover(entity);
    }

    /**
     * The body {@code player} steers from their client (doc 80 §4.1): their own while they ride nothing, else the
     * vehicle that names them its controlling passenger (vanilla's {@code getControlledVehicle}) — Unreal's pawn a
     * player controller possesses. Null while they ride something that does not.
     */
    @Nullable
    public static Entity steeredBody(Player player) {
        return player.isPassenger() ? player.getControlledVehicle() : player;
    }

    /**
     * The mover {@code player}'s client predicts: the one driving {@link #steeredBody}. One at a time, so a player
     * getting into a car hands their own mover back as the car's is taken. Null when that body is no mover's, as a
     * vanilla boat is.
     */
    @Nullable
    public static MovementComponent steeredMover(Player player) {
        Entity body = steeredBody(player);
        return body == null ? null : drivingMover(body);
    }
}
