package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A copy of the world reads a chunk it has none of its own of from the world's save (doc 63 §6) — through the world's
 * own read, so it is upgraded as that dimension's (an old overworld chunk is extended down to -64 only as one) and
 * sees what the world queued to write and has not written yet.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapSandboxMixin {

    @Shadow
    @Final
    ServerLevel level;

    @WrapOperation(
            method = "readChunk",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ChunkMap;read(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Optional<CompoundTag>> entitystudio$orTheWorlds(
            ChunkMap self, ChunkPos pos, Operation<CompletableFuture<Optional<CompoundTag>>> original) {
        CompletableFuture<Optional<CompoundTag>> own = original.call(self, pos);
        if (!(level instanceof SandboxLevel sandbox) || sandbox.source() == null) {
            return own;
        }
        ChunkMap world = sandbox.source().getChunkSource().chunkMap;
        return own.thenCompose(tag -> tag.isPresent()
                ? CompletableFuture.completedFuture(tag)
                : ((ChunkMapAccessor) world).entitystudio$readChunk(pos));
    }
}
