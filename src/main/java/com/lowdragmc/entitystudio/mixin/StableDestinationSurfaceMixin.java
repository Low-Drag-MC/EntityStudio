package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.navigation.AmphibiousPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A place on a buildable collider is somewhere to go to the navigations that ask for anything but air under it rather
 * than vanilla's solid block (doc 83 §17): an axolotl's, a frog's, a turtle's. Their own {@code isStableDestination},
 * which does not call {@code PathNavigation}'s ({@code PathNavigationSurfaceMixin}).
 */
@Mixin(
        value = AmphibiousPathNavigation.class,
        targets = "net.minecraft.world.entity.animal.Turtle$TurtlePathNavigation")
public abstract class StableDestinationSurfaceMixin {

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
