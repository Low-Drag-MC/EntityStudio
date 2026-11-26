package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerKind;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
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
 *
 * <p>It qualifies its own binding's key and never stands in for it: while that key is neither down nor just let go,
 * the chord says nothing and refuses nothing. Unreal gets the same by not evaluating such a mapping at all
 * ({@code ProcessActionMappingEvent} skips {@code EKeyEvent::None}); this runtime evaluates every binding every frame,
 * where a chord answering for an idle key fired its action, or started it, on the chord's key alone.
 */
public class ChordTrigger extends InputTrigger {

    public static final String ID = "es:chord";

    /**
     * The action that must be firing. Picked as every other action row picks one: typed, an id spelled wrong matched
     * nothing and said nothing.
     */
    @Configurable(name = "es.input.chord_action", tips = "es.input.chord_action.tip")
    @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    public AssetRef chordAction = AssetRef.EMPTY;

    /** Whether the last update found this binding's key idle — see the class note. */
    private boolean keyIdle = true;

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
        keyIdle = !value.isNonZero() && !lastValue.isNonZero();
        if (keyIdle) {
            return TriggerState.NONE;
        }
        return context.stateOf(chordAction.ref()) == TriggerState.TRIGGERED
                ? TriggerState.TRIGGERED
                : TriggerState.NONE;
    }

    @Override
    public boolean blocks(TriggerState state) {
        return !keyIdle && state != TriggerState.TRIGGERED;
    }

    @Override
    public void reset() {
        super.reset();
        keyIdle = true;
    }

    @Override
    public InputTrigger copy() {
        ChordTrigger copy = new ChordTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.chordAction = chordAction;
        return copy;
    }
}
