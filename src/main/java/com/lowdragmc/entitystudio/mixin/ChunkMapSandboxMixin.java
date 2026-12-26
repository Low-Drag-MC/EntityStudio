package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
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

    /** The whole method, not the storage's read in it: the method may be another mod's own (C2ME's). */
    @WrapMethod(method = "readChunk")
    private CompletableFuture<Optional<CompoundTag>> entitystudio$orTheWorlds(
            ChunkPos pos, Operation<CompletableFuture<Optional<CompoundTag>>> original) {
        CompletableFuture<Optional<CompoundTag>> own = original.call(pos);
        if (!(level instanceof SandboxLevel sandbox) || sandbox.source() == null) {
            return own;
        }
        ChunkMap world = sandbox.source().getChunkSource().chunkMap;
        return own.thenCompose(tag -> tag.isPresent()
                ? CompletableFuture.completedFuture(tag)
                : ((ChunkMapAccessor) world).entitystudio$readChunk(pos));
    }
}
