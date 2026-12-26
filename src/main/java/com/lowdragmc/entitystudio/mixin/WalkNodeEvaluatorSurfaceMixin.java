package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A buildable collider is ground to vanilla's path finding (doc 83 §17): the cells it makes solid are blocked, and a
 * creature on one stands as high as the surface. Without it a model's floor was air to vanilla, which looked for ground
 * under it — a path to the terrain below that the creature, standing on the collider, circled over.
 *
 * <p>Every walking, amphibious and flying evaluator asks a cell's type here, through the server level's path type
 * cache ({@code PathTypeCache}, let go of when a surface changes) or not; and the floor under a cell here.
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorSurfaceMixin {

    /** The whole method, not its returns: another mod may answer early from the state alone (Lithium's cached types). */
    @WrapMethod(
            method = "getPathTypeFromState(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)"
                    + "Lnet/minecraft/world/level/pathfinder/PathType;")
    private static PathType entitystudio$surfaceIsSolid(
            BlockGetter getter, BlockPos pos, Operation<PathType> original) {
        PathType type = original.call(getter, pos);
        if (type == PathType.BLOCKED || !BuildableSurfaces.anywhere()) {
            return type;
        }
        Level level = BuildableSurfaces.levelOf(getter);
        if (level == null || Double.isNaN(BuildableSurfaces.navTop(level, pos.getX(), pos.getY(), pos.getZ()))) {
            return type;
        }
        return getter.getBlockState(pos).getCollisionShape(getter, pos).isEmpty() ? PathType.BLOCKED : type;
    }

    @ModifyReturnValue(
            method = "getFloorLevel(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)D",
            at = @At("RETURN"))
    private static double entitystudio$floorOnSurface(
            double floor, @Local(argsOnly = true) BlockGetter getter, @Local(argsOnly = true) BlockPos pos) {
        // vanilla's floor is the bottom of the cell only when the one under it holds nothing to stand on
        if (floor != pos.getY() - 1 || !BuildableSurfaces.anywhere()) {
            return floor;
        }
        Level level = BuildableSurfaces.levelOf(getter);
        double surface = level == null ? Double.NaN : BuildableSurfaces.navFloor(level, pos);
        return Double.isNaN(surface) ? floor : surface;
    }

    /** A creature off the ground starts from the first solid cell under it, a surface's as a block's. */
    @WrapOperation(
            method = "getStart",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/pathfinder/PathfindingContext;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                            ordinal = 2))
    private BlockState entitystudio$surfaceUnderTheAirborne(
            PathfindingContext context, BlockPos pos, Operation<BlockState> original) {
        BlockState state = original.call(context, pos);
        if (!BuildableSurfaces.anywhere()) {
            return state;
        }
        Level level = BuildableSurfaces.levelOf(context.level());
        return level == null ? state : BuildableSurfaces.navState(level, pos, state);
    }
}
