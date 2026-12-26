package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityTicker;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * An entity's trees tick though another mod leaves its tick out ({@link ESEntityTicker#tickLeftOut}). Round the whole
 * method, so whatever ends it early ends inside.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {

    @WrapMethod(method = "tickNonPassenger")
    private void entitystudio$treesTickAllTheSame(Entity entity, Operation<Void> original) {
        IESEntity studio = IESEntity.of(entity);
        studio.esSetTickReached(false);
        int count = entity.tickCount;
        original.call(entity);
        if (!studio.esTickReached()) {
            ESEntityTicker.tickLeftOut(entity, entity.tickCount == count);
        }
    }
}
