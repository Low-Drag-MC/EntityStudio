package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A model's roof to the weather that falls on a column ({@link WeatherRoofs}, doc 83 §13): snow settles and water
 * freezes over it, not under it, and lightning strikes it rather than the ground under it. A lightning rod or a body
 * under it is not what the strike looks for, as under a block's roof: found, the strike under the roof would be called
 * off, and with it every strike that rod is the nearest to.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelWeatherMixin {

    @ModifyExpressionValue(
            method = {"tickPrecipitation", "findLightningTargetAround"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"),
            require = 2)
    private BlockPos entitystudio$overTheRoof(BlockPos top) {
        return WeatherRoofs.raise((ServerLevel) (Object) this, top);
    }

    /** {@code findLightningRod}'s test that a rod is the top of its column. */
    @ModifyExpressionValue(
            method = "lambda$findLightningRod$5",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int entitystudio$rodUnderARoof(int height, @Local(argsOnly = true) BlockPos rod) {
        return Math.max(height, WeatherRoofs.above((ServerLevel) (Object) this, rod.getX(), rod.getZ()));
    }

    /** {@code findLightningTargetAround}'s test that a body is out under the sky. */
    @ModifyExpressionValue(
            method = "lambda$findLightningTargetAround$7",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;canSeeSky(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean entitystudio$bodyUnderARoof(boolean seen, @Local(argsOnly = true) LivingEntity body) {
        return seen && !WeatherRoofs.covers((ServerLevel) (Object) this, body.blockPosition());
    }
}
