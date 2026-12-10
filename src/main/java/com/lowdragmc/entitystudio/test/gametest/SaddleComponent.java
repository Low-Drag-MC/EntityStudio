package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.riding.MountRules;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The fewest riding rules a test body needs ({@link MountRules}): two riders side by side, the first one steering if a
 * player, as in a vanilla boat; a right click gets on; getting off puts the rider two blocks east. Real rules — seats,
 * exits, who drives — are a mod's own.
 *
 * <p>Every answer is worked out from what every copy knows (the order of the passengers, the body's turn), so the
 * server and each client agree on who steers without anything sent.
 */
public final class SaddleComponent extends ESComponent implements MountRules {

    public static final String TYPE = "es_test:saddle";

    /** Degrees a rider leans to its side as it sits, for a test reading the rider's mover; 0 sits it upright. */
    public float lean;

    /** How often each rule was asked, for a test that it was. */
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
    public Boolean canAddPassenger(Entity mount, Entity passenger) {
        return mount.getPassengers().size() < 2;
    }

    @Override
    public void passengerAdded(Entity mount, Entity passenger) {
        added++;
    }

    @Override
    public void passengerRemoved(Entity mount, Entity passenger) {
        removed++;
    }

    @Nullable
    @Override
    public LivingEntity controllingPassenger(Entity mount) {
        return mount.getFirstPassenger() instanceof Player player ? player : null;
    }

    @Override
    public boolean positionRider(Entity mount, Entity passenger, Entity.MoveFunction place) {
        Vector3f side = new Vector3f(mount.getPassengers().indexOf(passenger) == 0 ? -0.4f : 0.4f, 0f, 0f);
        MovementUtils.rotateYaw(side, mount.getYRot());
        place.accept(passenger, mount.getX() + side.x, mount.getY() + 0.5, mount.getZ() + side.z);
        if (passenger instanceof LivingEntity living) {
            living.setYBodyRot(mount.getYRot());
        }
        return true;
    }

    @Nullable
    @Override
    public Quaternionf riderRotation(Entity mount, Entity passenger) {
        return lean == 0f ? null : Orientation.toQuaternion(mount.getYRot(), 0f, lean, new Quaternionf());
    }

    @Override
    public void passengerTurned(Entity mount, Entity passenger) {
        turned++;
    }

    @Override
    public Vec3 dismountLocation(Entity mount, LivingEntity passenger) {
        return mount.position().add(2, 0, 0);
    }

    @Nullable
    @Override
    public InteractionResult interact(Entity mount, Player player, InteractionHand hand) {
        if (player.isSecondaryUseActive()) {
            return null;
        }
        if (mount.level().isClientSide) {
            return canAddPassenger(mount, player) ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        return player.startRiding(mount) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }
}
