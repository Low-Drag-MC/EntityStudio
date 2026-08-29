package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.TriggerKind;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

/**
 * The inverse of a {@link ChordTrigger}: forbids this action <b>while</b> the named one is firing —
 * Unreal's {@code UInputTriggerChordBlocker}.
 *
 * <p>The half of a chord that is easy to forget. With "Space = jump" and "Shift+Space = dodge", the
 * plain jump must stop firing while Shift is down, or holding Shift and pressing Space does both.
 * Unreal generates one of these automatically when it builds the mappings; here it is a trigger an
 * author adds, because the automatic version needs a mapping graph we do not have and a silent
 * insertion is worse than a visible one.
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
