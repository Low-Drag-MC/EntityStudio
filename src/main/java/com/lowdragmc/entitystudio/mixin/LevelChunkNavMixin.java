package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * <b>Tells navigation every block that changed in a loaded chunk</b> (doc 50 §4.3 ①).
 *
 * <h2>⚠️ Why here and not on {@code ServerLevel.sendBlockUpdated}</h2>
 *
 * <p>Vanilla's own path cache is invalidated from {@code sendBlockUpdated}, and that misses real
 * changes: it is only called for a set with flag 2 and only in a chunk at least BLOCK_TICKING — a piston
 * moving a block (flags 68), a structure placing its blocks (20), a chunk not yet ticking all change
 * the world without it. Every one of them comes through here, at the one line where the section's
 * storage changes, with the state that was there and the state that is there now.
 *
 * <p>{@code @WrapOperation} so the original call runs untouched and its answer is passed on as it
 * was; this only looks at it.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkNavMixin {

    @Shadow
    @Final
    Level level;

    @WrapOperation(
            method = "setBlockState",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState entitystudio$noticeForNavigation(
            LevelChunkSection section,
            int x,
            int y,
            int z,
            BlockState state,
            Operation<BlockState> original,
            @Local(argsOnly = true) BlockPos pos) {
        BlockState previous = original.call(section, x, y, z, state);
        if (previous != state && !level.isClientSide) {
            NavigationSystem.blockChanged(level, pos, previous, state);
        }
        return previous;
    }
}
