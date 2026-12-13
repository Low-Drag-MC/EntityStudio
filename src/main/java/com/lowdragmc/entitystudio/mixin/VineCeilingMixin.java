package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.VineBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A vine hanging from a buildable collider's underside (doc 83). Whether it still hangs there asks the top face of the
 * block above rather than its underside — the same for a full block, not for a surface, whose underside is the face
 * that holds it ({@code MultifaceAttachMixin} answers the face asked) — so the underside is asked here.
 */
@Mixin(VineBlock.class)
public abstract class VineCeilingMixin {

    @ModifyExpressionValue(
            method = "getUpdatedState",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/VineBlock;isAcceptableNeighbour(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
                            ordinal = 0))
    private boolean entitystudio$underASurface(
            boolean hangs, @Local(argsOnly = true) BlockGetter getter, @Local(argsOnly = true) BlockPos pos) {
        if (hangs || !BuildableSurfaces.anywhere() || !(getter instanceof Level level)) {
            return hangs;
        }
        BlockPos above = pos.above();
        return BuildableSurfaces.supports(level, above, Direction.DOWN, SupportType.FULL, level.getBlockState(above));
    }
}
