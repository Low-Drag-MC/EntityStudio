package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.client.input.ESClientInput;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * No position report after a teleport, for a body a mover drives — the rule {@code LocalPlayerMixin} keeps for every
 * other tick. Vanilla's client answers the server's teleport with the acceptance and then where it stands, which the
 * server moved a driven body back to a round trip after it had run the client's frames on from there. The acceptance
 * still goes: it is what stops the server sending the teleport again.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @WrapOperation(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;)V",
                            ordinal = 1))
    private void entitystudio$noPositionReported(Connection connection, Packet<?> packet, Operation<Void> original) {
        if (!ESClientInput.isDrivingLocalPlayer()) {
            original.call(connection, packet);
        }
    }
}
