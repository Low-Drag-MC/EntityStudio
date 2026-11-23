package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Bodies held still though their level runs: a scene's preview or edit level, frozen as made, run for a sequence
 * previewed in it (doc 69 §31, §33) with all but what the sequence moves left as they stand; and what an editor's
 * preview plays on while it is not playing (§33). Asked whenever vanilla asks whether an entity is frozen
 * ({@code TickRateManagerMixin}), so on every entity's tick and draw: cheap when nothing is held.
 *
 * <p>A player never is, as vanilla never freezes one.
 */
public final class HeldStill {

    private HeldStill() {}

    /** The client's side, installed by the client: its level is not a sandbox, only a copy of one. */
    private static volatile Predicate<Entity> client = entity -> false;

    private static volatile BooleanSupplier clientHoldsAny = () -> false;

    public static void installClient(Predicate<Entity> heldStill, BooleanSupplier holdsAny) {
        client = heldStill;
        clientHoldsAny = holdsAny;
    }

    /**
     * Whether this client holds anything still in a level that runs: one that comes into view held waits for a first
     * tick it never gets, as in a frozen level.
     */
    public static boolean anyOnClient() {
        return clientHoldsAny.getAsBoolean();
    }

    public static boolean test(Entity entity) {
        if (entity instanceof Player) {
            return false;
        }
        Level level = entity.level();
        return level.isClientSide()
                ? client.test(entity)
                : level instanceof SandboxLevel sandbox && sandbox.holdsStill(entity)
                        || SequencePreviews.holdsStill(entity);
    }
}
