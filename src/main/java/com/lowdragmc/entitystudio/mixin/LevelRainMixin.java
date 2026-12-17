package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * No rain under a model's roof ({@link WeatherRoofs}, doc 83 §13): everything vanilla asks "is it raining on this" — a
 * body wet, a fire put out, farmland watered, an enderman hurt — asks this.
 */
@Mixin(Level.class)
public abstract class LevelRainMixin {

    @ModifyExpressionValue(
            method = "isRainingAt",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos entitystudio$overTheRoof(BlockPos top) {
        return WeatherRoofs.raise((Level) (Object) this, top);
    }
}
