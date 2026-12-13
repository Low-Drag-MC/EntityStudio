package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A snow layer on a buildable collider (doc 83). It asks for a full top by the shape of the block below rather than
 * whether that top is sturdy, so it is asked here as a whole face, as the rest are ({@code BlockStateSurfaceMixin}).
 */
@Mixin(SnowLayerBlock.class)
public abstract class SnowLayerSupportMixin {

    @ModifyReturnValue(method = "canSurvive", at = @At("RETURN"))
    private boolean entitystudio$onSurface(
            boolean survives, @Local(argsOnly = true) LevelReader reader, @Local(argsOnly = true) BlockPos pos) {
        if (survives || !BuildableSurfaces.anywhere() || !(reader instanceof Level level)) {
            return survives;
        }
        BlockPos below = pos.below();
        BlockState under = level.getBlockState(below);
        return !under.is(BlockTags.SNOW_LAYER_CANNOT_SURVIVE_ON)
                && BuildableSurfaces.supports(level, below, Direction.UP, SupportType.FULL, under);
    }
}
