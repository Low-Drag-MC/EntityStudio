package com.lowdragmc.entitystudio.runtime.riding;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * How a body made of a prefab is ridden (doc 80 §4.1): vanilla's riding questions, which a Java entity answers by
 * overriding its own methods, answered for {@code StudioEntity} and {@code StudioLivingEntity} by a component of their
 * prefab that implements this. The first running one over the body's prefabs answers; with none, vanilla's rules apply.
 *
 * <p>The answer that matters to EntityStudio is {@link #controllingPassenger}: the player it names steers the body —
 * their client predicts the body's mover, their keys and look drive it, the server runs it on their requests. The rest
 * is where riders get on, sit and get off.
 *
 * <p>Every method is asked on the server and on every client, as vanilla asks its own, so an answer has to come out the
 * same on each: from state the clients are sent (the order of the passengers is), not from something only the server
 * knows.
 *
 * @implNote Unreal possesses a pawn and attaches a character to it; this is the attachment's half, the possession
 *     being whoever {@link #controllingPassenger} names.
 */
public interface MountRules {

    /**
     * {@code Entity.canAddPassenger}: whether {@code passenger} may get on.
     *
     * @return null for vanilla's rule, one passenger
     */
    @Nullable
    default Boolean canAddPassenger(Entity mount, Entity passenger) {
        return null;
    }

    /** {@code Entity.addPassenger}, after vanilla has added it. */
    default void passengerAdded(Entity mount, Entity passenger) {}

    /**
     * {@code Entity.removePassenger}, after vanilla has removed it. Vanilla asks {@link #dismountLocation} after this,
     * so rules that place a rider by where they sat must still know it then.
     */
    default void passengerRemoved(Entity mount, Entity passenger) {}

    /**
     * {@code Entity.getControllingPassenger}: who steers the body. Asked many times a tick, and only while somebody
     * rides it.
     *
     * @return null for nobody, which is vanilla's answer for an entity
     */
    @Nullable
    default LivingEntity controllingPassenger(Entity mount) {
        return null;
    }

    /**
     * {@code Entity.positionRider}: puts {@code passenger} where it rides, through {@code place}.
     *
     * @return false to leave it to vanilla, on top of the body
     */
    default boolean positionRider(Entity mount, Entity passenger, Entity.MoveFunction place) {
        return false;
    }

    /**
     * How a rider is turned as it sits, tilt included, in the level; read by the rider's own mover, so a prefab on the
     * rider leans with what it rides. Asked after {@link #positionRider}.
     *
     * @return null for upright, turned as its body is
     */
    @Nullable
    default Quaternionf riderRotation(Entity mount, Entity passenger) {
        return null;
    }

    /** {@code Entity.onPassengerTurned}: a rider turned their head. */
    default void passengerTurned(Entity mount, Entity passenger) {}

    /**
     * {@code Entity.getDismountLocationForPassenger}: where a rider getting off is put. The server's question only.
     *
     * @return null for vanilla's place, on top of the body
     */
    @Nullable
    default Vec3 dismountLocation(Entity mount, LivingEntity passenger) {
        return null;
    }

    /**
     * {@code Entity.interact}: a right click on the body, where getting on usually starts.
     *
     * @return null for vanilla's answer
     */
    @Nullable
    default InteractionResult interact(Entity mount, Player player, InteractionHand hand) {
        return null;
    }
}
