package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.far.FarBodies;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A body Minecraft stops sending is told of from afar in the packet that removes it from the client ({@link FarBodies}):
 * in one after it, as NeoForge's event would have it, the client may draw a frame between the two with nothing of it.
 */
@Mixin(ServerEntity.class)
public abstract class ServerEntityMixin {

    @Shadow
    @Final
    private Entity entity;

    @WrapOperation(
            method = "removePairing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void entitystudio$seenFromAfarFromHereOn(
            ServerGamePacketListenerImpl connection, Packet<?> removal, Operation<Void> send) {
        send.call(connection, FarBodies.withRemoval(connection.player, entity, removal));
    }
}
