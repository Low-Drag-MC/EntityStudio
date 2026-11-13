package com.lowdragmc.entitystudio.runtime.input;

/**
 * What one action is worth right now, and what it just did — Unreal's {@code FInputActionInstance}.
 *
 * <p>One per action on a client: {@code ESInputRuntime} keeps one runtime per action, fed by the local player's input
 * contexts.
 *
 * <p>What a producer reads. The elapsed times let a charged attack be authored without the graph keeping its own
 * timer, and kept here the timer survives the graph being reloaded.
 */
public final class ActionInstance {

    private InputValue value = InputValue.ZERO;
    private TriggerState state = TriggerState.NONE;
    private TriggerEvent.Internal event = TriggerEvent.Internal.NONE;
    private float elapsedProcessedSeconds;
    private float elapsedTriggeredSeconds;

    /**
     * The modified, accumulated value.
     *
     * <p>Reported even when the action is not triggering, unlike Unreal's {@code GetValue()}, which zeroes it unless
     * the event is {@code Triggered}: a hold halfway to firing draws its progress bar from the value it will act on.
     * Whether the action fired is {@link #event()}.
     */
    public InputValue value() {
        return value;
    }

    public TriggerState state() {
        return state;
    }

    /** What a consumer bound to a single event sees. */
    public TriggerEvent event() {
        return event.reported();
    }

    /** Whether a consumer bound to {@code bound} fires this tick — see {@link TriggerEvent.Internal}. */
    public boolean fires(TriggerEvent bound) {
        return event.fires(bound);
    }

    /** Seconds the action has spent being evaluated at all — {@code Ongoing} plus {@code Triggered}. */
    public float elapsedSeconds() {
        return elapsedProcessedSeconds;
    }

    /** Seconds it has spent actually triggering. */
    public float triggeredSeconds() {
        return elapsedTriggeredSeconds;
    }

    void set(InputValue value, TriggerState state, TriggerEvent.Internal event, float deltaSeconds) {
        this.value = value;
        this.state = state;
        this.event = event;
        elapsedProcessedSeconds += state != TriggerState.NONE ? deltaSeconds : 0f;
        elapsedTriggeredSeconds += event.reported() == TriggerEvent.TRIGGERED ? deltaSeconds : 0f;
        if (state == TriggerState.NONE) {
            // the clocks are per attempt: left running, "how long has this been held" would answer with a
            // plausible-looking number from the last hold
            elapsedProcessedSeconds = 0f;
            elapsedTriggeredSeconds = 0f;
        }
    }

    void reset() {
        value = InputValue.ZERO;
        state = TriggerState.NONE;
        event = TriggerEvent.Internal.NONE;
        elapsedProcessedSeconds = 0f;
        elapsedTriggeredSeconds = 0f;
    }
}
