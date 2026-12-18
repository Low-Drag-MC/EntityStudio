package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventCall;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * A script's event entries, subscribed: Unreal's {@code BindDynamicDelegates} for one Blueprint. Every
 * {@link BoundEventEntry} of the graph is added to the event it names, on whatever the event's locator finds for the
 * script, and a firing runs the entries whose fixed filters let it through; a filter that is a pin is the entry's own
 * to read when it runs.
 *
 * <p>The entries are grouped by what they subscribe to (event and object), so ten entries on one volume are one
 * subscription. The sources are looked for again when the locator's memo moves (the tree changed shape, the entity got
 * another mount) and not otherwise.
 *
 * <p>A run is started through the {@link Host}, which owns every gate (a switched-off script, a copy that does not run
 * scripts, a graph being replaced), so nothing here decides whether a script may run.
 */
public final class ScriptEventBindings {

    /** Whoever runs the entries. */
    public interface Host {
        /**
         * Brings the graph up to date before a firing is run, which may index another graph: the asset was saved over
         * since the last tick. Then the firing is the saved graph's to run or not, never the old graph's nodes on the
         * new runner; a script runs none of a saved graph before its Begin Play.
         */
        void resolve();

        void runEventEntries(List<NodeModel> entries, ESEventCall call);

        /** Which machine the script runs on ("server" or "client"), for what is said of it. */
        String side();

        /**
         * Whether {@code Begin Play} has run. Before it, a firing of an event that replays ({@link ESEvent.Replay}) is
         * owed rather than run, as what was under way when the script subscribed is. True for a host with no Begin
         * Play.
         */
        default boolean hasBegun() {
            return true;
        }
    }

    private record Entry(NodeModel node, Map<String, String> options) {}

    /** What a group subscribes to: the same key in a re-indexed graph is the same subscription. */
    private record Key(ESEvent<?, ?> event, String objectName) {}

    private record Group(Key key, List<Entry> entries) {
        ESEvent<?, ?> event() {
            return key.event();
        }
    }

    /** A firing owed to a group once it has begun ({@link ESEvent.Replay}). */
    private record Owed(Group group, Object source, Object payload) {}

    /** One group listening on one source, {@code held} until it is let go of, which its listener asks first. */
    private record Bound(Group group, Object source, Subscription subscription, Held held) {}

    /** Whether a subscription is still held. */
    private static final class Held {
        boolean on = true;
    }

    private final Host host;
    private List<Group> groups = List.of();
    /** Bumped by every {@link #index}, so a firing can tell the graph changed under it. */
    private int generation;

    private final List<Bound> bound = new ArrayList<>(0);
    /** The memo of each group's locator the subscriptions were made against; null when not subscribed. */
    @Nullable
    private List<Object> subscribedMemos;

    private List<Owed> owed = List.of();

    public ScriptEventBindings(Host host) {
        this.host = host;
    }

    /** The entries of a newly resolved graph, or none, replacing whatever was subscribed. */
    public void index(@Nullable EsScriptGraph graph) {
        unbind();
        generation++;
        if (graph == null) {
            groups = List.of();
            return;
        }
        Map<Key, Group> byKey = new LinkedHashMap<>();
        for (NodeModel node : graph.entriesOf(BoundEventEntry.class)) {
            BoundEventEntry entry =
                    node instanceof ICustomNodeModel custom && custom.getNode() instanceof BoundEventEntry e ? e : null;
            ESEvent<?, ?> event = entry == null ? null : entry.event();
            if (event == null) {
                continue; // an entry with no event picked yet is unfinished, not wrong
            }
            String objectName = event.locator().takesObjectName() ? entry.objectName() : "";
            Group group = byKey.computeIfAbsent(new Key(event, objectName), key -> new Group(key, new ArrayList<>(2)));
            group.entries().add(new Entry(node, Map.copyOf(entry.filterOptions())));
        }
        groups = byKey.isEmpty() ? List.of() : List.copyOf(byKey.values());
    }

