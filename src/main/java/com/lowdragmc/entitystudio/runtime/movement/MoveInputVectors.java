package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import java.util.Objects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Which way a body is asked to move, whatever moves it — a mover of ours or Minecraft: Unreal's pawn input vectors,
 * {@code GetPendingMovementInputVector} and {@code GetLastMovementInputVector}. World space, never longer than 1.
 *
 * <p>Pending is what a move a key starts goes by: the input as it is this frame, before the body's next tick takes it.
 * On the client whose keys steer a mover, this frame's push its input handlers wrote
 * ({@link MovementComponent#getPendingInputVector}); a player Minecraft moves, on their own client, their movement keys
 * as they are now — Minecraft reads them into the body only once a tick, so a dodge pressed in the same frame as a new
 * direction would otherwise go the old way. Elsewhere it is the last: a server has no frames, so its is a round trip
 * behind the keys, and a move predicted on both ends sends the client's up rather than reading it there.
 *
 * <p>Last is what the body's last tick was asked: a mover's last request ({@link MovementComponent#getLastInputVector});
 * a body Minecraft moves, its last push ({@code xxa}/{@code zza}). A copy that does not move the body has none: a
 * player Minecraft moves, on the server, or anything on a watcher's client, as a simulated proxy's is zero in Unreal.
 */
public final class MoveInputVectors {

    /**
     * This machine's movement keys as they are now, for its own player — installed by the client; a dedicated server
     * has none.
     */
    @FunctionalInterface
    public interface Keys {
        /**
         * @param forwardLeft filled with the forward and the left push, each −1..1
         * @return whether this machine has keys to read
         */
        boolean read(Vector2f forwardLeft);
    }

    private static volatile Keys keys = forwardLeft -> false;

    private MoveInputVectors() {}

    /** Installs this side's keys — the client's, at its setup. */
    public static void installKeys(Keys installed) {
        keys = Objects.requireNonNull(installed, "keys");
    }

    /** {@code body}'s pending input — see the class note. */
    public static Vector3f pending(Entity body, Vector3f dest) {
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        if (mover != null) {
            return dest.set(mover.getPendingInputVector());
        }
        Vector2f push = new Vector2f();
        if (body instanceof Player player && player.isLocalPlayer() && keys.read(push)) {
            if (walkHeld(player)) {
                return dest.zero();
            }
            return toWorld(push.x, push.y, player.getYRot(), dest);
        }
        return last(body, dest);
    }

    /** {@code body}'s last input — see the class note. */
    public static Vector3f last(Entity body, Vector3f dest) {
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        if (mover != null) {
            return mover.requestedMove(dest);
        }
        if (body instanceof LivingEntity living && VanillaLayeredMoves.drives(living)) {
            return toWorld(living.zza, living.xxa, living.getYRot(), dest);
        }
        return dest.zero();
    }

    /** Whether a player's walk is held back as their keys are read ({@code ControlledPlayerInput}). */
    private static boolean walkHeld(Player player) {
        if (VanillaActions.movementStopped(player)) {
            return true;
        }
        VanillaMoveWindows windows = VanillaMoveWindows.existing(player);
        return windows != null && windows.inputLocks().isLocked(CharacterIntentBlock.MOVE);
    }

    /** A forward and left push at a yaw, in the world, as Minecraft's {@code Entity.getInputVector} turns it. */
    private static Vector3f toWorld(float forward, float left, float yaw, Vector3f dest) {
        CharacterIntentBlock push = new CharacterIntentBlock();
        push.forward = forward;
        push.strafe = left;
        push.yaw = yaw;
        MovementUtils.clampIntent(push.worldPush(dest), dest);
        return dest;
    }
}
