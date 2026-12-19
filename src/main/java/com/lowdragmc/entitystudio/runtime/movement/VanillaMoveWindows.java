package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInputLocks;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * The move windows of a body no mover of ours drives — the built-in player, a mob — the same locks and the same "a
 * request to move ends it" a mover keeps ({@link MovementComponent#inputLocks()}, {@link MovementComponent#endOnMove}),
 * applied to Minecraft's own movement input where it is made, on the copy that moves the body: a player's keys on
 * their own client as they are read ({@code ControlledPlayerInput}), a mob's AI step on the server
 * ({@link #afterMobStep}).
 *
 * <p>Minecraft's input is put into a request of ours, the locks take their fields out of it as a mover's gather does
 * ({@link MoveInputLocks#clearLockedIn}), a jump held through a lock included, and what is left is written back. What
 * Minecraft's input has a field for is what a lock reaches: the walk ({@link CharacterIntentBlock#MOVE}; a mob's walk,
 * which its AI asks for, by {@link CharacterIntentBlock#VELOCITY} too, as a path follower's is), the jump, the crouch
 * and, flying, the way down. Sprinting, prone and another mod's fields have nothing here to take them out of.
 *
 * <p>A mob held from walking skips its walk as one rooted by {@code state.movement_stopped} does ({@code MobMixin}):
 * no path walked, no move control, its velocity put back as the step found it, as a flying mob's control moves the
 * body itself.
 */
public final class VanillaMoveWindows implements MoveWindows {

    private final LivingEntity body;
    private final MoveInputLocks inputLocks = new MoveInputLocks();
    private final List<MovementComponent.EndOnMove> endOnMove = new ArrayList<>(1);
    /** The input as a request, reused. */
    private final MoveIntentBuilder asked = new MoveIntentBuilder();

    private VanillaMoveWindows(LivingEntity body) {
        this.body = body;
    }

    /**
     * Whether a lock taken on this copy of {@code body} would bite here: a player's own client, which reads their keys;
     * a mob's server, unless a player rides and steers it — its walk is then the rider's keys.
     */
    public static boolean bites(Entity body) {
        if (body instanceof Player player) {
            return player.isLocalPlayer();
        }
        return body instanceof Mob mob
                && !mob.level().isClientSide()
                && !(mob.getControllingPassenger() instanceof Player);
    }

    /** {@code body}'s, made when first asked for. */
    public static VanillaMoveWindows of(LivingEntity body) {
        IESEntity entity = IESEntity.of(body);
        VanillaMoveWindows windows = entity.esMoveWindows();
        if (windows == null) {
            windows = new VanillaMoveWindows(body);
            entity.esSetMoveWindows(windows);
        }
        return windows;
    }

    /** {@code body}'s while any window is open or armed on it, else null. */
    @Nullable
    public static VanillaMoveWindows existing(Entity body) {
        return IESEntity.of(body).esMoveWindows();
    }

    @Override
    public MoveInputLocks inputLocks() {
        return inputLocks;
    }

    /**
     * On the windows the body holds now: these were let go of once nothing was held or waited ({@link #asked}) — a
     * window that locks nothing and only ends its move on a walk holds nothing until it arms — and an end armed on
     * windows nobody asks again would never come.
     */
    @Override
    public void endOnMove(MovementComponent.EndOnMove ending) {
        Objects.requireNonNull(ending, "ending");
        IESEntity entity = IESEntity.of(body);
        VanillaMoveWindows held = entity.esMoveWindows();
        if (held == null) {
            entity.esSetMoveWindows(this);
        } else if (held != this) {
            held.endOnMove(ending);
            return;
        }
        endOnMove.removeIf(e -> !e.live());
        endOnMove.add(ending);
    }

    /** Whether {@code body}'s walk is held: a mob's AI step then skips its walk ({@code MobMixin}). */
    public static boolean holdsWalk(Entity body) {
        VanillaMoveWindows windows = existing(body);
        return windows != null && windows.walkLocked();
    }

    private boolean walkLocked() {
        return inputLocks.isLocked(CharacterIntentBlock.MOVE) || inputLocks.isLocked(CharacterIntentBlock.VELOCITY);
    }

    /**
     * Puts a tick's movement input in as a request — the keys' push, a player's — and takes the locks out of it.
     *
     * @param buttons the buttons held, as {@link MoveFlags}
     * @return whether its push is left; the buttons left are {@link #keptButtons()}
     */
    public boolean keep(float forward, float strafe, int buttons) {
        asked.reset(0f, 0f);
        asked.move(forward, strafe);
        asked.flag(buttons, true);
        if (inputLocks.isEmpty()) {
            return true;
        }
        inputLocks.clearLockedIn(asked);
        return asked.wrote(CharacterIntentBlock.MOVE);
    }

    /** The buttons the last {@link #keep} left, as {@link MoveFlags}. */
    public int keptButtons() {
        return asked.flags();
    }

    /**
     * A mob's AI step done, on the server: its jump and crouch as the locks leave them, then a walk left over ends what
     * waits for one. Its walk itself was held back as the step went ({@link #holdsWalk}). A mob's jump is asked for a
     * tick at a time, not held, so one asked while locked is dropped and nothing waits for its release.
     */
    public static void afterMobStep(Mob mob) {
        VanillaMoveWindows windows = existing(mob);
        if (windows == null) {
            return;
        }
        if (!windows.keep(mob.zza, mob.xxa, mob.isShiftKeyDown() ? MoveFlags.SNEAK : 0) || windows.walkLocked()) {
            mob.setZza(0f);
            mob.setXxa(0f);
            mob.setYya(0f);
        }
        if (windows.inputLocks.isLocked(CharacterIntentBlock.JUMP)) {
            mob.setJumping(false);
        }
        if ((windows.keptButtons() & MoveFlags.SNEAK) == 0 && mob.isShiftKeyDown()) {
            mob.setShiftKeyDown(false);
        }
        windows.asked(mob.zza != 0f || mob.xxa != 0f);
    }

    /**
     * After the locks: asked to move, what waits for it ends, as a mover's gather ends it; and once nothing is held or
     * waits, the body lets go of this.
     */
    public void asked(boolean moving) {
        for (int i = endOnMove.size() - 1; i >= 0; i--) {
            if (i >= endOnMove.size()) {
                continue; // what an end did shortened the list
            }
            MovementComponent.EndOnMove ending = endOnMove.get(i);
            if (!ending.live()) {
                endOnMove.remove(i);
            } else if (moving) {
                endOnMove.remove(i);
                ending.end();
            }
        }
        IESEntity entity = IESEntity.of(body);
        if (inputLocks.isEmpty() && endOnMove.isEmpty() && entity.esMoveWindows() == this) {
            entity.esSetMoveWindows(null);
        }
    }
}
