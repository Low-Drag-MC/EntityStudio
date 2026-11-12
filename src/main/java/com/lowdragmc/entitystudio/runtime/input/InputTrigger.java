package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;

/**
 * A condition on when an action fires — Unreal's {@code UInputTrigger} ({@code InputTriggers.h:113}).
 *
 * <p>An object in a registry, not a flag on the action, for the same reason a
 * {@code MovementMode} is: "press", "hold for 0.4s", "double tap", "while crouching" and whatever a
 * third party wants are the same shape, and the shape is <i>this</i>. Adding one is a class and a
 * registration; nothing in this package is touched.
 *
 * <h2>An instance is per binding, and it holds state</h2>
 *
 * <p><b>Deliberately unlike {@code MovementMode}</b>, which is forbidden from holding simulation
 * state because a rollback would not restore it. A trigger is on the other side of that line: it
 * runs once, on the one machine with the keyboard, <i>before</i> the request is recorded — and a
 * replay replays the recorded request rather than re-running the trigger. So a hold may remember how
 * long it has been held, exactly as {@code UInputTriggerTimedBase::HeldDuration} does.
 *
 * <p>What that costs is instancing: the asset holds the authored numbers and the runtime
 * {@linkplain #copy() copies} one per binding, because two contexts mapping the same action to two
 * keys must not share a hold timer. Unreal does the same — {@code FInputActionInstance} owns its own
 * {@code Triggers} array.
 */
public abstract class InputTrigger {

    /**
     * How much value counts as "pressed" — {@code UInputTrigger::ActuationThreshold}.
     *
     * <p>Compared against the <b>magnitude</b>, so it means the same thing for a key (1 or 0) and
     * for a stick pushed a third of the way. Epic's default is 0.5 and so is this: a stick resting
     * against its dead zone must not read as held.
     */
    @Configurable(name = "es.input.actuation_threshold", tips = "es.input.actuation_threshold.tip")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float actuationThreshold = 0.5f;

    /**
     * The value this trigger was given last tick.
     *
     * <p>Maintained by {@link TriggerGroup} after every update, so an edge-detecting trigger does
     * not have to keep its own copy — {@code UInputTrigger::LastValue}, same job, same owner.
     */
    protected InputValue lastValue = InputValue.ZERO;

    /** Registry id — {@code "es:pressed"}, {@code "mymod:double_tap_while_running"}. */
    public abstract String id();

    /** How this combines with the action's other triggers. Explicit unless stated. */
    public TriggerKind kind() {
        return TriggerKind.EXPLICIT;
    }

    /**
     * Where this trigger stands, given this tick's value.
     *
     * <p>Called once per tick per binding, <b>always</b>, even when the group already knows the
     * action cannot fire: a trigger that is skipped stops accumulating time, and a hold that pauses
     * whenever something else blocks it is a hold that never completes. Unreal's implementation
     * carries the same comment ("No early outs permitted").
     */
    public abstract TriggerState update(TriggerContext context, InputValue value, float deltaSeconds);

    /**
     * Whether this trigger being in {@code state} forbids the action outright.
     *
     * <p>Separate from {@link TriggerKind#BLOCKER} because the two answer different questions: the
     * kind says how a trigger's <i>own</i> state is folded in, this says whether it vetoes everybody
     * else's. A chord uses both — implicit so the action needs it, and blocking so a key that is
     * only meaningful as part of the chord does not also fire the unchorded action.
     */
    public boolean blocks(TriggerState state) {
        return false;
    }

    /** Whether the value is large enough to count as actuated — {@code UInputTrigger::IsActuated}. */
    public boolean isActuated(InputValue value) {
        return value.magnitudeSquared() >= actuationThreshold * actuationThreshold;
    }

    /** Records the value for the next tick's edge detection. Called by {@link TriggerGroup}. */
    final void rememberValue(InputValue value) {
        lastValue = value;
    }

    /** Forgets everything a run accumulated — what removing and re-adding a context does. */
    public void reset() {
        lastValue = InputValue.ZERO;
    }

    /**
     * <b>What this instance would tell somebody debugging it</b>, or empty for nothing worth saying —
     * Unreal's {@code UInputTrigger::GetDebugState} ({@code InputTriggers.h:202}), which
     * {@code showdebug EnhancedInput} prints after each mapping and after each action. Asked of the
     * instanced copy a binding owns ({@link #copy}): the asset's own never runs, so it has nothing to say.
     *
     * <p>⚠️ Called while a debugger draws, every frame it is open: format what is already here, change
     * nothing.
     */
    public String debugState() {
        return "";
    }

    /**
     * The non-empty {@link #debugState}s of a chain, joined as Unreal joins them
     * ({@code EnhancedInputSubsystemInterfaceDebug.cpp:296-310}) — empty when none has anything to say.
     */
    public static String debugStates(List<? extends InputTrigger> chain) {
        StringBuilder joined = null;
        for (int i = 0; i < chain.size(); i++) {
            String state = chain.get(i).debugState();
            if (state.isEmpty()) {
                continue;
            }
            if (joined == null) {
                joined = new StringBuilder(state);
            } else {
                joined.append(", ").append(state);
            }
        }
        return joined == null ? "" : joined.toString();
    }

    /**
     * An independent instance with the same authored numbers.
     *
     * <p>Every trigger has to implement it, and the reason is the state above: two bindings sharing
     * one hold timer means pressing either key advances both, which reads as a hold that sometimes
     * completes early and cannot be reproduced.
     */
    public abstract InputTrigger copy();
}
