package com.lowdragmc.entitystudio.core.notify;

/**
 * One delivery: a reference, the phase it is being delivered in, and the number that phase carries.
 *
 * <p>Produced by {@link NotifyDispatcher} in the order Unreal's {@code TriggerAnimNotifies} produces
 * its calls, and consumed by whoever routes it — a handler, an Event Graph entry, an editor
 * highlight. One object per delivery is deliberate: notifies are rare events, and a delivery that
 * can be held, logged or asserted on is worth more than one that cannot.
 *
 * @param ref           what crossed, and what was true when it did
 * @param phase         which of its moments this is
 * @param totalDuration {@link NotifyPhase#BEGIN}: the window's length in the source's seconds
 * @param frameDelta    {@link NotifyPhase#TICK}: seconds since the previous dispatch
 * @param reachedEnd    {@link NotifyPhase#END}: the window was passed in full, rather than the
 *                      animation stopping, blending out or being pruned inside it
 * @param instanceId    which activation this is — Unreal's {@code NotifyInstanceID}. A state keeps
 *                      one id from its begin to its end; a point gets a fresh one per crossing
 */
public record NotifyFire(NotifyRef ref, NotifyPhase phase, float totalDuration, float frameDelta,
                         boolean reachedEnd, int instanceId) {

    public NotifyEvent event() {
        return ref.event();
    }

    /** The event's name — the one thing every consumer reads. */
    public String name() {
        return ref.event().name();
    }
}
