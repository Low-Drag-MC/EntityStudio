package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.SharedConstants;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An arrow (a spectral one, a trident) leaving a turned body (doc 43), and striking a buildable collider (doc 83).
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowMixin {

    @Shadow
    @Nullable
    private BlockState lastState;

    @Shadow
    protected int inGroundTime;

    /**
     * Its flight's look for blocks stops at a buildable collider's face as at a block's (doc 83 §3.10), so it sticks in
     * it rather than bouncing off the entity the surface is on and dropping as an item. An arrow flies by itself, not
     * through {@code ProjectileUtil.getHitResult}.
     */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)"
                                    + "Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult entitystudio$surfacesAsBlocks(
            Level level, ClipContext context, Operation<BlockHitResult> original) {
        BlockHitResult vanilla = original.call(level, context);
        return BuildableSurfaces.anywhere()
                ? BuildableSurfaces.struck((Entity) (Object) this, context.getFrom(), context.getTo(), vanilla)
                : vanilla;
    }

    /**
     * Nor is the surface's own collider hit: the look for entities runs up to the face, and meets the collider right
     * there, so the arrow would strike the entity the surface is on after all.
     */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;findHitEntity("
                                    + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)"
                                    + "Lnet/minecraft/world/phys/EntityHitResult;"))
    private EntityHitResult entitystudio$notTheSurfacesEntity(
            AbstractArrow self, Vec3 from, Vec3 to, Operation<EntityHitResult> original) {
        EntityHitResult hit = original.call(self, from, to);
        return BuildableSurfaces.metAsFace(self, hit) ? null : hit;
    }

    /**
     * Stuck in a surface, no block's state is what holds it. Kept as none: vanilla then asks every tick whether it falls
     * ({@link #entitystudio$heldByASurface}), and saves none, so a world loaded asks the same of it.
     */
    @Inject(method = "onHitBlock", at = @At("TAIL"))
    private void entitystudio$stuckInASurface(BlockHitResult result, CallbackInfo callback) {
        if (result instanceof BuildableSurfaces.Struck) {
            lastState = null;
        }
    }

    /**
     * One stuck in a surface falls when no surface holds it any more — moved, gone, no longer buildable — as one in a
     * block falls when the block goes. Not in its first second: a model loads after the arrows stuck in it.
     */
    @ModifyReturnValue(method = "shouldFall", at = @At("RETURN"))
    private boolean entitystudio$heldByASurface(boolean falls) {
        return falls
                && (lastState != null
                        || inGroundTime >= SharedConstants.TICKS_PER_SECOND
                                && !BuildableSurfaces.holds((Entity) (Object) this));
    }

    /**
     * It leaves a turned body from its eyes (doc 43): a tenth of a block along its down from them, where vanilla puts it
     * at the feet's x and z and the eyes' height above them the world's way up, which on a wall is at the wall.
     */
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
