package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * What our code needs of a {@code LivingEntity} that Minecraft keeps to itself:
 *
 * <ul>
 *   <li>the limb swing a driven body's mover steps itself, once it has moved the body — see
 *       {@code MovementComponent.strideVanillaLimbs}. Through the entity's own method, since a camel and a frog stride
 *       their own way;</li>
 *   <li>the blow its hurt cooldown compares the next one against ({@code lastHurt}), which an effect's damage puts back
 *       as it found it — see {@code EsDamage.dealPastCooldown}. Protected, and nothing public sets it: without it an
 *       effect's bite left a half-second window that ate the zombie's punch after it.</li>
 * </ul>
 */
@Mixin(LivingEntity.class)
public interface LivingEntityInvoker {

    @Invoker("updateWalkAnimation")
    void entitystudio$updateWalkAnimation(float distance);

    @Accessor("lastHurt")
    float entitystudio$lastHurt();

    @Accessor("lastHurt")
    void entitystudio$setLastHurt(float lastHurt);
}
