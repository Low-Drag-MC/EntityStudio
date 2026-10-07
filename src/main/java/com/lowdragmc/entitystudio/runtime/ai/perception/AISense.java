package com.lowdragmc.entitystudio.runtime.ai.perception;

import net.minecraft.world.entity.Entity;

/**
 * <b>A sense</b> — Unreal's {@code UAISense} ({@code AISense.h:19-146}): one per level's {@link PerceptionSystem}, made
 * the first time a listener's config or a source asks for it ({@code RegisterSenseClass}), never taken away. It turns
 * what happens — a body coming into view, a noise reported — into {@link AIStimulus stimuli} for the listeners that have
 * it, through {@link PerceptionSystem#registerStimulus}.
 *
 * <p>A sense either looks for itself, every time {@link #update} comes due (sight), or waits to be told — an event
 * queued on it asks for an update at once (hearing, damage). What it does with listeners coming and going is its own,
 * through the hooks below; the base does nothing with them.
 *
 * <p>A registry ({@link AISenses}): another mod adds a sense with a class and a registration, and touches nothing here.
 */
public abstract class AISense {

    /** Unreal's {@code SuspendNextUpdate}: no update until something asks for one. */
    public static final float SUSPEND = Float.MAX_VALUE;

    /** Whether a listener is told every stimulus, or only when perceiving a body changes — Unreal's {@code EAISenseNotifyType}. */
    public enum NotifyType {
        ON_EVERY_PERCEPTION,
        ON_PERCEPTION_CHANGE
    }

    protected PerceptionSystem system;
    private float timeUntilNextUpdate = SUSPEND;

    /** Its registry id — {@code es:sight}. */
    public abstract String id();

    final void bind(PerceptionSystem system) {
        this.system = system;
    }

    public NotifyType notifyType() {
        return NotifyType.ON_EVERY_PERCEPTION;
    }

    /** Whether every body that comes into the level is a source of it — Unreal's {@code bAutoRegisterAllPawnsAsSources}. */
    public boolean autoRegistersAllPawnsAsSources() {
        return false;
    }

    /** Whether it is told of every body that comes into the level — Unreal's {@code bWantsNewPawnNotification}. */
    public boolean wantsNewPawnNotification() {
        return false;
    }

    /** Whether it is told when a listener forgets a body — Unreal's {@code bNeedsForgettingNotification}. */
    public boolean needsForgettingNotification() {
        return false;
    }

    /** Takes {@code seconds} off the wait for its next update — Unreal's {@code ProgressTime}. */
    final void progressTime(float seconds) {
        if (timeUntilNextUpdate != SUSPEND) {
            timeUntilNextUpdate -= seconds;
        }
    }

    /** Whether {@link #update} is due. */
    final boolean wouldRun() {
        return timeUntilNextUpdate <= 0f;
    }

    /** Runs {@link #update} if it is due; whether it ran — Unreal's {@code Tick}. */
    final boolean tickIfDue() {
        if (timeUntilNextUpdate > 0f) {
            return false;
        }
        timeUntilNextUpdate = update();
        return true;
    }

    /**
     * <b>Its work</b>: looks, or handles what it was told. Returns the seconds until it is wanted again — 0 for the
     * next tick, {@link #SUSPEND} for when something asks.
     */
    protected float update() {
        return SUSPEND;
    }

    /** Due at the next tick — Unreal's {@code RequestImmediateUpdate}. */
    public final void requestImmediateUpdate() {
        timeUntilNextUpdate = 0f;
    }

    /** Due in {@code seconds} — Unreal's {@code RequestUpdateInSeconds}. */
    public final void requestUpdateInSeconds(float seconds) {
        timeUntilNextUpdate = seconds;
    }

    /** A listener with this sense came. */
    public void onNewListener(PerceptionListener listener) {
    }

    /** A listener — any, with this sense or not — changed: moved team, gained or lost a sense, was told to refresh. */
    public void onListenerUpdate(PerceptionListener listener) {
    }

    /** A listener's config of this sense changed. */
    public void onListenerConfigUpdated(PerceptionListener listener) {
        onListenerUpdate(listener);
    }

    /** A listener went away. */
    public void onListenerRemoved(PerceptionListener listener) {
    }

    /** A listener forgot {@code target}, when {@link #needsForgettingNotification}. */
    public void onListenerForgetsActor(PerceptionListener listener, Entity target) {
    }

    /** A listener forgot everything, when {@link #needsForgettingNotification}. */
    public void onListenerForgetsAll(PerceptionListener listener) {
    }

    /**
     * {@code source} is a source of this sense now — only a sense that looks for its sources needs to know. For a sense
     * that takes every pawn: each one already in the level when the sense is made, each one that comes in after, and one
     * put back after being taken out.
     *
     * <p>⚠️ Not a pawn whose chunk stops and starts ticking again — Minecraft says it left and never that it came back —
     * and so not a list to keep the level's sources in: {@link PerceptionSystem#isSource} is that list. Sight keeps only
     * the pairs it is looking at, and finds its bodies round each listener again every few ticks.
     */
    public void registerSource(Entity source) {
    }

    /**
     * {@code source} is a source of this sense no more: taken out, or removed from the level — not a pawn whose chunk
     * stopped ticking and then unloaded, which has no event between (see {@link #registerSource}).
     */
    public void unregisterSource(Entity source) {
    }

    /** A body came into the level, when {@link #wantsNewPawnNotification}. */
    public void onNewPawn(Entity body) {
    }

    /**
     * Its line in the debugger's perception card, under the level's — Unreal's {@code DescribeSelfToGameplayDebugger}
     * for its PerceptionSystem category.
     */
    public String describe() {
        return id();
    }
}
