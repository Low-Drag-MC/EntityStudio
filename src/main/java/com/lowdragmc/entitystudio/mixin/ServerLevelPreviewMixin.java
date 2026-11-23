package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.util.function.BiConsumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A scene's preview or edit level run for a sequence previewed in it (doc 69 §31, §33) runs for what the sequence
 * moves; the scene's blocks and sky stand as made: no scheduled block or fluid updates (water settling, a redstone
 * clock), no block events (a piston), no change of weather. Block entities and the time of day are held by
 * {@link SandboxLevel} itself.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelPreviewMixin {

    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"))
    private boolean entitystudio$noScheduledTicksForAPreview(
            LevelTicks<?> ticks, long gameTime, int max, BiConsumer<?, ?> ticker) {
        return !runsForAPreview();
    }

    @Inject(method = "runBlockEvents", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noBlockEventsForAPreview(CallbackInfo ci) {
        if (runsForAPreview()) {
            ci.cancel();
        }
    }

    @Inject(method = "advanceWeatherCycle", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noWeatherForAPreview(CallbackInfo ci) {
        if (runsForAPreview()) {
            ci.cancel();
        }
    }

    private boolean runsForAPreview() {
        return (Object) this instanceof SandboxLevel sandbox && sandbox.runsForPreview();
    }
}
