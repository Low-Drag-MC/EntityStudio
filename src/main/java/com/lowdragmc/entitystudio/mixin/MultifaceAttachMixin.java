package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vines, glow lichen and sculk veins on a buildable collider (doc 83): what they cling to, grow along and spread over is
 * a full face by the neighbour's shape, asked in this one place, so a surface is asked as a whole face here.
 */
@Mixin(MultifaceBlock.class)
public abstract class MultifaceAttachMixin {

    @ModifyReturnValue(method = "canAttachTo", at = @At("RETURN"))
    private static boolean entitystudio$onSurface(
            boolean attaches,
            @Local(argsOnly = true) BlockGetter getter,
            @Local(argsOnly = true) Direction direction,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) BlockState state) {
        if (attaches || !BuildableSurfaces.anywhere() || !(getter instanceof Level level)) {
            return attaches;
        }
        return BuildableSurfaces.supports(level, pos, direction.getOpposite(), SupportType.FULL, state);
    }
}
