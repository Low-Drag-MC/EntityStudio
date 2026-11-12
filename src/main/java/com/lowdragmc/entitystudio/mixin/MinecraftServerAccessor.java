package com.lowdragmc.entitystudio.mixin;

import java.util.concurrent.Executor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What {@code createLevels} hands a new {@code ServerLevel}, for a simulation's sandbox (doc 63 §3). */
@Mixin(MinecraftServer.class)
public interface MinecraftServerAccessor {

    @Accessor("executor")
    Executor entitystudio$executor();

    @Accessor("storageSource")
    LevelStorageSource.LevelStorageAccess entitystudio$storageSource();
}
