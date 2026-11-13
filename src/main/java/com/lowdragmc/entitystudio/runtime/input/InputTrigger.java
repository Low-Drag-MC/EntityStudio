package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;

/**
 * A condition on when an action fires — Unreal's {@code UInputTrigger}.
 *
 * <p>An object in a registry, not a flag on the action, as a {@code MovementMode} is: "press", "hold for 0.4 s",
 * "double tap", "while crouching" and a third party's own are the same shape. Adding one is a class and a
 * registration.
 *
 * <p>Unlike {@code MovementMode}, which may not hold simulation state because a rollback would not restore it, a
 * trigger may: it runs once, on the machine with the keyboard, before the request is recorded, and a replay replays
 * the request rather than the trigger. So a hold remembers how long it has been held, as Unreal's
 * {@code UInputTriggerTimedBase::HeldDuration} does.
 *
 * <p>The cost is instancing: the asset holds the authored numbers and the runtime {@linkplain #copy() copies} one per
 * binding, so two bindings never share a hold timer. Unreal's {@code FInputActionInstance} likewise owns its own
 * {@code Triggers}.
 */
public abstract class InputTrigger {

    /**
     * How much value counts as "pressed" — {@code UInputTrigger::ActuationThreshold}. Compared against the
     * magnitude, so it means the same for a key and for a stick. Unreal's default, 0.5: a stick resting against its
     * dead zone must not read as held.
     */
    @Configurable(name = "es.input.actuation_threshold", tips = "es.input.actuation_threshold.tip")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float actuationThreshold = 0.5f;

    /**
     * The value this trigger was given at the previous evaluation — {@code UInputTrigger::LastValue}. Maintained by
     * {@link TriggerGroup} after every update, so an edge-detecting trigger keeps no copy of its own.
     */
    protected InputValue lastValue = InputValue.ZERO;

    /** Registry id — {@code "es:pressed"}, {@code "mymod:double_tap_while_running"}. */
    public abstract String id();

    /** How this combines with the action's other triggers. Explicit unless stated. */
    public TriggerKind kind() {
        return TriggerKind.EXPLICIT;
    }

    /**
     * Where this trigger stands, given this evaluation's value.
     *
     * <p>Called once per evaluation per binding, always, even when the group knows the action cannot fire: a skipped
     * trigger stops accumulating time, and a hold paused whenever something else blocks it never completes. Unreal
     * says the same ("No early outs permitted").
     */
    public abstract TriggerState update(TriggerContext context, InputValue value, float deltaSeconds);

    /**
     * Whether this trigger being in {@code state} forbids the action outright.
     *
     * <p>Separate from {@link TriggerKind#BLOCKER}: the kind says how this trigger's own state is folded in, this
     * says whether it vetoes everybody else's. A chord uses both (see {@code ChordTrigger}).
     */
    public boolean blocks(TriggerState state) {
        return false;
    }

    /** Whether the value is large enough to count as actuated — {@code UInputTrigger::IsActuated}. */
    public boolean isActuated(InputValue value) {
        return value.magnitudeSquared() >= actuationThreshold * actuationThreshold;
    }

    /** Records the value for the next evaluation's edge detection. Called by {@link TriggerGroup}. */
    final void rememberValue(InputValue value) {
        lastValue = value;
    }

    /** Forgets everything a run accumulated — what removing and re-adding a context does. */
    public void reset() {
        lastValue = InputValue.ZERO;
    }

    /**
     * What this instance would tell somebody debugging it, or empty — Unreal's {@code UInputTrigger::GetDebugState},
     * which {@code showdebug EnhancedInput} prints after each mapping and action. Asked of a binding's instanced copy
     * ({@link #copy}); the asset's own never runs.
     *
     * <p>Called every frame a debugger is open: format what is here, change nothing.
     */
    public String debugState() {
        return "";
    }

    /** The non-empty {@link #debugState}s of a chain, comma-joined as Unreal does — empty when none has any. */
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
     * An independent instance with the same authored numbers. Two bindings sharing one hold timer would advance it
     * from either key: a hold that sometimes completes early and cannot be reproduced.
     */
    public abstract InputTrigger copy();
}
