package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * <b>Whether the world around a body this client predicts has yet to arrive</b> — what holds it still, as Minecraft
 * holds a player whose chunk has not: nothing predicted, nothing asked of the server, until it has. A mod with world a
 * client waits for (MineBox3D's bodies, after a teleport or a join) says so here; predicted into it before it arrives, the
 * body falls through what the server has it standing on, and is corrected back.
 */
public final class MovementHolds {

    private static final List<Predicate<Entity>> HOLDS = new CopyOnWriteArrayList<>();

    private MovementHolds() {
    }

    /** From common setup: {@code hold} answers for a body this client predicts — its player, what it steers. */
    public static void register(Predicate<Entity> hold) {
        HOLDS.add(hold);
    }

    static boolean isHeld(Entity entity) {
        for (Predicate<Entity> hold : HOLDS) {
            if (hold.test(entity)) {
                return true;
            }
        }
        return false;
    }
}
