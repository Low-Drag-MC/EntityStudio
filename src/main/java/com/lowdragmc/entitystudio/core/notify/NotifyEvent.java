package com.lowdragmc.entitystudio.core.notify;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * One notify on a clip or a montage — Unreal's {@code FAnimNotifyEvent}
 * ({@code AnimTypes.h:276-433}), field for field where the field earns its place.
 *
 * <p><b>A point or a window.</b> {@code duration == 0} is a point: it fires once as the playhead
 * crosses {@code time}. {@code duration > 0} is a <i>state</i>: it begins when the playhead enters
 * {@code [time, time + duration)}, ticks every dispatch it is inside, and ends when it leaves —
 * see {@link NotifyPhase}. Unreal tells the two apart by whether {@code NotifyStateClass} is set;
 * here the duration says it, so a named notify can be a window too (a decision recorded in doc 24
 * §3.4 — Unreal's named notifies are points only).
 *
 * <p>⚠️ <b>The branching-point path uses the other half-open convention</b>, and that is Unreal's
 * own split rather than ours: {@code MontageInstance.updateActiveStateBranchingPoints} treats a
 * window as active on {@code (time, endTime]}. A branching point is evaluated at the sub-step
 * boundary the montage lands on, so a step that arrives exactly at {@code time} has not entered it
 * yet, and one that lands exactly on the end is still inside.
 *
 * <p><b>Two ways to be handled.</b> A {@link #handler} runs it; without one it is <i>named</i>, and
 * the Animation Blueprint's Event Graph gets it under {@link #name} — Unreal's
 * {@code AnimNotify_<Name>} function. The two are exclusive, as in
 * {@code UAnimInstance::TriggerSingleAnimNotify} ({@code AnimInstance.cpp:2047-2124}): the object
 * if there is one, else the name.
 *
 * <p><b>{@link #args} is on the event, not the handler.</b> A footstep wants a surface and a volume
 * whoever handles it, and structured data is what both a graph and a Java handler can read without
 * inventing a parser — the Event Graph exposes it on the {@code On Anim Notify} pins, a handler
 * reads it from its {@link NotifyContext#args()}. Copied on the way in and out: a mutable compound
 * handed out by a record would not be the value type the record claims to be.
 *
 * <p><b>{@link #sameWindow} is what the dispatcher tracks a state by</b> — not identity, not the
 * record's {@code equals}. See there for why; {@code equals} exists for tests and the editor.
 *
 * @param time                     seconds from the start of the clip; the montage's own time on a montage track
 * @param duration                 seconds; {@code 0} for a point
 * @param track                    Unreal's {@code TrackIndex}: the editor lane, <b>and</b> the order two notifies at
 *                                 the same time fire in ({@code Clip} sorts by time then track)
 * @param name                     what the Event Graph listens for, and what the editor shows
 * @param args                     structured data the author attached
 * @param handler                  what runs it, or {@code null} for a named notify
 * @param triggerWeightThreshold   the animation's share of the pose below which this does not fire —
 *                                 Unreal's {@code TriggerWeightThreshold}, checked at queue time
 * @param triggerChance            {@code [0, 1]}; points only, a state never rolls
 *                                 ({@code AnimNotifyQueue.cpp:48-51})
 * @param triggerOnDedicatedServer {@code false} skips it where nothing is drawn — a sound has no listener there
 * @param triggerOnFollower        {@code true} fires it from a sync-group follower too; by default only the
 *                                 leader's notifies fire ({@code AnimNotifyQueue.cpp:60})
 * @param tickType                 see {@link NotifyTickType}; a clip player treats every notify as queued
 */
public record NotifyEvent(
        float time,
        float duration,
        int track,
        String name,
        CompoundTag args,
        @Nullable NotifyHandler handler,
        float triggerWeightThreshold,
        float triggerChance,
        boolean triggerOnDedicatedServer,
        boolean triggerOnFollower,
        NotifyTickType tickType) {

    /**
     * The default {@link #triggerWeightThreshold}: the same number the pose graph prunes a branch
     * below ({@code AnimNode.RELEVANCY_EPS}), because a branch that is not updated never reaches the
     * queue and promising a finer distinction than that would be a number that means nothing.
     * Unreal's is {@code ZERO_ANIMWEIGHT_THRESH} for the same reason.
     */
    public static final float DEFAULT_WEIGHT_THRESHOLD = 1e-4f;

    public NotifyEvent {
        if (name == null) {
            throw new IllegalArgumentException("a notify needs a name");
        }
        if (!(duration >= 0f)) {
            throw new IllegalArgumentException("notify '" + name + "' has a negative duration: " + duration);
        }
        if (track < 0) {
            throw new IllegalArgumentException("notify '" + name + "' on a negative track: " + track);
        }
        if (!(triggerChance >= 0f && triggerChance <= 1f)) {
            throw new IllegalArgumentException("notify '" + name + "' trigger chance outside [0, 1]: "
                    + triggerChance);
        }
        args = args == null ? new CompoundTag() : args.copy();
        tickType = tickType == null ? NotifyTickType.QUEUED : tickType;
    }

    /** A named point notify at its defaults. */
    public static NotifyEvent point(float time, String name) {
        return new NotifyEvent(time, 0f, 0, name, null, null, DEFAULT_WEIGHT_THRESHOLD, 1f, true, false,
                NotifyTickType.QUEUED);
    }

    /** A named state notify at its defaults. */
    public static NotifyEvent state(float time, float duration, String name) {
        return point(time, name).withDuration(duration);
    }

    public boolean isState() {
        return duration > 0f;
    }

    /** Where the window closes; the same as {@link #time} for a point. */
    public float endTime() {
        return time + duration;
    }

    /** A copy of the arguments — the record's own stays private. */
    @Override
    public CompoundTag args() {
        return args.copy();
    }

    /** The arguments without copying — for a reader that only looks. */
    public CompoundTag argsView() {
        return args;
    }

    // ---- withers: a record is immutable, and the editor and the tests change one thing at a time

    public NotifyEvent withTime(float time) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withDuration(float duration) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withTrack(int track) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withName(String name) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withArgs(@Nullable CompoundTag args) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withHandler(@Nullable NotifyHandler handler) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withTriggerWeightThreshold(float threshold) {
        return new NotifyEvent(time, duration, track, name, args, handler, threshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withTriggerChance(float chance) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                chance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    public NotifyEvent withTriggerOnDedicatedServer(boolean on) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, on, triggerOnFollower, tickType);
    }

    public NotifyEvent withTriggerOnFollower(boolean on) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, on, tickType);
    }

    public NotifyEvent withTickType(NotifyTickType tickType) {
        return new NotifyEvent(time, duration, track, name, args, handler, triggerWeightThreshold,
                triggerChance, triggerOnDedicatedServer, triggerOnFollower, tickType);
    }

    /**
     * Whether two events are <b>the same window</b> for the dispatcher's active-state bookkeeping:
     * the same name, on the same lane, over the same span.
     *
     * <p>Not identity, and not the record's {@code equals}. Unreal matches an active state by
     * name for a named notify and by object for a class one ({@code FAnimNotifyEvent::operator==},
     * {@code AnimTypes.h:414-421}); name alone would merge two differently placed windows that
     * happen to share one, and identity would end and re-begin a window every time the editor
     * rebuilt the clip under a running preview — which it does on every edit. The four fields an
     * author sees in the timeline are what "the same window" means to them, so they are what it
     * means here. Arguments and handler settings may change under an open window without closing it.
     */
    public boolean sameWindow(NotifyEvent other) {
        return this == other || (duration == other.duration && time == other.time && track == other.track
                && name.equals(other.name));
    }

    /**
     * Whether this is a branching point when it sits on a montage — the author said so, or the
     * handler's kind always is. {@code FAnimNotifyEvent::IsBranchingPoint} minus the "is linked to a
     * montage" half ({@code AnimTypes.cpp:107-110}), which is the caller's to know.
     */
    public boolean isBranchingPoint() {
        return tickType == NotifyTickType.BRANCHING_POINT
                || (handler != null && handler.isNativeBranchingPoint());
    }
}
