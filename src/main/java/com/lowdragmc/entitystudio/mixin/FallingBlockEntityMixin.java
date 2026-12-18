package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A falling block that lands on a buildable collider becomes a block there, as on a block (doc 83). The collider stops
 * it; landed, vanilla asks whether the cell under it is free by its block alone, the model's air inside, and turned it
 * into an item.
 */
@Mixin(FallingBlockEntity.class)
public abstract class FallingBlockEntityMixin {

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/FallingBlock;isFree(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean entitystudio$landsOnASurface(BlockState below, Operation<Boolean> original, @Local BlockPos pos) {
        return original.call(below)
                && !(BuildableSurfaces.anywhere()
                        && BuildableSurfaces.floors(((FallingBlockEntity) (Object) this).level(), pos, below));
    }
}
