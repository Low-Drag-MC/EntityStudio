package com.lowdragmc.entitystudio.runtime.combat;

/**
 * <b>A component on the attacker's tree that is told about its hits</b> — the ability side of
 * GAS's target data (doc 32 §3.4): the script component that runs {@code On Hit}, an addon's
 * component that keeps a combo counter. Found once when a window opens and told for every hit the
 * window produces, before the global listeners of {@link HitEvents} are.
 */
public interface HitReceiver {

    void onHit(Hit hit);

    /**
     * <b>One of this body's volumes stopped an attack</b> — the <i>defender's</i> side, and the one
     * event a {@code Block} response produced nothing for.
     *
     * <p>⚠️⚠️ Told to the tree the <b>blocking volume</b> is on, not to the attacker's: the attacker
     * already learns it from {@code Hit.blocked}. Without this a shield could stop an arrow and the
     * body holding it had no way to know — no spark, no sound, no durability, no stagger — while the
     * archer's graph was told in full.
     *
     * <p>⚠️ A default rather than a second method everybody must write: most receivers count combos
     * and do not care who blocked what.
     */
    default void onBlocked(Hit hit) {
    }
}
