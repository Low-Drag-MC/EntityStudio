package com.lowdragmc.entitystudio.client.debug.statetree;

import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Element;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Frame;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEventType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.ToLongFunction;
import org.jetbrains.annotations.Nullable;

/**
 * What the debugger has seen a state tree do (doc 55): Unreal's per-instance event collection
 * ({@code FInstanceEventCollection}). Every event the server's readings carried, once each, kept on this side so the
 * timeline can be scrubbed back over all of it. The events of one tick are a span, the last active states of a tick a
 * change; a window of the timeline runs from one change to the next. Section numbers (§) in this package are those of
 * doc 55's Unreal research, {@code 52-research/ue-debugger.md}.
 *
 * <p>Readings overlap (each carries the last few ticks) and their events are told apart by number. A recording that
 * started again (nobody looked for a while, the server let it go) numbers from 1 again: what lies between the two is a
 * gap, not recorded, and is drawn as one.
 */
public final class StateTreeDebugHistory {

    /** Ten minutes of a busy tree; the oldest ticks go first. */
    static final int MAX_EVENTS = 200_000;

    /** The events of one tick. */
    public record Span(long tick, int first, int end) {}

    /** The active states a tick left — the last of its active-states events, as Unreal keeps (§2.2). */
    public record Change(long tick, int execution, List<Frame> frames, String path) {}

    /**
     * One window of the timeline: a run of ticks with the same active states, Unreal's bar
     * ({@code FInstanceTrackHelper::RebuildEventData}).
     *
     * @param end the tick it ends before; for the last window, the server's now
     */
    public record Window(long start, long end, int execution, String path, List<Frame> frames) {}

    /** A stretch nothing was recorded in: the debugger was not looking, or a reading was cut short. */
    public record Gap(long from, long to) {}

    private final List<Event> events = new ArrayList<>();
    private final List<Span> spans = new ArrayList<>();
    private final List<Change> changes = new ArrayList<>();
    private final List<Gap> gaps = new ArrayList<>();
    /** The log events, kept as they come — the timeline draws them every frame. */
    private final List<Event> logs = new ArrayList<>();

    private final List<Integer> executions = new ArrayList<>();
    private List<Window> windows = List.of();
    private int windowsVersion = -1;
    private long windowsNow = Long.MIN_VALUE;
    /** state id → the ticks it was entered in, for how long it has been in. */
    private final Map<UUID, TreeSet<Long>> entered = new HashMap<>();

    private long since = Long.MIN_VALUE;
    private long lastSeq;
    private long lastTick = Long.MIN_VALUE;
    /** Whether the active states as of the last event are known — not before the first change, nor after a gap. */
    private boolean known;

    @Nullable
    private StateTreeDebugSnapshot latest;

    private int version;

    /**
     * Takes a reading: the events it has that are new, in order.
     *
     * @return whether anything changed
     */
    public boolean accept(StateTreeDebugSnapshot snapshot) {
        boolean changed = latest == null || !sameState(latest, snapshot);
        latest = snapshot;
        // -1: not recorded — a reading of the state as it is, no events, nothing begun or ended
        if (snapshot.since() >= 0) {
            changed |= acceptRecorded(snapshot);
        }
        if (events.size() > MAX_EVENTS) {
            trim();
        }
        if (changed) {
            version++;
        }
        return changed;
    }

    private boolean acceptRecorded(StateTreeDebugSnapshot snapshot) {
        boolean changed = false;
        if (snapshot.since() != since) {
            // a new recording: what came before it stays, and what lies between is not known
            if (lastTick != Long.MIN_VALUE && snapshot.since() > lastTick + 1) {
                addGap(lastTick + 1, snapshot.since());
            }
            since = snapshot.since();
            lastSeq = 0;
            known = false;
        }
        long resumed = Long.MIN_VALUE;
        for (Event event : snapshot.events()) {
            if (event.seq() <= lastSeq) {
                continue;
            }
            if (event.seq() > lastSeq + 1) {
                // events the server had and no reading carried: this client stopped for longer than it keeps readings
                // (DebugReceiver), or a reading was cut short
                missed(event.tick());
                resumed = event.tick();
            } else if (!known && resumed == Long.MIN_VALUE) {
                resumed = event.tick();
            }
            lastSeq = event.seq();
            append(event);
            changed = true;
        }
        if (snapshot.seq() > lastSeq) {
            // the server had more than this reading carried, all of it older than it looks back over
            missed(snapshot.gameTime());
            resumed = snapshot.gameTime();
            lastSeq = snapshot.seq();
        }
        if (!known) {
            // nothing has said what is active since the history lost track, and no change since: what the reading says
            // is active was, all along. The timeline goes on from there rather than blank until the next change
            long from = resumed != Long.MIN_VALUE ? resumed : snapshot.gameTime();
            List<Frame> active = snapshot.active();
            putChange(new Change(from, snapshot.execution(), active, path(active)));
            lastTick = Math.max(lastTick, from);
            changed = true;
        }
        return changed;
    }

