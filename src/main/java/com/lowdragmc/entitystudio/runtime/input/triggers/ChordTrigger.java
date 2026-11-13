package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerKind;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Only lets the action fire while another action is firing — Unreal's {@code UInputTriggerChordAction}.
 * "Shift + Space", "while aiming".
 *
 * <p>Implicit and blocking, both. Implicit so the action needs it; blocking so that while the chord is not held the
 * action is refused outright rather than merely unsatisfied — otherwise, with other explicit triggers on the action,
 * "Shift+Space" would fire from Space alone.
 *
 * <p>Reads the other action's state, which may be the previous frame's (see {@link TriggerContext#stateOf}), so a
 * chord can react a frame late, as in Unreal. Chord on a held modifier, not on a one-frame pulse.
 */
public class ChordTrigger extends InputTrigger {

    public static final String ID = "es:chord";

    /** The action that must be firing, by id. */
    @Configurable(name = "es.input.chord_action", tips = "es.input.chord_action.tip")
    public String chordAction = "";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerKind kind() {
        return TriggerKind.IMPLICIT;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        return context.stateOf(chordAction) == TriggerState.TRIGGERED ? TriggerState.TRIGGERED : TriggerState.NONE;
    }

    @Override
    public boolean blocks(TriggerState state) {
        return state != TriggerState.TRIGGERED;
    }

    @Override
    public InputTrigger copy() {
        ChordTrigger copy = new ChordTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.chordAction = chordAction;
        return copy;
    }
}
