package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * An authored movement graph, compiled: what a {@code GraphLayeredMove} or a {@code GraphTurnGenerator} runs (a turn
 * generator runs only GenerateMove, on a zeroed state; the rest below is the layered move's).
 *
 * <p>Unreal's equivalent is a {@code ULayeredMoveLogic} subclass: shared and stateless, with each activation's data
 * beside it ({@code FLayeredMoveInstancedData}). The programs and tables are read-only at run time, so one of these
 * serves every body running the graph, and an activation is a parameter block and a state block.
 *
 * <ul>
 *   <li>{@link #generate}, {@code GenerateMove}: required, since a graph that proposes nothing is not a move.
 *       Answers a {@link MoveGraphResult} block followed by the new state.
 *   <li>{@link #start}, {@code OnStart}: optional; the state a fresh activation begins with. Absent means the
 *       declared defaults.
 *   <li>{@link #finished}, {@code IsFinished}: optional; absent means the duration decides.
 *   <li>No {@code OnEnd}, on purpose. Unreal's can write to a blackboard; ours would have nothing to write to — an
 *       ended move's state is discarded, and what it leaves behind is {@link #finish}, a setting. A hook that cannot
 *       affect anything is one an author wires up and then finds inert.
 * </ul>
 *
 * <p>Not persisted: rebuilt from the IR when the asset loads, so changing the instruction set or
 * {@link MoveGraphContext}'s layout costs nothing on disk.
 */
public final class CompiledMoveGraph {

    /**
     * The asset this was compiled from, and the id it travels under: every graph-authored move shares one registered
     * kind and this tells them apart. A kind per asset would put the asset set into the wire index, and the two ends
     * deliberately hold different libraries ({@code ESAssets}: the server has no meshes or materials), so the indices
     * would disagree and a move would decode as another. {@code ESMount} makes the same call for prefabs and
     * {@code MontageRootMotionMove} for montages.
     */
    private final String ref;

    private final ExprProgram generate;

    @Nullable
    private final ExprProgram start;

    @Nullable
    private final ExprProgram finished;

    /** The mode ids this graph may ask for, indexed by {@link MoveGraphResult#MODE}. */
    private final String[] modes;

    /** What an activation starts with when the caller names no value for a parameter. */
    private final float[] defaultParameters;

    /**
     * What the state block begins at when the graph has no {@code Initial State} node: the variables' declared
     * defaults, not zeros — an author who gave a state variable a default meant it.
     */
    private final float[] defaultState;

    /** How many floats this graph keeps between ticks — see {@link MoveGraphResult}. */
    private final int stateCount;

    // ---- the settings an author fills in beside the graph, the way an ABP has Basic Settings ----

    private final MoveMixMode mixMode;
    private final int priority;
    private final float defaultDuration;
    private final FinishVelocity finish;

    /**
     * One parameter a caller may fill in when queueing this move, kept by name because the caller names it (a script
     * node offers one pin per parameter). The slot is an offset into the parameter block, not the whole table: state
     * lives past its end and is nobody's to override.
     */
    public record Parameter(String name, VarType type, int slot) {}

    /** What a caller may fill in, in the order the author declared them. */
    private final List<Parameter> parameters;

    public CompiledMoveGraph(
            String ref,
            ExprProgram generate,
            @Nullable ExprProgram start,
            @Nullable ExprProgram finished,
            String[] modes,
            float[] defaultParameters,
            float[] defaultState,
            MoveMixMode mixMode,
            int priority,
            float defaultDuration,
            FinishVelocity finish,
            List<Parameter> parameters) {
        int stateCount = defaultState.length;
        int expected = MoveGraphResult.SIZE + stateCount;
        if (generate.resultWidth() != expected) {
            throw new IllegalArgumentException("a move graph's GenerateMove must answer "
                    + expected + " floats (a proposal and " + stateCount + " of state), not "
                    + generate.resultWidth());
        }
        if (start != null && start.resultWidth() != stateCount) {
            throw new IllegalArgumentException(
                    "OnStart must answer exactly the state block: " + stateCount + ", not " + start.resultWidth());
        }
        if (finished != null && finished.resultWidth() != 1) {
            throw new IllegalArgumentException("IsFinished must answer one number");
        }
        this.ref = ref;
        this.generate = generate;
        this.start = start;
        this.finished = finished;
        this.modes = modes.clone();
        this.defaultParameters = defaultParameters.clone();
        this.defaultState = defaultState.clone();
        this.stateCount = stateCount;
        this.mixMode = mixMode;
        this.priority = priority;
        this.defaultDuration = defaultDuration;
        this.finish = new FinishVelocity();
        this.finish.copyFrom(finish);
        this.parameters = List.copyOf(parameters);
    }

    public String ref() {
        return ref;
    }

    /** Slots, not variables: a vector parameter is three. */
    public int parameterCount() {
        return defaultParameters.length;
    }

    /** What a caller may fill in, in the order the author declared them. */
    public List<Parameter> parameters() {
        return parameters;
    }

    /**
     * Writes one named parameter into a block from {@link #newParameters()}.
     *
     * <p>Does nothing for a name this graph does not declare, on purpose: a caller's pins mirror the graph it named,
     * so a mismatch means the graph was edited under a saved call, which the caller reports, naming both. Throwing
     * here would take down a script for a mistake in another file.
     *
     * @param values how many are read depends on the parameter's width; extra are ignored
     * @return whether anything was written
     */
    public boolean setParameter(float[] block, String name, float... values) {
        for (Parameter parameter : parameters) {
            if (!parameter.name().equals(name)) {
                continue;
            }
            int width = Math.min(parameter.type().width(), values.length);
            System.arraycopy(values, 0, block, parameter.slot(), width);
            return width > 0;
        }
        return false;
    }

    public int stateCount() {
        return stateCount;
    }

    public MoveMixMode mixMode() {
        return mixMode;
    }

    public int priority() {
        return priority;
    }

    public float defaultDuration() {
        return defaultDuration;
    }

    /** Copies the authored finish settings onto a fresh activation's own. */
    public void copyFinishInto(FinishVelocity into) {
        into.copyFrom(finish);
    }

    public float[] newParameters() {
        return defaultParameters.clone();
    }

    public float[] newState() {
        return defaultState.clone();
    }

    /** The register scratch this graph needs: its largest program's, since they take turns and none reads another's. */
    public int registerCount() {
        int widest = generate.regCount();
        if (start != null) {
            widest = Math.max(widest, start.regCount());
        }
        if (finished != null) {
            widest = Math.max(widest, finished.regCount());
        }
        return widest;
    }

    /**
     * Fills {@code state} with what a fresh activation begins with — {@code OnStart}. Without an {@code Initial State}
     * node the declared defaults from {@link #newState} stand.
     */
    public void runStart(float[] parameters, float[] ctx, float[] regs, float[] state) {
        if (start != null) {
            start.runInto(parameters, ctx, regs, null, state, 0);
        }
    }

    /** Whether {@code OnStart} is worth calling at all. */
    public boolean hasStartRule() {
        return start != null;
    }

    /**
     * Runs {@code GenerateMove} into {@code out}: the proposal in the first {@link MoveGraphResult#SIZE} floats and
     * the new state after it.
     *
     * <p>{@code out} must not be the state block: a program reading a slot it had already overwritten would take this
     * tick's answer as last tick's input.
     */
    public void runGenerate(float[] parameters, float[] ctx, float[] regs, float[] out) {
        generate.runInto(parameters, ctx, regs, null, out, 0);
    }

    /** Whether the graph says it is done, or {@code false} when it leaves that to the duration. */
    public boolean runFinished(float[] parameters, float[] ctx, float[] regs) {
        return finished != null && finished.runBool(parameters, ctx, regs);
    }

    /** Whether this graph decides its own ending — see {@link #runFinished}. */
    public boolean hasFinishedRule() {
        return finished != null;
    }

    /** The mode ids, for {@link MoveGraphResult#applyTo}. */
    public String[] modes() {
        return modes;
    }
}
