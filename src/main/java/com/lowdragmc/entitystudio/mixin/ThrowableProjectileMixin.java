package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>A snowball, an egg or a pearl leaves a turned body from its eyes</b> (doc 43) — the same as
 * {@link AbstractArrowMixin}, for everything thrown.
 */
@Mixin(ThrowableProjectile.class)
public abstract class ThrowableProjectileMixin {

    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;"
            + "Lnet/minecraft/world/level/Level;)V", at = @At("TAIL"))
    private void entitystudio$fromATurnedBodysEyes(EntityType<? extends ThrowableProjectile> type,
                                                   LivingEntity shooter, Level level, CallbackInfo callback) {
        Vector3f up = IESEntity.of(shooter).esTurnedUp();
        if (up != null) {
            Vec3 eye = shooter.getEyePosition();
            ((ThrowableProjectile) (Object) this).setPos(eye.x - up.x * 0.1, eye.y - up.y * 0.1,
                    eye.z - up.z * 0.1);
        }
    }
}
