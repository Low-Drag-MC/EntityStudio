package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A walking creature sent to a place over a buildable collider goes to the surface (doc 83 §17). Vanilla moves the
 * place down its column through air to the first block and up out of solid ones; a surface's solid cells stop it as a
 * block would, where it went on to the terrain under the model.
 */
@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationSurfaceMixin {

    @WrapOperation(
            method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/chunk/LevelChunk;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState entitystudio$surfaceInTheColumn(LevelChunk chunk, BlockPos pos, Operation<BlockState> original) {
        BlockState state = original.call(chunk, pos);
        return BuildableSurfaces.anywhere() ? BuildableSurfaces.navState(chunk.getLevel(), pos, state) : state;
    }
}
