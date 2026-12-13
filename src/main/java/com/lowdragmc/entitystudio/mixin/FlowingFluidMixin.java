package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Water and lava on a buildable collider (doc 83). Every way a fluid moves between two cells — down, to the sides, from
 * a neighbour or from above — asks whether the faces between them let it through, and only by the blocks' shapes: on
 * top of what vanilla's answer caches, so the cache keeps holding only the blocks'. And water between two sources
 * becomes one on a surface as on a solid block, which it asks of the block's state alone.
 */
@Mixin(FlowingFluid.class)
public abstract class FlowingFluidMixin {

    @ModifyReturnValue(method = "canPassThroughWall", at = @At("RETURN"))
    private boolean entitystudio$notThroughSurfaces(
            boolean passes,
            @Local(argsOnly = true) Direction direction,
            @Local(argsOnly = true) BlockGetter getter,
            @Local(argsOnly = true, ordinal = 0) BlockPos from,
            @Local(argsOnly = true, ordinal = 0) BlockState fromState,
            @Local(argsOnly = true, ordinal = 1) BlockPos to,
            @Local(argsOnly = true, ordinal = 1) BlockState toState) {
        return passes
                && !(BuildableSurfaces.anywhere()
                        && getter instanceof Level level
                        && BuildableSurfaces.stopsFlow(level, direction, from, fromState, to, toState));
    }

    @WrapOperation(
            method = "getNewLiquid",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isSolid()Z"))
    private boolean entitystudio$sourceOnASurface(
            BlockState below,
            Operation<Boolean> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos) {
        return original.call(below)
                || BuildableSurfaces.anywhere() && BuildableSurfaces.floorsSource(level, pos, below);
    }
}
