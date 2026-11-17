package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A scene's edit level hears every block of it that changes (doc 65 §10.5): its history and its "terrain changed" are
 * what was built there.
 *
 * <p>At {@code LevelChunk.setBlockState}, not {@code Level.setBlock}: building mods that write many blocks at once go
 * to the chunk themselves, and what {@code Level.setBlock} never sees would close a scene unsaved without asking. At
 * the head, before the section and the block entity change, so the block as it was can still be read.
 *
 * <p>{@code postProcessGeneration} bracketed: a chunk becoming ticking settles the shapes and fluids its generation
 * marked, through {@code Level.setBlock} — the level still being made, not edited.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkSandboxMixin {

    @Shadow
    @Final
    Level level;

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void entitystudio$noticeForSandbox(
            BlockPos pos, BlockState state, boolean isMoving, CallbackInfoReturnable<BlockState> cir) {
        if (level instanceof SandboxLevel sandbox) {
            sandbox.blockChanging((LevelChunk) (Object) this, pos, state);
        }
    }

    @WrapMethod(method = "postProcessGeneration")
    private void entitystudio$finishingGeneration(Operation<Void> original) {
        if (!(level instanceof SandboxLevel sandbox)) {
            original.call();
            return;
        }
        sandbox.finishingGeneration(true);
        try {
            original.call();
        } finally {
            sandbox.finishingGeneration(false);
        }
    }
}
