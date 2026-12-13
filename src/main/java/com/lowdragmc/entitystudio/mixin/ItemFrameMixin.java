package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.SupportType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An item frame on a buildable collider (doc 83). It asks whether the block behind it is solid ({@code isSolid}),
 * which knows no place, where a painting asks for a sturdy middle first: asked here as the painting does.
 */
@Mixin(ItemFrame.class)
public abstract class ItemFrameMixin {

    @ModifyExpressionValue(
            method = "survives",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isSolid()Z"))
    private boolean entitystudio$onSurface(boolean solid) {
        if (solid || !BuildableSurfaces.anywhere()) {
            return solid;
        }
        ItemFrame frame = (ItemFrame) (Object) this;
        Direction facing = frame.getDirection();
        BlockPos behind = frame.getPos().relative(facing.getOpposite());
        return BuildableSurfaces.supports(
                frame.level(), behind, facing, SupportType.CENTER, frame.level().getBlockState(behind));
    }
}
