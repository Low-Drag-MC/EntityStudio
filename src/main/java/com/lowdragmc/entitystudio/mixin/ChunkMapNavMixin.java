package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>Tells navigation when a chunk becomes accessible and when it stops being</b> (doc 50 §5.1, review).
 *
 * <h2>⚠️ Why not {@code ChunkEvent.Load} / {@code Unload}</h2>
 *
 * <p>A chunk a player walks away from drops to {@code INACCESSIBLE} long before it unloads: still in
 * memory, no event, and {@code getChunkNow} answers null for it. Built then, its section would be empty;
 * and when the player comes back it rises to {@code FULL} with no event either — the empty section would
 * stay. Every full-status change, both ways, goes through this one method of {@code ChunkMap}, on the
 * server thread.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapNavMixin {

    @Shadow
    @Final
    ServerLevel level;

    @Inject(method = "onFullChunkStatusChange", at = @At("HEAD"))
    private void entitystudio$noticeForNavigation(ChunkPos pos, FullChunkStatus status, CallbackInfo ci) {
        NavigationSystem.chunkStatusChanged(level, pos.x, pos.z, status.isOrAfter(FullChunkStatus.FULL));
    }
}
