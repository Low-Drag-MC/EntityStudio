package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;

import java.util.ArrayList;
import java.util.List;

/**
 * The effects waiting to happen on one tick.
 *
 * <p>A list rather than a single slot because Unreal allows several at once and they compose
 * meaningfully: "force falling, add velocity" and "teleport" on the same tick is a dash through a
 * wall, and nothing about either one wants to know about the other.
 *
 * <p>Never on the wire: each end queues its own (see {@code MoveInput.localEffects}).
 */
public final class InstantEffectQueue {

    /** More than this on one tick is a bug in whatever keeps queueing them. */
    public static final int MAX_EFFECTS = 8;

    private final List<InstantMoveEffect> effects = new ArrayList<>(2);

    public boolean isEmpty() {
        return effects.isEmpty();
    }

    public int size() {
        return effects.size();
    }

    public InstantMoveEffect get(int index) {
        return effects.get(index);
    }

    /** @return whether there was room */
    public boolean add(InstantMoveEffect effect) {
        if (effect == null || effects.size() >= MAX_EFFECTS) {
            return false;
        }
        effects.add(effect);
        return true;
    }

    public void clear() {
        effects.clear();
    }

    public void copyFrom(InstantEffectQueue other) {
        effects.clear();
        for (int i = 0; i < other.effects.size(); i++) {
            effects.add(other.effects.get(i).copy());
        }
    }

    /** Moves everything in {@code other} into this one, leaving {@code other} empty. */
    public void drainFrom(InstantEffectQueue other) {
        for (int i = 0; i < other.effects.size() && effects.size() < MAX_EFFECTS; i++) {
            effects.add(other.effects.get(i));
        }
        other.effects.clear();
    }

    /**
     * Applies every effect, in the order they were queued, and empties the queue.
     *
     * @return whether any of them changed anything — see {@link InstantMoveEffect#apply}
     */
    public boolean applyAll(MoveState state, InstantMoveEffect.Context context) {
        boolean changed = false;
        for (int i = 0; i < effects.size(); i++) {
            changed |= effects.get(i).apply(state, context);
        }
        effects.clear();
        return changed;
    }
}
