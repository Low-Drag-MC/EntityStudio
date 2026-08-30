package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerKind;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Only lets the action fire while another action is firing — Unreal's
 * {@code UInputTriggerChordAction}. "Shift + Space", "while aiming".
 *
 * <p><b>Implicit and blocking, both.</b> Implicit so the action <i>needs</i> it; blocking so that on
 * a tick where the chord is not held, this action is refused outright rather than merely
 * unsatisfied. The difference shows when the action has other explicit triggers: without the block,
 * "Shift+Space" would fire from Space alone the moment any explicit trigger was met.
 *
 * <p>⚠️ <b>It reads the other action's state, which may be last tick's.</b> Actions are evaluated in
 * an order nothing guarantees, so a chord can react a frame late — this is true in Unreal too, and
 * the alternative (ordering the evaluation by dependency) buys one frame at the cost of a cycle
 * check nobody would maintain. Chord on a held modifier, not on a one-tick pulse.
 */
public class ChordTrigger extends InputTrigger {

    public static final String ID = "es:chord";

    /** The action that must be firing. An id, because {@code core} may not name a resource. */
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
        return context.stateOf(chordAction) == TriggerState.TRIGGERED
                ? TriggerState.TRIGGERED : TriggerState.NONE;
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
