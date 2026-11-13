package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * How often a component re-attempts a reference that has not resolved: soon at first, then backing
 * off.
 *
 * <p>A flat cooldown gets the worst of both ends. The asset library indexes its providers on a throttle, so the first
 * attempt (the instant a prefab is opened or an entity spawns) routinely finds nothing, and a flat second of penalty
 * is a visible second of bind pose on every spawn; a flat short retry has a genuinely missing asset re-scanning the
 * library forever. Backing off catches "not indexed yet" at once and settles down for "not installed on this client".
 *
 * <p>The unit is attempts, not frames: some callers resolve more than once per frame (a renderer through its mesh, its
 * materials and its overlays), so the delay counts calls to {@link #waiting()}.
 *
 * <p>The two counters are one invariant: the cooldown is always re-seeded from the escalating delay.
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
