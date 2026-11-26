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

    /**
     * Seconds the action has spent being evaluated at all — {@code Ongoing} plus {@code Triggered}. On the evaluation
     * it is {@code Canceled} or {@code Completed}, how long the attempt lasted; 0 from the next one.
     */
    public float elapsedSeconds() {
        return elapsedProcessedSeconds;
    }

    /**
     * Seconds it has spent actually triggering. On the evaluation it is {@code Completed}, how long it triggered; 0
     * from the next one, and on any evaluation that is not {@code Triggered} or {@code Completed}.
     */
    public float triggeredSeconds() {
        return elapsedTriggeredSeconds;
    }

    void set(InputValue value, TriggerState state, TriggerEvent.Internal event, float deltaSeconds) {
        // The clocks are per attempt, reset where Unreal resets them: after the evaluation that ended the attempt has
        // been heard (EvaluateInputDelegates, after its delegates). Reset as it ended, a release handler read 0 for
        // "how long was it held"; left running, the next attempt would start from the last one's number.
        TriggerEvent previous = this.event.reported();
        if (previous == TriggerEvent.NONE || previous == TriggerEvent.CANCELED || previous == TriggerEvent.COMPLETED) {
            elapsedProcessedSeconds = 0f;
        }
        if (previous != TriggerEvent.TRIGGERED) {
            elapsedTriggeredSeconds = 0f;
        }
        this.value = value;
        this.state = state;
        this.event = event;
        elapsedProcessedSeconds += state != TriggerState.NONE ? deltaSeconds : 0f;
        elapsedTriggeredSeconds += event.reported() == TriggerEvent.TRIGGERED ? deltaSeconds : 0f;
    }

    void reset() {
        value = InputValue.ZERO;
        state = TriggerState.NONE;
        event = TriggerEvent.Internal.NONE;
        elapsedProcessedSeconds = 0f;
        elapsedTriggeredSeconds = 0f;
    }
}
