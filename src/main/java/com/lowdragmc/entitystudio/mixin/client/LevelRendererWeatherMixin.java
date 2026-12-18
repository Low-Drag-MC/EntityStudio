package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.render.RoofSplashes;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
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
     * A splash in a column under a roof goes on the roof at its own point, as rain: vanilla's is in the cell under the
     * roof's, on whatever block is there. A point past the roof's edge, or whose roof is under a block, has no splash:
     * vanilla's would hang in the air there, and the ray goes through blocks. Its drop is handed the roof's face there
     * ({@link RoofSplashes}), to land back on.
     */
    @WrapOperation(
            method = "tickRain",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void entitystudio$splashOnTheRoof(
            ClientLevel level,
            ParticleOptions particle,
            double x,
            double y,
            double z,
            double xSpeed,
            double ySpeed,
            double zSpeed,
            Operation<Void> original) {
        int blockX = Mth.floor(x);
        int blockZ = Mth.floor(z);
        if (!(WeatherRoofs.roofAt(level, blockX, blockZ) > y)) {
            original.call(level, particle, x, y, z, xSpeed, ySpeed, zSpeed);
            return;
        }
        Vector3f normal = entitystudio$normal;
        double roof = WeatherRoofs.surfaceAt(level, x, z, normal);
        if (!(roof > Double.NEGATIVE_INFINITY) || roof < entitystudio$groundAt(level, x, z, blockX, blockZ)) {
            return;
        }
        RoofSplashes.handing(x, roof, z, normal);
        try {
            original.call(level, ParticleTypes.RAIN, x, roof, z, xSpeed, ySpeed, zSpeed);
        } finally {
            RoofSplashes.handed();
        }
    }

    @Unique
    private static final Vector3f entitystudio$normal = new Vector3f();

    @Unique
    private static final BlockPos.MutableBlockPos entitystudio$top = new BlockPos.MutableBlockPos();

    /** The top of the highest block at a point, as vanilla's splash finds it: a slab's half, not the cell over it. */
    @Unique
    private static double entitystudio$groundAt(ClientLevel level, double x, double z, int blockX, int blockZ) {
        int over = level.getHeight(Heightmap.Types.MOTION_BLOCKING, blockX, blockZ);
        BlockPos at = entitystudio$top.set(blockX, over - 1, blockZ);
        double shape =
                level.getBlockState(at).getCollisionShape(level, at).max(Direction.Axis.Y, x - blockX, z - blockZ);
        return over - 1 + Math.max(shape, level.getFluidState(at).getHeight(level, at));
    }
}
