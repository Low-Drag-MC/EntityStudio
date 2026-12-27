package com.lowdragmc.entitystudio.runtime.entity;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Vanilla's riding methods for a body made of a prefab (doc 80 §4.1). Vanilla asks them of the entity being ridden,
 * and a Java entity answers by overriding them (a boat: two riders, the first one steering, one behind the other, off
 * onto the shore). A body made of a prefab is always {@link StudioEntity} or {@link StudioLivingEntity}, so a component
 * of its prefabs answers instead: the first running one implementing this, and vanilla's own answer where there is
 * none or it returns null.
 *
 * <p>EntityStudio implements none of them: what a body seats and who steers it is its author's. What EntityStudio reads
 * is vanilla's {@code getControllingPassenger}, of any entity — the player it names steers the body's mover
 * ({@link com.lowdragmc.entitystudio.runtime.movement.DrivenEntities#steeredBody}).
 *
 * <p>Asked on the server and on every client, as vanilla asks its own, so an answer has to come out the same on each:
 * from state the clients are sent (the order of the passengers is), not from something only the server knows.
 */
public interface Rideable {

    /** The first running component on {@code vehicle}'s prefabs implementing this, or null. */
    @Nullable
    static Rideable of(Entity vehicle) {
        List<Rideable> found = ESEntityRuntime.findAll(vehicle, Rideable.class, new ArrayList<>(1));
        return found.isEmpty() ? null : found.getFirst();
    }

    /**
     * {@code Entity.canAddPassenger}: whether {@code passenger} may get on.
     *
     * @return null for vanilla's answer, one passenger
     */
    @Nullable
    default Boolean canAddPassenger(Entity vehicle, Entity passenger) {
        return null;
    }

    /** {@code Entity.addPassenger}, after vanilla has added it. */
    default void passengerAdded(Entity vehicle, Entity passenger) {}

    /**
     * {@code Entity.removePassenger}, after vanilla has removed it. Vanilla asks {@link #dismountLocation} after this,
     * so a body that places a rider by where they sat must still know it then.
     */
    default void passengerRemoved(Entity vehicle, Entity passenger) {}

    /**
     * {@code Entity.getControllingPassenger}: who steers the body. Asked many times a tick, and only while somebody
     * rides it.
     *
     * @return null for nobody, which is vanilla's answer for an entity
     */
    @Nullable
    default LivingEntity controllingPassenger(Entity vehicle) {
        return null;
    }

    /**
     * {@code Entity.positionRider}: puts {@code passenger} where it rides, through {@code place}.
     *
     * @return false to leave it to vanilla, on top of the body
     */
    default boolean positionRider(Entity vehicle, Entity passenger, Entity.MoveFunction place) {
        return false;
    }

    /** {@code Entity.onPassengerTurned}: a rider turned their head, which a body may clamp. */
    default void passengerTurned(Entity vehicle, Entity passenger) {}

    /**
     * {@code Entity.getDismountLocationForPassenger}: where a rider getting off is put. The server's question only.
     *
     * @return null for vanilla's place, on top of the body
     */
    @Nullable
    default Vec3 dismountLocation(Entity vehicle, LivingEntity passenger) {
        return null;
    }

    /**
     * {@code Entity.shouldRiderSit}: whether its riders are drawn sitting. False for what is stood on: a platform, a
     * raft, the footboard of a chariot.
     */
    default boolean ridersSit(Entity vehicle) {
        return true;
    }

    /**
     * Whether the body is saved with the one player riding it, as vanilla saves a horse or a boat: taken out of the
     * level as they leave, and put back as they return. False for what belongs to its place and is only sat in (a
     * turret, a ferris wheel): saved with the level whoever rides it, and left standing there, empty, as they leave.
     *
     * <p>The server's question. In a stack, only the body at the bottom is asked, for all of it.
     */
    default boolean savedWithPlayer(Entity vehicle) {
        return true;
    }

    /**
     * Not vanilla's, whose riders sit upright: how a rider is turned as it sits, tilt included, in the level. Read by
     * the rider's own mover after {@link #positionRider}, so a prefab on the rider leans with what it rides. Asked of
     * whatever the rider rides, whichever class it is.
     *
     * @return null for upright, turned as vanilla turned the rider's body
     */
    @Nullable
    default Quaternionf riderRotation(Entity vehicle, Entity passenger) {
        return null;
    }
}
