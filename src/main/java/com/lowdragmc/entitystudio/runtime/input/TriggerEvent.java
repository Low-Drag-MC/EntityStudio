package com.lowdragmc.entitystudio.runtime.input;

/**
 * What an action did this tick — Unreal's {@code ETriggerEvent}.
 *
 * <p>A {@link TriggerState} is a level; this is the edge. Which one a consumer binds to is the difference between
 * "fires once when you press" ({@link #STARTED}) and "fires every tick you hold" ({@link #TRIGGERED}).
 *
 * <p>An action reports exactly one of these per tick, with one exception — hence {@link Internal}.
 */
public enum TriggerEvent {

    /** Nothing happened and nothing is being watched. */
    NONE,

    /** The condition is met. Fires every tick it stays met, unless the trigger says otherwise. */
    TRIGGERED,

    /**
     * Evaluation began. Fires once, on the way in.
     *
     * <p>Also fires on a tick that goes straight from nothing to triggered ({@link Internal#STARTED_AND_TRIGGERED}):
     * otherwise "press to jump" bound to {@code Started} would never fire, since a {@code Down} trigger reaches
     * {@code TRIGGERED} on the first tick without passing through {@code ONGOING}.
     */
    STARTED,

    /** Still being watched, still not met — a hold below its threshold. */
    ONGOING,

    /** Watched, then abandoned before it was met — a hold released early. */
    CANCELED,

    /**
     * It was met, and now it is not — a held button released.
     *
     * <p>Unreal's own warning: with several triggers on an action, one may report {@code Ongoing} on the tick another
     * stops triggering, and then only {@code Ongoing} is raised. Two actions with one trigger each are more
     * predictable than one with two.
     */
    COMPLETED;

    /**
     * The transition itself, before it is collapsed into one reportable event — Unreal's
     * {@code ETriggerEventInternal}. It exists for one case: a tick going from nothing to triggered fires both
     * {@link TriggerEvent#STARTED} and {@link TriggerEvent#TRIGGERED}. Everything else maps one to one.
     */
    public enum Internal {
        NONE,
        COMPLETED,
        STARTED,
        ONGOING,
        CANCELED,
        /** Nothing → triggered in one tick. Raises {@code Started} and {@code Triggered}. */
        STARTED_AND_TRIGGERED,
        TRIGGERED;

        /** What a consumer sees. */
        public TriggerEvent reported() {
            return switch (this) {
                case NONE -> TriggerEvent.NONE;
                case COMPLETED -> TriggerEvent.COMPLETED;
                case STARTED -> TriggerEvent.STARTED;
                case ONGOING -> TriggerEvent.ONGOING;
                case CANCELED -> TriggerEvent.CANCELED;
                case STARTED_AND_TRIGGERED, TRIGGERED -> TriggerEvent.TRIGGERED;
            };
        }

        /**
         * Whether a consumer bound to {@code bound} should fire: the reported event, plus the started half of a
         * same-tick start-and-trigger. Unreal's rule verbatim ({@code EnhancedPlayerInput.cpp:795}).
         */
        public boolean fires(TriggerEvent bound) {
            return bound == reported() || (bound == TriggerEvent.STARTED && this == STARTED_AND_TRIGGERED);
        }
    }

    /**
     * The transition from one state to the next — {@code UEnhancedPlayerInput::GetTriggerStateChangeEvent}
     * ({@code EnhancedPlayerInput.cpp:120}), transcribed.
     *
     * <pre>
     *   None      → Ongoing    = Started
     *   None      → Triggered  = Started + Triggered
     *   Ongoing   → None       = Canceled
     *   Ongoing   → Ongoing    = Ongoing
     *   Ongoing   → Triggered  = Triggered
     *   Triggered → Triggered  = Triggered      (not Started again)
     *   Triggered → Ongoing    = Ongoing
     *   Triggered → None       = Completed
     * </pre>
     */
    public static Internal transition(TriggerState from, TriggerState to) {
        return switch (from) {
            case NONE ->
                switch (to) {
                    case ONGOING -> Internal.STARTED;
                    case TRIGGERED -> Internal.STARTED_AND_TRIGGERED;
                    case NONE -> Internal.NONE;
                };
            case ONGOING ->
                switch (to) {
                    case NONE -> Internal.CANCELED;
                    case ONGOING -> Internal.ONGOING;
                    case TRIGGERED -> Internal.TRIGGERED;
                };
            case TRIGGERED ->
                switch (to) {
                    case TRIGGERED -> Internal.TRIGGERED;
                    case ONGOING -> Internal.ONGOING;
                    case NONE -> Internal.COMPLETED;
                };
        };
    }
}
