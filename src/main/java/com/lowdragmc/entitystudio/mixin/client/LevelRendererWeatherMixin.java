package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The rain drawn and heard over a model's roof, not under it ({@link WeatherRoofs}, doc 83 §13). Vanilla draws each
 * column's rain down to its height map, splashes it on the block there and muffles it when the camera's column has
 * something over the camera; a roof is asked in each. A shader pack draws the rain through this same code.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererWeatherMixin {

    @WrapOperation(
            method = "renderSnowAndRain",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int entitystudio$drawnToTheRoof(
            Level level, Heightmap.Types type, int x, int z, Operation<Integer> original) {
        return WeatherRoofs.drawnTo(level, x, z, original.call(level, type, x, z));
    }

    /** Where a splash may land, and whether the camera's column has something over it. */
    @WrapOperation(
            method = "tickRain",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/LevelReader;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"),
            require = 2)
    private BlockPos entitystudio$overTheRoof(
            LevelReader reader, Heightmap.Types type, BlockPos pos, Operation<BlockPos> original) {
        BlockPos top = original.call(reader, type, pos);
        return reader instanceof Level level ? WeatherRoofs.raise(level, top) : top;
    }

    /**
     * No splash on or under a roof: a particle meets only blocks, so one on a roof falls through it into the dry under
     * it.
     */
    @WrapOperation(
            method = "tickRain",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void entitystudio$noSplashOnTheRoof(
            ClientLevel level,
            ParticleOptions particle,
            double x,
            double y,
            double z,
            double xSpeed,
            double ySpeed,
            double zSpeed,
            Operation<Void> original) {
        if (!(WeatherRoofs.roofAt(level, Mth.floor(x), Mth.floor(z)) > y)) {
            original.call(level, particle, x, y, z, xSpeed, ySpeed, zSpeed);
        }
    }
}
