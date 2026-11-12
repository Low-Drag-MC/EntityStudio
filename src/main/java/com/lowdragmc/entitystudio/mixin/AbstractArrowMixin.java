package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>An arrow leaves a turned body from its eyes</b> (doc 43): a tenth of a block down its down from
 * them, where vanilla puts it at the feet's x and z and the eyes' height above them the world's way
 * up — on a wall, at the wall.
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowMixin {

    @Inject(
            method =
                    "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;"
                            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("TAIL"))
    private void entitystudio$fromATurnedBodysEyes(
            EntityType<? extends AbstractArrow> type,
            LivingEntity owner,
            Level level,
            ItemStack pickup,
            @Nullable ItemStack weapon,
            CallbackInfo callback) {
        Vector3f up = IESEntity.of(owner).esTurnedUp();
        if (up != null) {
            Vec3 eye = owner.getEyePosition();
            ((AbstractArrow) (Object) this).setPos(eye.x - up.x * 0.1, eye.y - up.y * 0.1, eye.z - up.z * 0.1);
        }
    }
}