    /**
     * Subscribes, or looks for the sources again when what they are found from has moved, from the moment the script
     * is switched on and on every tick after, so a source that arrives late (a mount added afterwards) is heard.
     *
     * <p>Looking again keeps what is still there. A source found again is not subscribed again, so what was under way
     * on it is not owed a second time: the tree changing shape under an open overlap must not tell the script it began
     * twice.
     */
    public void refresh(@Nullable ESObject owner) {
        if (owner == null || groups.isEmpty()) {
            unbind();
            return;
        }
        List<Object> memos = new ArrayList<>(groups.size());
        for (Group group : groups) {
            memos.add(group.event().locator().memo(owner));
        }
        if (memos.equals(subscribedMemos)) {
            return;
        }
        subscribedMemos = memos;
        List<Bound> kept = new ArrayList<>(bound.size());
        List<Owed> nowOwed = new ArrayList<>(owed);
        for (Group group : groups) {
            for (Object source :
                    group.event().locateUnchecked(owner, group.key().objectName())) {
                Bound had = take(group, source);
                if (had != null) {
                    kept.add(had);
                    continue;
                }
                // a subscription let go of runs nothing: one whose unsubscribe threw may still be on its source, and
                // would run the old graph's entries on the new one, or run them twice once subscribed again
                Held held = new Held();
                kept.add(new Bound(
                        group,
                        source,
                        group.event().listenUnchecked(source, Map.of(), payload -> {
                            if (held.on) {
                                dispatch(group, source, payload);
                            }
                        }),
                        held));
                collectOwed(group, source, nowOwed);
            }
        }
        for (Bound gone : bound) {
            close(gone);
            nowOwed.removeIf(one -> one.group() == gone.group() && one.source() == gone.source());
        }
        bound.clear();
        bound.addAll(kept);
        owed = nowOwed.isEmpty() ? List.of() : nowOwed;
    }

    /**
     * How many entries are subscribed to {@code event} on {@code source} — a debugger's count: one subscription serves
     * every entry of a group, so the source's own listener count is the scripts', not the entries'.
     */
    public int entriesOn(ESEvent<?, ?> event, Object source) {
        int count = 0;
        for (Bound one : bound) {
            if (one.group().event() == event && one.source() == source && one.held().on) {
                count += one.group().entries().size();
            }
        }
        return count;
    }