    /**
     * Events up to {@code until} that never arrived: a gap from what the history has (when it has anything to have one
     * in), and what is active after it not known until something says.
     */
    private void missed(long until) {
        long from = lastSeq == 0 ? since : lastTick + 1;
        if (lastTick != Long.MIN_VALUE && until > from) {
            addGap(from, until);
            lastTick = until - 1;
        }
        known = false;
    }

    /** A stretch nothing was recorded in — one with the last when they touch. */
    private void addGap(long from, long to) {
        Gap last = gaps.isEmpty() ? null : gaps.getLast();
        if (last != null && last.to() >= from) {
            gaps.set(gaps.size() - 1, new Gap(last.from(), Math.max(last.to(), to)));
        } else {
            gaps.add(new Gap(from, to));
        }
    }

    private static boolean sameState(StateTreeDebugSnapshot a, StateTreeDebugSnapshot b) {
        return a.gameTime() == b.gameTime()
                && a.hitSeq() == b.hitSeq()
                && a.frozen() == b.frozen()
                && a.runStatus() == b.runStatus()
                && a.breakpoints().equals(b.breakpoints());
    }

    private void append(Event event) {
        put(event);
        if (event.kind() == Kind.ACTIVE_STATES) {
            putChange(new Change(event.tick(), event.execution(), event.frames(), path(event.frames())));
        }
        if (event.kind() == Kind.STATE
                && event.type() == StateTreeTraceEventType.ON_ENTERED
                && event.element() != null
                && event.element().id() != null) {
            entered.computeIfAbsent(event.element().id(), id -> new TreeSet<>()).add(event.tick());
        }
    }

    /** An event at the end, in its tick's span — and among the diamonds when it is a log line. */
    private void put(Event event) {
        int index = events.size();
        events.add(event);
        lastTick = Math.max(lastTick, event.tick());
        Span last = spans.isEmpty() ? null : spans.getLast();
        if (last == null || last.tick() != event.tick()) {
            spans.add(new Span(event.tick(), index, index + 1));
        } else {
            spans.set(spans.size() - 1, new Span(last.tick(), last.first(), index + 1));
        }
        if (event.kind() == Kind.LOG) {
            logs.add(event);
        }
    }

    /** A tick's active states: a later change in the same tick replaces the earlier — the tick's last is what it left. */
    private void putChange(Change change) {
        if (!changes.isEmpty() && changes.getLast().tick() == change.tick()) {
            changes.set(changes.size() - 1, change);
        } else {
            changes.add(change);
        }
        known = true;
        // a run that has nothing active has no row of its own
        if (!change.frames().isEmpty() && !executions.contains(change.execution())) {
            executions.add(change.execution());
        }
    }

    /** The oldest ticks let go of, down to three quarters of the cap. */
    private void trim() {
        int keepFrom = 0;
        int target = events.size() - MAX_EVENTS * 3 / 4;
        for (Span span : spans) {
            if (span.first() >= target) {
                keepFrom = span.first();
                break;
            }
        }
        if (keepFrom <= 0) {
            return;
        }
        long firstTick = events.get(keepFrom).tick();
        List<Event> kept = new ArrayList<>(events.subList(keepFrom, events.size()));
        List<Change> keptChanges = new ArrayList<>();
        Change before = null;
        for (Change change : changes) {
            if (change.tick() < firstTick) {
                before = change;
            } else {
                keptChanges.add(change);
            }
        }
        forgetEvents();
        // the states that were active as what is kept begins, so its first window still says what they were
        if (before != null) {
            putChange(new Change(firstTick, before.execution(), before.frames(), before.path()));
        }
        entered.values().forEach(ticks -> ticks.headSet(firstTick).clear());
        gaps.removeIf(gap -> gap.to() <= firstTick);
        kept.forEach(this::put);
        keptChanges.forEach(this::putChange);
    }

    private void forgetEvents() {
        events.clear();
        spans.clear();
        changes.clear();
        logs.clear();
        executions.clear();
        lastTick = Long.MIN_VALUE;
    }

