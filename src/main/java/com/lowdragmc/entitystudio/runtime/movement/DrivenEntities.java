package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.entity.Entity;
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
}
