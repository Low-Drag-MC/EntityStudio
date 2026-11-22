package com.lowdragmc.entitystudio.runtime.simulation;

import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Bodies held still though their level runs: a scene's preview, frozen as made, run for a sequence previewed in it
 * (doc 69 §31) with all but what the sequence moves left as they stand. Asked whenever vanilla asks whether an entity
 * is frozen ({@code TickRateManagerMixin}), so on every entity's tick and draw: cheap when nothing is held.
 *
 * <p>A player never is, as vanilla never freezes one.
 */
public final class HeldStill {

    private HeldStill() {}

    /** The client's side, installed by the client: its level is not a sandbox, only a copy of one. */
    private static volatile Predicate<Entity> client = entity -> false;

    public static void installClient(Predicate<Entity> heldStill) {
        client = heldStill;
    }

    public static boolean test(Entity entity) {
        if (entity instanceof Player) {
            return false;
        }
        Level level = entity.level();
        return level.isClientSide()
                ? client.test(entity)
                : level instanceof SandboxLevel sandbox && sandbox.holdsStill(entity);
    }
}