    /** Forgets everything — Unreal's Reset Tracks. */
    public void clear() {
        forgetEvents();
        gaps.clear();
        entered.clear();
        // what is active goes on: the next reading says it, and the timeline starts there
        known = false;
        // the recording goes on: what it sends from here is new, what it sent before is not wanted again
        version++;
    }

    // ------------------------------------------------------------------------------------------------- reading

    /** Bumps whenever anything changes, for a view to know when to look again. */
    public int version() {
        return version;
    }

    /** The newest reading, or null before the first. */
    @Nullable
    public StateTreeDebugSnapshot latest() {
        return latest;
    }

    /** The server's now, as far as this side knows — the live end of the last window. */
    public long nowTick() {
        long now = latest == null ? 0 : latest.gameTime();
        return Math.max(now, lastTick == Long.MIN_VALUE ? now : lastTick);
    }

    /** The oldest tick anything recorded is at, a stretch not recorded too; the server's now before anything is. */
    public long firstTick() {
        long first = nowTick();
        if (!spans.isEmpty()) {
            first = Math.min(first, spans.getFirst().tick());
        }
        if (!changes.isEmpty()) {
            first = Math.min(first, changes.getFirst().tick());
        }
        if (!gaps.isEmpty()) {
            first = Math.min(first, gaps.getFirst().from());
        }
        return first;
    }

    public List<Event> events() {
        return events;
    }

    public List<Span> spans() {
        return spans;
    }

    public List<Change> changes() {
        return changes;
    }

    public List<Gap> gaps() {
        return gaps;
    }

    /** The event numbered {@code seq} in the current recording, or null. */
    @Nullable
    public Event eventNumbered(long seq) {
        for (int i = events.size() - 1; i >= 0; i--) {
            Event event = events.get(i);
            if (event.seq() == seq) {
                return event;
            }
            if (event.seq() < seq) {
                break;
            }
        }
        return null;
    }

    /** The events of tick {@code tick}, oldest first — none when nothing happened in it. */
    public List<Event> eventsAt(long tick) {
        int at = spanIndexAt(tick);
        if (at < 0 || spans.get(at).tick() != tick) {
            return List.of();
        }
        Span span = spans.get(at);
        return events.subList(span.first(), span.end());
    }

    /** The last span at or before {@code tick}, or -1. */
    int spanIndexAt(long tick) {
        return lastAtOrBefore(spans, Span::tick, tick);
    }

    /** The last change at or before {@code tick}, or -1. */
    int changeIndexAt(long tick) {
        return lastAtOrBefore(changes, Change::tick, tick);
    }

