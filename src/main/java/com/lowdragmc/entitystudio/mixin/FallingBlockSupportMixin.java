package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sand, gravel, an anvil, suspicious sand on a buildable collider (doc 83): vanilla asks whether the cell under them is
 * free by its block alone ({@code FallingBlock.isFree}), and inside a model it is air, so they fell at once and landed
 * on the model as items. The top of a surface is as a block's here; when it goes, the neighbour update after the grace
 * lets them fall. The falling dust under them is the same question.
 */
@Mixin({FallingBlock.class, BrushableBlock.class})
public abstract class FallingBlockSupportMixin {

    private static final String IS_FREE =
            "Lnet/minecraft/world/level/block/FallingBlock;isFree(Lnet/minecraft/world/level/block/state/BlockState;)Z";

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = IS_FREE))
    private boolean entitystudio$staysOnASurface(
            BlockState below,
            Operation<Boolean> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos) {
        return original.call(below) && !(BuildableSurfaces.anywhere() && BuildableSurfaces.floors(level, pos, below));
    }

    @WrapOperation(method = "animateTick", at = @At(value = "INVOKE", target = IS_FREE))
    private boolean entitystudio$noDustUnderASurface(
            BlockState below,
            Operation<Boolean> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos) {
        return original.call(below) && !(BuildableSurfaces.anywhere() && BuildableSurfaces.floors(level, pos, below));
    }
}
