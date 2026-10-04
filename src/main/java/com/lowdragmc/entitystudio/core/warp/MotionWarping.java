package com.lowdragmc.entitystudio.core.warp;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier.Phase;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier.State;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One montage play's warping</b>: the windows found on the asset, and the state of each one
 * the playhead is inside — the modifier half of Unreal's {@code UMotionWarpingComponent}
 * ({@code MotionWarpingComponent.cpp:426-562}), owned by the move that carries the montage's root
 * motion rather than by a component, so that it rolls back with the move.
 *
 * <h2>Windows are found by position, not by notify callbacks</h2>
 *
 * <p>The notify that marks a window is never told it opened. Unreal scans the animation's
 * notifies every update for the ones the playhead is inside ({@code :438-461}, with the TODO on
 * {@code AnimNotifyState_MotionWarping.h:22} saying the callbacks are deliberately unused). The
 * reason is the replay: a corrected client re-simulates ticks it already ran, and no notify fires
 * again during a re-simulation — but the warp must, or the replayed path lands somewhere else
 * than the original did. A pure function of the playhead's position has no such problem, which is
 * also why this object's state is written with the move.
 *
 * <p>The scan happens once, at {@link #bind}, and is cached: an asset's windows do not change
 * while a body plays it. Unreal scans every frame and hides clip-level windows behind
 * {@code bSearchForWindowsInAnimsWithinMontages} to keep that cheap; scanning once, both the
 * montage's own track and the segments' clips are read.
 *
 * <h2>Phases</h2>
 *
 * <p>A window the playhead enters gets a {@link State} and becomes active; one it leaves is
 * removed. In between, its modifier is updated and then applied, in window order — two windows
 * that overlap both run and the later one wins, as Unreal's do ({@code AnimRootMotionLayeredMove.cpp:305-310}).
 */
public final class MotionWarping {

    /** Unreal's {@code OnWarpBegin} / {@code OnWarpUpdate} / {@code OnWarpEnd}. */
    public interface Listener {
        Listener NONE = new Listener() {
        };

        default void onWarpBegin(WarpWindow window) {
        }

        default void onWarpUpdate(WarpWindow window) {
        }

        default void onWarpEnd(WarpWindow window) {
        }
    }

    private static final class Active {
        final int window;
        final State state;

        Active(int window, State state) {
            this.window = window;
            this.state = state;
        }
    }

    private List<WarpWindow> windows = List.of();
    @Nullable
    private Montage bound;
    private final List<Active> active = new ArrayList<>(2);
    private Listener listener = Listener.NONE;
    /**
     * Where the last tick ended, to notice a playhead that jumped — Unreal's "CurrentPosition
     * manually changed" removal ({@code RootMotionModifier.cpp:312-325}). NaN until the first tick.
     * Part of the state, so a restored move does not mistake its first replayed tick for a jump.
     */
    private float lastTo = Float.NaN;

    public void setListener(@Nullable Listener listener) {
        this.listener = listener == null ? Listener.NONE : listener;
    }

    // ---- binding ----

    /**
     * Reads the montage's windows, once per montage. States that arrived over the wire before the
     * asset was bound keep their window numbers; any that name a window this asset does not have
     * are dropped.
     */
    public void bind(Montage montage, MontageRootMotion.SegmentClips clips) {
        if (montage == bound) {
            return;
        }
        bound = montage;
        windows = scan(montage, clips);
        active.removeIf(a -> a.window < 0 || a.window >= windows.size());
    }

    /** Forgets the asset; the states stay for a later bind. */
    public void unbind() {
        bound = null;
        windows = List.of();
    }

    public boolean isBound() {
        return bound != null;
    }

    public List<WarpWindow> windows() {
        return windows;
    }

    /**
     * <b>The travel between two track positions with the scale windows over it applied</b> —
     * {@link MontageRootMotion#accumulate} broken at every window edge in between, so no piece of
     * the range is half inside a window, and each piece multiplied by the windows that hold it.
     *
     * <p>⚠️ <b>Scale windows only.</b> A {@link SkewWarp} bends the travel onto a warp target, so it
     * cannot be answered from the montage alone — its answer depends on where the target is, which
     * is a property of the world the body is in and not of the asset. A scale needs nothing but the
     * window, which is why this can be told without a component, a mover or a target: it is what the
     * montage editor's preview travels by, and what its warp paths are drawn along.
     *
     * @param from must not be after {@code to}; a caller scrubbing backwards negates the result
     * @param out  {@code [dx, dy, dz, dyaw]}, overwritten
     */
    public static void travelScaled(Montage montage, MontageRootMotion.SegmentClips clips,
                                    float from, float to, List<WarpWindow> windows,
                                    float[] out, org.joml.Vector3f scratch) {
        java.util.Arrays.fill(out, 0f);
        if (to <= from) {
            return;
        }
        java.util.TreeSet<Float> cuts = new java.util.TreeSet<>();
        for (WarpWindow window : windows) {
            if (!(window.modifier() instanceof ScaleModifier)) {
                continue;
            }
            for (float edge : new float[]{window.start(), window.end()}) {
                if (edge > from && edge < to) {
                    cuts.add(edge);
                }
            }
        }
        cuts.add(to);
        float[] piece = new float[4];
        float previous = from;
        for (float cut : cuts) {
            java.util.Arrays.fill(piece, 0f);
            MontageRootMotion.accumulate(montage, clips, previous, cut, piece, scratch);
            float middle = (previous + cut) * 0.5f;
            for (WarpWindow window : windows) {
                if (window.contains(middle) && window.modifier() instanceof ScaleModifier scale) {
                    piece[0] *= scale.scale.x;
                    piece[1] *= scale.scale.y;
                    piece[2] *= scale.scale.z;
                }
            }
            for (int i = 0; i < 4; i++) {
                out[i] += piece[i];
            }
            previous = cut;
        }
    }

    /**
     * Every warp window on a montage, in scan order: the montage's own notify track, then the
     * <b>first</b> slot track's segments' clip notifies with their times converted to track time.
     *
     * <p>Unreal's conversion ({@code MotionWarpingComponent.cpp:491-492}) ignores the segment's play
     * rate; this one does not, and a segment that loops contributes its window once per lap.
     *
     * <p>⚠️ <b>The first slot track and no other</b>, because that is the only one whose root motion
     * is extracted ({@link MontageRootMotion}): a warp window on a clip playing in an upper-body slot
     * has no travel of its own to bend. There was a loop over every slot track here, which read as
     * though the others were handled and could not have been — {@link MontageRootMotion.SegmentClips}
     * resolves segments of the first track, so every later iteration resolved null and did nothing.
     */
    public static List<WarpWindow> scan(Montage montage, MontageRootMotion.SegmentClips clips) {
        List<WarpWindow> found = new ArrayList<>();
        float length = montage.length();
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent event = montage.notify(i);
            if (event.instance() instanceof WarpWindowSource source && event.isState()) {
                float start = clamp(event.time(), length);
                float end = clamp(event.endTime(), length);
                found.add(new WarpWindow(found.size(), start, end, source.warpModifier(), montage.name()));
            }
        }
        if (montage.slotTrackCount() > 0) {
            List<MontageSegment> segments = montage.slotTrack(0).segments();
            for (int i = 0; i < segments.size(); i++) {
                Clip clip = clips.clip(i);
                if (clip == null || clip.notifyCount() == 0) {
                    continue;
                }
                MontageSegment segment = segments.get(i);
                for (int n = 0; n < clip.notifyCount(); n++) {
                    NotifyEvent event = clip.notify(n);
                    if (!(event.instance() instanceof WarpWindowSource source) || !event.isState()) {
                        continue;
                    }
                    addClipWindows(found, segment, event, source, clip.name(), length);
                }
            }
        }
        return List.copyOf(found);
    }

    /** A clip window as track time, one per lap, clamped into the segment and the montage. */
    private static void addClipWindows(List<WarpWindow> found, MontageSegment segment, NotifyEvent event,
                                       WarpWindowSource source, String clipName, float montageLength) {
        float rate = Math.abs(segment.validPlayRate());
        float lap = (segment.animEnd() - segment.animStart()) / rate;
        if (lap <= 0f) {
            return;
        }
        boolean backwards = segment.validPlayRate() < 0f;
        float clipStart = Math.max(segment.animStart(), Math.min(event.time(), segment.animEnd()));
        float clipEnd = Math.max(segment.animStart(), Math.min(event.endTime(), segment.animEnd()));
        if (clipEnd <= clipStart) {
            return;
        }
        for (int l = 0; l < segment.loopCount(); l++) {
            float lapStart = segment.startPos() + l * lap;
            float start;
            float end;
            if (backwards) {
                start = lapStart + (segment.animEnd() - clipEnd) / rate;
                end = lapStart + (segment.animEnd() - clipStart) / rate;
            } else {
                start = lapStart + (clipStart - segment.animStart()) / rate;
                end = lapStart + (clipEnd - segment.animStart()) / rate;
            }
            start = clamp(Math.min(start, segment.endPos()), montageLength);
            end = clamp(Math.min(end, segment.endPos()), montageLength);
            if (end > start) {
                found.add(new WarpWindow(found.size(), start, end, source.warpModifier(), clipName));
            }
        }
    }

    private static float clamp(float time, float length) {
        return Math.max(0f, Math.min(time, length));
    }

    /** A tick's end and the next tick's start differ by float error only; a jump is anything larger. */
    private static final float POSITION_JUMP = 1e-3f;

    // ---- the tick ----

    /**
     * {@code UpdateWithContext} then the modifier loop of {@code ProcessRootMotionPreConvertToWorld}
     * ({@code MotionWarpingComponent.cpp:426-562}): activate the windows the playhead is inside,
     * drop the ones it left, then let each active one rewrite {@code delta}.
     *
     * @param ctx   the tick, filled by the move; {@link WarpContext#beginTick} already called
     * @param delta {@code [dx, dy, dz]}, model space, rewritten in place
     */
    public void process(WarpContext ctx, float[] delta) {
        if (windows.isEmpty()) {
            return;
        }
        if (!Float.isNaN(lastTo) && Math.abs(ctx.from - lastTo) > POSITION_JUMP) {
            // the playhead was moved by hand: every activation is over, and a window the new
            // position is inside starts again from here
            for (int i = 0; i < active.size(); i++) {
                Active entry = active.get(i);
                if (entry.state.phase == Phase.ACTIVE && entry.window < windows.size()) {
                    listener.onWarpEnd(windows.get(entry.window));
                }
            }
            active.clear();
        }
        lastTo = ctx.to;
        for (int w = 0; w < windows.size(); w++) {
            WarpWindow window = windows.get(w);
            Active entry = find(w);
            boolean inside = window.contains(ctx.from);
            if (inside && entry == null) {
                entry = new Active(w, new State());
                insert(entry);
                ctx.window = window;
                window.modifier().onActivate(ctx, entry.state);
                window.modifier().prepare(ctx, entry.state);
                listener.onWarpBegin(window);
            } else if (!inside && entry != null) {
                active.remove(entry);
                if (entry.state.phase == Phase.ACTIVE) {
                    listener.onWarpEnd(window);
                }
            }
        }
        for (int i = 0; i < active.size(); i++) {
            Active entry = active.get(i);
            WarpWindow window = windows.get(entry.window);
            State state = entry.state;
            ctx.window = window;
            if (!state.derivedReady) {
                window.modifier().prepare(ctx, state);
            }
            Phase before = state.phase;
            window.modifier().update(ctx, state);
            if (before == Phase.ACTIVE && state.phase == Phase.DISABLED) {
                listener.onWarpEnd(window);
            }
            if (state.phase == Phase.ACTIVE) {
                window.modifier().process(ctx, state, delta);
                listener.onWarpUpdate(window);
            }
        }
        ctx.window = null;
    }

    @Nullable
    private Active find(int window) {
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).window == window) {
                return active.get(i);
            }
        }
        return null;
    }

    /** Kept in window order, so overlapping windows apply in the order they were authored. */
    private void insert(Active entry) {
        int at = 0;
        while (at < active.size() && active.get(at).window < entry.window) {
            at++;
        }
        active.add(at, entry);
    }

    // ---- inspection ----

    public int activeCount() {
        return active.size();
    }

    /** The state of a window the playhead is inside, or null. */
    @Nullable
    public State stateOf(int window) {
        Active entry = find(window);
        return entry == null ? null : entry.state;
    }

    /**
     * Track seconds where the last tick that had windows to look at ended — the playhead as this warping last
     * saw it, for a listing; NaN before its first such tick, and after {@link #reset}.
     */
    public float lastPosition() {
        return lastTo;
    }

    /** Whether any window is warping right now — for a listing, and for the move's own turn rule. */
    public boolean isWarping() {
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i).state.phase == Phase.ACTIVE) {
                return true;
            }
        }
        return false;
    }

    /**
     * <b>The move is over: every window still open ends, and the activations are forgotten.</b> The
     * binding stays.
     *
     * <p>⚠️⚠️ The {@code onWarpEnd} half is the point. A window ends by itself when the playhead
     * leaves it, but a montage that is <b>interrupted</b> never reaches that: the animation layer
     * cancels the whole root-motion move ({@code cancelLayeredMoves}) on a montage ending, on a
     * section jump, and on anything that stops it early. Without this, a script that took something
     * on {@code On Warp Begin} and gives it back on {@code On Warp End} — invulnerability during a
     * lunge is the obvious one — keeps it for ever the first time the player is staggered mid-lunge.
     *
     * <p>Unreal has the same pairing and the same obligation: {@code URootMotionModifier::OnStateChanged}
     * fires {@code OnWarpEnd} when a modifier leaves {@code Active}, and removing the component's
     * modifiers takes them through it.
     */
    public void reset() {
        for (int i = 0; i < active.size(); i++) {
            Active entry = active.get(i);
            if (entry.state.phase == Phase.ACTIVE && entry.window < windows.size()) {
                listener.onWarpEnd(windows.get(entry.window));
            }
        }
        active.clear();
        lastTo = Float.NaN;
    }

    // ---- state ----

    /** The active windows and their states; the asset is re-scanned on the other side. */
    public void write(ESStateOut out) {
        out.f32(lastTo);
        out.varInt(active.size());
        for (int i = 0; i < active.size(); i++) {
            out.varInt(active.get(i).window);
            active.get(i).state.write(out);
        }
    }

    public void read(ESStateIn in) {
        active.clear();
        lastTo = in.f32();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int window = in.varInt();
            State state = State.read(in);
            if (windows.isEmpty() || window < windows.size()) {
                insert(new Active(window, state));
            }
        }
    }

    /** Deep: the states are per activation and must not be shared with a snapshot. */
    public void copyFrom(MotionWarping other) {
        if (other == this) {
            return;
        }
        bound = other.bound;
        windows = other.windows;
        lastTo = other.lastTo;
        active.clear();
        for (int i = 0; i < other.active.size(); i++) {
            Active entry = other.active.get(i);
            active.add(new Active(entry.window, entry.state.copy()));
        }
    }

    /** The {@code /es warp} listing's: the window count, then each open window and its state ({@link WarpListing}). */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("MotionWarping[").append(windows.size()).append(" window(s)");
        for (int i = 0; i < active.size(); i++) {
            Active entry = active.get(i);
            WarpWindow window = windows.size() > entry.window ? windows.get(entry.window) : null;
            text.append("; ").append(window != null ? WarpListing.window(window) : "#" + entry.window);
            text.append(' ').append(entry.state);
        }
        return text.append(']').toString();
    }
}
