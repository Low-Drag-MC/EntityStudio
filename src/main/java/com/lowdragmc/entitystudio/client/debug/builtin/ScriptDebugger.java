package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Status;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Variable;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptReading;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.GraphElementModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every script's section</b> — Unreal's Blueprint debugger for one debug object, in text: the variables'
 * watch values ({@code KismetDebugUtilities.cpp:1695} {@code GetWatchText}) and the Data Flow tab's latent
 * actions ({@code SKismetDebuggingView.cpp:369-374}, each named by the node it waits under,
 * {@code SKismetDebugTreeView.cpp:916-930}), plus where the copy's life stands.
 *
 * <p>⚠️ <b>Two copies, side by side.</b> A script runs on every copy of its body — the server's, the driver's,
 * each watcher's — with a variable store of its own (see {@link ScriptDebugSnapshot}). Every variable this client's
 * copy declares is listed; where the server's reading ({@link ScriptReading}) holds something else, the server's
 * value is said first — it is the authority — and this client's after it as {@code ≠ this client: …} in
 * {@link DebugLine#MODIFIED}, the way every debugger here sets two copies side by side. {@code F3 + E} shows only
 * those differences, a few of them — a body may carry several scripts.
 *
 * <p>⚠️ <b>The server's reading is up to {@code DebugNetwork.PERIOD_TICKS} ticks old</b> when it is drawn, and this
 * client's copy is read the frame it is drawn: a variable that changes every tick — a counter, a timer — will often
 * show as differing when both copies agree tick for tick. A difference that <b>stays</b> is the bug this is for.
 *
 * <p>⚠️ Called every frame: the graph's variables are listed once per runner ({@link ScriptComponent#runnerEpoch}),
 * a node's title once per node, and nothing walks the graph while it draws.
 *
 * <p>Not yet Unreal's whole tool: Unreal shows the graph itself, read only, with a watch bubble on each watched
 * pin. That is a section of its own like {@link AbpDebugSection}, with these variable lines as its left pane — not
 * this round. Nor does a latent action say how long it has left (Unreal's {@code FPendingLatentAction::
 * GetDescription}, {@code DelayAction.h:35-41} {@code "Delay (0.300 seconds left)"}): {@code LatentAction} has
 * nothing to ask.
 */
public final class ScriptDebugger implements ComponentDebugger<ScriptComponent> {

    public static final ScriptDebugger INSTANCE = new ScriptDebugger();

    /** How many differing variables {@code F3 + E} names before the rest is a count. */
    static final int BRIEF_DIFFERENCES = 3;

    /** Per component, what its runner's graph declares — client thread only, like every describe. */
    private static final Map<ScriptComponent, Shape> SHAPES = new WeakHashMap<>();

