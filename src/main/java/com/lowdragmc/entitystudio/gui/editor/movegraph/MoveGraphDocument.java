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
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Building a movement graph from code</b> — the same document the editor edits, without one.
 *
 * <p>What an author does by hand: place the nodes, declare the variables, fill in the move's
 * settings. Everything here is a thin convenience over {@link MoveGraph} and
 * {@link GraphAuthoring}; the graph it hands back is an ordinary one, and it is saved, loaded and
 * compiled by exactly the paths a drawn one takes.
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
 * <p>⚠️⚠️ <b>Which is which is read off the graph, never declared here</b> —
 * {@link MoveGraphResource#stateVariablesOf}. A flag on the declaration would be a second answer
 * to a question the saved asset already answers its own way, and the two would disagree on any
 * graph where the author declared one thing and drew another: the test would pass on a compilation
 * the game never performs.
 */
public class MoveGraphDocument {

    /** One declared variable, and the values a fresh activation starts it at. */
    public record Var(String name, VarType type, float[] defaults) {

        public Var {
            if (defaults.length != type.width()) {
                throw new IllegalArgumentException("'" + name + "' is a " + type.displayName()
                        + ", which is " + type.width() + " numbers wide, but " + defaults.length
                        + " defaults were given");
            }
        }

        public static Var of(String name, VarType type, float... defaults) {
            return new Var(name, type, defaults);
        }

        /**
         * The default as the toolkit's variable table stores it — one object, not a float run.
         *
         * <p>⚠️ A vector's used to be dropped here, because only a single float was passed along:
         * a vector parameter an author gave a value to arrived at the runtime as (0, 0, 0). Written
         * out as tests rather than a switch because {@link VarType} is a registry, not an enum —
         * a type a mod adds falls through to its first number.
         */
        private Object defaultValue() {
            if (type == VarType.VECTOR) {
                return new Vector3f(defaults[0], defaults[1], defaults[2]);
            }
            if (type == VarType.INT) {
                return (int) defaults[0];
            }
            if (type == VarType.BOOL) {
                return defaults[0] > 0.5f;
            }
            return defaults[0];
        }
    }

    private final MoveGraph graph;
    private final List<Var> declared = new ArrayList<>();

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

    /**
     * Declares a variable.
     *
     * <p>⚠️⚠️ Declared on the <b>graph</b>, not only here. The editor's variables panel writes to
     * the graph and the resource reads the graph, so a document keeping its own table would be a
     * second declaration only code could make — and a graph built here would come out of a save
     * with no variables at all. This list is only the declaration order on top of it.
     */
    public MoveGraphDocument declare(Var variable) {
        declared.add(variable);
        graph.graphModel.createVariable(
                variable.name(), EsTypeHandles.forVarType(variable.type()), variable.defaultValue(), null);
        return this;
    }

    /**
     * The settings, written where they live — <b>options on the Proposed Move node</b>.
     *
     * <p>⚠️ Not fields here. They used to be, and then a graph an author drew in the editor and one
     * built from code were two different things: the editor edits the node, so a document holding
     * its own copy would be a second answer that only code could set.
     */
    private MoveGraphDocument setting(String option, Object value) {
        GraphAuthoring.setOption(
                GraphAuthoring.require(graph.graphModel, MoveResultEditorNodes.Proposed.class), option, value);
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
        IRGraph ir = toIR();
        Set<String> state = MoveGraphResource.stateVariablesOf(ir);
        // ⚠️ Parameters first and state after, whatever order they were declared in — the two halves
        // are split by an index, so they have to be contiguous. MoveGraphAssetCompiler re-orders the same
        // way, for the same reason and off the same rule.
        List<Var> ordered = new ArrayList<>(declared.size());
        declared.stream().filter(variable -> !state.contains(variable.name())).forEach(ordered::add);
        declared.stream().filter(variable -> state.contains(variable.name())).forEach(ordered::add);
        int stateVariables = (int) declared.stream()
                .filter(variable -> state.contains(variable.name()))
                .count();
        return MoveGraphCompiler.compile(ref, ir, tableOf(ordered), stateVariables, report);
    }

    /** The variables as the machine sees them: one table, flattened to floats. */
    private static ParameterTable tableOf(List<Var> ordered) {
        String[] names = new String[ordered.size()];
        VarType[] types = new VarType[ordered.size()];
        List<Float> defaults = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            Var variable = ordered.get(i);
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
}
