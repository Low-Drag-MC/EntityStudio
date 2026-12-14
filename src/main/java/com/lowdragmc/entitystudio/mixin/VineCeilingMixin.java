package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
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
 * block above rather than its underside — the same for a full block, not for a surface: one on that cell's top is
 * none of the vine's, and its underside is the face that holds it. So the blocks alone answer vanilla's question, and
 * the underside is asked after.
 */
@Mixin(VineBlock.class)
public abstract class VineCeilingMixin {

    @WrapOperation(
            method = "getUpdatedState",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/VineBlock;isAcceptableNeighbour(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
                            ordinal = 0))
    private boolean entitystudio$underASurface(
            BlockGetter getter, BlockPos above, Direction attached, Operation<Boolean> original) {
        Object held = BuildableSurfaces.holdVanilla(getter);
        boolean hangs;
        try {
            hangs = original.call(getter, above, attached);
        } finally {
            BuildableSurfaces.releaseVanilla(held);
        }
        return hangs
                || held != null
                        && BuildableSurfaces.supports(
                                (Level) getter, above, Direction.DOWN, SupportType.FULL, getter.getBlockState(above));
    }
}
