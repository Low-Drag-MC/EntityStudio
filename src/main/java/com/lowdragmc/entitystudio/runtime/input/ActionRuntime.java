package com.lowdragmc.entitystudio.runtime.input;

import java.util.ArrayList;
import java.util.List;

/**
 * One action being evaluated, tick by tick — the arithmetic half of Unreal's
 * {@code UEnhancedPlayerInput}, with the device and the subsystem left out.
 *
 * <p>The whole evaluation, in the order Unreal does it
 * ({@code ProcessActionMappingEvent} plus the post-tick loop, {@code EnhancedPlayerInput.cpp}):
 *
 * <ol>
 *   <li>{@link #beginEvaluation} — forget the last evaluation's value and fold.</li>
 *   <li>{@link #feed} once per mapping: the mapping's modifiers, then the mapping's triggers into a
 *       <b>fresh</b> fold, then the value accumulated into the action's.</li>
 *   <li>{@link #endEvaluation} — the action's modifiers, then the action's triggers, then the state
 *       becomes an event.</li>
 * </ol>
 *
 * <p>Two details in there are not obvious and both are copied deliberately:
 *
 * <ul>
 *   <li><b>Each mapping folds into its own group, and the "most interesting" one is kept.</b> Two
 *       keys bound to one action are alternatives, not a conjunction — a hold on the gamepad must
 *       not be held back by the idle keyboard.</li>
 *   <li><b>The action's own triggers cannot raise the answer above the mapping's.</b> If a mapping
 *       brought triggers, the final state is the <i>lesser</i> of the two. Without it, an action
 *       carrying a plain {@code Down} would fire immediately however the key was qualified, which
 *       makes per-mapping triggers decorative.</li>
 * </ul>
 *
 * <p>Instanced per action per runtime, and it <b>owns copies</b> of the triggers and modifiers from
 * the definitions: they hold timers, and two runtimes sharing one hold timer is a hold that
 * completes when somebody else's finger does.
 */
public final class ActionRuntime {

    private final InputActionDef def;
    private final List<InputTrigger> triggers = new ArrayList<>();
    private final List<InputModifier> modifiers = new ArrayList<>();
    private final ActionInstance instance = new ActionInstance();

    /** The fold retained across mappings — the winner of {@link TriggerGroup#atLeastAsFarAs}. */
    private final TriggerGroup best = new TriggerGroup();
    /** Scratch for one mapping, so the winner is chosen rather than merged. */
    private final TriggerGroup scratch = new TriggerGroup();

    private InputValue accumulated = InputValue.ZERO;
    private boolean fedThisTick;

    public ActionRuntime(InputActionDef def) {
        this.def = def;
        for (InputTrigger trigger : def.triggers()) {
            triggers.add(trigger.copy());
        }
        for (InputModifier modifier : def.modifiers()) {
            modifiers.add(modifier.copy());
        }
    }

    public ActionInstance instance() {
        return instance;
    }

    /**
     * What the action's own triggers — the instanced copies, which hold the timers — say of themselves: the
     * end of the action's line in Unreal's {@code showdebug EnhancedInput}
     * ({@code EnhancedInputSubsystemInterfaceDebug.cpp:395}). For the debugger; formats, changes nothing.
     */
    public String triggerDebugState() {
        return InputTrigger.debugStates(triggers);
    }

    /**
     * Forgets the last evaluation's fold. Called once per <b>frame</b>, before any mapping is fed.
     *
     * <p>⚠️ Named for the tick once, and that was accurate then: evaluation ran on the simulation
     * clock. It runs on the frame clock now, the way Unreal's does, and a method called
     * {@code beginTick} that runs two hundred times a second is the kind of name somebody reasons
     * from and gets wrong.
     */
    public void beginEvaluation() {
        accumulated = new InputValue(0f, 0f, 0f, def.valueType());
        best.reset();
        fedThisTick = false;
    }

    /**
     * Folds in one mapping's contribution.
     *
     * @param boundTriggers  the binding's own trigger chain — <b>instanced</b>, not the definition's
     * @param boundModifiers likewise
     * @param raw            what the device said, before anything is applied to it
     */
    public void feed(TriggerContext context, List<InputTrigger> boundTriggers,
                     List<InputModifier> boundModifiers, InputValue raw, float deltaSeconds) {
        fedThisTick = true;
        InputValue modified = applyModifiers(boundModifiers, raw.as(def.valueType()), deltaSeconds);

        scratch.reset();
        scratch.evaluate(context, boundTriggers, modified, deltaSeconds);
        // what a bare non-zero value means when this mapping declared no triggers at all
        scratch.setStateForNoTriggers(
                modified.isNonZero() ? TriggerState.TRIGGERED : TriggerState.NONE);
        scratch.setMappingTriggersApplied(!boundTriggers.isEmpty());

        if (modified.isNonZero()) {
            accumulated = accumulate(accumulated, modified);
        }
        if (scratch.atLeastAsFarAs(best)) {
            best.copyFrom(scratch);
        }
    }

