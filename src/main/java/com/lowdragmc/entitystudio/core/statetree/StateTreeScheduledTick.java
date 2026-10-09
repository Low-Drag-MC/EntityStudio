package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>When a tree wants its next tick</b> — Unreal's {@code FStateTreeScheduledTick} ({@code StateTreeExecutionTypes.h:811-861},
 * {@code .cpp:214-262}): a delta time with Unreal's encodings — 0 every frame, 1e-4 the next frame only, a larger value a tick
 * rate, ≥ 8388608 asleep until something wakes it — and the reason, for the debugger.
 */
public record StateTreeScheduledTick(float nextDeltaTime, Reason reason) {

    /** Unreal's {@code UE_FLOAT_NON_FRACTIONAL}. */
    private static final float SLEEP = 8388608.0f;
    /** Unreal's {@code UE_KINDA_SMALL_NUMBER}. */
    private static final float NEXT_FRAME = 1.0e-4f;

    /** Unreal's {@code ETickReason} ({@code StateTreeExecutionTypes.h:783-808}). */
    public enum Reason {
        NONE,
        SCHEDULED_TICK_REQUEST,
        FORCED,
        STATE_CUSTOM_TICK_RATE,
        TASK_TICKING,
        TRANSITION_TICKING,
        TRANSITION_REQUEST,
        EVENT,
        COMPLETED_STATE,
        DELAYED_TRANSITION,
        DELEGATE
    }

    public static StateTreeScheduledTick sleep() {
        return new StateTreeScheduledTick(SLEEP, Reason.NONE);
    }

    public static StateTreeScheduledTick everyFrames(Reason reason) {
        return new StateTreeScheduledTick(0.0f, reason);
    }

    public static StateTreeScheduledTick nextFrame(Reason reason) {
        return new StateTreeScheduledTick(NEXT_FRAME, reason);
    }

    /** Unreal's {@code MakeCustomTickRate}: a positive rate, or every frame. */
    public static StateTreeScheduledTick customTickRate(float deltaTime, Reason reason) {
        return deltaTime > 0.0f ? new StateTreeScheduledTick(deltaTime, reason) : everyFrames(reason);
    }

    public boolean shouldSleep() {
        return nextDeltaTime >= SLEEP;
    }

    public boolean shouldTickEveryFrames() {
        return nextDeltaTime == 0.0f;
    }

    public boolean shouldTickOnceNextFrame() {
        return nextDeltaTime == NEXT_FRAME;
    }

    public boolean hasCustomTickRate() {
        return nextDeltaTime > 0.0f;
    }

    public float tickRate() {
        return nextDeltaTime;
    }
}
