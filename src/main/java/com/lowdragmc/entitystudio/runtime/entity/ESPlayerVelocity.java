package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.mixin.EntityTypeAccessor;
import net.minecraft.world.entity.EntityType;

/**
 * Makes the server broadcast players' velocity, which vanilla does not.
 *
 * <p>{@code EntityType.defaultTrackDeltasSupplier()} excludes {@code PLAYER} and eight more types (WITHER, BAT, both
 * item frames, PAINTING, LEASH_KNOT, END_CRYSTAL, LLAMA_SPIT). For those {@code ServerEntity.sendChanges} never sends
 * {@code ClientboundSetEntityMotionPacket}, and a remote player computes no velocity locally either
 * ({@code LivingEntity.travel} runs only under {@code isControlledByLocalInstance()}). So a mover watching another
 * player reads zero and a blend space mixes an idle over a body visibly running, silently.
 *
 * <p>Vanilla never asks: a remote player is drawn by interpolating positions, and limb swing comes from distance moved.
 * We ask because an Animation Blueprint reads a mover, whose answer must be first-hand (doc 19: the
 * position-differencing estimator was deleted on purpose).
 *
 * <p>Cost: one 7-byte payload per tracked player when velocity changes by more than {@code 1e-7} squared, at most once
 * per {@code updateInterval} (2 ticks for {@code PLAYER}); about 3.5 bytes per tick per watcher for a walking player.
 * The smallest available: our own packet would pay 30 bytes of {@code ResourceLocation} framing (doc 20).
 *
 * <p>Set once, at common setup: {@code ServerEntity} copies {@code trackDelta} into a final field when constructed,
 * so it must be true before any level tracks anybody. Set per entity instead, a player who logged in during the window
 * would keep a stale answer for the session.
 */
public final class ESPlayerVelocity {

    private ESPlayerVelocity() {}

    /**
     * Turns the broadcast on for {@code PLAYER} only. WITHER and BAT might benefit for the same reason, but nothing
     * mounts a mover on them yet, and bandwidth with no reader is wasted.
     */
    public static void broadcastPlayerVelocity() {
        ((EntityTypeAccessor) EntityType.PLAYER).entitystudio$setTrackDeltasSupplier(type -> true);
    }
}
