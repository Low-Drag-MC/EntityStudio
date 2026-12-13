package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A buildable collider's face holds what a block's would (doc 83). {@code isFaceSturdy} is what every block standing
 * on or hanging from another asks — a torch, a ladder, a button, a lantern, a door, a rail, redstone, a painting — so
 * answering it for the empty cell behind a surface is all of them at once.
 *
 * <p>Except spawning, whose default rule is a sturdy top: a creature would spawn on a surface below the height map and
 * nowhere above it, so on none.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateSurfaceMixin {

    /** Vanilla's no only: a face it holds is held, and the hot path costs one read with no surface anywhere. */
    @ModifyReturnValue(
            method = "isFaceSturdy(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/SupportType;)Z",
            at = @At("RETURN"))
    private boolean entitystudio$heldBySurface(
            boolean sturdy,
            @Local(argsOnly = true) BlockGetter getter,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Direction face,
            @Local(argsOnly = true) SupportType type) {
        return sturdy
                || BuildableSurfaces.anywhere()
                        && getter instanceof Level level
                        && BuildableSurfaces.supports(level, pos, face, type, (BlockState) (Object) this);
    }

    @WrapMethod(method = "isValidSpawn")
    private boolean entitystudio$noSpawnOnSurfaces(
            BlockGetter getter, BlockPos pos, EntityType<?> type, Operation<Boolean> original) {
        Object held = BuildableSurfaces.holdSpawning(getter);
        try {
            return original.call(getter, pos, type);
        } finally {
            BuildableSurfaces.releaseSpawning(held);
        }
    }
}
