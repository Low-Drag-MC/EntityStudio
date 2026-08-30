package com.lowdragmc.entitystudio.runtime.input;

/**
 * What one action is worth right now, and what it just did — Unreal's {@code FInputActionInstance}
 * ({@code InputAction.h:207}).
 *
 * <p><b>Per player, not per asset.</b> The asset says what an action means; this is one runtime's
 * answer about it. Two prefabs on two entities on one client would have two of these.
 *
 * <p>This is what a producer reads. Note that it answers more than "is it down": the elapsed times
 * are what lets a charged attack be authored without the blueprint keeping its own timer, and
 * keeping the timer here rather than there is what makes it survive the blueprint being reloaded.
 */
public final class ActionInstance {

    private InputValue value = InputValue.ZERO;
    private TriggerState state = TriggerState.NONE;
    private TriggerEvent.Internal event = TriggerEvent.Internal.NONE;
    private float elapsedProcessedSeconds;
    private float elapsedTriggeredSeconds;

    /**
     * <b>Every {@link TriggerEvent} this action has fired since the last snapshot consumed it</b>, as
     * a bit per ordinal.
     *
     * <p>⚠️ <b>The state above is maintained on the frame clock; the request is a snapshot on the
     * simulation tick.</b> So a whole press can start, trigger and complete between two snapshots,
     * and {@link #event()} — which is only ever the last <i>frame's</i> transition — would report
     * nothing about it. A union is the only thing a snapshot can honestly read.
     *
     * <p>It is the same problem {@code ClientKeyEdges} solves one layer down, and for the same
     * reason: a tap is shorter than the gap between the things that look at it.
     */
    private int firedSinceSnapshot;

    /**
     * The modified, accumulated value.
     *
     * <p>⚠️ <b>Reported even when the action is not triggering</b>, unlike Unreal's
     * {@code GetValue()}, which zeroes it unless the event is {@code Triggered}. The difference
     * matters for the {@code Ongoing} case this project cares about: a hold that is halfway to prone
     * wants to draw a progress bar from the same value it will act on, and an author who has to
     * remember which accessor zeroes it will pick wrong. Whether the action <i>fired</i> is
     * {@link #event()}, and it says so unambiguously.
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
     * Whether {@code bound} fired at any point since the last snapshot — see
     * {@link #firedSinceSnapshot}.
     *
     * <p>This is what a consumer running on the <b>simulation</b> clock asks. One running on the
     * frame clock asks {@link #fires} instead, because it is there at the moment it happens and
     * wants that frame's transition rather than everything since some other clock last looked.
     */
    public boolean firedSinceSnapshot(TriggerEvent bound) {
        return (firedSinceSnapshot & bit(bound)) != 0;
    }

    /**
     * Forgets what fired. Called by the runtime at the simulation-tick boundary, <b>never by a
     * consumer</b>: two producers on one entity read the same instance, and whichever ran first
     * would otherwise eat the other's events.
     */
    void clearSinceSnapshot() {
        firedSinceSnapshot = 0;
    }

    private static int bit(TriggerEvent event) {
        return 1 << event.ordinal();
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
        // ⚠️ Every event this transition fires, not just the reported one: a press that both starts
        // and triggers on one frame has done both, and a snapshot bound to Started must see it —
        // see TriggerEvent.Internal.STARTED_AND_TRIGGERED.
        for (TriggerEvent candidate : TriggerEvent.values()) {
            if (candidate != TriggerEvent.NONE && event.fires(candidate)) {
                firedSinceSnapshot |= bit(candidate);
            }
        }
        elapsedProcessedSeconds += state != TriggerState.NONE ? deltaSeconds : 0f;
        elapsedTriggeredSeconds += event.reported() == TriggerEvent.TRIGGERED ? deltaSeconds : 0f;
        if (state == TriggerState.NONE) {
            // back to nothing: the clocks are about this attempt, not about the session. Leaving
            // them running would make "how long has this been held" answer with a number from the
            // last time it was held, which is worse than zero because it looks plausible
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
        firedSinceSnapshot = 0;
    }
}
