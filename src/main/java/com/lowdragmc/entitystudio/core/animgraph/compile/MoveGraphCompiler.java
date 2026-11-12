package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphResult;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Turns an authored movement graph into something the solver can run</b> — IR in, a
 * {@link CompiledMoveGraph} out.
 *
 * <p>In this package rather than beside the runtime because everything it needs —
 * {@link ExprCompiler}, {@link GraphIndex}, {@link NodeTypeIds} — lives here and is package-private.
 * The package is "the compilers" rather than "the animation compilers": {@code ExprCompiler} has
 * served transition rules and value pins since long before this.
 *
 * <h2>Three programs out of one graph</h2>
 *
 * <p>An author draws <b>one</b> graph and it compiles to three programs, each walking back from its
 * own result nodes:
 *
 * <ul>
 *   <li><b>{@link NodeTypeIds#MOVE_PROPOSED}</b> — required. With the {@code Set State} nodes, it
 *       becomes {@code GenerateMove}: a {@link MoveGraphResult} block <i>and</i> the graph's own
 *       state after this tick, as one contiguous result.</li>
 *   <li><b>{@link NodeTypeIds#MOVE_INITIAL_STATE}</b> — optional, any number. Becomes
 *       {@code OnStart}: what a fresh activation begins with.</li>
 *   <li><b>{@link NodeTypeIds#RESULT}</b> — optional. Becomes {@code IsFinished}, and it is
 *       literally the transition rule's own bool result node, because it is the same question.</li>
 * </ul>
 *
 * <p>One graph rather than three, which an earlier draft of this had: {@code Set State} and
 * {@code Initial State} are two values of one variable, and splitting them across documents would
 * hide from an author that they are about the same thing. The cost is that a subexpression two
 * programs share is compiled into both — a few instructions, in a program that is already
 * straight-line arithmetic.
 *
 * <h2>⚠️ A state variable nobody sets keeps its value</h2>
 *
 * <p>The state half of the result is <b>every</b> state variable, every tick — the program answers
 * the whole block or the block would be half-written. So a variable with no {@code Set State} node
 * feeding it compiles to a read of itself: unchanged, rather than reset to zero. Without that, a
 * graph that updates one of its three counters would silently clear the other two.
 */
public final class MoveGraphCompiler {

    /** What an author fills in beside the graph — the asset's Basic Settings. */
    public record Settings(
            MoveMixMode mixMode, int priority, float defaultDuration, FinishVelocity finish, String[] modes) {}

    private MoveGraphCompiler() {}

    /**
     * <b>Compiles a graph that carries its own settings</b> — the ordinary path, and the one an
     * asset takes.
     *
     * <p>They live as options on the {@code Proposed Move} node rather than beside the graph, which
     * is what lets a movement graph be one graph and nothing else — see
     * {@code MoveResultEditorNodes.Proposed}. The {@code modes} list is derived from what that node
     * actually asks for, so a graph naming one mode declares one mode.
     */
    @Nullable
    public static CompiledMoveGraph compile(
            String ref, IRGraph graph, ParameterTable table, int stateVariables, CompileReport report) {
        IRNode proposed = single(graph, NodeTypeIds.MOVE_PROPOSED, "Proposed Move", report);
        if (proposed == null) {
            return null;
        }
        return compile(ref, graph, table, stateVariables, settingsOf(proposed), report);
    }

    /** The settings an author filled in on the proposal. */
    public static Settings settingsOf(IRNode proposed) {
        MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        String named = proposed.stringOption("mixMode", mixMode.name());
        for (MoveMixMode candidate : MoveMixMode.values()) {
            if (candidate.name().equals(named)) {
                mixMode = candidate;
                break;
            }
        }
        FinishVelocity finish = new FinishVelocity();
        String finishMode = proposed.stringOption("finishMode", FinishVelocity.Mode.MAINTAIN.name());
        if (FinishVelocity.Mode.SET.name().equals(finishMode)) {
            finish.settleAt(
                    proposed.floatOption("finishX", 0f),
                    proposed.floatOption("finishY", 0f),
                    proposed.floatOption("finishZ", 0f));
        } else if (FinishVelocity.Mode.CLAMP.name().equals(finishMode)) {
            finish.clampTo(proposed.floatOption("finishClamp", 0f));
        }
        // the modes it declares are the ones it asks for: a list beside the graph would be a second
        // place to keep in step, and the only consumer is the check that the name is one of them
        String mode = proposed.stringOption("mode", "");
        String[] modes = mode.isEmpty() ? new String[0] : new String[] {mode};
        return new Settings(
                mixMode, proposed.intOption("priority", 0), proposed.floatOption("duration", 0f), finish, modes);
    }

    /**
     * @param table   the graph's variables: its parameters first, then its state
     * @param stateVariables how many of {@code table}'s variables are state rather than parameters
     * @return the compiled graph, or null when {@code report} has errors in it
     */
    @Nullable
    public static CompiledMoveGraph compile(
            String ref,
            IRGraph graph,
            ParameterTable table,
            int stateVariables,
            Settings settings,
            CompileReport report) {
        int firstStateVariable = table.variableCount() - stateVariables;
        if (firstStateVariable < 0) {
            report.error(null, "a movement graph cannot have more state than variables");
            return null;
        }
        int parameterSlots = stateVariables == 0 ? table.slotCount() : table.slotOf(firstStateVariable);
        int stateSlots = table.slotCount() - parameterSlots;

        checkStateWrites(graph, table, firstStateVariable, report);
        if (report.hasErrors()) {
            return null;
        }

        var generateProgram =
                compileGenerate(graph, table, firstStateVariable, parameterSlots, stateSlots, settings, report);
        if (generateProgram == null) {
            return null;
        }
        var startProgram = compileStart(graph, table, firstStateVariable, parameterSlots, stateSlots, report);
        var finishedProgram = compileFinished(graph, table, report);
        if (report.hasErrors()) {
            return null;
        }

        float[] defaults = new float[parameterSlots];
        for (int slot = 0; slot < parameterSlots; slot++) {
            defaults[slot] = table.slotDefault(slot);
        }
        float[] defaultState = new float[stateSlots];
        for (int slot = 0; slot < stateSlots; slot++) {
            defaultState[slot] = table.slotDefault(parameterSlots + slot);
        }
        // the parameter half of the table, by name — what a caller queueing this graph may fill in
        List<CompiledMoveGraph.Parameter> exposed = new ArrayList<>(firstStateVariable);
        for (int variable = 0; variable < firstStateVariable; variable++) {
            exposed.add(new CompiledMoveGraph.Parameter(
                    table.name(variable), table.type(variable), table.slotOf(variable)));
        }
        return new CompiledMoveGraph(
                ref,
                generateProgram,
                startProgram,
                finishedProgram,
                settings.modes(),
                defaults,
                defaultState,
                settings.mixMode(),
                settings.priority(),
                settings.defaultDuration(),
                settings.finish(),
                exposed);
    }

    // ---- Generate Move ----

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram compileGenerate(
            IRGraph graph,
            ParameterTable table,
            int firstStateVariable,
            int parameterSlots,
            int stateSlots,
            Settings settings,
            CompileReport report) {
        GraphIndex index = new GraphIndex(graph, report);
        IRNode proposed = single(graph, NodeTypeIds.MOVE_PROPOSED, "Proposed Move", report);
        if (proposed == null) {
            return null;
        }
        ExprCompiler compiler = new ExprCompiler(index, table, report, false, true, new HashSet<>());

        List<ExprCompiler.BlockRoot> roots = new ArrayList<>();
        roots.add(root(index, compiler, proposed, "velocity", MoveGraphResult.VELOCITY_X, 3, 0f, report));
        roots.add(root(index, compiler, proposed, "yaw", MoveGraphResult.ANGULAR_YAW, 1, 0f, report));
        roots.add(root(index, compiler, proposed, "pitch", MoveGraphResult.ANGULAR_PITCH, 1, 0f, report));
        roots.add(root(index, compiler, proposed, "roll", MoveGraphResult.ANGULAR_ROLL, 1, 0f, report));
        // ⚠️ Unwired means YES. A graph with a Proposed Move node in it is a graph that means to
        // propose something; making the common case wire a constant true would be a pin every
        // author has to remember and whose absence produces a move that silently does nothing.
        roots.add(root(index, compiler, proposed, "contributed", MoveGraphResult.CONTRIBUTED, 1, 1f, report));
        // the mode is an option rather than a pin: it names one of a fixed authored list, and a
        // number arriving on a wire could not be checked against that list at compile time
        roots.add(
                new ExprCompiler.BlockRoot(MoveGraphResult.MODE, 1, null, null, modeIndex(proposed, settings, report)));

        warnIfTheTurnIsDiscarded(index, proposed, settings, report);

        addStateRoots(
                roots, index, compiler, graph, table, firstStateVariable, parameterSlots, MoveGraphResult.SIZE, report);

        var result = compiler.compileBlock(roots, MoveGraphResult.SIZE + stateSlots);
        return result == null ? null : result.program();
    }

    // ---- On Start ----

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram compileStart(
            IRGraph graph,
            ParameterTable table,
            int firstStateVariable,
            int parameterSlots,
            int stateSlots,
            CompileReport report) {
        if (stateSlots == 0 || !has(graph, NodeTypeIds.MOVE_INITIAL_STATE)) {
            // nothing to initialise, or nobody said anything about it: the activation starts at the
            // variables' own declared defaults, which CompiledMoveGraph fills in for a null program
            return null;
        }
        GraphIndex index = new GraphIndex(graph, report);
        ExprCompiler compiler = new ExprCompiler(index, table, report, false, true, new HashSet<>());
        List<ExprCompiler.BlockRoot> roots = new ArrayList<>();
        for (int variable = firstStateVariable; variable < table.variableCount(); variable++) {
            String name = table.name(variable);
            int slot = table.slotOf(variable) - parameterSlots;
            int width = table.width(variable);
            IRNode initial = nodeFor(graph, NodeTypeIds.MOVE_INITIAL_STATE, name);
            if (initial == null) {
                // ⚠️ The variable's DECLARED default, not zero. An author who gave a state variable
                // a default meant it, and an activation is exactly where a default applies.
                //
                // ⚠️⚠️⚠️ PER COMPONENT. `defaultValue(variable)` is component 0 alone, and a single
                // float handed to a three-wide root is broadcast — so a vector declared (1,2,3)
                // started at (1,1,1). It agreed with `defaultState` only while the graph had no
                // Initial State node at all, because that path is per slot; adding one for ANY
                // variable moved every other vector onto this branch and changed it silently.
                roots.add(new ExprCompiler.BlockRoot(
                        slot,
                        width,
                        null,
                        null,
                        table.defaultValue(variable),
                        declaredDefaults(table, variable, width)));
                continue;
            }
            roots.add(root(
                    index,
                    compiler,
                    initial,
                    "value",
                    slot,
                    width,
                    table.defaultValue(variable),
                    declaredDefaults(table, variable, width),
                    report));
        }
        var result = compiler.compileBlock(roots, stateSlots);
        return result == null ? null : result.program();
    }

    /** A declared default, component by component — what a vector's really is. */
    private static float[] declaredDefaults(ParameterTable table, int variable, int width) {
        float[] values = new float[width];
        for (int component = 0; component < width; component++) {
            values[component] = table.defaultValue(variable, component);
        }
        return values;
    }

    /**
     * ⚠️⚠️ <b>"I set a turn rate and nothing turns."</b>
     *
     * <p>{@code LayeredMoveGroup.mix} copies a source's angular rates only when its mix mode
     * overrides <i>everything</i> — Unreal's rule, and the right one: an override of the velocity is
     * a statement about where the body goes, not about where it looks, so a dash does not stop a
     * player steering. But a graph that fills in Turn Yaw under such a mode has written a number
     * that is discarded in silence, and there is nothing on screen to say so.
     *
     * <p>A warning rather than an error: it is a legitimate thing to leave wired while trying mix
     * modes out, and refusing to compile would be worse than saying so.
     */
    private static void warnIfTheTurnIsDiscarded(
            GraphIndex index, IRNode proposed, Settings settings, CompileReport report) {
        if (settings.mixMode().overridesEverything() || settings.mixMode() == MoveMixMode.ADDITIVE_VELOCITY) {
            return;
        }
        for (String turn : new String[] {"yaw", "pitch", "roll"}) {
            boolean wired = index.singleIncoming(proposed.id(), turn, report) != null;
            if (wired || proposed.floatOption("pin." + turn, 0f) != 0f) {
                report.warning(
                        proposed.id(),
                        "this graph sets " + turn + " on its proposal, but its "
                                + "mix mode is " + settings.mixMode() + ", which replaces the velocity and "
                                + "leaves the turn to the movement mode — so the number is discarded. Use "
                                + "Override All to turn the body.");
                return;
            }
        }
    }

    private static boolean has(IRGraph graph, String typeId) {
        for (IRNode node : graph.nodes()) {
            if (typeId.equals(node.typeId())) {
                return true;
            }
        }
        return false;
    }

    // ---- Is Finished ----

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram compileFinished(
            IRGraph graph, ParameterTable table, CompileReport report) {
        if (!has(graph, NodeTypeIds.RESULT)) {
            return null; // no Is Finished node: the duration decides, which is the ordinary rule
        }
        GraphIndex index = new GraphIndex(graph, report);
        IRNode result = single(graph, NodeTypeIds.RESULT, "Is Finished", report);
        if (result == null) {
            return null;
        }
        IRWire wire = index.singleIncoming(result.id(), "in", report);
        if (wire == null) {
            return null; // nothing wired: the duration decides, which is the ordinary rule
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(result.id(), "the Is Finished result comes from a missing node");
            return null;
        }
        ExprCompiler compiler = new ExprCompiler(index, table, report, false, true, new HashSet<>());
        var compiled = compiler.compile(source, wire.fromPort());
        return compiled == null ? null : compiled.program();
    }

    // ---- pieces ----

    /**
     * One root per state variable, in slot order — see the class note on why a variable nobody sets
     * still gets one.
     */
    private static void addStateRoots(
            List<ExprCompiler.BlockRoot> roots,
            GraphIndex index,
            ExprCompiler compiler,
            IRGraph graph,
            ParameterTable table,
            int firstStateVariable,
            int parameterSlots,
            int blockOffset,
            CompileReport report) {
        for (int variable = firstStateVariable; variable < table.variableCount(); variable++) {
            String name = table.name(variable);
            int slot = blockOffset + table.slotOf(variable) - parameterSlots;
            int width = table.width(variable);
            IRNode setter = nodeFor(graph, NodeTypeIds.MOVE_SET_STATE, name);
            if (setter == null) {
                // unchanged: a read of itself, which is what "nobody set it" has to mean
                roots.add(new ExprCompiler.BlockRoot(
                        slot,
                        width,
                        new IRNode(UUID.randomUUID(), NodeTypeIds.VAR_GET, Map.of("var", name)),
                        null,
                        0f));
                continue;
            }
            roots.add(root(index, compiler, setter, "value", slot, width, 0f, report));
        }
    }

    /**
     * ⚠️⚠️ <b>Both ways a state write can go nowhere, said out loud.</b>
     *
     * <p>{@link #nodeFor} takes the first node naming a variable and {@link #addStateRoots} only
     * looks for variables that were declared, so without this pass two mistakes compile cleanly and
     * do nothing:
     *
     * <ul>
     *   <li><b>Two nodes writing one variable</b> — one of them silently wins. Easy to reach now
     *       that a variable can be written by a scalar node or a vector one, which sit beside each
     *       other in the palette and differ only in their pin.</li>
     *   <li><b>A write naming a variable that does not exist</b> — a typo, or a rename that left
     *       the node behind. Nothing looks for it, so nothing misses it.</li>
     * </ul>
     *
     * <p>Both read on screen as "I set it and nothing happened", which is the hardest kind of
     * nothing to chase.
     */
    private static void checkStateWrites(
            IRGraph graph, ParameterTable table, int firstStateVariable, CompileReport report) {
        List<String> declared = new ArrayList<>();
        for (int variable = firstStateVariable; variable < table.variableCount(); variable++) {
            declared.add(table.name(variable));
        }
        for (String typeId : new String[] {NodeTypeIds.MOVE_SET_STATE, NodeTypeIds.MOVE_INITIAL_STATE}) {
            String label = NodeTypeIds.MOVE_SET_STATE.equals(typeId) ? "Set State" : "Initial State";
            Set<String> seen = new HashSet<>();
            for (IRNode node : graph.nodes()) {
                if (!typeId.equals(node.typeId())) {
                    continue;
                }
                String name = node.stringOption("var", "");
                if (!declared.contains(name)) {
                    report.error(
                            node.id(),
                            "this " + label + " writes '" + name
                                    + "', which this graph does not declare. Its state variables: " + declared);
                } else if (!seen.add(name)) {
                    report.error(
                            node.id(),
                            "'" + name + "' is written by more than one " + label
                                    + " node, and only one of them could take effect");
                }
            }
        }
    }

    /** The node of {@code typeId} naming this variable, or null when the graph has none. */
    @Nullable
    private static IRNode nodeFor(IRGraph graph, String typeId, String name) {
        for (IRNode node : graph.nodes()) {
            if (typeId.equals(node.typeId()) && name.equals(node.stringOption("var", ""))) {
                return node;
            }
        }
        return null;
    }

    /**
     * A block root fed by whatever is wired into {@code port}.
     *
     * <p>⚠️ With nothing wired it reads the pin's own literal, the way every other pin in this
     * compiler does ({@code ExprCompiler.input}): a number typed into Yaw is a number typed into
     * Yaw, and an author should not have to wire a constant node to say so. {@code fallback} is what
     * a pin that was never even typed into means.
     */
    private static ExprCompiler.BlockRoot root(
            GraphIndex index,
            ExprCompiler compiler,
            IRNode into,
            String port,
            int slot,
            int width,
            float fallback,
            CompileReport report) {
        return root(index, compiler, into, port, slot, width, fallback, null, report);
    }

    /**
     * @param fallbacks per-component fallbacks for a wide slot, or null to broadcast
     *                  {@code fallback} — see {@link ExprCompiler.BlockRoot}
     */
    private static ExprCompiler.BlockRoot root(
            GraphIndex index,
            ExprCompiler compiler,
            IRNode into,
            String port,
            int slot,
            int width,
            float fallback,
            float @Nullable [] fallbacks,
            CompileReport report) {
        IRWire wire = index.singleIncoming(into.id(), port, report);
        if (wire == null) {
            // ⚠️⚠️ A WIDE pin carries no constant — there is no box on it for an author to type
            // into — so there is nothing here to prefer over the declaration, and broadcasting the
            // first component instead would turn a declared (1,2,3) into (1,1,1). A scalar pin does
            // have a box, and what is in it is the author's more recent word than the declaration.
            if (width > 1) {
                return new ExprCompiler.BlockRoot(slot, width, null, null, fallback, fallbacks);
            }
            return new ExprCompiler.BlockRoot(slot, width, null, null, into.floatOption("pin." + port, fallback));
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(into.id(), "'" + port + "' comes from a missing node");
            return new ExprCompiler.BlockRoot(slot, width, null, null, fallback);
        }
        return new ExprCompiler.BlockRoot(slot, width, source, wire.fromPort(), fallback);
    }

    /** Which of the authored modes the Proposed Move node names, or −1 for none. */
    private static float modeIndex(IRNode proposed, Settings settings, CompileReport report) {
        String mode = proposed.stringOption("mode", "");
        if (mode.isEmpty()) {
            return -1f;
        }
        for (int i = 0; i < settings.modes().length; i++) {
            if (settings.modes()[i].equals(mode)) {
                return i;
            }
        }
        report.error(
                proposed.id(),
                "this graph asks for the movement mode '" + mode + "', which is not one of the modes it declares");
        return -1f;
    }

    /** The one node of a type, complaining when there are none or several. */
    @Nullable
    private static IRNode single(IRGraph graph, String typeId, String label, CompileReport report) {
        IRNode found = null;
        for (IRNode node : graph.nodes()) {
            if (typeId.equals(node.typeId())) {
                if (found != null) {
                    report.error(node.id(), "more than one " + label + " node");
                    return null;
                }
                found = node;
            }
        }
        if (found == null) {
            report.error(null, "this graph has no " + label + " node, so it answers nothing");
        }
        return found;
    }
}
