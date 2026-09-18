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
        // ⚠️⚠️ Declared on the GRAPH as well, not only here. The editor's variables panel writes to
        // the graph and the resource reads the graph, so a document that kept its own list would be
        // a second declaration only code could make — and a graph built in code would come out of a
        // save with no variables at all. One place; this list is the ordering on top of it.
        graph.graphModel.createVariable(variable.name(),
                com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles.forVarType(variable.type()),
                variable.defaults().length == 1 ? variable.defaults()[0] : null, null);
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

    /**
     * The settings, written where they live — <b>options on the Proposed Move node</b>.
     *
     * <p>⚠️ Not fields here. They used to be, and then a graph an author drew in the editor and one
     * built from code were two different things: the editor edits the node, so a document holding
     * its own copy would be a second answer that only code could set. One place, and this is a
     * convenience over it.
     */
    private MoveGraphDocument setting(String option, Object value) {
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(
                com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require(graph.graphModel,
                        com.lowdragmc.entitystudio.gui.editor.movegraph.nodes
                                .MoveResultEditorNodes.Proposed.class),
                option, value);
        return this;
    }

    public MoveGraphDocument mixMode(MoveMixMode mixMode) {
        return setting("mixMode", mixMode.name());
    }

    public MoveGraphDocument priority(int priority) {
        return setting("priority", priority);
    }

    /** Seconds; 0 is one tick and negative is until cancelled — {@code LayeredMove.duration}. */
    public MoveGraphDocument duration(float seconds) {
        return setting("duration", seconds);
    }

    /** What the body keeps when the move ends — {@code FinishVelocity}. */
    public MoveGraphDocument stopsOnFinish() {
        return setting("finishMode", FinishVelocity.Mode.SET.name());
    }

    /** The movement mode this graph asks for, which its proposal may name. */
    public MoveGraphDocument mode(String modeId) {
        return setting("mode", modeId);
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
        return MoveGraphCompiler.compile(ref, toIR(), table(), stateVariableCount(), report);
    }
}
