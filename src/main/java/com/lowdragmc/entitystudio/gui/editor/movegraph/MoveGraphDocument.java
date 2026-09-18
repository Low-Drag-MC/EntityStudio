package com.lowdragmc.entitystudio.gui.editor.movegraph;

import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.compile.MoveGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One authored movement move</b>: its settings, its variables and its graph — the editor's
 * document, and the compilation unit.
 *
 * <p>Unreal's {@code ULayeredMoveLogic} carries the same three things, as class defaults, an
 * {@code FLayeredMoveActivationParams} and an {@code FLayeredMoveInstancedData}. The shape here is
 * an Animation Blueprint's rather than a class's, because that is what this editor already is: a
 * document with Basic Settings, a variable table and a graph.
 *
 * <h2>⚠️ Parameters and state are one list with a line through it</h2>
 *
 * <p>Both become slots in the same {@link ParameterTable}, because the machine has one
 * {@code OP_LOAD_PARAM} space and the distinction is the author's rather than the machine's:
 *
 * <ul>
 *   <li>a <b>parameter</b> is filled in when the move is queued and nothing writes it again;</li>
 *   <li>a <b>state</b> variable is one {@code Generate Move} answers with, so it is replicated,
 *       rolled back and restored — see {@code MoveGraphResult}.</li>
 * </ul>
 *
 * <p>The parameters come first and the state after, which is what lets the compiler and the runtime
 * split one block by an index rather than by carrying two.
 */
public class MoveGraphDocument {

    /** One declared variable. {@code state} is the line between the two halves. */
    public record Var(String name, VarType type, float[] defaults, boolean state) {

        public Var {
            if (defaults.length != type.width()) {
                throw new IllegalArgumentException("'" + name + "' is a " + type.displayName()
                        + ", which is " + type.width() + " numbers wide, but " + defaults.length
                        + " defaults were given");
            }
        }

        public static Var parameter(String name, VarType type, float... defaults) {
            return new Var(name, type, defaults, false);
        }

        public static Var state(String name, VarType type, float... defaults) {
            return new Var(name, type, defaults, true);
        }
    }

    private final MoveGraph graph;
    private final List<Var> variables = new ArrayList<>();

    public MoveGraphDocument() {
        this(true);
    }

    /**
     * @param initialize whether to place the fixed Proposed Move node. <b>False when loading</b>:
     *                   the saved graph brings its own, and placing a second would be a second
     *                   proposal — which the compiler refuses, on a document the author never
     *                   touched.
     */
    public MoveGraphDocument(boolean initialize) {
        this.graph = new MoveGraph(initialize);
    }

    // ---- Basic Settings: what an author fills in beside the graph ----

    private MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;
    private int priority;
    private float defaultDuration;
    private final FinishVelocity finish = new FinishVelocity();
    private final List<String> modes = new ArrayList<>();

    public MoveGraph graph() {
        return graph;
    }

    public List<Var> variables() {
        return variables;
    }

    /**
     * Declares a variable.
     *
     * <p>⚠️ State is appended after every parameter, whatever order they were added in — the split
     * is by index, so the two halves have to be contiguous. An author reordering the list in the
     * editor reorders within a half.
     */
    public MoveGraphDocument declare(Var variable) {
        if (variable.state()) {
            variables.add(variable);
        } else {
            variables.add(firstStateVariable(), variable);
        }
        return this;
    }

    private int firstStateVariable() {
        for (int i = 0; i < variables.size(); i++) {
            if (variables.get(i).state()) {
                return i;
            }
        }
        return variables.size();
    }

    public int stateVariableCount() {
        return variables.size() - firstStateVariable();
    }

    public MoveGraphDocument mixMode(MoveMixMode mixMode) {
        this.mixMode = mixMode;
        return this;
    }

    public MoveGraphDocument priority(int priority) {
        this.priority = priority;
        return this;
    }

    /** Seconds; 0 is one tick and negative is until cancelled — {@code LayeredMove.duration}. */
    public MoveGraphDocument duration(float seconds) {
        this.defaultDuration = seconds;
        return this;
    }

    public FinishVelocity finish() {
        return finish;
    }

    /** The movement modes this graph may ask for, which its Proposed Move node names one of. */
    public MoveGraphDocument mode(String modeId) {
        if (!modes.contains(modeId)) {
            modes.add(modeId);
        }
        return this;
    }

    public MoveMixMode mixMode() {
        return mixMode;
    }

    public int priority() {
        return priority;
    }

    public float duration() {
        return defaultDuration;
    }

    public List<String> modes() {
        return modes;
    }

    /** The variables as the machine sees them: one table, parameters first. */
    public ParameterTable table() {
        String[] names = new String[variables.size()];
        VarType[] types = new VarType[variables.size()];
        List<Float> defaults = new ArrayList<>();
        for (int i = 0; i < variables.size(); i++) {
            Var variable = variables.get(i);
            names[i] = variable.name();
            types[i] = variable.type();
            for (float value : variable.defaults()) {
                defaults.add(value);
            }
        }
        float[] flat = new float[defaults.size()];
        for (int i = 0; i < flat.length; i++) {
            flat[i] = defaults.get(i);
        }
        return new ParameterTable(names, types, flat);
    }

    /** The graph as it is persisted — editor models out, {@link IRGraph} in. */
    public IRGraph toIR() {
        return AnimGraphFrontend.translateStandalone(graph.graphModel, MoveGraph.IR_TYPE);
    }

    /**
     * Compiles this document for the library reference it is stored under.
     *
     * @return the compiled graph, or null with the reasons in {@code report}
     */
    @Nullable
    public CompiledMoveGraph compile(String ref, CompileReport report) {
        return MoveGraphCompiler.compile(ref, toIR(), table(), stateVariableCount(),
                new MoveGraphCompiler.Settings(mixMode, priority, defaultDuration, finish,
                        modes.toArray(new String[0])),
                report);
    }
}
