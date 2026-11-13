package com.lowdragmc.entitystudio.core.movement.graph;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A layered move authored as a graph: the runtime side of {@link CompiledMoveGraph}.
 *
 * <p>Unreal's pairing: the graph is the shared logic ({@code ULayeredMoveLogic}) and this is one activation of it
 * ({@code FLayeredMoveInstancedData}) — a reference, a parameter block and a state block. Otherwise it is an ordinary
 * {@link LayeredMove} in {@code MoveState.layered}: snapshotted, replicated, rolled back, saved and mixed exactly as a
 * hand-written one, and nothing downstream knows the difference.
 *
 * <p>{@link #TYPE} is registered once and every authored graph travels inside it, told apart by {@link #graphRef}. A
 * kind per asset would fold the asset library into the wire index, and the two ends deliberately hold different
 * libraries, so a move would decode as a different move (see {@code CompiledMoveGraph.ref}).
 *
 * <p>A graph this side does not have is inert, not fatal: {@link #bind} answers null, and the move contributes nothing
 * and reports itself finished, as {@code MontageRootMotionMove} does. This is decoded in a packet handler and run in a
 * solver halfway through a tick, neither a place to throw over an asset a server happens not to ship.
 */
public final class GraphLayeredMove extends LayeredMove {

    public static final LayeredMoveType<GraphLayeredMove> TYPE =
            LayeredMoves.register("es:graph", GraphLayeredMove::new);

    /** Which graph, by the reference its side's library resolves. */
    public String graphRef = "";

    /** What the caller filled in when it queued this — the graph's exposed variables. */
    private float[] parameters = EMPTY;

    /** What the graph keeps between ticks. Part of the state, so it rolls back and replicates. */
    private float[] carried = EMPTY;

    private static final float[] EMPTY = new float[0];

    public GraphLayeredMove() {}

    /**
     * An activation of {@code graph}, with its authored defaults applied.
     *
     * <p>The settings are copied onto the instance rather than read through the graph every tick: they are ordinary
     * {@link LayeredMove} fields, so a caller may override one per activation (a heavier knockback that overrides
     * where the light one adds) and the wire form is unchanged. Unreal's logic class likewise carries defaults and the
     * activation the values.
     */
    public static GraphLayeredMove of(CompiledMoveGraph graph) {
        GraphLayeredMove move = new GraphLayeredMove();
        move.graphRef = graph.ref();
        move.parameters = graph.newParameters();
        move.carried = graph.newState();
        move.mixMode = graph.mixMode();
        move.priority = graph.priority();
        move.duration = graph.defaultDuration();
        graph.copyFinishInto(move.finish);
        move.bound = graph;
        move.allocate(graph);
        return move;
    }

    /** Fills in one of the graph's exposed parameters, by index. */
    public void setParameter(int index, float value) {
        if (index >= 0 && index < parameters.length) {
            parameters[index] = value;
        }
    }

    /**
     * Fills in one of the graph's exposed parameters by name, which is what a caller that queued the move by
     * reference has.
     *
     * @return whether the graph declares one by that name
     */
    public boolean setParameter(String name, float... values) {
        return bound != null && bound.setParameter(parameters, name, values);
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(
            MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        CompiledMoveGraph graph = bind(env);
        if (graph == null || !(input.dt > 0f)) {
            return false;
        }
        // Filled per move rather than once per mover and shared, because the group's `generateMove` contract
        // carries no scratch. Two trigonometry calls per move; an ordinary body runs none or one of these, so worth
        // revisiting only if a profile says so.
        MoveGraphContext.fillFrame(ctx, state, input, env, settings, forward);
        MoveGraphContext.patchMove(ctx, elapsed, duration, remaining(input.dt));

        // OnStart runs on the first tick rather than when queued, so it sees a real frame (Unreal hands its own a
        // time step for the same reason). Gated on `elapsed`, which the group advances after generating, so a replay
        // resuming from a snapshot taken mid-move does not start the move over.
        if (elapsed == 0f && graph.hasStartRule()) {
            graph.runStart(withState(), ctx, regs, carried);
        }

        graph.runGenerate(withState(), ctx, regs, results);
        boolean contributed = MoveGraphResult.applyTo(results, 0, out, graph.modes());
        // the new state, which is the second half of the answer — see MoveGraphResult
        System.arraycopy(results, MoveGraphResult.SIZE, carried, 0, carried.length);
        return contributed;
    }

    /**
     * The block the program reads as parameters: what was queued, then what the move is carrying. One block because
     * {@code ExprProgram} has one {@code OP_LOAD_PARAM} space, and the difference (a parameter is a slot nothing
     * writes, a state variable one {@code GenerateMove} answers with) is the author's: the compiler emits the right
     * index.
     */
    private float[] withState() {
        if (combined.length != parameters.length + carried.length) {
            combined = new float[parameters.length + carried.length];
        }
        System.arraycopy(parameters, 0, combined, 0, parameters.length);
        System.arraycopy(carried, 0, combined, parameters.length, carried.length);
        return combined;
    }

    /**
     * Three ways to be done, in order: a graph this side does not have (it can never contribute, and would hold a
     * {@code MAX_MOVES} slot for ever); the graph's own IsFinished, on a freshly filled frame; the duration.
     */
    @Override
    public boolean isFinished(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        CompiledMoveGraph graph = bind(env);
        if (failedToBind) {
            return true;
        }
        if (graph != null && graph.hasFinishedRule()) {
            // Filled here, not reused from the last generate: the group asks this before anything has run this tick,
            // so the cached frame would be a tick old and `elapsed` one tick short, an off-by-one in when a move ends.
            MoveGraphContext.fillFrame(ctx, state, input, env, settings, forward);
            MoveGraphContext.patchMove(ctx, elapsed, duration, remaining(input.dt));
            if (graph.runFinished(withState(), ctx, regs)) {
                return true;
            }
        }
        return super.isFinished();
    }

    // ---- binding ----

    @Nullable
    private CompiledMoveGraph bind(MoveEnv env) {
        MoveGraphAssets assets = env.moveGraphs;
        if (assets == null || graphRef.isEmpty()) {
            failedToBind = true;
            return null;
        }
        if (assets == boundTo && bound != null) {
            return bound;
        }
        boundTo = assets;
        bound = assets.graph(graphRef);
        failedToBind = bound == null;
        if (bound != null) {
            if (parameters.length != bound.parameterCount()) {
                parameters = Arrays.copyOf(parameters, bound.parameterCount());
            }
            if (carried.length != bound.stateCount()) {
                carried = Arrays.copyOf(carried, bound.stateCount());
            }
            allocate(bound);
        }
        return bound;
    }

    /** Sizes the scratch this activation runs in. Not state: filled before it is read, every tick. */
    private void allocate(CompiledMoveGraph graph) {
        ctx = MoveGraphContext.newBlock();
        regs = new float[graph.registerCount()];
        results = new float[MoveGraphResult.SIZE + graph.stateCount()];
        combined = new float[parameters.length + carried.length];
    }

    @Nullable
    private transient CompiledMoveGraph bound;

    @Nullable
    private transient MoveGraphAssets boundTo;

    private transient boolean failedToBind;
    private transient float[] ctx = EMPTY;
    private transient float[] regs = EMPTY;
    private transient float[] results = EMPTY;
    private transient float[] combined = EMPTY;
    private final transient Vector3f forward = new Vector3f();

    // ---- state ----

    @Override
    public void write(ESStateOut out) {
        writeBase(out);
        out.utf(graphRef);
        out.varInt(parameters.length);
        for (float parameter : parameters) {
            out.f32(parameter);
        }
        out.varInt(carried.length);
        for (float value : carried) {
            out.f32(value);
        }
    }

    @Override
    public void read(ESStateIn in) {
        readBase(in);
        graphRef = in.utf();
        parameters = new float[Math.max(0, in.varInt())];
        for (int i = 0; i < parameters.length; i++) {
            parameters[i] = in.f32();
        }
        carried = new float[Math.max(0, in.varInt())];
        for (int i = 0; i < carried.length; i++) {
            carried[i] = in.f32();
        }
        // re-resolved on the next tick against whatever library this side has
        bound = null;
        boundTo = null;
        failedToBind = false;
        combined = new float[parameters.length + carried.length];
    }

    @Override
    public LayeredMove copy() {
        GraphLayeredMove copy = copyBase(new GraphLayeredMove());
        copy.graphRef = graphRef;
        copy.parameters = parameters.clone();
        copy.carried = carried.clone();
        copy.combined = combined.clone();
        // The binding is carried but the scratch is not shared: a snapshot and the live move must not write into
        // each other's registers (LayeredMove.copy states the same rule about elapsed).
        copy.bound = bound;
        copy.boundTo = boundTo;
        copy.failedToBind = failedToBind;
        if (bound != null) {
            copy.allocate(bound);
        }
        return copy;
    }
}
