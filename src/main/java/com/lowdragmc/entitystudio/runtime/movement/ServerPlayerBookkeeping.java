package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What {@code handleMovePlayer} did besides moving the player. Vanilla's server does not simulate players:
 * {@code ServerGamePacketListenerImpl.handleMovePlayer} takes the reported position, calls
 * {@code player.move(MoverType.PLAYER, delta)}, and does a few things nothing else does. Once a mover moves the player
 * and the client stops reporting a position, those stop, each quietly:
 *
 * <ul>
 *   <li>{@code getChunkSource().move(player)}: chunk loading stops following the player, invisible until they walk
 *       out of the loaded area and the world is not there;
 *   <li>{@code checkMovementStatistics}: walked / sprinted / swum / fallen distances stop counting, so advancements
 *       on them never fire;
 *   <li>{@code setKnownMovement}: {@code LivingEntity.getKnownMovement()}, what server code asks for real speed,
 *       stays at an old value.
 * </ul>
 *
 * <p>The rest of that method does not belong here, so do not "complete" this. {@code lastGoodX/Y/Z},
 * {@code receivedMovePacketCount} and {@code clientIsFloating} check a position a client claimed, and there is no such
 * claim now. {@code jumpFromGround()} inferred a jump the solver now performs, so it would double it; what it does besides the
 * jump (the statistic, the food) is the jump's own ({@code CharacterMovementComponent.jump}). Fall damage,
 * {@code setOnGroundWithMovement} and block side effects come from {@code Entity.move()}, which
 * {@code EntityMovementTarget} calls.
 *
 * <p>Runs on the server only, and only for a mover that owns what it moves.
 */
final class ServerPlayerBookkeeping {

    private ServerPlayerBookkeeping() {}

    /**
     * @param wasX where the player was before this tick's movement, for the delta these calls want
     */
    static void afterMoved(Entity entity, double wasX, double wasY, double wasZ) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        double dx = player.getX() - wasX;
        double dy = player.getY() - wasY;
        double dz = player.getZ() - wasZ;
        // unconditional: the chunk source already does nothing when the section has not changed, and a "did it
        // move" guard would miss a chunk boundary crossed on a tick with a tiny delta
        player.serverLevel().getChunkSource().move(player);
        player.setKnownMovement(new Vec3(dx, dy, dz));
        player.checkMovementStatistics(dx, dy, dz);
    }
}
