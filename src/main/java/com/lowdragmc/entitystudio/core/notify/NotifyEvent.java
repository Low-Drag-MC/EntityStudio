package com.lowdragmc.entitystudio.core.notify;

/**
 * One notify placed on a clip or a montage — Unreal's {@code FAnimNotifyEvent}, field for field
 * where the field earns its place.
 *
 * <p>The {@link #instance} is the identity. Its {@link NotifyType} says whether this is an instant or
 * a window ({@link NotifyKind}), what colour to draw it, where it may be placed; its fields are the
 * author's settings; its methods are what happens. The event only says where ({@link #time},
 * {@link #duration}, {@link #track}) and when to bother (the settings Persona folds away under
 * "Trigger Settings", {@code FAnimNotifyDetails::CustomizeDetails}). (It would be called
 * {@code notify}, as Unreal's is, if {@code Object.notify()} did not already own that name.)
 *
 * <p>Instant or window is the type's word, and the duration follows it: a {@link NotifyKind#STATE}
 * event keeps at least {@link #MIN_STATE_DURATION} (Persona's floor), an {@link NotifyKind#INSTANT}
 * one has none. The constructor normalises rather than rejects, because an author dragging a
 * window's end past its start is an ordinary thing to do and not an error.
 *
 * <p>{@link #id} is the event's identity within its asset. The editor rebuilds the asset on every
 * edit, so object identity cannot say "the window the preview has open is this one"; the id
 * survives the rebuild, the preview's highlight and the dispatcher's active-state table both key on
 * it, and two identical notifies on one lane do not light together.
 *
 * @param id                       unique within the asset; assigned by the editor, kept by the file
 * @param time                     seconds from the start of the clip; the montage's own time on a montage track
 * @param duration                 seconds; {@code 0} for an instant
 * @param track                    index into the asset's {@link NotifyTrack}s: the editor lane, and the
 *                                 order two notifies at the same time fire in ({@code Clip} sorts by time then track)
 * @param instance                 what this is and what it does
 * @param triggerWeightThreshold   the animation's share of the pose below which this does not fire —
 *                                 Unreal's {@code TriggerWeightThreshold}, checked at queue time
 * @param triggerChance            {@code [0, 1]}; instants only, a state never rolls
 *                                 ({@code FAnimNotifyQueue::PassesChanceOfTriggering})
 * @param triggerOnDedicatedServer {@code false} skips it where nothing is drawn — a sound has no listener there
 * @param triggerOnFollower        {@code true} fires it from a sync-group follower too; by default only the
 *                                 leader's notifies fire ({@code FAnimNotifyQueue::AddAnimNotifiesToDest})
 * @param tickType                 see {@link NotifyTickType}; a clip player treats every notify as queued
 * @param fireInEditor             {@code UAnimNotify::bShouldFireInEditor}: whether a preview delivers it
 * @param color                    the bar's colour, ARGB — {@code FAnimNotifyEvent::NotifyColor}; {@code 0}
 *                                 means "the type's", see {@link #effectiveColor()}
 */
