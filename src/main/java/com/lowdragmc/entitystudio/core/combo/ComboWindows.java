package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * <b>A montage's combo windows</b> — the spans in which a press goes on along a link that names one (doc 57 §11.3).
 *
 * <p>Found by position, as the interruptible windows are ({@code InterruptWindows}) and Motion Warping finds its own: a
 * question each side answers from its own playhead, with nothing left open when a play is cut short. Read once per montage
 * asset and kept. The montage's own track only — a window is about this move, not about a clip several moves play.
 */
public final class ComboWindows {

    public static final ComboWindows NONE = new ComboWindows(List.of());

    /** One window: its name and its span of the montage, seconds. */
    public record Window(String name, float start, float end) {

        /** Whether {@code position} is inside it, {@code slack} either side counting. */
        public boolean contains(float position, float slack) {
            return position >= start - slack && position <= end + slack;
        }
    }

    private static final Map<Montage, ComboWindows> BY_MONTAGE = Collections.synchronizedMap(new WeakHashMap<>());

    private final List<Window> windows;

    private ComboWindows(List<Window> windows) {
        this.windows = windows;
    }

    /** The windows on {@code montage}, read the first time it is asked about. */
    public static ComboWindows of(Montage montage) {
        ComboWindows found = BY_MONTAGE.get(montage);
        if (found == null) {
            found = scan(montage);
            BY_MONTAGE.put(montage, found);
        }
        return found;
    }

    /** Reads them off the montage's notify track — {@link #of} without the keeping. */
    public static ComboWindows scan(Montage montage) {
        List<Window> found = new ArrayList<>(0);
        float length = montage.length();
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent event = montage.notify(i);
            if (event.isState() && event.instance() instanceof ComboWindowSource source) {
                float start = Math.max(0f, Math.min(event.time(), length));
                float end = Math.max(start, Math.min(event.endTime(), length));
                found.add(new Window(source.windowName(), start, end));
            }
        }
        return found.isEmpty() ? NONE : new ComboWindows(List.copyOf(found));
    }

    /** Built from windows given — for a caller that has no montage asset to read, a test. */
    public static ComboWindows of(List<Window> windows) {
        return windows.isEmpty() ? NONE : new ComboWindows(List.copyOf(windows));
    }

    public List<Window> windows() {
        return windows;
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
