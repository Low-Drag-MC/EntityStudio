package com.lowdragmc.entitystudio.runtime.input;

import java.util.ArrayList;
import java.util.List;

/**
 * One action being evaluated — the arithmetic half of Unreal's {@code UEnhancedPlayerInput}, without the device and
 * the subsystem.
 *
 * <p>One evaluation, in Unreal's order ({@code ProcessActionMappingEvent} plus the post-tick loop):
 *
 * <ol>
 *   <li>{@link #beginEvaluation}: forget the last value and fold.
 *   <li>{@link #feed} once per mapping: the mapping's modifiers, its triggers into a fresh fold, then the value
 *       accumulated into the action's.
 *   <li>{@link #endEvaluation}: the action's modifiers, its triggers, then the state becomes an event.
 * </ol>
 *
 * <p>Two details copied from Unreal on purpose:
 *
 * <ul>
 *   <li>Each mapping folds into its own group and the most interesting is kept: two keys on one action are
 *       alternatives, so a hold on the gamepad is not held back by the idle keyboard.
 *   <li>The action's own triggers cannot raise the answer above the mapping's: if a mapping brought triggers, the
 *       final state is the lesser of the two. Otherwise a plain {@code Down} on the action would fire however the key
 *       was qualified.
 * </ul>
 *
 * <p>Owns copies of the definition's triggers and modifiers: they hold timers, and a timer shared between runtimes
 * completes a hold when somebody else's finger does.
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
     * What the action's own (instanced) triggers say of themselves: the end of the action's line in Unreal's
     * {@code showdebug EnhancedInput}. For the debugger; changes nothing.
     */
    public String triggerDebugState() {
        return InputTrigger.debugStates(triggers);
    }

    /**
     * Forgets the last evaluation's fold. Called before any mapping is fed, once per rendered frame as in Unreal —
     * not per simulation tick.
     */
    public void beginEvaluation() {
        accumulated = new InputValue(0f, 0f, 0f, def.valueType());
        best.reset();
        fedThisTick = false;
    }

    /**
     * Folds in one mapping's contribution.
     *
     * @param boundTriggers  the binding's own trigger chain — instanced, not the definition's
     * @param boundModifiers likewise
     * @param raw            what the device said, before anything is applied to it
     */
    public void feed(
            TriggerContext context,
            List<InputTrigger> boundTriggers,
            List<InputModifier> boundModifiers,
            InputValue raw,
            float deltaSeconds) {
        fedThisTick = true;
        InputValue modified = applyModifiers(boundModifiers, raw.as(def.valueType()), deltaSeconds);

        scratch.reset();
        scratch.evaluate(context, boundTriggers, modified, deltaSeconds);
        // what a bare non-zero value means when this mapping declared no triggers at all
        scratch.setStateForNoTriggers(modified.isNonZero() ? TriggerState.TRIGGERED : TriggerState.NONE);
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
     * The same; with {@code withheld} a screen has the input, so nothing triggers. The triggers are still evaluated,
     * so their own state stays true to the keys — Unreal's rule for a paused game ("We must always call
     * EvaluateTriggers to update any internal state, even when paused").
     *
     * <p>Stricter than Unreal on purpose: Unreal lets an action in progress fire Triggered once more when the viewport
     * loses focus ({@code bSendTriggeredEventsWhenInputIsFlushed}, on by default), so a tap begun just before a menu
     * opened would go off. Vanilla never attacks because a screen came up, and neither does this: a triggering action
     * completes, one on its way is cancelled.
     */
    public ActionInstance endEvaluation(TriggerContext context, float deltaSeconds, boolean withheld) {
        TriggerState state = TriggerState.NONE;
        InputValue value = new InputValue(0f, 0f, 0f, def.valueType());

        if (fedThisTick) {
            value = applyModifiers(modifiers, accumulated, deltaSeconds);
            // Unconditionally, deviating from Unreal on purpose. Unreal re-derives the no-trigger state only when the
            // action's modifiers changed the value, so an action with no triggers anywhere reports Triggered whenever
            // any mapping was non-zero, even if they cancelled: W and S held on Move give (0,0) while "on Move
            // triggered" runs every frame. Unreal's documented rule is "always fire, unless value is 0"; this is it.
            best.setStateForNoTriggers(value.isNonZero() ? TriggerState.TRIGGERED : TriggerState.NONE);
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

    /** Folds a chain, converting back to the action's type after every step (see {@link InputModifier#modify}). */
    private InputValue applyModifiers(List<InputModifier> chain, InputValue value, float deltaSeconds) {
        InputValue current = value;
        for (int i = 0; i < chain.size(); i++) {
            current = chain.get(i).modify(current, deltaSeconds).as(def.valueType());
        }
        return current;
    }
}
