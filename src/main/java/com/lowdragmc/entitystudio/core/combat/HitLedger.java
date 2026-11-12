package com.lowdragmc.entitystudio.core.combat;

import it.unimi.dsi.fastutil.objects.Object2FloatOpenHashMap;

/**
 * <b>Who one attack window has already hit, and when</b> — the bookkeeping behind "a swing hits a
 * body once", which every melee system written on Unreal keeps by hand as a {@code TSet<AActor*>}
 * beside its {@code NotifyTick} sweep (design doc 32 §1.1), and which is the same three rules
 * whoever writes it:
 *
 * <ul>
 *   <li>a target is hit <b>once per window</b> — or, with a re-hit interval, once per that many
 *       seconds of the window's own time (a whirlwind that keeps cutting);</li>
 *   <li>the window as a whole stops after <b>{@code maxHits}</b> — an area attack that is not
 *       allowed to hit forty things;</li>
 *   <li>and within one tick, however many volumes of one body the sweep passed through, that body
 *       is one hit. That one is not a rule of its own: a re-hit interval is never shorter than a
 *       tick, so the second contact on the same target in the same tick is always "too soon".</li>
 * </ul>
 *
 * <p>Keyed on whatever the caller says a target <i>is</i> — an entity, normally — and pure: no
 * clock but {@link #advance}, nothing about levels or shapes, so the arithmetic can be pinned in a
 * unit test and the window that uses it can be driven without a world.
 *
 * <p>⚠️ Steady state allocates nothing: a target seen before is a {@code put} on an existing key.
 * A window that runs for twenty ticks and grazes one body must not cost twenty map entries.
 */
public final class HitLedger {

    /**
     * How short of due a re-hit may be and still be due — far under a tick. The window's clock is a sum of
     * steps, and in floats four steps of 0.05 need not come to 0.2: without it an interval of whole ticks
     * came due a tick late whenever the sum fell a hair short, and a beam meant to strike five times a
     * second struck four.
     */
    private static final float DUE_SLACK = 1e-4f;

    /** Window seconds at which each target was last hit; absent means never. */
    private final Object2FloatOpenHashMap<Object> lastHit = new Object2FloatOpenHashMap<>();

    private float now;
    private int hits;

    public HitLedger() {
        lastHit.defaultReturnValue(Float.NaN);
    }

    /** Back to an empty window at time zero — what a window's begin does. */
    public void reset() {
        lastHit.clear();
        now = 0f;
        hits = 0;
    }

    /** Moves the window's clock; a negative step is ignored rather than turning time back. */
    public void advance(float seconds) {
        now += Math.max(0f, seconds);
    }

    /** Seconds since the window opened, by the steps handed to {@link #advance}. */
    public float now() {
        return now;
    }

    /** How many hits this window has admitted so far. */
    public int hits() {
        return hits;
    }

    /** Whether {@code target} has been hit by this window at all — "is this its first" before {@link #admit}. */
    public boolean hasHit(Object target) {
        return lastHit.containsKey(target);
    }

    /**
     * Decides one contact: whether it becomes a hit, and records it if so.
     *
     * @param target       what was hit — the identity the once-per rule is kept on
     * @param reHitSeconds {@code 0} means once per window; above that, again once this much window
     *                     time has passed since the last hit on the same target
     * @param maxHits      {@code 0} means unbounded; otherwise the window admits no more than this
     * @return true when the contact is a hit and has been recorded
     */
    public boolean admit(Object target, float reHitSeconds, int maxHits) {
        if (maxHits > 0 && hits >= maxHits) {
            return false;
        }
        float last = lastHit.getFloat(target);
        if (!Float.isNaN(last)) {
            float since = now - last;
            // no time at all is always too soon, whatever the interval: the one-tick rule above
            if (reHitSeconds <= 0f || since <= 0f || since < reHitSeconds - DUE_SLACK) {
                return false;
            }
        }
        lastHit.put(target, now);
        hits++;
        return true;
    }
}
