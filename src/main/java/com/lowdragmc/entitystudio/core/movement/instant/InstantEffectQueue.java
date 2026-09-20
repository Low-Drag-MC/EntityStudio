package com.lowdragmc.entitystudio.core.movement.instant;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

import java.util.ArrayList;
import java.util.List;

/**
 * The effects waiting to happen on one tick.
 *
 * <p>A list rather than a single slot because Unreal allows several at once and they compose
 * meaningfully: "force falling, add velocity" and "teleport" on the same tick is a dash through a
 * wall, and nothing about either one wants to know about the other.
 *
 * <p>⚠️ {@link #MAX_EFFECTS} for the reason {@code LayeredMoveGroup} has one: this is decoded from
 * a packet, and a count read off the wire is a number an attacker chooses.
 */
public final class InstantEffectQueue {

    /** More than this on one tick is a bug or a hostile packet. */
    public static final int MAX_EFFECTS = 8;

    private final List<InstantMoveEffect> effects = new ArrayList<>(2);
    /** Reused, so writing a frame does not allocate — {@code LayeredMoveGroup} does the same. */
    private final ESStateBytes payload = new ESStateBytes(32);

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

    public void write(ESStateOut out) {
        out.varInt(effects.size());
        for (int i = 0; i < effects.size(); i++) {
            InstantMoveEffect effect = effects.get(i);
            out.varInt(effect.type().index());
            // ⚠️ Length-prefixed, exactly as LayeredMoveGroup does it: an index this build does not
            // resolve still has to be SKIPPABLE, or one unknown effect desynchronises the rest of
            // the frame rather than being dropped on its own.
            payload.clear();
            effect.write(payload);
            byte[] bytes = payload.toByteArray();
            out.bytes(bytes, 0, bytes.length);
        }
    }

    public void read(ESStateIn in) {
        effects.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int index = in.varInt();
            byte[] raw = in.bytes();
            InstantMoveEffectType<?> type = InstantMoveEffects.byIndex(index);
            if (type == null || effects.size() >= MAX_EFFECTS) {
                continue;
            }
            InstantMoveEffect effect = type.create();
            effect.read(ESStateBytes.reading(raw));
            effects.add(effect);
        }
    }
}
