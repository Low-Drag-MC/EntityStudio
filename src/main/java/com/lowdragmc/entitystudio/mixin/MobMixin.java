package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import net.minecraft.world.entity.Mob;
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
}
