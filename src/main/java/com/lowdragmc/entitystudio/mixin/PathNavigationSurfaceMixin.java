package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.navigation.AmphibiousPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A walking creature on a buildable collider (doc 83 §17): it heads for a node as high as the surface it stands on
 * rather than the bottom of the empty cell under it, and a place on a surface is somewhere to go — what a wandering
 * creature picks its next place by ({@code GoalUtils.isNotStable}).
 */
@Mixin(PathNavigation.class)
public abstract class PathNavigationSurfaceMixin {

    @Shadow
    @Final
    protected Level level;

    @ModifyReturnValue(method = "getGroundY", at = @At("RETURN"))
    private double entitystudio$groundOnSurface(double ground, @Local(argsOnly = true) Vec3 at) {
        if (!BuildableSurfaces.anywhere()) {
            return ground;
        }
        double surface = BuildableSurfaces.navFloor(level, BlockPos.containing(at));
        return Double.isNaN(surface) ? ground : surface;
    }

    /** Also {@link AmphibiousPathNavigation}'s and a turtle's ({@code StableDestinationSurfaceMixin}). */
    @WrapOperation(
            method = "isStableDestination",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState entitystudio$standOnSurface(Level level, BlockPos pos, Operation<BlockState> original) {
        BlockState state = original.call(level, pos);
        return BuildableSurfaces.anywhere() ? BuildableSurfaces.navState(level, pos, state) : state;
    }
}
