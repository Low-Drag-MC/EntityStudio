package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player the server puts somewhere — a command, a pearl, waking from a bed — when a mover drives them.
 *
 * <p>Every one of those goes through {@code teleport}, which moves the server's copy and tells the client. The mover
 * heard of neither: its velocity carried the body on past the spot, and the frames the client had already sent were
 * run from there and corrected. So the mover is told ({@code MovementComponent.teleportedByTheServer}), and so is the
 * client predicting it.
 *
 * <p>And the client's acceptance is not a place to put the body back to. Vanilla's server, which does not move a
 * player itself, puts it at the destination again when the acceptance comes; ours has been running the client's frames
 * from there since, and the body was pulled back to where it landed a round trip ago.
 *
 * <p>What the acceptance does bring is the chunks round the destination. Vanilla sends them once the client reports
 * where it stands, right after accepting; a driven client reports nothing ({@code ClientPacketListenerMixin}). Its next
 * move cannot stand in for that: a client does not tick its player where it has no chunks, so it would wait for them,
 * and the server for the move, for good.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerTeleportMixin {

    @Shadow
    public ServerPlayer player;

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("TAIL"))
    private void entitystudio$theMoverIsTold(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Set<RelativeMovement> relative,
            CallbackInfo callback) {
        MovementComponent mover = DrivenEntities.drivingMover(player);
        // into another level the mover starts over there, and its client with it
        if (mover != null && !player.isChangingDimension()) {
            mover.teleportedByTheServer(
                    relative.contains(RelativeMovement.X),
                    relative.contains(RelativeMovement.Y),
                    relative.contains(RelativeMovement.Z));
        }
    }

    @WrapOperation(
            method = "handleAcceptTeleportPacket",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;absMoveTo(DDDFF)V"))
    private void entitystudio$notPutBackOnAcceptance(
            ServerPlayer self, double x, double y, double z, float yaw, float pitch, Operation<Void> original) {
        if (!DrivenEntities.isDriven(self)) {
            original.call(self, x, y, z, yaw, pitch);
        }
        // whether driven or not: the mover may have gone since the client left its report out
        self.serverLevel().getChunkSource().move(self);
    }
}
