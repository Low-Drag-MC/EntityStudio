package com.lowdragmc.entitystudio.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerLevel.class)
public interface ServerLevelEntitiesAccessor {

    @Accessor("entityManager")
    PersistentEntitySectionManager<Entity> entitystudio$entityManager();
}
