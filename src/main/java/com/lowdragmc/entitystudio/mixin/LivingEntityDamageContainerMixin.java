package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Stack;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Every {@code hurt()} leaves the damage container stack as it found it (doc 41 §8.6).
 *
 * <p>NeoForge 21.1.219 pushes a {@link DamageContainer} at the top of {@code LivingEntity.hurt} and pops it on the way
 * out, except when {@code LivingIncomingDamageEvent} is cancelled: then {@code hurt} returns straight after the push.
 * Every refused hit leaves one container behind on the body for as long as it lives, and refusing hits is what
 * {@code Cancel Damage} does.
 *
 * <p>Around the whole method rather than in a last cancelled-event listener: a listener after that one could still
 * un-cancel, and a container popped under a running {@code hurt} is an {@code EmptyStackException} in the middle of
 * somebody's hit. Nested hurts each restore their own depth. A NeoForge bug; delete this when it is fixed there.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityDamageContainerMixin {

    @Shadow
    protected Stack<DamageContainer> damageContainers;

    @WrapMethod(method = "hurt")
    private boolean entitystudio$popWhatARefusedHitLeft(
            DamageSource source, float amount, Operation<Boolean> original) {
        int depth = damageContainers.size();
        try {
            return original.call(source, amount);
        } finally {
            while (damageContainers.size() > depth) {
                damageContainers.pop();
            }
        }
    }
}
