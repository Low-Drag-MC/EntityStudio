package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A projectile shot from a turned body (doc 43), and striking a buildable collider (doc 83). */
@Mixin(Projectile.class)
public abstract class ProjectileMixin {

    /**
     * It goes where a turned body looks. {@code shootFromRotation} (a bow, a trident, a snowball, an egg, an ender pearl)
     * works the direction out of the shooter's angles with its own trigonometry, the world's way up, and never asks the
     * entity which way it is looking. A turned body's angles are measured in its own frame, so from a wall every shot
     * went off at an angle to the crosshair. The direction here is the same arithmetic turned out of the body's frame; of
     * the shooter's own motion, vanilla's rule is kept about its up: none of it along its up while it stands on
     * something.
     */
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

    /**
     * What struck a buildable collider's face struck the surface (doc 83 §3.10): the bell, the target, the TNT standing in
     * the cell behind it — the room on the far side of a thin wall — is not hit.
     */
    @WrapOperation(
            method = "onHitBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/block/state/BlockState;onProjectileHit("
                                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;"
                                    + "Lnet/minecraft/world/phys/BlockHitResult;"
                                    + "Lnet/minecraft/world/entity/projectile/Projectile;)V"))
    private void entitystudio$notWhatIsBehindASurface(
            BlockState state,
            Level level,
            BlockState same,
            BlockHitResult hit,
            Projectile projectile,
            Operation<Void> original) {
        if (!(hit instanceof BuildableSurfaces.Struck)) {
            original.call(state, level, same, hit, projectile);
        }
    }
}
