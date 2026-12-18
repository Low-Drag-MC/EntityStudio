package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses a host {@link Mob}'s vanilla AI while any mounted prefab asks for
 * {@link com.lowdragmc.entitystudio.runtime.entity.ESMountFlags#SUPPRESS_HOST_AI}.
 *
 * <p>Cancels {@code Mob.serverAiStep()} — where vanilla runs {@code sensing}, {@code targetSelector},
 * {@code goalSelector}, {@code navigation}, {@code customServerAiStep()} (including {@code Brain.tick()}),
 * {@code moveControl}, {@code lookControl} and {@code jumpControl} — without writing to vanilla's {@code NoAI} NBT
 * flag, so unmounting restores the mob's AI cleanly.
 *
 * <p>Stale movement inputs ({@code zza}/{@code xxa}/{@code yya}/{@code jumping}) and any active vanilla navigation
 * path are cleared on suppression so a mob whose movement is not driven by an EntityStudio mover does not keep
 * coasting on the last tick's vanilla input.
 *
 * <p>And keeps the sun off the undead under a model's roof.
 */
@Mixin(Mob.class)
public abstract class MobMixin {

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void entitystudio$suppressHostAi(CallbackInfo callback) {
        Mob self = (Mob) (Object) this;
        ESMounts mounts = self.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null || !mounts.suppressesHostAi()) {
            return;
        }
        self.setZza(0.0F);
        self.setXxa(0.0F);
        self.setYya(0.0F);
        self.setJumping(false);
        if (!self.getNavigation().isDone()) {
            self.getNavigation().stop();
        }
        callback.cancel();
    }

    /** No sun burns the undead under a model's roof ({@link WeatherRoofs}, doc 83 §13), as under a block's. */
    @WrapOperation(
            method = "isSunBurnTick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/Level;canSeeSky(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean entitystudio$notUnderARoof(Level level, BlockPos eyes, Operation<Boolean> original) {
        return original.call(level, eyes) && !WeatherRoofs.covers(level, eyes);
    }
}
