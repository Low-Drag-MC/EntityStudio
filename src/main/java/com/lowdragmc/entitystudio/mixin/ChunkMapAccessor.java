package com.lowdragmc.entitystudio.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {

    /** A chunk's saved data, upgraded as this map's dimension — what loading it reads. */
    @Invoker("readChunk")
    CompletableFuture<Optional<CompoundTag>> entitystudio$readChunk(ChunkPos pos);

    @Invoker("getChunks")
    Iterable<ChunkHolder> entitystudio$chunks();

    /** Holders out of the chunk map and not yet unloaded — still holding what was not saved. */
    @Accessor("pendingUnloads")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> entitystudio$pendingUnloads();

    /** Writes the chunk to the storage's queue if it changed since it was last written. */
    @Invoker("save")
    boolean entitystudio$save(ChunkAccess chunk);
}
