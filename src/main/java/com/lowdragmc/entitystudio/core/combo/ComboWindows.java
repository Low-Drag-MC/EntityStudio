package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * <b>What a montage says about the combo moves that play it</b> — its combo windows, the spans in which a press goes on
 * along a link that names one, and its <b>cancel point</b>, where a press made before it goes on (doc 57 §11.3, §11.14).
 *
 * <p>Found by position, as the interruptible windows are ({@code InterruptWindows}) and Motion Warping finds its own: a
 * question each side answers from its own playhead, with nothing left open when a play is cut short. Read once per montage
 * asset and kept. The montage's own track only — a window is about this move, not about a clip several moves play.
 */
public final class ComboWindows {

    /** No montage: no window, and a cancel point never reached. */
    public static final ComboWindows NONE = new ComboWindows(List.of(), Float.MAX_VALUE, false);

    /** One window: its name and its span of the montage, seconds. */
    public record Window(String name, float start, float end) {

        /** Whether {@code position} is inside it, {@code slack} either side counting. */
        public boolean contains(float position, float slack) {
            return position >= start - slack && position <= end + slack;
        }
    }

    private static final Map<Montage, ComboWindows> BY_MONTAGE = Collections.synchronizedMap(new WeakHashMap<>());

    private final List<Window> windows;
    private final float cancelPoint;
    private final boolean marked;

    private ComboWindows(List<Window> windows, float cancelPoint, boolean marked) {
        this.windows = windows;
        this.cancelPoint = cancelPoint;
        this.marked = marked;
    }

    /** What {@code montage} says, read the first time it is asked about. */
    public static ComboWindows of(Montage montage) {
        ComboWindows found = BY_MONTAGE.get(montage);
        if (found == null) {
            found = scan(montage);
            BY_MONTAGE.put(montage, found);
        }
        return found;
    }

    /**
     * Reads it off the montage's notify track — {@link #of} without the keeping. The cancel point is the earliest
     * {@link ComboCancelPointSource} on it; with none, the montage's end: the move plays out before what follows.
     *
     * <p>⚠️ The end as a play reaches it — {@link MontageInstance#KINDA_SMALL} inside it, a marker on the end too: a play
     * that runs off its last section parks half that inside it and never reaches the end itself. With Auto Blend Out
     * off it stays there, and a press waiting for the end would wait for ever.
     */
    public static ComboWindows scan(Montage montage) {
        List<Window> found = new ArrayList<>(0);
        float length = montage.length();
        float end = Math.max(0f, length - MontageInstance.KINDA_SMALL);
        float cancel = Float.MAX_VALUE;
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent event = montage.notify(i);
            if (event.isState() && event.instance() instanceof ComboWindowSource source) {
                float start = Math.max(0f, Math.min(event.time(), length));
                float windowEnd = Math.max(start, Math.min(event.endTime(), length));
                found.add(new Window(source.windowName(), start, windowEnd));
            } else if (!event.isState() && event.instance() instanceof ComboCancelPointSource) {
                cancel = Math.min(cancel, Math.max(0f, Math.min(event.time(), end)));
            }
        }
        boolean marked = cancel != Float.MAX_VALUE;
        return new ComboWindows(List.copyOf(found), marked ? cancel : end, marked);
    }

    /** Built from windows given and a cancel point — for a caller that has no montage asset to read, a test. */
    public static ComboWindows of(List<Window> windows, float cancelPoint) {
        return new ComboWindows(List.copyOf(windows), cancelPoint, true);
    }

    public List<Window> windows() {
        return windows;
    }

    /**
     * <b>The cancel point</b>, montage seconds: a press for the next move made before it waits for it, and the next move
     * goes on here; one made after goes on at once. The montage's end where it marks none — the move plays out first.
     */
    public float cancelPoint() {
        return cancelPoint;
    }

    /** Whether the montage marks its cancel point — without, {@link #cancelPoint} is its end. */
    public boolean marksCancelPoint() {
        return marked;
    }

    /**
     * Whether a window named {@code name} is open at {@code position} — any of them, a montage may open one name twice.
     * An empty name is the whole of the move: always open.
     */
    public boolean isOpen(String name, float position, float slack) {
        if (name == null || name.isEmpty()) {
            return true;
        }
        for (Window window : windows) {
            if (window.name().equals(name) && window.contains(position, slack)) {
                return true;
            }
        }
        return false;
    }

    /** Every window named {@code name}, in the montage's order — none for the whole move's empty name. */
    public List<Window> named(String name) {
        if (name == null || name.isEmpty()) {
            return List.of();
        }
        List<Window> out = new ArrayList<>(1);
        for (Window window : windows) {
            if (window.name().equals(name)) {
                out.add(window);
            }
        }
        return out;
    }

    /** Whether the montage has a window by this name at all. */
    public boolean has(String name) {
        for (Window window : windows) {
            if (window.name().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