public record NotifyEvent(
        int id,
        float time,
        float duration,
        int track,
        Notify instance,
        float triggerWeightThreshold,
        float triggerChance,
        boolean triggerOnDedicatedServer,
        boolean triggerOnFollower,
        NotifyTickType tickType,
        boolean fireInEditor,
        int color) {

    /**
     * The default {@link #triggerWeightThreshold}: the same number the pose graph prunes a branch
     * below ({@code AnimNode.RELEVANCY_EPS}), because a branch that is not updated never reaches the
     * queue and promising a finer distinction than that would be a number that means nothing.
     * Unreal's is {@code ZERO_ANIMWEIGHT_THRESH} for the same reason.
     */
    public static final float DEFAULT_WEIGHT_THRESHOLD = 1e-4f;

    /** Persona's shortest window: one frame at 30 fps ({@code SAnimNotifyNode::MinimumStateDuration}). */
    public static final float MIN_STATE_DURATION = 1f / 30f;

    public NotifyEvent {
        if (instance == null) {
            throw new IllegalArgumentException("a notify event needs a notify");
        }
        if (id < 0) {
            throw new IllegalArgumentException("notify " + instance + " has a negative id: " + id);
        }
        if (!(time >= 0f)) {
            throw new IllegalArgumentException("notify " + instance + " at a negative time: " + time);
        }
        if (track < 0) {
            throw new IllegalArgumentException("notify " + instance + " on a negative track: " + track);
        }
        if (!(triggerChance >= 0f && triggerChance <= 1f)) {
            throw new IllegalArgumentException(
                    "notify " + instance + " trigger chance outside [0, 1]: " + triggerChance);
        }
        if (!instance.type().isUnknown()) {
            // the type's word, not the author's number — see the class note
            duration = instance.kind() == NotifyKind.STATE ? Math.max(duration, MIN_STATE_DURATION) : 0f;
        } else if (!(duration >= 0f)) {
            duration = 0f;
        }
        tickType = tickType == null ? NotifyTickType.QUEUED : tickType;
    }

    /** An event of {@code notify}'s kind at its trigger defaults; the duration is used for a state and ignored for an instant. */
    public static NotifyEvent of(int id, float time, float duration, int track, Notify notify) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                notify,
                DEFAULT_WEIGHT_THRESHOLD,
                1f,
                true,
                false,
                NotifyTickType.QUEUED,
                true,
                0);
    }

    /** The colour the bar is drawn in: the author's, else the type's — {@code UAnimNotify::GetEditorColor}. */
    public int effectiveColor() {
        return color != 0 ? color : instance.type().color();
    }

    /** An instant notify at its defaults. */
    public static NotifyEvent instant(int id, float time, int track, InstantNotify notify) {
        return of(id, time, 0f, track, notify);
    }

    /** A state notify at its defaults. */
    public static NotifyEvent state(int id, float time, float duration, int track, StateNotify<?> notify) {
        return of(id, time, duration, track, notify);
    }

    public boolean isState() {
        return instance.kind() == NotifyKind.STATE;
    }

    /** Where the window closes; the same as {@link #time} for an instant. */
    public float endTime() {
        return time + duration;
    }

    public NotifyType<?> type() {
        return instance.type();
    }

    /** What the timeline writes on the bar: the notify's own label, else its type's id. */
    public String label() {
        String label = instance.label();
        return label.isEmpty() ? instance.type().id() : label;
    }

    /** What a person is shown: the notify's {@link Notify#displayLabel()}, else its type's id. */
    public String displayLabel() {
        String label = instance.displayLabel();
        return label.isEmpty() ? instance.type().id() : label;
    }

    /**
     * Whether this is a branching point when it sits on a montage — the author said so, or the
     * type always is. {@code FAnimNotifyEvent::IsBranchingPoint} minus the "is linked to a
     * montage" half, which is the caller's to know.
     */
    public boolean isBranchingPoint() {
        return tickType == NotifyTickType.BRANCHING_POINT || instance.type().isNativeBranchingPoint();
    }

    // ---- withers: a record is immutable, and the editor and the tests change one thing at a time

    public NotifyEvent withId(int id) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTime(float time) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withDuration(float duration) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTrack(int track) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    /** Another notify — normally of the same kind; the duration is re-normalised either way. */
    public NotifyEvent withInstance(Notify instance) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTriggerWeightThreshold(float threshold) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                threshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTriggerChance(float chance) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                chance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTriggerOnDedicatedServer(boolean on) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                on,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTriggerOnFollower(boolean on) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                on,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withTickType(NotifyTickType tickType) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                color);
    }

    public NotifyEvent withFireInEditor(boolean on) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                on,
                color);
    }

    /** {@code 0} hands the colour back to the type. */
    public NotifyEvent withColor(int argb) {
        return new NotifyEvent(
                id,
                time,
                duration,
                track,
                instance,
                triggerWeightThreshold,
                triggerChance,
                triggerOnDedicatedServer,
                triggerOnFollower,
                tickType,
                fireInEditor,
                argb);
    }
}
