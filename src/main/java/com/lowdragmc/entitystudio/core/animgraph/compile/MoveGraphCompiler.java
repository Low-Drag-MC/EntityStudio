package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphResult;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Turns an authored movement graph into something the solver can run</b> — IR in, a
 * {@link CompiledMoveGraph} out.
 *
 * <p>In this package rather than beside the runtime because everything it needs —
 * {@link ExprCompiler}, {@link GraphIndex}, {@link NodeTypeIds} — lives here and is package-private.
 * The package is "the compilers" rather than "the animation compilers": {@code ExprCompiler} has
 * served transition rules and value pins since long before this.
 *
 * <h2>Three programs, not one</h2>
 *
 * <p>A move graph is authored as up to three separate graphs, the way a state machine's transitions
 * each carry their own rule graph:
 *
 * <ul>
 *   <li><b>Generate Move</b> — required. Answers a {@link MoveGraphResult} block <i>and</i> the
 *       graph's own state after this tick, as one contiguous result.</li>
 *   <li><b>On Start</b> — optional. Answers only the state block, which is what a fresh activation
 *       begins with.</li>
 *   <li><b>Is Finished</b> — optional, and a plain rule: it reuses {@link NodeTypeIds#RESULT}, the
 *       same bool result node a transition rule ends in, because it is the same question.</li>
 * </ul>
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
    public record Settings(MoveMixMode mixMode, int priority, float defaultDuration,
                           FinishVelocity finish, String[] modes) {
    }

    private MoveGraphCompiler() {
    }

    /**
     * @param table   the graph's variables: its parameters first, then its state
     * @param stateVariables how many of {@code table}'s variables are state rather than parameters
     * @return the compiled graph, or null when {@code report} has errors in it
     */
    @Nullable
    public static CompiledMoveGraph compile(String ref, IRGraph generate, @Nullable IRGraph start,
                                            @Nullable IRGraph finished, ParameterTable table,
                                            int stateVariables, Settings settings,
                                            CompileReport report) {
        int firstStateVariable = table.variableCount() - stateVariables;
        if (firstStateVariable < 0) {
            report.error(null, "a movement graph cannot have more state than variables");
            return null;
        }
        int parameterSlots = stateVariables == 0 ? table.slotCount()
                : table.slotOf(firstStateVariable);
        int stateSlots = table.slotCount() - parameterSlots;

        var generateProgram = compileGenerate(generate, table, firstStateVariable, parameterSlots,
                stateSlots, settings, report);
        if (generateProgram == null) {
            return null;
        }
        var startProgram = start == null ? null
                : compileStart(start, table, firstStateVariable, parameterSlots, stateSlots, report);
        var finishedProgram = finished == null ? null : compileFinished(finished, table, report);
        if (report.hasErrors()) {
            return null;
        }

        float[] defaults = new float[parameterSlots];
        for (int slot = 0; slot < parameterSlots; slot++) {
            defaults[slot] = table.slotDefault(slot);
        }
        return new CompiledMoveGraph(ref, generateProgram, startProgram, finishedProgram,
                settings.modes(), defaults, stateSlots,
                settings.mixMode(), settings.priority(), settings.defaultDuration(),
                settings.finish());
    }

    // ---- Generate Move ----

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram compileGenerate(
            IRGraph graph, ParameterTable table, int firstStateVariable, int parameterSlots,
            int stateSlots, Settings settings, CompileReport report) {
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
        roots.add(new ExprCompiler.BlockRoot(MoveGraphResult.MODE, 1, null, null,
                modeIndex(proposed, settings, report)));

        addStateRoots(roots, index, compiler, graph, table, firstStateVariable, parameterSlots,
                MoveGraphResult.SIZE, report);

        var result = compiler.compileBlock(roots, MoveGraphResult.SIZE + stateSlots);
        return result == null ? null : result.program();
    }

    // ---- On Start ----

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram compileStart(
            IRGraph graph, ParameterTable table, int firstStateVariable, int parameterSlots,
            int stateSlots, CompileReport report) {
        if (stateSlots == 0) {
            return null;   // nothing to initialise, so nothing to run
        }
        GraphIndex index = new GraphIndex(graph, report);
        ExprCompiler compiler = new ExprCompiler(index, table, report, false, true, new HashSet<>());
        List<ExprCompiler.BlockRoot> roots = new ArrayList<>();
        addStateRoots(roots, index, compiler, graph, table, firstStateVariable, parameterSlots, 0, report);
        var result = compiler.compileBlock(roots, stateSlots);
        return result == null ? null : result.program();
    }

    // ---- Is Finished ----

    @Nullable
    private static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram compileFinished(
            IRGraph graph, ParameterTable table, CompileReport report) {
        GraphIndex index = new GraphIndex(graph, report);
        IRNode result = single(graph, NodeTypeIds.RESULT, "Result", report);
        if (result == null) {
            return null;
        }
        IRWire wire = index.singleIncoming(result.id(), "in", report);
        if (wire == null) {
            return null;   // nothing wired: the duration decides, which is the ordinary rule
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
    private static void addStateRoots(List<ExprCompiler.BlockRoot> roots, GraphIndex index,
                                      ExprCompiler compiler, IRGraph graph, ParameterTable table,
                                      int firstStateVariable, int parameterSlots, int blockOffset,
                                      CompileReport report) {
        for (int variable = firstStateVariable; variable < table.variableCount(); variable++) {
            String name = table.name(variable);
            int slot = blockOffset + table.slotOf(variable) - parameterSlots;
            int width = table.width(variable);
            IRNode setter = setterFor(graph, name);
            if (setter == null) {
                // unchanged: a read of itself, which is what "nobody set it" has to mean
                roots.add(new ExprCompiler.BlockRoot(slot, width,
                        new IRNode(UUID.randomUUID(), NodeTypeIds.VAR_GET, Map.of("var", name)),
                        null, 0f));
                continue;
            }
            roots.add(root(index, compiler, setter, "value", slot, width, 0f, report));
        }
    }

    /** The {@code Set State} node naming this variable, or null when the graph has none. */
    @Nullable
    private static IRNode setterFor(IRGraph graph, String name) {
        for (IRNode node : graph.nodes()) {
            if (NodeTypeIds.MOVE_SET_STATE.equals(node.typeId())
                    && name.equals(node.stringOption("var", ""))) {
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
    private static ExprCompiler.BlockRoot root(GraphIndex index, ExprCompiler compiler, IRNode into,
                                               String port, int slot, int width, float fallback,
                                               CompileReport report) {
        IRWire wire = index.singleIncoming(into.id(), port, report);
        if (wire == null) {
            return new ExprCompiler.BlockRoot(slot, width, null, null,
                    into.floatOption("pin." + port, fallback));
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
        report.error(proposed.id(), "this graph asks for the movement mode '" + mode
                + "', which is not one of the modes it declares");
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
