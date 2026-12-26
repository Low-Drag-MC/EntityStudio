package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A copy of the world reads the entities of a chunk it has none of its own of from the world's save (doc 63 §6).
 *
 * <p>Nothing has to mark a chunk whose copies were all killed: {@code storeEntities} then deletes the copy's record and
 * remembers the chunk as empty for as long as the storage lives — which is as long as the sandbox does.
 */
@Mixin(EntityStorage.class)
public abstract class EntityStorageSandboxMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @WrapOperation(
            method = "loadEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/chunk/storage/SimpleRegionStorage;read(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Optional<CompoundTag>> entitystudio$orTheWorlds(
            SimpleRegionStorage own, ChunkPos pos, Operation<CompletableFuture<Optional<CompoundTag>>> original) {
        CompletableFuture<Optional<CompoundTag>> mine = original.call(own, pos);
        if (!(level instanceof SandboxLevel sandbox)
                || sandbox.source() == null
                || !(((PersistentEntitySectionManagerAccessor)
                                        ((ServerLevelEntitiesAccessor) sandbox.source()).entitystudio$entityManager())
                                .entitystudio$permanentStorage()
                        instanceof EntityStorage world)) {
            return mine;
        }
        SimpleRegionStorage regions = ((EntityStorageAccessor) world).entitystudio$regions();
        return mine.thenCompose(tag -> tag.isPresent() ? CompletableFuture.completedFuture(tag) : regions.read(pos));
    }

    /**
     * A closing level flushes until its entity chunks have loaded, and runs no other task of its own meanwhile. Another
     * mod may finish a load as one of those (C2ME does), and the server would wait for it for good. Only while its
     * chunks' storage is open: one of them reading a closed one waits for good too.
     */
    @Inject(method = "flush", at = @At("TAIL"))
    private void entitystudio$runTheSandboxsTasks(boolean synchronize, CallbackInfo ci) {
        if (level instanceof SandboxLevel sandbox && !sandbox.isStorageClosing()) {
            while (level.getChunkSource().pollTask()) {}
        }
    }
}
