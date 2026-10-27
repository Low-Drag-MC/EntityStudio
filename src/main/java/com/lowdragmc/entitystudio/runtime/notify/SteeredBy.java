package com.lowdragmc.entitystudio.runtime.notify;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which bodies a move window holds</b> — every one that plays the montage, or only those a player steers, or only
 * those nobody does: one montage worn by a player and played by a boss, with the mouse steering the player's beam and
 * the boss's brain steering its own. Unreal's {@code APawn::IsPlayerControlled}, as a notify state asks it.
 */
public enum SteeredBy {

    /** Every body that plays it. */
    ANYONE,

    /** A body a player steers — the player's own. */
    PLAYER,

    /** A body no player steers — a mob, a boss, a body on a cart. */
    NOT_PLAYER;

    /** Whether a window set so holds {@code body}; a body with no entity (a preview) is nobody's. */
    public boolean holds(@Nullable Entity body) {
        return switch (this) {
            case ANYONE -> true;
            case PLAYER -> body instanceof Player;
            case NOT_PLAYER -> body != null && !(body instanceof Player);
        };
    }
}