    /** Takes the subscription of {@code group} on {@code source} out of {@link #bound}, if there is one. */
    @Nullable
    private Bound take(Group group, Object source) {
        for (int i = 0; i < bound.size(); i++) {
            Bound one = bound.get(i);
            if (one.group() == group && one.source() == source) {
                return bound.remove(i);
            }
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void collectOwed(Group group, Object source, List<Owed> into) {
        ESEvent.Replay replay = group.event().replay();
        if (replay == null) {
            return;
        }
        for (Object payload : (List<Object>) replay.open().apply(source)) {
            into.add(new Owed(group, source, payload));
        }
    }

    /**
     * Tells the entries what was already under way when they subscribed: after {@code Begin Play}, and only what
     * still is.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void tellOwed() {
        if (owed.isEmpty()) {
            return;
        }
        List<Owed> telling = owed;
        owed = List.of();
        for (Owed one : telling) {
            ESEvent.Replay replay = one.group().event().replay();
            if (replay != null && replay.stillOpen().test(one.source(), one.payload())) {
                run(one.group(), one.source(), one.payload());
            }
        }
    }

    public void unbind() {
        for (Bound one : bound) {
            close(one);
        }
        bound.clear();
        subscribedMemos = null;
        owed = List.of();
    }

    /**
     * One subscription off: no longer held first, so its listener runs nothing whatever follows; whatever its
     * unsubscribe throws (its event's code, or another mod's, as an event may bring its own subscriber) is caught and
     * said once for this side, the event and where it threw, as Bind Event's are ({@code BoundEvents.close}). A throw
     * used to leave the rest subscribed and stop half-way whatever was letting them go: the script switching off (its
     * tasks, waits and bindings kept, its End Play never run), a graph being indexed anew, the sources being looked
     * for again (what was just subscribed, lost).
     */
    private void close(Bound one) {
        one.held().on = false;
        try {
            one.subscription().close();
        } catch (Exception | LinkageError e) {
            StackTraceElement[] at = e.getStackTrace();
            String event = one.group().event().id();
            WarnOnce.warn(
                    "script-event-close-threw-" + host.side() + "-" + event + "#"
                            + e.getClass().getName() + "@" + (at.length == 0 ? "?" : at[0].toString()),
                    e,
                    "unsubscribing a script's entry from '{}' threw; the rest are let go all the same",
                    event);
        }
    }

    private void dispatch(Group group, Object source, Object payload) {
        if (forgiveOwed(group.event(), payload)) {
            return;
        }
        if (group.event().replay() != null) {
            // before Begin Play, owed with what was under way when it subscribed: told once, after it, if it still
            // is. A tree's components start one after another as it is built, the script among them, and which
            // came after the script would otherwise decide which it hears, and hear them inside the build; Unreal
            // raises no overlap before BeginPlay either (UPrimitiveComponent::UpdateOverlapsImpl)
            if (!host.hasBegun()) {
                if (!isOwed(group, source, payload)) {
                    List<Owed> more = new ArrayList<>(owed);
                    more.add(new Owed(group, source, payload));
                    owed = more;
                }
                return;
            }
            // and one still owed and fired again is told now, once
            strikeOwed(group, source, payload);
        }
        run(group, source, payload);
    }

    private boolean isOwed(Group group, Object source, Object payload) {
        for (Owed one : owed) {
            if (one.group() == group && one.source() == source && Objects.equals(one.payload(), payload)) {
                return true;
            }
        }
        return false;
    }

    private void strikeOwed(Group group, Object source, Object payload) {
        if (owed.isEmpty() || !isOwed(group, source, payload)) {
            return;
        }
        List<Owed> left = new ArrayList<>(owed);
        left.removeIf(one -> one.group() == group && one.source() == source && Objects.equals(one.payload(), payload));
        owed = left.isEmpty() ? List.of() : left;
    }

    /**
     * Whether {@code payload} ends a firing still owed; then it is struck off and its end is not told either: the
     * entries never heard it begin, and an end of nothing takes a count below zero.
     */
    private boolean forgiveOwed(ESEvent<?, ?> event, Object payload) {
        ESEvent<?, ?> begins = event.closes();
        if (begins == null || owed.isEmpty()) {
            return false;
        }
        for (int i = 0; i < owed.size(); i++) {
            Owed one = owed.get(i);
            if (one.group().event() == begins && Objects.equals(one.payload(), payload)) {
                List<Owed> left = new ArrayList<>(owed);
                left.remove(i);
                owed = left.isEmpty() ? List.of() : left;
                return true;
            }
        }
        return false;
    }

    private void run(Group group, Object source, Object payload) {
        int indexed = generation;
        host.resolve();
        Group current = group;
        if (generation != indexed) {
            // the graph was saved over since this was subscribed, and resolving indexed the new one: its entries for
            // the same subscription run, not the old graph's nodes on the new runner
            current = null;
            for (Group candidate : groups) {
                if (candidate.key().equals(group.key())) {
                    current = candidate;
                }
            }
            if (current == null) {
                return;
            }
        }
        // a fresh list per firing: a graph answering one may raise another from inside this run
        List<NodeModel> wanted = new ArrayList<>(current.entries().size());
        for (Entry entry : current.entries()) {
            if (current.event().accepts(entry.options(), payload)) {
                wanted.add(entry.node());
            }
        }
        if (!wanted.isEmpty()) {
            host.runEventEntries(wanted, new ESEventCall(current.event(), source, payload));
        }
    }
}
