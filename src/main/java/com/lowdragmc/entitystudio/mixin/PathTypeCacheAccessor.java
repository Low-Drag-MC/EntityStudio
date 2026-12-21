package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * A server level's path types, kept until a block changes ({@code ServerLevel.sendBlockUpdated} invalidates one cell):
 * a buildable surface placed or taken away is no block change, so what was kept where it is or was is let go of (doc
 * 83 §17).
 */
@Mixin(PathTypeCache.class)
public interface PathTypeCacheAccessor {

    @Accessor("positions")
    long[] entitystudio$positions();

    @Accessor("pathTypes")
    PathType[] entitystudio$pathTypes();
}
