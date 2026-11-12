package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * <b>The server's reach check knows about colliders too</b> — the other half of a melee hit.
 *
 * <h2>⚠️ Why aiming at the wing was not enough</h2>
 *
 * <p>A melee hit is two decisions on two machines. The client picks a target and sends its
 * <b>id</b>; the server then re-checks that the player could reach <b>that entity</b>, and it does
 * so against {@code entity.getBoundingBox()} — the body's box, which is the only one it has.
 *
 * <p>So with only {@code ProjectileUtilMixin}, a player standing at a dragon's wingtip aims at the
 * wing, the client agrees, the packet is sent — and the server measures to the <i>torso</i> five
 * blocks away and drops it. The swing plays, nothing happens, and nothing anywhere says why. That is
 * the failure this exists to prevent, and it is invisible in single player only because the same
 * process answers both questions.
 *
 * <p>⚠️ <b>Widening, never narrowing.</b> Vanilla's answer is kept whenever it is yes; this is only
 * consulted when vanilla said no, so no interaction that used to be legal becomes illegal. A reach
 * check is an anti-cheat surface, and one that can only ever say "also this collider, which really
 * is within reach" is the shape that cannot be turned into an exploit by a collider being wrong.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerInteractReachMixin {

    @Shadow
    public ServerPlayer player;

    /**
     * Lets a collider satisfy the reach check that the body's box failed.
     *
     * <p>The padding is vanilla's own — 1.0 at this call site — passed straight through, so a
     * collider is reachable on exactly the terms a body would be.
     */
    @WrapOperation(
            method = "handleInteract",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerPlayer;canInteractWithEntity"
                                    + "(Lnet/minecraft/world/phys/AABB;D)Z"))
    private boolean entitystudio$collidersAreWithinReachToo(
            ServerPlayer self,
            AABB box,
            double padding,
            Operation<Boolean> original,
            ServerboundInteractPacket packet) {
        if (original.call(self, box, padding)) {
            return true;
        }
        Level level = self.level();
        Entity target = packet.getTarget(self.serverLevel());
        return target != null && level != null && VanillaHits.anyColliderWithinReach(self, target, padding);
    }
}
