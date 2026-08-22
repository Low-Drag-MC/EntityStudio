package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.mixin.EntityTypeAccessor;
import net.minecraft.world.entity.EntityType;

/**
 * <b>Makes the server broadcast players' velocity, which vanilla does not.</b>
 *
 * <p>{@code EntityType.defaultTrackDeltasSupplier()} opens with {@code this != PLAYER}, and eight
 * more types follow it (WITHER, BAT, both item frames, PAINTING, LEASH_KNOT, END_CRYSTAL,
 * LLAMA_SPIT). For those, {@code ServerEntity.sendChanges} skips the
 * {@code ClientboundSetEntityMotionPacket} branch entirely, so every other client's
 * {@code getDeltaMovement()} for that entity is whatever it last computed locally — and for a remote
 * player it computes nothing, because {@code LivingEntity.travel}'s whole body sits inside
 * {@code isControlledByLocalInstance()}.
 *
 * <p>The consequence is not subtle once anything reads it: a mover watching another player reports
 * <b>zero</b>, so a blend space mixes an idle over a body that is visibly running, and it does that
 * silently — a velocity of zero is indistinguishable from standing still. {@code MovementComponent}
 * has warned about this since the proxy work; this is the fix it was waiting for.
 *
 * <p><b>Why vanilla can afford not to send it.</b> Nothing in vanilla asks: a remote player is drawn
 * by interpolating between the positions it was sent, and the limb-swing animation is driven by how
 * far it moved between frames rather than by a velocity. We ask because an Animation Blueprint reads
 * a mover, and a mover's answer has to be first-hand (doc 19 — the position-differencing estimator
 * was deleted on purpose).
 *
 * <p><b>Cost.</b> One extra 7-byte payload per tracked player, sent only when their velocity changes
 * by more than {@code 1e-7} squared and at most once per {@code updateInterval} — which for
 * {@code PLAYER} is 2 ticks. A walking player changes velocity most ticks, so budget roughly
 * 3.5 bytes/tick/watcher before framing. That is a real cost and it is the smallest one available:
 * the alternative is our own packet, which pays 30 bytes of {@code ResourceLocation} framing to say
 * the same thing (doc 20).
 *
 * <p><b>Written once, at common setup.</b> {@code ServerEntity} captures {@code trackDelta} into a
 * final field in its constructor, so this has to be true before any level starts tracking anybody;
 * mod setup is comfortably before that. Doing it per-entity instead would mean a player who logged
 * in during the window kept a stale answer for the rest of the session.
 */
public final class ESPlayerVelocity {

    private ESPlayerVelocity() {
    }

    /**
     * Turns the broadcast on for {@code PLAYER}, and only for it.
     *
     * <p>The other eight excluded types are left alone. Two of them (WITHER, BAT) would arguably
     * benefit for the same reason, but nothing in this project mounts a mover on them yet and a
     * bandwidth cost with no reader is a cost with no reader.
     */
    public static void broadcastPlayerVelocity() {
        ((EntityTypeAccessor) EntityType.PLAYER).entitystudio$setTrackDeltasSupplier(type -> true);
    }
}
