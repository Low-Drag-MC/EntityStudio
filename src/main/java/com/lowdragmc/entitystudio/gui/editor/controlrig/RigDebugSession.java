package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.RigGraphLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigSelectedDrawing;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphHost;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphRun;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The rig editor's debugging: the rig the viewport runs, watched ({@link RigDebugger}), and told in the editor's
 * terms. The debugger names a node as the compiled rig does; a canvas names it as it is drawn; the rig's document
 * knows both names ({@link ControlRigDocument#runName}).
 *
 * <p>The viewport's rig is made anew whenever the rig being edited changes, a frame or two after. This follows it:
 * it watches whichever rig is running, shows nothing while that rig is of the graphs as they were, and a stop asked
 * for at a node is asked for again of each new rig, so a value can be changed while stopped and the rig stops at the
 * same node with the new value.
 *
 * <p>What is written on the canvas (a node's time, a watched value) is made here a few times a second and kept, not
 * each time a node is drawn: the canvas draws every node every frame, and a number that changes every frame cannot
 * be read anyway.
 */
public final class RigDebugSession implements RigGraphRun {

    /** How often what is written on the canvas is made again, in milliseconds. */
    private static final long TEXT_INTERVAL = 200;

    /** How many values are written beside one node at most. */
    private static final int MAX_LINES = 8;

    private final ControlRigDocument document;
    private final Supplier<ControlRig> running;
    private final RigDebugger debugger = new RigDebugger();

    private boolean shown;
    private boolean times;

    @Nullable
    private Object watchedProgram;

    /** The node the rig is asked to stop at, as it is drawn; null for none. Kept across the rig being made anew. */
    @Nullable
    private UUID stopAt;

    /** The node the rig was last seen stopped at, as it is drawn; null while it is not stopped. */
    @Nullable
    private UUID haltedNode;

    /** A step has been asked for and has not come to rest yet; and where the last one that did left the rig. */
    private boolean stepTaken;

    @Nullable
    private ControlRigDocument.Drawn stepLanding;

    private record Watch(UUID node, String pin) {}

    private final Set<Watch> watches = new LinkedHashSet<>();

    // ---- what is written on the canvas, made every TEXT_INTERVAL
    private long textMadeAt;
    private int textSerial;
    private final Map<UUID, String> timeLabels = new HashMap<>();
    private final Map<UUID, Float> heats = new HashMap<>();

    private record Lines(int serial, List<String> lines) {}

    private final Map<UUID, Lines> watchedLines = new HashMap<>();
    private final Map<UUID, Lines> allLines = new HashMap<>();

    // ---- what the rig said
    private int saidSignature;
    private int saidVersion;
    private List<RigDebugger.Said> said = List.of();
    private final Map<UUID, RigGraphHost.NodeMessage> saidByNode = new HashMap<>();

    /**
     * For a rig run by something other than this editor (a body in the world): says whether the rig it is handed
     * runs the graphs the document draws. Null in the editor, whose viewport runs the document's own rig.
     */
    @Nullable
    private final Predicate<ControlRig> lookingOn;

    public RigDebugSession(ControlRigDocument document, Supplier<ControlRig> running) {
        this(document, running, null);
    }

    /**
     * A session that looks on at a rig something else runs, and leaves the running of it alone.
     *
     * <p>The editor's viewport runs the very rig the document compiled, and may start it over to watch it from
     * the top. A body's rig in the world is neither: it was compiled from the same graphs somewhere else, which
     * only whoever opened the document for it can know, and starting it over would be seen in the game.
     *
     * @param lookingOn whether a rig runs the graphs the document draws; null for the editor's own viewport
     */
    public RigDebugSession(
            ControlRigDocument document, Supplier<ControlRig> running, @Nullable Predicate<ControlRig> lookingOn) {
        this.document = document;
        this.running = running;
        this.lookingOn = lookingOn;
    }

    /** Whether a rig runs the graphs as the document draws them now. */
    private boolean runsTheseGraphs(ControlRig rig) {
        return lookingOn != null ? lookingOn.test(rig) : rig.definition() == document.definition();
    }

    /** The rig's graphs as they are drawn, which this tells the run in terms of. */
    public ControlRigDocument document() {
        return document;
    }

    /** The debugger itself, for a pane that lists what it has. */
    public RigDebugger debugger() {
        return debugger;
    }

    /**
     * Takes in the frame the viewport's rig just ran. Once each time the viewport draws, after the rig has been
     * evaluated for it.
     */
    public void frame() {
        ControlRig rig = running.get();
        // a rig of the graphs as they were says nothing true of the nodes as they are
        if (rig == null || !runsTheseGraphs(rig)) {
            if (debugger.rig() != null) {
                debugger.detach();
                watchedProgram = null;
            }
            setShown(false);
            return;
        }
        Object program = rig.logic() instanceof RigGraphLogic graph ? graph.program() : null;
        if (debugger.rig() != rig || program != watchedProgram) {
            boolean another = debugger.rig() != rig;
            debugger.attach(rig);
            watchedProgram = program;
            forgetText();
            if (another && debugger.isWatching() && lookingOn == null) {
                // The viewport has run this rig once already, with nobody watching: what it said putting itself
                // together was said from nowhere, and is not said twice. It starts over, watched, which for a rig
                // a frame old loses nothing. Not a rig something else runs: that one has been running for as long
                // as its body has, and starting it over is its feet put back under it for everyone to see.
                rig.requestInit();
            }
            // A rig stopped by a step, or at an instruction, was stopped somewhere only the rig that is gone
            // could say: the new one is stopped at the node that one was at.
            if (stopAt == null) {
                stopAt = haltedNode;
            }
            stepTaken = false;
            applyStop();
        }
        setShown(debugger.isWatching());
        if (!debugger.sample()) {
            return;
        }
        ControlRigDocument.Drawn halted = haltedAt();
        if (debugger.isHalted()) {
            haltedNode = halted == null ? null : halted.node();
        } else if (!debugger.isStopping()) {
            haltedNode = null;
        }
        if (stepTaken && !debugger.isStepping()) {
            // the step has come to rest on another node, or run off the end
            stepTaken = false;
            stepLanding = halted;
        }
        takeInWhatWasSaid(rig);
        long now = System.currentTimeMillis();
        if (now - textMadeAt >= TEXT_INTERVAL) {
            textMadeAt = now;
            textSerial++;
            timeLabels.clear();
            heats.clear();
        }
    }

    private void setShown(boolean now) {
        if (shown != now) {
            shown = now;
            forgetText();
        }
    }

    private void forgetText() {
        textSerial++;
        timeLabels.clear();
        heats.clear();
        watchedLines.clear();
        allLines.clear();
    }

    /** Stops watching: the editor is closing. */
    public void dispose() {
        debugger.detach();
        watchedProgram = null;
        shown = false;
    }

    @Nullable
    private RigDebugger.Node name(UUID node) {
        return shown ? document.runName(node) : null;
    }

    /**
     * Has a node draw what it did on the frame last taken in, where its state can ({@link RigSelectedDrawing}):
     * nothing for a node that did not run on it, or whose state draws nothing.
     *
     * @return whether a state of the node was asked to draw
     */
    public boolean drawSelected(UUID node, RigDrawInterface draw) {
        RigDebugger.Node name = name(node);
        if (name == null) {
            return false;
        }
        boolean[] asked = {false};
        debugger.states(name, state -> {
            if (state instanceof RigSelectedDrawing drawing) {
                drawing.drawSelected(draw);
                asked[0] = true;
            }
        });
        return asked[0];
    }

    // -------------------------------------------------------------------------------------------- what is drawn

    @Override
    public boolean isShown() {
        return shown;
    }

    @Override
    public boolean showsTimes() {
        return times;
    }

    @Override
    public void setShowsTimes(boolean shown) {
        times = shown;
    }

    @Override
    public boolean ran(UUID node) {
        RigDebugger.Node name = name(node);
        return name != null && (debugger.ran(name) || debugger.isFolded(name));
    }

    @Override
    @Nullable
    public String timeLabel(UUID node) {
        if (!shown || !times) {
            return null;
        }
        String known = timeLabels.get(node);
        if (known != null) {
            return known.isEmpty() ? null : known;
        }
        RigDebugger.Node name = document.runName(node);
        String label = "";
        if (name != null && debugger.knows(name)) {
            RigDebugger.Stats stats = debugger.stats(name);
            if (stats.runs() > 0 || stats.averageNanos() > 0) {
                label = stats.runs() > 1
                        ? microseconds(stats.averageNanos()) + " ×" + stats.runs()
                        : microseconds(stats.averageNanos());
            }
        }
        timeLabels.put(node, label);
        return label.isEmpty() ? null : label;
    }

    /** A time in microseconds: {@code 12.3 µs}, and for a thousand or more of them {@code 1.25 ms}. */
    public static String microseconds(double nanos) {
        double micros = nanos / 1000.0;
        if (micros >= 1000.0) {
            return String.format(Locale.ROOT, "%.2f ms", micros / 1000.0);
        }
        return String.format(Locale.ROOT, micros >= 100.0 ? "%.0f µs" : "%.1f µs", micros);
    }

    @Override
    public float heat(UUID node) {
        if (!shown) {
            return 0f;
        }
        Float known = heats.get(node);
        if (known != null) {
            return known;
        }
        RigDebugger.Node name = document.runName(node);
        float heat = 0f;
        double slowest = debugger.slowestAverageNanos();
        if (name != null && slowest > 0) {
            heat = (float) Math.min(1.0, debugger.stats(name).averageNanos() / slowest);
        }
        heats.put(node, heat);
        return heat;
    }

    // ------------------------------------------------------------------------------------------------ stopping

    @Override
    public boolean isStopping() {
        return shown && debugger.isStopping();
    }

    @Override
    public boolean isHalted() {
        return shown && debugger.isHalted();
    }

    @Override
    public boolean isHaltedAt(UUID node) {
        RigDebugger.Node name = name(node);
        if (name == null || !debugger.isHalted()) {
            return false;
        }
        // The node that ran last; and the node the stop was asked for, which for one that calls a function is
        // not the same: the last to run is inside the function, in another graph.
        return name.equals(debugger.haltedNode()) || node.equals(stopAt);
    }

    @Override
    public boolean isCallingWhereHalted(UUID node) {
        RigDebugger.Node name = name(node);
        return name != null
                && debugger.isHalted()
                && debugger.callStack(debugger.haltedInstruction()).contains(name);
    }

    @Override
    public boolean canRunTo(UUID node) {
        RigDebugger.Node name = name(node);
        return name != null && debugger.canRunTo(name);
    }

    @Override
    public void runTo(UUID node) {
        stopAt = node;
        // a step still under way is given up for the stop asked for now, and is not told of as having landed
        stepTaken = false;
        applyStop();
    }

    private void applyStop() {
        UUID at = stopAt;
        if (at == null || !debugger.isWatching()) {
            return;
        }
        RigDebugger.Node name = document.runName(at);
        if (name == null || !debugger.runTo(name)) {
            // the node is gone, or takes no part in what runs any more: nowhere to stop
            stopAt = null;
        }
    }

    @Override
    public void stepForwards() {
        if (!isHalted()) {
            return;
        }
        // a step goes on from where the rig is, and the node it was asked to stop at is behind it
        stopAt = null;
        debugger.stepForwards();
        stepTaken = true;
    }

    /**
     * Where a step that has just come to rest left the rig, as it is drawn; given once, then null until the next
     * step. Null too for a step off the end of what runs, after which the rig is stopped nowhere.
     */
    @Nullable
    public ControlRigDocument.Drawn takeStepLanding() {
        ControlRigDocument.Drawn landed = stepLanding;
        stepLanding = null;
        return landed;
    }

    @Override
    public void resume() {
        stopAt = null;
        haltedNode = null;
        stepTaken = false;
        debugger.resume();
    }

    /**
     * Stops the rig at one instruction of its program, which is finer than a node: a node is several, and a
     * function's node is compiled once for each call of it.
     */
    public void runToInstruction(int instruction) {
        stopAt = null;
        stepTaken = false;
        debugger.runToInstruction(instruction);
    }

    /** The node the rig is stopped after, as it is drawn; null when it is not, or after something that is no node's. */
    @Nullable
    public ControlRigDocument.Drawn haltedAt() {
        RigDebugger.Node at = shown && debugger.isHalted() ? debugger.haltedNode() : null;
        return at == null ? null : document.drawnAt(at);
    }

    // -------------------------------------------------------------------------------------------------- values

    @Override
    public boolean isWatched(UUID node, String pin) {
        return watches.contains(new Watch(node, pin));
    }

    @Override
    public void setWatched(UUID node, String pin, boolean watched) {
        Watch watch = new Watch(node, pin);
        if (watched ? watches.add(watch) : watches.remove(watch)) {
            watchedLines.remove(node);
        }
    }

    /** Whether any of a node's values is watched. */
    public boolean hasWatches(UUID node) {
        for (Watch watch : watches) {
            if (watch.node().equals(node)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<String> valueLines(UUID node, boolean all) {
        if (!shown) {
            return List.of();
        }
        Map<UUID, Lines> kept = all ? allLines : watchedLines;
        Lines known = kept.get(node);
        if (known != null && known.serial() == textSerial) {
            return known.lines();
        }
        List<String> lines = new ArrayList<>();
        RigDebugger.Node name = document.runName(node);
        if (name != null) {
            // in the order the node's pins are drawn, and called what they are called on it
            for (RigNodeShape.Pin pin : outputsOf(name, node)) {
                if (lines.size() >= MAX_LINES) {
                    break;
                }
                String value = debugger.value(name, pin.name());
                String label = RigGraphNode.pinLabel(pin).getString();
                if (all) {
                    if (value != null) {
                        lines.add(label + " = " + value);
                    }
                } else if (watches.contains(new Watch(node, pin.name()))) {
                    // a watched value the node has not given this frame is still a line: the watch is on
                    lines.add(label + " = " + (value == null ? "—" : value));
                }
            }
        }
        kept.put(node, new Lines(textSerial, List.copyOf(lines)));
        return lines;
    }

    /** The values a drawn node gives, as its pins say them, in the order they are drawn. */
    private List<RigNodeShape.Pin> outputsOf(RigDebugger.Node name, UUID node) {
        ControlRigDocument.Drawn at = document.drawnAt(name);
        List<RigNodeShape.Pin> outputs = new ArrayList<>();
        if (at != null
                && at.graph().graphModel.getModel(node) instanceof ICustomNodeModel custom
                && custom.getNode() instanceof RigGraphNode rig) {
            for (RigNodeShape.Pin pin : rig.shape()) {
                if (!pin.input() && !pin.isExecution()) {
                    outputs.add(pin);
                }
            }
        }
        return outputs;
    }

    // ------------------------------------------------------------------------------------------------ messages

    private void takeInWhatWasSaid(ControlRig rig) {
        List<RigContext.Message> messages = rig.context().messages();
        int signature = 31 * System.identityHashCode(rig) + messages.size();
        for (int i = 0, n = messages.size(); i < n; i++) {
            // By what is said and not by which object says it: a node that says the same thing every frame says it
            // with another object each time, and whoever lists the messages has nothing new to list.
            RigContext.Message message = messages.get(i);
            signature = 31 * signature + message.severity().ordinal();
            signature = 31 * signature + message.event().hashCode();
            signature = 31 * signature + message.text().hashCode();
            signature = 31 * signature + message.instruction();
        }
        if (signature == saidSignature) {
            return;
        }
        saidSignature = signature;
        saidVersion++;
        said = List.copyOf(debugger.said());
        saidByNode.clear();
        for (RigDebugger.Said each : said) {
            if (each.node() == null || each.severity() == RigContext.Severity.INFO) {
                continue;
            }
            boolean error = each.severity() == RigContext.Severity.ERROR;
            // on the node it was said from, and for one inside a function on every node that leads there as well
            ControlRigDocument.Drawn at = document.drawnAt(each.node());
            if (at != null) {
                mark(at.node(), error, each.text());
            }
            for (RigDebugger.Node caller : each.callers()) {
                ControlRigDocument.Drawn calling = document.drawnAt(caller);
                if (calling != null) {
                    mark(calling.node(), error, each.text());
                }
            }
        }
    }

    private void mark(UUID node, boolean error, String text) {
        RigGraphHost.NodeMessage before = saidByNode.get(node);
        if (before == null || (error && !before.error())) {
            saidByNode.put(node, new RigGraphHost.NodeMessage(error, text));
        }
    }

    @Override
    @Nullable
    public RigGraphHost.NodeMessage saidBy(UUID node) {
        return shown ? saidByNode.get(node) : null;
    }

    /** What the running rig has said, in its order; empty while there is no run to show. */
    public List<RigDebugger.Said> said() {
        return shown ? said : List.of();
    }

    /** A number that changes whenever {@link #said} would give something else. */
    public int saidVersion() {
        return shown ? saidVersion : -1;
    }
}
