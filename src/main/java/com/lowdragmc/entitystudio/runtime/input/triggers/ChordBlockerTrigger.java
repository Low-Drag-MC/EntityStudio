package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.TriggerKind;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

/**
 * The inverse of a {@link ChordTrigger}: forbids this action while the named one is firing — Unreal's
 * {@code UInputTriggerChordBlocker}.
 *
 * <p>With "Space = jump" and "Shift+Space = dodge", the plain jump must stop while Shift is down, or Shift+Space does
 * both. Unreal inserts one automatically when it builds the mappings; here an author adds it, because the automatic
 * version needs a mapping graph we do not have, and a silent insertion is worse than a visible one.
 */
public final class ChordBlockerTrigger extends ChordTrigger {

    public static final String BLOCKER_ID = "es:chord_blocker";

    @Override
    public String id() {
        return BLOCKER_ID;
    }

    @Override
    public TriggerKind kind() {
        return TriggerKind.BLOCKER;
    }

    /** Says nothing for an idle key ({@link ChordTrigger}), so blocks nothing then either. */
    @Override
    public boolean blocks(TriggerState state) {
        return state == TriggerState.TRIGGERED;
    }

    @Override
    public InputTrigger copy() {
        ChordBlockerTrigger copy = new ChordBlockerTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.chordAction = chordAction;
        return copy;
    }
}
