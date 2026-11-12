package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>A projectile shot from a turned body's rotation goes where it looks</b> (doc 43).
 *
 * <p>{@code shootFromRotation} — a bow, a trident, a snowball, an egg, an ender pearl — works the
 * direction out of the shooter's angles with its own trigonometry, the world's way up, and never asks
 * the entity which way it is looking. A turned body's angles are measured in its own frame, so from
 * a wall every shot went off at an angle to where the crosshair pointed. The direction is the same
 * arithmetic turned out of the body's frame; and of the shooter's own motion, what is carried is
 * vanilla's rule about its up — none of it along its up while it stands on something.
 */
@Mixin(Projectile.class)
public abstract class ProjectileMixin {

    @Inject(method = "shootFromRotation", at = @At("HEAD"), cancellable = true)
    private void entitystudio$shotWhereATurnedBodyLooks(
            Entity shooter, float x, float y, float z, float velocity, float inaccuracy, CallbackInfo callback) {
        Vector3f up = IESEntity.of(shooter).esTurnedUp();
        if (up == null) {
            return;
        }
        Projectile self = (Projectile) (Object) this;
        Vector3f direction = MovementUtils.localToWorld(
                up,
                new Vector3f(
                        -Mth.sin(y * Mth.DEG_TO_RAD) * Mth.cos(x * Mth.DEG_TO_RAD),
                        -Mth.sin((x + z) * Mth.DEG_TO_RAD),
                        Mth.cos(y * Mth.DEG_TO_RAD) * Mth.cos(x * Mth.DEG_TO_RAD)));
        self.shoot(direction.x, direction.y, direction.z, velocity, inaccuracy);
        Vec3 known = shooter.getKnownMovement();
        Vector3f carried =
                MovementUtils.worldToLocal(up, new Vector3f((float) known.x, (float) known.y, (float) known.z));
        if (shooter.onGround()) {
            carried.y = 0f;
        }
        MovementUtils.localToWorld(up, carried);
        self.setDeltaMovement(self.getDeltaMovement().add(carried.x, carried.y, carried.z));
        callback.cancel();
    }
}
