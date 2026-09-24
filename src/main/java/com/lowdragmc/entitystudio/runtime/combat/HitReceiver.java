package com.lowdragmc.entitystudio.runtime.combat;

/**
 * <b>What the attacking tree does with its own hits</b> — the window's actions, run <b>after</b> both
 * sides have heard (see {@link HitEvents}): the ability system applying the window's effect is one.
 * Found on the attacking tree when a window opens.
 *
 * <p>⚠️ Not how to <i>hear</i> a hit. A graph or an addon that wants to know subscribes on the
 * objects — {@code Body#onHit}, {@code Body#onTakeHit} and the volume's own — and those run first.
 */
public interface HitReceiver {
    void onHit(Hit hit);
}