    private ScriptDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.script";
    }

    @Override
    public void describe(DebugContext<ScriptComponent> context, List<DebugLine> into) {
        ScriptComponent own = context.local();
        ScriptDebugSnapshot server = context.reading(ScriptReading.INSTANCE);
        if (own == null) {
            lines(null, server, ScriptDebugger::unknownNode, List.of(), into);
            return;
        }
        Shape shape = shape(own);
        EsScriptRunner runner = own.resolvedRunner();
        // ⚠️ The waits cut where the server's reading cuts them — the first LATENT_CAP in uid order, the same on both
        // sides. Uncut here, every wait past the server's last would read as this client's alone.
        ScriptDebugSnapshot local =
                ScriptReading.of(own, shape.declared, Integer.MAX_VALUE, ScriptDebugSnapshot.LATENT_CAP);
        lines(local, server, uid -> shape.title(uid, runner), shape.customEvents, into);
    }

    /** The state and what differs from the server — a body may carry several scripts. */
    @Override
    public void describeBrief(DebugContext<ScriptComponent> context, List<DebugLine> into) {
        ScriptComponent own = context.local();
        ScriptDebugSnapshot server = context.reading(ScriptReading.INSTANCE);
        if (own == null) {
            brief(null, server, into);
            return;
        }
        // ⚠️ Every frame, for every script on the body: only a variable the server has a value to compare it with is
        // written out — none at all while there is no reading — and no wait is named, the overlay shows none.
        List<ScriptReading.Declared> compared = comparable(shape(own).declared, server);
        brief(ScriptReading.of(own, compared, compared.size(), 0), server, into);
    }

    /** The declared variables a server's reading can be compared on: every one it lists, and — listing all — any. */
    private static List<ScriptReading.Declared> comparable(
            List<ScriptReading.Declared> declared, @Nullable ScriptDebugSnapshot server) {
        if (server == null || !server.status().hasGraph()) {
            return List.of();
        }
        if (server.hasEveryVariable()) {
            return declared;
        }
        List<ScriptReading.Declared> compared = new ArrayList<>();
        for (ScriptReading.Declared variable : declared) {
            if (server.variable(variable.name()) != null) {
                compared.add(variable);
            }
        }
        return compared;
    }

    // ------------------------------------------------------------------------------------ the window

    /**
     * The window's lines, from two copies' readings — what {@link #describe} says, callable without a context.
     *
     * @param local        this client's copy, or null when it no longer has the component
     * @param server       the server's reading, or null while none has arrived
     * @param nodeTitle    a node's title by its uid, in this client's graph
     * @param customEvents the script's {@code Custom Script Event} names
     */
    public static void lines(
            @Nullable ScriptDebugSnapshot local,
            @Nullable ScriptDebugSnapshot server,
            Function<String, String> nodeTitle,
            List<String> customEvents,
            List<DebugLine> into) {
        ScriptDebugSnapshot first = server != null ? server : local;
        if (first == null) {
            return;
        }
        ScriptDebugSnapshot client = server != null ? local : null;
        String state = state(first);
        into.add(new DebugLine(
                "Script  " + name(first) + "  " + state, first.status().isBad() ? BAD : HEADING));
        if (client != null && !state(client).equals(state)) {
            // ⚠️ begun there and not here is a Begin Play one side has not run — or, failed on one side, a node that
            // threw on that machine only
            into.add(new DebugLine(
                    "  ≠ this client: " + state(client), client.status().isBad() ? BAD : MODIFIED));
        }
        if (local == null) {
            into.add(new DebugLine("  this client's copy is gone — the server's is shown", DIM));
        }
        explain(first.status(), server != null ? "the server" : "this client", into);
        if (client != null && client.status() != first.status()) {
            explain(client.status(), "this client", into);
        }

        // every variable this client declares — the server's list is cut — compared where both copies have a graph:
        // a server that could not resolve the script has none to differ in, and saying so is the state line's job
        ScriptDebugSnapshot listed = local != null ? local : server;
        ScriptDebugSnapshot compared = comparedServer(local, server);
        variables(listed, compared, into);
        latent(listed, local, compared, nodeTitle, into);
        running(compared != null ? compared : listed, compared != null ? local : null, into);
        if (!customEvents.isEmpty()) {
            into.add(new DebugLine("  custom events: " + String.join(", ", customEvents), DIM));
        }
    }

    /** The server's reading to compare this client's copy with — null when there is not both, or no graph there. */
    @Nullable
    private static ScriptDebugSnapshot comparedServer(
            @Nullable ScriptDebugSnapshot local, @Nullable ScriptDebugSnapshot server) {
        return local != null && server != null && server.status().hasGraph() ? server : null;
    }

    /** What a status that is wrong means, and on which side. */
    private static void explain(Status status, String side, List<DebugLine> into) {
        switch (status) {
            case UNRESOLVED ->
                into.add(new DebugLine(
                        "  " + side + " has no such script in its library, or it " + "would not load", BAD));
            case FAILED ->
                into.add(new DebugLine(
                        "  a node threw on " + side + " — that copy runs nothing more; its " + "log says why", BAD));
            default -> {}
        }
    }

    private static void variables(
            ScriptDebugSnapshot listed, @Nullable ScriptDebugSnapshot server, List<DebugLine> into) {
        if (listed.variables().isEmpty()) {
            return;
        }
        into.add(new DebugLine(anyExposed(listed) ? "Variables  (* exposed)" : "Variables", HEADING));
        for (Variable variable : listed.variables()) {
            String servers = serverValue(server, variable.name());
            boolean differs = servers != null && !servers.equals(variable.value());
            into.add(
                    differs
                            ? differing(variable, servers)
                            : new DebugLine(
                                    "  " + variable.name() + (variable.exposed() ? "*" : "") + " = " + variable.value(),
                                    WHITE));
        }
        int more = listed.variableCount() - listed.variables().size();
        if (more > 0) {
            into.add(new DebugLine("  … and " + more + " more", DIM));
        }
    }

    /** {@code hp = 7  ≠ this client: 3} — the server's value, then this client's. */
    private static DebugLine differing(Variable mine, String servers) {
        return new DebugLine(
                "  " + mine.name() + (mine.exposed() ? "*" : "") + " = " + servers + "  ≠ this client: " + mine.value(),
                MODIFIED);
    }

    /**
     * The server's text of a variable, or null when there is nothing to compare with: no reading, or a list cut
     * before it. A graph that does not declare it at all — the server runs another version of the asset — is said.
     */
    @Nullable
    private static String serverValue(@Nullable ScriptDebugSnapshot server, String name) {
        if (server == null) {
            return null;
        }
        Variable theirs = server.variable(name);
        if (theirs != null) {
            return theirs.value();
        }
        return server.hasEveryVariable() ? "(not declared)" : null;
    }

    private static boolean anyExposed(ScriptDebugSnapshot snapshot) {
        for (Variable variable : snapshot.variables()) {
            if (variable.exposed()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Each pending wait by its node's title — the server's, then this client's when it waits on others.
     *
     * <p>⚠️ Both lists are compared on their first {@link ScriptDebugSnapshot#LATENT_CAP} only — what a reading
     * names, the first in uid order on either side. A wait past the server's cut is not a wait the server lacks.
     */
    private static void latent(
            ScriptDebugSnapshot listed,
            @Nullable ScriptDebugSnapshot local,
            @Nullable ScriptDebugSnapshot server,
            Function<String, String> nodeTitle,
            List<DebugLine> into) {
        if (server == null || local == null) {
            if (!listed.latent().isEmpty()) {
                into.add(new DebugLine("  latent: " + grouped(listed.latent(), nodeTitle), WHITE));
            }
            return;
        }
        List<String> servers = cut(server.latent());
        List<String> clients = cut(local.latent());
        if (servers.isEmpty() && clients.isEmpty()) {
            return;
        }
        into.add(new DebugLine("  latent: " + waits(servers, nodeTitle), servers.isEmpty() ? DIM : WHITE));
        if (!servers.equals(clients)) {
            into.add(new DebugLine("    ≠ this client: " + waits(clients, nodeTitle), MODIFIED));
        }
    }

    private static List<String> cut(List<String> waits) {
        return waits.size() > ScriptDebugSnapshot.LATENT_CAP ? waits.subList(0, ScriptDebugSnapshot.LATENT_CAP) : waits;
    }

    private static String waits(List<String> nodes, Function<String, String> nodeTitle) {
        return nodes.isEmpty() ? "nothing" : grouped(nodes, nodeTitle);
    }

    /** Tasks and bound events — the server's count, and this client's after one that differs. */
    private static void running(ScriptDebugSnapshot first, @Nullable ScriptDebugSnapshot client, List<DebugLine> into) {
        int clientTasks = client == null ? first.tasks() : client.tasks();
        int clientBound = client == null ? first.boundEvents() : client.boundEvents();
        if (first.tasks() == 0 && first.boundEvents() == 0 && clientTasks == 0 && clientBound == 0) {
            return;
        }
        boolean differs = clientTasks != first.tasks() || clientBound != first.boundEvents();
        into.add(new DebugLine(
                "  tasks " + count(first.tasks(), clientTasks) + "  ·  bound events "
                        + count(first.boundEvents(), clientBound),
                differs ? MODIFIED : DIM));
    }

    private static String count(int servers, int clients) {
        return servers == clients ? String.valueOf(servers) : servers + "  ≠ this client: " + clients;
    }

    /** {@code Delay ×2, Retriggerable Delay} — titles in first-seen order. */
    private static String grouped(List<String> nodes, Function<String, String> nodeTitle) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String node : nodes) {
            counts.merge(nodeTitle.apply(node), 1, Integer::sum);
        }
        List<String> parts = new ArrayList<>(counts.size());
        counts.forEach((title, n) -> parts.add(n == 1 ? title : title + " ×" + n));
        return String.join(", ", parts);
    }

    // ------------------------------------------------------------------------------------ F3 + E

    /**
     * {@code F3 + E}'s lines, from two copies' readings — what {@link #describeBrief} says: the script and its state
     * as a line under the component's name, then the variables the server holds otherwise, the first
     * {@value #BRIEF_DIFFERENCES} of them and a count of the rest.
     *
     * @param local this client's copy — only the variables it can be compared on need be written out in it
     */
    public static void brief(
            @Nullable ScriptDebugSnapshot local, @Nullable ScriptDebugSnapshot server, List<DebugLine> into) {
        ScriptDebugSnapshot first = server != null ? server : local;
        if (first == null) {
            return;
        }
        ScriptDebugSnapshot client = server != null ? local : null;
        String state = state(first);
        boolean differs = client != null && !state(client).equals(state);
        boolean bad = first.status().isBad() || differs && client.status().isBad();
        // a fact, not a heading: the overlay names the component on the line above
        into.add(new DebugLine(
                "  " + name(first) + "  " + state + (differs ? "  ≠ this client: " + state(client) : ""),
                bad ? BAD : differs ? MODIFIED : first.active() ? WHITE : DIM));

        ScriptDebugSnapshot compared = comparedServer(local, server);
        if (compared == null) {
            return;
        }
        int differing = 0;
        for (Variable variable : local.variables()) {
            String servers = serverValue(compared, variable.name());
            if (servers == null || servers.equals(variable.value())) {
                continue;
            }
            if (differing < BRIEF_DIFFERENCES) {
                into.add(differing(variable, servers));
            }
            differing++;
        }
        if (differing > BRIEF_DIFFERENCES) {
            into.add(new DebugLine("  … " + (differing - BRIEF_DIFFERENCES) + " more differ", DIM));
        }
    }

    // ------------------------------------------------------------------------------------ words

    private static String name(ScriptDebugSnapshot snapshot) {
        return snapshot.script().isEmpty() ? "(none)" : shortId(snapshot.script());
    }

    /** {@code begun}, {@code not begun, switched off} — where a copy stands, compared as one fact. */
    private static String state(ScriptDebugSnapshot snapshot) {
        String word =
                switch (snapshot.status()) {
                    case NO_SCRIPT -> "no script";
                    case UNRESOLVED -> "unresolved";
                    case NOT_BEGUN -> "not begun";
                    case BEGUN -> "begun";
                    case FAILED -> "FAILED";
                };
        return snapshot.active() ? word : word + ", switched off";
    }

    // ---------------------------------------------------------------------------------- per runner

    /**
     * The component's runner's shape, worked out again when the runner changes — every change of runner moves
     * {@link ScriptComponent#runnerEpoch}.
     */
    private static Shape shape(ScriptComponent component) {
        Shape shape = SHAPES.get(component);
        if (shape == null || shape.epoch != component.runnerEpoch()) {
            EsScriptRunner runner = component.resolvedRunner();
            shape = new Shape(
                    component.runnerEpoch(),
                    runner == null ? List.of() : ScriptReading.declared(runner),
                    sorted(component.indexedCustomScriptEventNames()));
            SHAPES.put(component, shape);
        }
        return shape;
    }

    private static List<String> sorted(Iterable<String> names) {
        List<String> list = new ArrayList<>();
        names.forEach(list::add);
        list.sort(null);
        return List.copyOf(list);
    }

    /** A node the graph here does not have — the server runs another version of the asset. */
    private static String unknownNode(String uid) {
        return "node " + (uid.length() > 8 ? uid.substring(0, 8) : uid);
    }

    /**
     * What one runner's graph declares, kept while the runner is the component's.
     *
     * <p>⚠️ Text only — no runner, no declaration, no node. It is the value of a weak table keyed by the component,
     * and the runner reaches the component (its retention test is a lambda over it): a value holding the runner
     * would keep its own key, and the body under it, for good.
     */
    private static final class Shape {

        final int epoch;
        final List<ScriptReading.Declared> declared;
        final List<String> customEvents;
        private final Map<String, String> titles = new HashMap<>();

        Shape(int epoch, List<ScriptReading.Declared> declared, List<String> customEvents) {
            this.epoch = epoch;
            this.declared = declared;
            this.customEvents = customEvents;
        }

        /**
         * A node's title by its uid — Unreal's latent line, {@code "{Title} (ID: …)"}, without the id — looked up in
         * the runner it is handed, which is this shape's own: the shape is replaced when the runner changes.
         */
        String title(String uid, @Nullable EsScriptRunner runner) {
            String known = titles.get(uid);
            if (known == null) {
                known = lookUp(uid, runner);
                titles.put(uid, known);
            }
            return known;
        }

        private static String lookUp(String uid, @Nullable EsScriptRunner runner) {
            if (runner != null) {
                try {
                    GraphElementModel model = runner.graph().graphModel.getModel(UUID.fromString(uid));
                    if (model instanceof AbstractNodeModel node) {
                        return node.getTitle().getString();
                    }
                } catch (IllegalArgumentException ignored) {
                    // not a uid at all — named as the unknown it is, below
                }
            }
            return unknownNode(uid);
        }
    }
}
