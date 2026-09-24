package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The limb swing a driven body's mover steps itself, once it has moved the body — see
 * {@code MovementComponent.strideVanillaLimbs}. Through the entity's own method, since a camel and a
 * frog stride their own way.
 */
@Mixin(LivingEntity.class)
public interface LivingEntityInvoker {

    @Invoker("updateWalkAnimation")
    void entitystudio$updateWalkAnimation(float distance);
}
