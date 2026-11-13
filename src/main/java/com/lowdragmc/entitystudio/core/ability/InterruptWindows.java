package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A montage's interruptible windows — the spans in which a move may be cut short, and by which abilities.
 *
 * <p>The rule (doc 57 §4.3): interrupting is configured on both sides, as GAS has it. The ability that interrupts says
 * so in its own {@code Cancel Abilities With Tag}, once, for every move; the move being interrupted says when, with
 * windows on its montage. A montage with no window is cut short whenever something cancels it — Unreal's default that
 * a running ability may always be cancelled ({@code PreActivate} makes every run cancellable). A montage with any
 * window may be cut short only inside one that lists the ability doing it: outside, every ability that would cancel it
 * is refused — or waits ({@link AbilitySettings#bufferSeconds}). So a move that lists the dodge in its recovery and
 * nothing else takes every blow without flinching: no window lists the reaction.
 *
 * <p>Found by position: asked of the playhead when an ability asks to start, not opened and closed by notify
 * callbacks — the way Motion Warping finds its windows, and for the same reason: a question about a play that each
 * side answers from its own playhead, with no state left behind when a window is cut short. Read once per montage
 * asset and kept: an asset's windows do not change while bodies play it.
 *
 * <p>The montage's own notify track only, not the notifies of the clips inside it: a window is about this move, and a
 * clip played by several moves would carry one move's rule into the others.
 */
public final class InterruptWindows {

    /** A montage with no window: whatever cancels it, cuts it short. */
    public static final InterruptWindows NONE = new InterruptWindows(List.of());

    /** One window: a span of the montage's track, and who may cut the move short in it. */
    public record Window(float start, float end, GameplayTagContainer interruptibleBy) {

        /** Whether an ability with {@code abilityTags} may cut the move short at {@code position}, {@code slack} either side. */
        public boolean allows(float position, GameplayTagContainer abilityTags, float slack) {
            return position >= start - slack && position <= end + slack && abilityTags.hasAny(interruptibleBy);
        }
    }

    private static final Map<Montage, InterruptWindows> BY_MONTAGE = Collections.synchronizedMap(new WeakHashMap<>());

    private final List<Window> windows;

    private InterruptWindows(List<Window> windows) {
        this.windows = windows;
    }

    /** The windows on {@code montage}, read the first time it is asked about. */
    public static InterruptWindows of(Montage montage) {
        InterruptWindows found = BY_MONTAGE.get(montage);
        if (found == null) {
            found = scan(montage);
            BY_MONTAGE.put(montage, found);
        }
        return found;
    }

    /** Reads them off the montage's notify track — {@link #of} without the keeping. */
    public static InterruptWindows scan(Montage montage) {
        List<Window> found = new ArrayList<>(0);
        float length = montage.length();
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent event = montage.notify(i);
            if (event.isState() && event.instance() instanceof InterruptWindowSource source) {
                float start = Math.max(0f, Math.min(event.time(), length));
                float end = Math.max(start, Math.min(event.endTime(), length));
                found.add(new Window(start, end, source.interruptibleBy().immutable()));
            }
        }
        return found.isEmpty() ? NONE : new InterruptWindows(List.copyOf(found));
    }

    /** Whether the montage has any window — whether it says when it may be cut short at all. */
    public boolean managed() {
        return !windows.isEmpty();
    }

    public List<Window> windows() {
        return windows;
    }

    /**
     * Whether an ability with {@code abilityTags} may cut the move short with the playhead at {@code position} —
     * always, on a montage with no window.
     *
     * @param slack how far outside a window still counts as in it, seconds: the server's allowance for a client whose
     *              playhead runs ahead of its own (it started the play first), so a press the client made inside a window
     *              is not refused for the server not being there yet
     */
    public boolean allows(float position, GameplayTagContainer abilityTags, float slack) {
        if (windows.isEmpty()) {
            return true;
        }
        for (Window window : windows) {
            if (window.allows(position, abilityTags, slack)) {
                return true;
            }
        }
        return false;
    }
}
