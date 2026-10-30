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
    public static final ComboWindows NONE = new ComboWindows(List.of(), List.of(), Float.MAX_VALUE);

    /** One window: its name and its span of the montage, seconds. */
    public record Window(String name, float start, float end) {

        /** Whether {@code position} is inside it, {@code slack} either side counting. */
        public boolean contains(float position, float slack) {
            return position >= start - slack && position <= end + slack;
        }
    }

    /** One cancel point marker: what a move picks it by — empty for none — and where it is, seconds. */
    public record CancelPoint(String name, float at) {
    }

    private static final Map<Montage, ComboWindows> BY_MONTAGE = Collections.synchronizedMap(new WeakHashMap<>());

    private final List<Window> windows;
    /** In the montage's order. */
    private final List<CancelPoint> cancelPoints;
    /** Where a move goes on that has no marker to go on at — the end, as a play reaches it. */
    private final float end;

    private ComboWindows(List<Window> windows, List<CancelPoint> cancelPoints, float end) {
        this.windows = windows;
        this.cancelPoints = cancelPoints;
        this.end = end;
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
     * Reads it off the montage's notify track — {@link #of} without the keeping: its combo windows, and every
     * {@link ComboCancelPointSource} on it.
     *
     * <p>⚠️ The end as a play reaches it — {@link MontageInstance#KINDA_SMALL} inside it, a marker on the end too: a play
     * that runs off its last section parks half that inside it and never reaches the end itself. With Auto Blend Out
     * off it stays there, and a press waiting for the end would wait for ever.
     */
    public static ComboWindows scan(Montage montage) {
        List<Window> found = new ArrayList<>(0);
        List<CancelPoint> points = new ArrayList<>(0);
        float length = montage.length();
        float end = Math.max(0f, length - MontageInstance.KINDA_SMALL);
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent event = montage.notify(i);
            if (event.isState() && event.instance() instanceof ComboWindowSource source) {
                float start = Math.max(0f, Math.min(event.time(), length));
                float windowEnd = Math.max(start, Math.min(event.endTime(), length));
                found.add(new Window(source.windowName(), start, windowEnd));
            } else if (!event.isState() && event.instance() instanceof ComboCancelPointSource source) {
                points.add(new CancelPoint(source.cancelPointName(), Math.max(0f, Math.min(event.time(), end))));
            }
        }
        return new ComboWindows(List.copyOf(found), List.copyOf(points), end);
    }

    /** Built from windows given and one unnamed cancel point — for a caller that has no montage asset to read, a test. */
    public static ComboWindows of(List<Window> windows, float cancelPoint) {
        return of(windows, List.of(new CancelPoint("", cancelPoint)), Float.MAX_VALUE);
    }

    /** Built from windows and cancel points given, and where the move goes on with none — a test. */
    public static ComboWindows of(List<Window> windows, List<CancelPoint> cancelPoints, float end) {
        return new ComboWindows(List.copyOf(windows), List.copyOf(cancelPoints), end);
    }

    public List<Window> windows() {
        return windows;
    }

    /**
     * <b>The cancel point</b> of a move that picks the marker named {@code name}, montage seconds: a press for the next
     * move made before it waits for it, and the next move goes on here; one made after goes on at once.
     * <ul>
     *   <li>No name: the earliest marker, whatever its name.</li>
     *   <li>A name: the earliest marker by that name.</li>
     *   <li>No such marker — none on the montage, or none by that name: the end, the move plays out first.</li>
     * </ul>
     */
    public float cancelPoint(String name) {
        CancelPoint point = find(name);
        return point == null ? end : point.at();
    }

    /** {@link #cancelPoint(String)} of a move that picks none: the earliest marker, else the end. */
    public float cancelPoint() {
        return cancelPoint("");
    }

    /** Whether the montage has a marker a move picking {@code name} goes on at — without, it plays out. */
    public boolean marksCancelPoint(String name) {
        return find(name) != null;
    }

    /** Whether the montage marks any cancel point. */
    public boolean marksCancelPoint() {
        return !cancelPoints.isEmpty();
    }

    /** Every name its markers go by, in the montage's order, once each — the unnamed left out. */
    public List<String> cancelPointNames() {
        List<String> names = new ArrayList<>(cancelPoints.size());
        for (CancelPoint point : cancelPoints) {
            if (!point.name().isEmpty() && !names.contains(point.name())) {
                names.add(point.name());
            }
        }
        return names;
    }

    private CancelPoint find(String name) {
        boolean any = name == null || name.isEmpty();
        CancelPoint earliest = null;
        for (CancelPoint point : cancelPoints) {
            if ((any || point.name().equals(name)) && (earliest == null || point.at() < earliest.at())) {
                earliest = point;
            }
        }
        return earliest;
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
