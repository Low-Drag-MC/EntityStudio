package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>What {@code handleMovePlayer} did besides moving the player.</b>
 *
 * <p>Vanilla's server does not simulate players: {@code ServerGamePacketListenerImpl.handleMovePlayer}
 * takes the position the client reported, calls {@code player.move(MoverType.PLAYER, delta)}, and
 * then does a handful of other things that nothing else in the game does. Once a mover moves the
 * player instead — and the client therefore stops reporting a position at all — those other things
 * simply stop happening, and every one of them fails quietly:
 *
 * <table>
 *   <tr><th>call</th><th>what stops</th></tr>
 *   <tr><td>{@code getChunkSource().move(player)}</td><td><b>Chunk loading stops following the
 *       player.</b> This is the one that matters: the player walks out of the loaded area and the
 *       world stops being there. It is not visible at all until you walk far enough</td></tr>
 *   <tr><td>{@code checkMovementStatistics}</td><td>distance walked / sprinted / swum / fallen stop
 *       counting, so advancements that depend on them never fire</td></tr>
 *   <tr><td>{@code setKnownMovement}</td><td>{@code LivingEntity.getKnownMovement()} keeps reading
 *       last tick's value, which is what server-side code asks for "how fast is this actually
 *       going"</td></tr>
 * </table>
 *
 * <p>The rest of that method does <b>not</b> belong here, and the distinction is worth stating so it
 * does not get "completed" later. {@code lastGoodX/Y/Z}, {@code receivedMovePacketCount} and
 * {@code clientIsFloating} are anti-cheat bookkeeping about a position a client claimed — there is no
 * such claim any more, the server computed the position itself, so there is nothing to check.
 * {@code jumpFromGround()} was the server inferring a jump from "the client said it left the ground";
 * our solver <i>performs</i> the jump, so inferring it again would double it. Fall damage,
 * {@code setOnGroundWithMovement} and the block side effects all come free from
 * {@code Entity.move()}, which {@code EntityMovementTarget} calls.
 *
 * <p>Runs on the server only, and only for a mover that owns what it moves.
 */
final class ServerPlayerBookkeeping {

    private ServerPlayerBookkeeping() {
    }

    /**
     * @param wasX where the player was before this tick's movement — the delta these calls want
     */
    static void afterMoved(Entity entity, double wasX, double wasY, double wasZ) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        double dx = player.getX() - wasX;
        double dy = player.getY() - wasY;
        double dz = player.getZ() - wasZ;
        // Unconditional: the chunk source compares against its own last known section and does
        // nothing when it has not changed, so a standing player costs one comparison. Guarding on
        // "did it move" here would be a second, worse copy of that check — and wrong at the moment
        // it matters, because a player can cross a chunk boundary on a tick whose delta is tiny.
        player.serverLevel().getChunkSource().move(player);
        player.setKnownMovement(new Vec3(dx, dy, dz));
        player.checkMovementStatistics(dx, dy, dz);
    }
}
