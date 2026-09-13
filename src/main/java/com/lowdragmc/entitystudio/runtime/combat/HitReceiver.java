package com.lowdragmc.entitystudio.runtime.combat;

/**
 * <b>A component on the attacker's tree that is told about its hits</b> — the ability side of
 * GAS's target data (doc 32 §3.4): the script component that runs {@code On Hit}, an addon's
 * component that keeps a combo counter. Found once when a window opens and told for every hit the
 * window produces, before the global listeners of {@link HitEvents} are.
 */
public interface HitReceiver {

    void onHit(Hit hit);
}
