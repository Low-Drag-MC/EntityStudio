package com.lowdragmc.entitystudio.mixin;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The level a path search's copy of blocks is of. Vanilla's path finding asks its blocks through the region, and a
 * buildable surface is the level's (doc 83 §17).
 */
@Mixin(PathNavigationRegion.class)
public interface PathNavigationRegionAccessor {

    @Accessor("level")
    Level entitystudio$level();
}
