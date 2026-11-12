package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An authored movement graph, compiled</b> — the in-memory artifact a
 * {@code GraphLayeredMove} runs, and later what a graph-authored movement mode will run.
 *
 * <p>Unreal's equivalent is a {@code ULayeredMoveLogic} subclass: a shared, stateless thing that
 * several activations point at, with the per-activation data living beside it
 * ({@code FLayeredMoveInstancedData}). Same here, for the same reason — the programs and the tables
 * are read-only at run time, so one of these serves every body in the world that is running this
 * graph, and an activation is a parameter block and a state block.
 *
 * <h2>The four entries, and the one that is missing</h2>
 *
 * <ul>
 *   <li><b>{@link #generate}</b> — {@code GenerateMove}. Required: a graph that proposes nothing is
 *       not a move. Answers a {@link MoveGraphResult} block followed by the new state.</li>
 *   <li><b>{@link #start}</b> — {@code OnStart}, optional. Answers the state block a fresh
 *       activation begins with; absent means zeros.</li>
 *   <li><b>{@link #finished}</b> — {@code IsFinished}, optional. Absent means the ordinary rule,
 *       which is the duration.</li>
 *   <li><b>{@code OnEnd} is deliberately not here.</b> Unreal's can write to a blackboard; ours has
 *       nothing to write to — the state of a move that has ended is discarded, and what it
 *       <i>leaves behind</i> is {@link #finish}, which is a setting rather than a computation. A
 *       hook that could not affect anything would be a hook an author wires up and then has to
 *       discover is inert.</li>
 * </ul>
 *
 * <p>⚠️ Not persisted. Like every compiled artifact in this project it is rebuilt from the IR when
 * the asset loads, so a change to the instruction set or to {@link MoveGraphContext}'s layout costs
 * nothing on disk — see {@code ExprProgram}, whose own note says the same.
 */
public final class CompiledMoveGraph {

    /**
     * The asset this was compiled from, and <b>the id it travels under</b>.
     *
     * <p>⚠️⚠️ Every graph-authored move shares one registered kind, and this is what distinguishes
     * them inside it. Registering a kind per asset would put the asset set into the wire index —
     * and the two ends deliberately have different libraries ({@code ESAssets}: the server has
     * no meshes, no materials), so the indices would disagree and a move would decode as another
     * move. A name in the payload cannot do that. It is the same call {@code ESMount} makes about
     * prefabs and {@code MontageRootMotionMove} about montages.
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
     * What the state block begins at when the graph has no {@code Initial State} node.
     *
     * <p>The variables' own declared defaults, not zeros: an author who gave a state variable a
     * default meant it, and an activation is exactly where a default applies.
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
     * One parameter an author may fill in when queueing this move, and where it lands.
     *
     * <p>⚠️ Kept because <b>the caller names it</b>: a script node queueing this graph offers one
     * pin per parameter and has to turn "height" into an offset in the block. The slot is the
     * offset from the start of the parameter block, not from the start of the table — state lives
     * past the end of it and is nobody's to override.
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

    /** ⚠️ Slots, not variables — a vector parameter is three of these. */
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
     * <p>⚠️ Silently does nothing for a name this graph does not declare, and that is deliberate:
     * a caller's pins are mirrored from the graph it named, so a mismatch means the graph was
     * edited under a saved call — a case the <b>caller</b> reports, naming both. Throwing here
     * would take down a script for an authoring mistake in another file.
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

    /**
     * How wide a register scratch this graph needs — the largest of its programs, because they take
     * turns and none of them reads what another left.
     */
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
     * Fills {@code state} with what a fresh activation begins with — {@code OnStart}.
     *
     * <p>With no {@code Initial State} node the declared defaults stand, which is what
     * {@link #newState} already gave it, so there is nothing to do.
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
     * Runs {@code GenerateMove} into {@code out}: the proposal in the first
     * {@link MoveGraphResult#SIZE} floats and the new state after it.
     *
     * <p>⚠️ {@code out} must be the caller's own, not the state block — the new state is only the
     * state once the whole answer has been produced, and a program that read a slot it had already
     * overwritten would be reading this tick's answer as last tick's input.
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
