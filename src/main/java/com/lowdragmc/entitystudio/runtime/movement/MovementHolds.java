package com.lowdragmc.entitystudio.runtime.movement;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;

/**
 * Whether the world around a body this client predicts has yet to arrive. A held body is not predicted until it has, as
 * Minecraft holds a player whose chunk has not: its requests name only the frame it last made, and the server, told so,
 * holds a body in the physics too ({@code ServerPrediction.idle}). A mod with world a client waits for (MineBox3D's
 * bodies, after a teleport or a join) registers here; predicted before it arrives, the body falls through what the
 * server has it standing on and is corrected back.
 */
public final class MovementHolds {

    private static final List<Predicate<Entity>> HOLDS = new CopyOnWriteArrayList<>();

    private MovementHolds() {}

    /** From common setup. {@code hold} is asked about a body this client predicts: its player, or what it steers. */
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
