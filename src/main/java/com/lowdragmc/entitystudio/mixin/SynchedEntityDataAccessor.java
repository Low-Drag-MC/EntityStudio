package com.lowdragmc.entitystudio.mixin;

import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * All of an entity's synched values. Minecraft hands out those that differ from its defaults, for a client that has just
 * made the entity, and those that changed since it last sent them; a stand-in for a body it does not send
 * ({@code FarBodies}) is told of a value that went back to its default as well, and clearing what changed would take it
 * from the players Minecraft does send it to.
 */
@Mixin(SynchedEntityData.class)
public interface SynchedEntityDataAccessor {

    @Accessor("itemsById")
    SynchedEntityData.DataItem<?>[] entitystudio$items();
}
