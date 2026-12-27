package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The fewest riding answers a test body needs ({@link Rideable}): two riders side by side, the first one steering if a
 * player, as in a vanilla boat; getting off puts the rider two blocks east. Real ones — seats, exits, who drives — are
 * a mod's own.
 *
 * <p>Every answer is worked out from what every copy knows (the order of the passengers, the body's turn), so the
 * server and each client agree on who steers without anything sent.
 */
public final class SaddleComponent extends ESComponent implements Rideable {

    public static final String TYPE = "es_test:saddle";

    /** Degrees a rider leans to its side as it sits, for a test reading the rider's mover; 0 sits it upright. */
    public float lean;

    /** Whether the body stays in the level as the one player riding it leaves ({@link Rideable#savedWithPlayer}). */
    public boolean stays;

    /** Whether its riders stand ({@link Rideable#ridersSit}). */
    public boolean standing;

    /** How often each notice came, for a test that it did. */
    public int added, removed, turned;

    /** Registers the type, once per process: a prefab carrying it is read on every side. */
    public static void register() {
        ESComponents.register(ESComponentType.of(TYPE, SaddleComponent::new));
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Boolean canAddPassenger(Entity vehicle, Entity passenger) {
        return vehicle.getPassengers().size() < 2;
    }

    @Override
    public void passengerAdded(Entity vehicle, Entity passenger) {
        added++;
    }

    @Override
    public void passengerRemoved(Entity vehicle, Entity passenger) {
        removed++;
    }

    @Nullable
    @Override
    public LivingEntity controllingPassenger(Entity vehicle) {
        return vehicle.getFirstPassenger() instanceof Player player ? player : null;
    }

    @Override
    public boolean positionRider(Entity vehicle, Entity passenger, Entity.MoveFunction place) {
        Vector3f side = new Vector3f(vehicle.getPassengers().indexOf(passenger) == 0 ? -0.4f : 0.4f, 0f, 0f);
        MovementUtils.rotateYaw(side, vehicle.getYRot());
        place.accept(passenger, vehicle.getX() + side.x, vehicle.getY() + 0.5, vehicle.getZ() + side.z);
        if (passenger instanceof LivingEntity living) {
            living.setYBodyRot(vehicle.getYRot());
        }
        return true;
    }

    @Override
    public void passengerTurned(Entity vehicle, Entity passenger) {
        turned++;
    }

    @Override
    public Vec3 dismountLocation(Entity vehicle, LivingEntity passenger) {
        return vehicle.position().add(2, 0, 0);
    }

    @Override
    public boolean savedWithPlayer(Entity vehicle) {
        return !stays;
    }

    @Override
    public boolean ridersSit(Entity vehicle) {
        return !standing;
    }

    @Nullable
    @Override
    public Quaternionf riderRotation(Entity vehicle, Entity passenger) {
        return lean == 0f ? null : Orientation.toQuaternion(vehicle.getYRot(), 0f, lean, new Quaternionf());
    }
}