    /** The last of {@code list}, in tick order, at or before {@code tick}, or -1. */
    private static <T> int lastAtOrBefore(List<T> list, ToLongFunction<T> tickOf, long tick) {
        int low = 0;
        int high = list.size() - 1;
        int found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (tickOf.applyAsLong(list.get(mid)) <= tick) {
                found = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return found;
    }

    /**
     * The active states at {@code tick} — Unreal's {@code SetScrubTime} (§2.4): the last change at or before it; none before
     * the first, and none in a gap, where nothing is known.
     */
    public List<Frame> activeAt(long tick) {
        for (Gap gap : gaps) {
            if (tick >= gap.from() && tick < gap.to()) {
                return List.of();
            }
        }
        int at = changeIndexAt(tick);
        return at < 0 ? List.of() : changes.get(at).frames();
    }

    /**
     * The windows of the timeline, oldest first; a run with no active states draws none (Unreal draws a blank bar, a
     * quirk not copied: §6 #8). Made again only when something changed or the server's now moved: the timeline asks
     * every frame.
     */
    public List<Window> windows() {
        long now = nowTick() + 1;
        if (windowsVersion == version && windowsNow == now) {
            return windows;
        }
        List<Window> made = new ArrayList<>(changes.size());
        for (int i = 0; i < changes.size(); i++) {
            Change change = changes.get(i);
            long end = i + 1 < changes.size() ? changes.get(i + 1).tick() : now;
            for (Gap gap : gaps) {
                if (gap.from() > change.tick() && gap.from() < end) {
                    end = gap.from();
                }
            }
            if (!change.path().isEmpty() && end > change.tick()) {
                made.add(new Window(change.tick(), end, change.execution(), change.path(), change.frames()));
            }
        }
        windows = made;
        windowsVersion = version;
        windowsNow = now;
        return windows;
    }

    /** Every execution seen, in order — the timeline's rows (Unreal's "Execution #N"). */
    public List<Integer> executions() {
        if (executions.isEmpty() && latest != null && latest.execution() > 0) {
            return List.of(latest.execution());
        }
        return executions;
    }

    /** Every log event, for the timeline's diamonds. */
    public List<Event> logs() {
        return logs;
    }

    /**
     * How long {@code state} had been in at {@code tick}, in ticks — from the last time it was entered at or before then — or
     * -1 when that was not recorded. Not Unreal's: its timeline's bar is the only measure it gives.
     */
    public long ticksInState(UUID state, long tick) {
        TreeSet<Long> ticks = entered.get(state);
        Long at = ticks == null ? null : ticks.floor(tick);
        if (at == null) {
            return -1;
        }
        for (Gap gap : gaps) {
            if (gap.from() > at && gap.from() <= tick) {
                // it may have been left and entered again in there
                return -1;
            }
        }
        return tick - at;
    }

    /**
     * What each task last said up to {@code tick} since its state's window began — task id → status. Not Unreal's: its States
     * view marks nothing on a task; its events say it one tick at a time.
     */
    public Map<UUID, StateTreeRunStatus> taskStatusesAt(long tick) {
        Map<UUID, StateTreeRunStatus> statuses = new HashMap<>();
        int change = changeIndexAt(tick);
        long from = change < 0 ? Long.MIN_VALUE : changes.get(change).tick();
        int last = spanIndexAt(tick);
        if (last < 0) {
            return statuses;
        }
        int end = spans.get(last).end();
        for (int i = end - 1; i >= 0; i--) {
            Event event = events.get(i);
            if (event.tick() < from) {
                break;
            }
            if (event.kind() != Kind.TASK
                    || event.element() == null
                    || event.element().id() == null) {
                continue;
            }
            StateTreeTraceEventType type = event.type();
            if (type == StateTreeTraceEventType.ON_ENTERED
                    || type == StateTreeTraceEventType.ON_TICKED
                    || type == StateTreeTraceEventType.ON_TASK_COMPLETED) {
                statuses.putIfAbsent(event.element().id(), event.status());
            }
        }
        return statuses;
    }

    // ------------------------------------------------------------------------------------------------- stepping

    /** Unreal's Previous Frame (§2.5): the span before the one at {@code tick}, or the last when past them all. */
    public long previousFrame(long tick) {
        return stepBack(spans, Span::tick, tick);
    }

    /** Unreal's Next Frame: the span after the one at {@code tick}, or the first when before them all. */
    public long nextFrame(long tick) {
        return stepOn(spans, Span::tick, tick);
    }

    /**
     * Unreal's Previous State Change (§2.5): the start of the window {@code tick} is in when it is past that start, else the
     * change before.
     */
    public long previousChange(long tick) {
        return stepBack(changes, Change::tick, tick);
    }

    /** Unreal's Next State Change: the change after {@code tick}. */
    public long nextChange(long tick) {
        return stepOn(changes, Change::tick, tick);
    }

    /** Unreal's step back (§2.5): the start of the one {@code tick} is in when it is past that start, else the one before. */
    private static <T> long stepBack(List<T> list, ToLongFunction<T> tickOf, long tick) {
        int at = lastAtOrBefore(list, tickOf, tick);
        if (at < 0) {
            return tick;
        }
        long start = tickOf.applyAsLong(list.get(at));
        if (start < tick) {
            return start;
        }
        return at > 0 ? tickOf.applyAsLong(list.get(at - 1)) : tick;
    }

    /** Unreal's step on: the one after {@code tick}'s, or the first when before them all. */
    private static <T> long stepOn(List<T> list, ToLongFunction<T> tickOf, long tick) {
        int next = lastAtOrBefore(list, tickOf, tick) + 1;
        return next < list.size() ? tickOf.applyAsLong(list.get(next)) : tick;
    }

    /** The active states as Unreal's timeline labels them (§3.4): every frame's states' names, dotted. */
    public static String path(List<Frame> frames) {
        StringBuilder path = new StringBuilder();
        for (Frame frame : frames) {
            for (Element state : frame.states()) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(state.name());
            }
        }
        return path.toString();
    }

    /** Whether a state is among {@code frames}' active states. */
    public static boolean isActive(List<Frame> frames, UUID state) {
        for (Frame frame : frames) {
            for (Element element : frame.states()) {
                if (state.equals(element.id())) {
                    return true;
                }
            }
        }
        return false;
    }
}
