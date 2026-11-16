package com.lowdragmc.entitystudio.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Whether the dispatcher is drawing into the level: false exactly while something draws an entity into a screen (the
 * inventory doll sets it off around its draw). How the first-person body tells the level's pass from a doll of the
 * same player (doc 67 §6.3).
 */
@Mixin(EntityRenderDispatcher.class)
public interface EntityRenderDispatcherAccessor {

    @Accessor("shouldRenderShadow")
    boolean entitystudio$shouldRenderShadow();
}
