package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * How often a component re-attempts a reference that has not resolved: soon at first, then backing
 * off.
 *
 * <p>A flat cooldown gets the worst of both ends. The asset library indexes its providers on a
 * throttle, so the very first attempt — made the instant a prefab is opened or an entity spawns —
 * routinely finds nothing; a flat second of penalty for that is a visible second of bind pose on
 * every spawn. A flat short retry, on the other hand, has a genuinely missing asset re-scanning the
 * library forever. Backing off is both: it catches "not indexed yet" immediately and settles down
 * for "not installed on this client".
 *
 * <p>The unit is <b>attempts, not frames</b>: several of the callers resolve more than once per
 * frame (a renderer resolves on its update and again when something asks for its mesh), so the
 * delay is counted in calls to {@link #waiting()} and the wall-clock spacing follows from that.
 *
 * <p>Extracted because the two counters are one invariant — the cooldown must always be re-seeded
 * from the escalating delay — and three components had a copy of it each.
 */
public final class AssetRetry {

    private static final int FIRST_DELAY = 4;
    private static final int MAX_DELAY = 60;
    private static final int GROWTH = 3;

    private int cooldown;
    private int delay;

    /** True while this attempt should be skipped; consumes one attempt of the current delay. */
    public boolean waiting() {
        return cooldown > 0 && --cooldown > 0;
    }

    /** The reference did not resolve: wait longer next time. */
    public void failed() {
        delay = delay == 0 ? FIRST_DELAY : Math.min(MAX_DELAY, delay * GROWTH);
        cooldown = delay;
    }

    /** The reference resolved: the next failure starts over from the short delay. */
    public void resolved() {
        delay = 0;
        cooldown = 0;
    }

    /** Something changed that makes the next attempt worth making immediately. */
    public void reset() {
        resolved();
    }
}