    /**
     * Runs the action's own chains and turns the result into an event.
     *
     * @return the instance, for the caller that is about to read it
     */
    public ActionInstance endEvaluation(TriggerContext context, float deltaSeconds) {
        return endEvaluation(context, deltaSeconds, false);
    }

    /**
     * The same, and with {@code withheld} the game does not have the input — a screen has it — so
     * nothing triggers: the triggers are still evaluated, so their own state stays true to the keys,
     * and the answer is then none. Unreal's rule for a paused game
     * ({@code EnhancedPlayerInput.cpp:697-701}, "We must always call EvaluateTriggers to update any
     * internal state, even when paused"), for the thing that pauses a game here.
     *
     * <p>⚠️ Stricter than Unreal on purpose: Unreal lets an action in progress when the viewport loses
     * focus fire Triggered once more ({@code bSendTriggeredEventsWhenInputIsFlushed}, on by default,
     * {@code EnhancedInputDeveloperSettings.cpp:16}) — a tap begun just before a menu opened would go
     * off as it opened. Vanilla never attacks because a screen came up, and neither does this. An action
     * that was triggering ends; one that was on its way is cancelled.
     */
    public ActionInstance endEvaluation(TriggerContext context, float deltaSeconds, boolean withheld) {
        TriggerState state = TriggerState.NONE;
        InputValue value = new InputValue(0f, 0f, 0f, def.valueType());

        if (fedThisTick) {
            value = applyModifiers(modifiers, accumulated, deltaSeconds);
            // ⚠️ Unconditionally, and this is a deliberate deviation. Unreal only re-derives the
            // no-trigger state when the ACTION's modifiers changed the value
            // (EnhancedPlayerInput.cpp: `if(ActionData.Value != RawValue)`), which leaves the
            // per-mapping answer standing when they did not — so an action with no triggers anywhere
            // reports Triggered whenever ANY mapping was non-zero, even if they cancelled out. Hold
            // W and S on a WASD action and the value is (0,0) while the action fires every tick;
            // anything bound to "on Move triggered" then runs while the character stands still.
            // The documented rule is "always fire, unless value is 0", and this is that rule.
            best.setStateForNoTriggers(
                    value.isNonZero() ? TriggerState.TRIGGERED : TriggerState.NONE);
            TriggerState fromMappings = best.state();
            state = best.evaluate(context, triggers, value, deltaSeconds);
            if (best.mappingTriggersApplied()) {
                // the action may qualify further, never less: see the class note
                state = state.ordinal() <= fromMappings.ordinal() ? state : fromMappings;
            }
        }
        if (withheld) {
            state = TriggerState.NONE;
        }

        TriggerEvent.Internal event = TriggerEvent.transition(instance.state(), state);
        instance.set(value, state, event, deltaSeconds);
        return instance;
    }

    /** Forgets every timer — what removing the last context that wanted this action does. */
    public void reset() {
        triggers.forEach(InputTrigger::reset);
        modifiers.forEach(InputModifier::reset);
        instance.reset();
        best.reset();
        accumulated = InputValue.ZERO;
        fedThisTick = false;
    }

    private InputValue accumulate(InputValue merged, InputValue incoming) {
        int components = def.valueType().components();
        float[] out = {merged.x(), merged.y(), merged.z()};
        for (int i = 0; i < components; i++) {
            float value = incoming.component(i);
            if (def.accumulation() == ActionAccumulation.CUMULATIVE) {
                out[i] += value;
            } else if (Math.abs(value) >= Math.abs(out[i])) {
                out[i] = value;
            }
        }
        return new InputValue(out[0], out[1], out[2], def.valueType());
    }

    /**
     * Folds a chain, converting back to the action's type after every step.
     *
     * <p>The conversion is Unreal's rule and it is not cosmetic: a swizzle on a 1D action would
     * otherwise leave a value in a component nothing downstream reads, and the next modifier in the
     * chain would work on it.
     */
    private InputValue applyModifiers(List<InputModifier> chain, InputValue value,
                                      float deltaSeconds) {
        InputValue current = value;
        for (int i = 0; i < chain.size(); i++) {
            current = chain.get(i).modify(current, deltaSeconds).as(def.valueType());
        }
        return current;
    }
}
