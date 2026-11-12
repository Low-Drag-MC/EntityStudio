package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What every panel of a timeline editor agrees on that is <b>not</b> part of the document: the
 * playhead, whether it is playing, how the timeline snaps, which notifies the preview just fired.
 * The clip editor's state extends this with the clip's own concerns; the montage editor's with
 * the montage's.
 *
 * <p>Panels talk through this rather than to each other, so adding a panel does not mean wiring
 * it to the others. See {@code ClipEditorState} for why the timeline's <i>selection</i> is
 * deliberately not here.
 */
public abstract class TimelineState {

    /** False for a document that lives somewhere nothing can write — the whole cache tier. */
    public final boolean writable;

    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();

    private float playhead;
    private boolean playing;
    /** Timeline snapping, and the denominator of the frame numbers on the ruler. */
    private int frameRate = 30;

    private boolean snapToFrames = true;

    protected TimelineState(boolean writable) {
        this.writable = writable;
    }

    /** The document, as the timeline sees it. */
    public abstract TimelineDocument timelineDocument();

    // ------------------------------------------------------------------ change notification

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** Panels redraw from this; it is not a document edit and does not touch the dirty flag. */
    public void notifyChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /**
     * The document's contents were replaced wholesale — undo, redo, a reload.
     *
     * <p>Separate from {@link #notifyChanged} because a panel built out of LDLib2 configurators has
     * to be <i>rebuilt</i> to show values that changed behind its back, and rebuilding one on every
     * ordinary edit would tear down the very text field the user is typing into. So an edit says
     * "redraw" and only this says "your rows are stale".
     */
    public void addReloadListener(Runnable listener) {
        reloadListeners.add(listener);
    }

    public void notifyReloaded() {
        for (Runnable listener : reloadListeners) {
            listener.run();
        }
        notifyChanged();
    }

    // ------------------------------------------------------------------ transport

    public float playhead() {
        return playhead;
    }

    public void setPlayhead(float time) {
        float clamped = Math.max(0f, Math.min(time, timelineDocument().duration()));
        if (clamped == playhead) {
            return;
        }
        playhead = clamped;
        notifyChanged();
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setPlaying(boolean value) {
        if (value == playing) {
            return;
        }
        playing = value;
        notifyChanged();
    }

    public int frameRate() {
        return frameRate;
    }

    public void setFrameRate(int value) {
        int clamped = Math.max(1, Math.min(value, 240));
        if (clamped == frameRate) {
            return;
        }
        frameRate = clamped;
        notifyChanged();
    }

    public boolean snapToFrames() {
        return snapToFrames;
    }

    public void setSnapToFrames(boolean value) {
        snapToFrames = value;
        notifyChanged();
    }

    /** The time a drag should land on: the nearest frame boundary, or the raw time when free. */
    public float snap(float time) {
        if (!snapToFrames) {
            return Math.max(0f, time);
        }
        return Math.max(0f, Math.round(time * frameRate) / (float) frameRate);
    }

    public int frameOf(float time) {
        return Math.round(time * frameRate);
    }

    // ------------------------------------------------------------------ notifies firing in preview

    /** How many UI ticks a notify stays lit after it fires. Long enough to see, short enough to end. */
    public static final int FLASH_TICKS = 6;

    /**
     * Notifies the preview has just fired, and the ticks of highlight each has left.
     *
     * <p><b>The point of the whole notify lane.</b> A marker sitting at 0.42s tells an author where
     * they put it; it does not tell them whether the character's foot is down at 0.42s. Lighting the
     * marker at the moment the animation actually emits the event is the only thing that answers
     * that, and it is what Persona's preview does. The event comes from the preview's notify
     * listener, which routes it through the same collection rule the graph obeys in the world,
     * rather than a second guess made in the UI.
     */
    private final Map<ClipDocument.NotifyItem, Integer> firing = new IdentityHashMap<>();

    /** A window that is open stays lit until its end — this value never counts down. */
    private static final int HELD = Integer.MIN_VALUE;

    /**
     * Lights a notify. Called from the preview's notify listener; not a document edit.
     *
     * <p>A point flashes for {@link #FLASH_TICKS}. A window lights at its begin and stays lit until
     * its end, which is what tells an author the window is where the pose says it is.
     */
    public void notifyFired(ClipDocument.NotifyItem notify, NotifyPhase phase) {
        switch (phase) {
            case POINT -> firing.put(notify, FLASH_TICKS);
            case BEGIN, TICK -> firing.put(notify, HELD);
            case END -> firing.remove(notify);
        }
    }

    public boolean isNotifyFiring(ClipDocument.NotifyItem notify) {
        return firing.containsKey(notify);
    }

    /**
     * Counts every lit notify down by one tick. Driven by the preview panel, which is also what
     * feeds them — so a paused editor lights nothing and decays nothing.
     */
    public void decayFiredNotifies() {
        if (firing.isEmpty()) {
            return;
        }
        firing.replaceAll((notify, left) -> left == HELD ? HELD : left - 1);
        firing.values().removeIf(left -> left != HELD && left <= 0);
    }

    /** Everything lit goes dark — a preview that was reset or rebuilt. */
    public void clearFiredNotifies() {
        firing.clear();
    }
}
